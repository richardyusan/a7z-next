# A7z-next for Termux: operations with files and archives
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# SPDX-License-Identifier: LGPL-2.1-or-later
"""Operations with files and archives.

The same functions work in this process, or in a server process that was started with "su".
The server gets one JSON line for each call and sends JSON lines: progress and the result.
"""
import base64
import errno
import json
import os
import queue
import re
import select
import shlex
import shutil
import stat
import subprocess
import sys
import tempfile
import threading
import time

PERCENT = re.compile(r"^\s*(\d+)%(?:\s+\d+)?(?:\s+[-+=UARDTM.]\s)?\s*(.*)$")


class Cancelled(Exception):
    pass


class OpError(Exception):
    pass


def natural(name):
    """Key for sorting: numbers in names are compared as numbers"""
    return [(0, int(x), "") if x.isdigit() else (1, 0, x) for x in re.split(r"([0-9]+)", name.casefold()) if x]


class Progress:
    """It calls the callback 10 times per second. The callback returns False to stop the operation."""

    def __init__(self, callback):
        self.callback, self.time = callback, 0

    def __call__(self, percent, text="", force=False):
        now = time.monotonic()
        if self.callback and (force or now - self.time > 0.1):
            self.time = now
            if self.callback(percent, text) is False:
                raise Cancelled()


def find_7z():
    for n in ("7zz", "7z", "7za"):
        p = shutil.which(n)
        if p:
            return p
    raise OpError("7z")


def _kind(st):
    return "dir" if stat.S_ISDIR(st.st_mode) else "file" if stat.S_ISREG(st.st_mode) else "special"


def _unique(path):
    base, ext = os.path.splitext(path)
    if os.path.isdir(path):
        base, ext = path, ""
    n = 1
    while os.path.lexists("%s_%d%s" % (base, n, ext)):
        n += 1
    return "%s_%d%s" % (base, n, ext)


class Ops:
    """All functions get and return only types of JSON. The last argument is Progress."""

    # ---------- folders ----------

    @staticmethod
    def list(path, _):
        res = []
        with os.scandir(path) as it:
            for e in it:
                try:
                    st = e.stat(follow_symlinks=False)
                except OSError:
                    res.append([e.name, False, 0, 0, 0, None])
                    continue
                link = None
                is_dir = stat.S_ISDIR(st.st_mode)
                if stat.S_ISLNK(st.st_mode):
                    try:
                        link = os.readlink(e.path)
                    except OSError:
                        link = "?"
                    try:
                        is_dir = e.is_dir()
                    except OSError:
                        pass
                res.append([e.name, is_dir, 0 if is_dir else st.st_size, int(st.st_mtime), st.st_mode, link])
        return res

    @staticmethod
    def info(path, _):
        st = os.lstat(path)
        res = {"mode": stat.filemode(st.st_mode), "octal": "%o" % stat.S_IMODE(st.st_mode), "uid": st.st_uid, "gid": st.st_gid,
               "size": st.st_size, "mtime": st.st_mtime, "links": st.st_nlink, "inode": st.st_ino, "dir": stat.S_ISDIR(st.st_mode)}
        try:
            import grp
            import pwd
            res["user"], res["group"] = pwd.getpwuid(st.st_uid).pw_name, grp.getgrgid(st.st_gid).gr_name
        except (ImportError, KeyError):
            pass
        if stat.S_ISLNK(st.st_mode):
            res["link"] = os.readlink(path)
        try:
            res["context"] = os.getxattr(path, "security.selinux", follow_symlinks=False).rstrip(b"\0").decode()
        except OSError:
            pass
        try:
            fs = os.statvfs(path)
            res["free"], res["total"] = fs.f_bavail * fs.f_frsize, fs.f_blocks * fs.f_frsize
        except OSError:
            pass
        return res

    @staticmethod
    def total(paths, progress):
        files = dirs = size = 0
        for p in paths:
            for st, name in Ops._walk(p):
                if stat.S_ISDIR(st.st_mode):
                    dirs += 1
                else:
                    files, size = files + 1, size + st.st_size
                progress(-1, name)
        return [files, dirs, size]

    @staticmethod
    def _walk(path):
        """All items without following of links. Errors in folders are ignored."""
        try:
            st = os.lstat(path)
        except OSError:
            return
        yield st, path
        if stat.S_ISDIR(st.st_mode):
            try:
                names = os.listdir(path)
            except OSError:
                return
            for n in names:
                yield from Ops._walk(os.path.join(path, n))

    @staticmethod
    def exists(paths, _):
        return [os.path.lexists(p) for p in paths]

    @staticmethod
    def is_dir(path, _):
        return os.path.isdir(path)

    # ---------- operations ----------

    @staticmethod
    def mkdir(path, _):
        os.makedirs(path)

    @staticmethod
    def touch(path, _):
        with open(path, "x"):
            pass

    @staticmethod
    def rename(old, new, _):
        # the file system of the shared storage ignores case of names
        if os.path.lexists(new) and not (old.lower() == new.lower() and os.path.samefile(old, new)):
            raise FileExistsError(errno.EEXIST, os.strerror(errno.EEXIST), new)
        os.rename(old, new)

    @staticmethod
    def delete(paths, progress):
        items = [name for p in paths for _, name in Ops._walk(p)]
        for i, name in enumerate(reversed(items)):  # content before folder
            progress(i * 100 // len(items), name)
            if os.path.isdir(name) and not os.path.islink(name):
                os.rmdir(name)
            else:
                os.unlink(name)

    @staticmethod
    def copy(paths, dest, move, conflict, progress):
        """conflict: overwrite, skip or rename"""
        dest = os.path.abspath(dest)
        for p in paths:
            real = os.path.realpath(p)
            if os.path.isdir(p) and not os.path.islink(p) and (os.path.realpath(dest) + "/").startswith(real.rstrip("/") + "/"):
                raise OpError("copy_into_itself")
        os.makedirs(dest, exist_ok=True)
        state = {"done": 0, "total": 0, "skipped": False}
        jobs = []
        for p in paths:
            to = os.path.join(dest, os.path.basename(p.rstrip("/")))
            if move and not os.path.lexists(to):
                try:
                    os.rename(p, to)
                    continue
                except OSError as e:
                    if e.errno not in (errno.EXDEV, errno.EPERM, errno.EACCES):
                        raise
            jobs.append((p, to))
        state["total"] = sum(st.st_size for p, _ in jobs for st, _ in Ops._walk(p) if stat.S_ISREG(st.st_mode))
        for p, to in jobs:
            Ops._copy(p, to, move, conflict, state, progress)

    @staticmethod
    def _copy(src, dst, move, conflict, state, progress):
        """@return True, if all was copied"""
        st = os.lstat(src)
        same = os.path.abspath(src) == os.path.abspath(dst) or (
            not stat.S_ISLNK(st.st_mode) and os.path.exists(dst) and os.path.samefile(src, dst))
        if same and move:
            return True
        if stat.S_ISDIR(st.st_mode):
            if same or (os.path.lexists(dst) and not os.path.isdir(dst)):
                dst = _unique(dst)
            made = not os.path.isdir(dst)
            if made:
                os.mkdir(dst)
            ok = True
            for n in sorted(os.listdir(src)):
                ok = Ops._copy(os.path.join(src, n), os.path.join(dst, n), move, conflict, state, progress) and ok
            if made:
                Ops._attributes(st, src, dst)
            if move and ok:
                os.rmdir(src)
            return ok
        if os.path.lexists(dst):
            if same or conflict == "rename" or os.path.isdir(dst):
                dst = _unique(dst)
            elif conflict == "skip":
                state["done"] += st.st_size
                return False
        # the old file is replaced only after all data was written
        temp = "%s.%d.tmp" % (dst, os.getpid())
        try:
            if stat.S_ISLNK(st.st_mode):
                os.symlink(os.readlink(src), temp)
            elif stat.S_ISREG(st.st_mode):
                with open(src, "rb") as a, open(temp, "xb") as b:
                    while True:
                        progress(state["done"] * 100 // max(1, state["total"]), src)
                        data = a.read(1 << 20)
                        if not data:
                            break
                        b.write(data)
                        state["done"] += len(data)
                Ops._attributes(st, src, temp)
            else:
                raise OSError(errno.EINVAL, os.strerror(errno.EINVAL), src)
            os.replace(temp, dst)
        except BaseException:
            if os.path.lexists(temp):
                os.unlink(temp)
            raise
        if move:
            os.unlink(src)
        return True

    @staticmethod
    def _attributes(st, src, dst):
        for fn in (lambda: os.chown(dst, st.st_uid, st.st_gid) if os.getuid() == 0 else None,
                   lambda: os.chmod(dst, stat.S_IMODE(st.st_mode)),
                   lambda: os.utime(dst, ns=(st.st_atime_ns, st.st_mtime_ns))):
            try:
                fn()
            except OSError:
                pass  # the shared storage has no permissions

    @staticmethod
    def chmod(paths, mode, uid, gid, recursive, progress):
        for p in paths:
            for st, name in (Ops._walk(p) if recursive else [(os.lstat(p), p)]):
                progress(-1, name)
                if uid is not None or gid is not None:
                    os.chown(name, -1 if uid is None else uid, -1 if gid is None else gid, follow_symlinks=False)
                if mode is not None and not stat.S_ISLNK(st.st_mode):
                    # "execute" isn't added to files, if the mode is changed for all items of a folder
                    m = mode & ~0o111 | (mode & st.st_mode & 0o111) if recursive and stat.S_ISREG(st.st_mode) else mode
                    os.chmod(name, m)

    @staticmethod
    def remount(path, write, _):
        """It remounts the file system that contains path. @return mount point"""
        while not os.path.ismount(path):
            path = os.path.dirname(path)
        r = subprocess.run(["mount", "-o", "remount," + ("rw" if write else "ro"), path], stdin=subprocess.DEVNULL,
                           capture_output=True, text=True)
        if r.returncode:
            raise OpError((r.stderr or r.stdout).strip() or "mount: %d" % r.returncode)
        return path

    # ---------- content of files ----------

    @staticmethod
    def read(path, limit, _):
        st = os.stat(path)
        if not stat.S_ISREG(st.st_mode):
            raise OSError(errno.EINVAL, os.strerror(errno.EINVAL), path)
        if st.st_size > limit:
            raise OpError("too_big")
        with open(path, "rb") as f:
            return base64.b64encode(f.read()).decode()

    @staticmethod
    def write(path, data, _):
        """The file is written in place: owner, permissions and SELinux context are not changed."""
        data = base64.b64decode(data)
        old = None
        if os.path.exists(path):
            with open(path, "rb") as f:
                old = f.read()
        try:
            with open(path, "r+b" if old is not None else "xb") as f:
                f.write(data)
                f.truncate()
                f.flush()
                os.fsync(f.fileno())
        except OSError:
            if old is not None:
                try:
                    with open(path, "r+b") as f:
                        f.write(old)
                        f.truncate()
                except OSError:
                    pass
            raise

    # ---------- temporary files ----------

    @staticmethod
    def temp(where, _):
        """New temporary folder. where: parent folder or None"""
        if where:
            os.makedirs(where, exist_ok=True)
        return tempfile.mkdtemp(prefix=".a7z", dir=where)

    @staticmethod
    def drop(path, _):
        if os.path.basename(path).startswith(".a7z"):
            shutil.rmtree(path, ignore_errors=True)

    @staticmethod
    def share(paths, uid, _):
        """Files for programs without root access"""
        d = tempfile.mkdtemp(prefix=".a7z")
        res = []
        for p in paths:
            to = os.path.join(d, os.path.basename(p))
            shutil.copyfile(p, to)
            os.chown(to, uid, uid)
            res.append(to)
        os.chown(d, uid, uid)
        return res

    @staticmethod
    def stage(paths, inner, _):
        """Folder that has the links to files in subfolder inner. So files can be added to a folder of archive."""
        d = tempfile.mkdtemp(prefix=".a7z")
        top = os.path.join(d, inner)
        os.makedirs(top, exist_ok=True)

        def link(src, dst):
            if os.path.isdir(src):
                if os.path.islink(src):
                    return  # it can be a loop
                os.makedirs(dst, exist_ok=True)
                for n in os.listdir(src):
                    link(os.path.join(src, n), os.path.join(dst, n))
                shutil.copystat(src, dst)
            elif os.path.isfile(src):
                os.symlink(os.path.realpath(src), dst)
        for p in paths:
            link(p, os.path.join(top, os.path.basename(p.rstrip("/"))))
        return d

    # ---------- 7-Zip ----------

    @staticmethod
    def sevenzip(args, names, cwd, progress):
        """It runs 7z. @return [exit code, output, errors]"""
        cmd = [find_7z(), args[0], "-sccUTF-8", "-scsUTF-8", "-bsp1", "-bso1", "-bse2"] + args[1:]
        list_file = None
        if names is not None:
            fd, list_file = tempfile.mkstemp(prefix=".a7z", suffix=".txt")
            with os.fdopen(fd, "w", encoding="utf-8", errors="surrogateescape") as f:
                f.write("".join(n + "\n" for n in names))
            cmd[2:2] = ["-spd", "-i@" + list_file]  # switches must be before "--"
        env = dict(os.environ, LC_ALL="C.UTF-8")
        try:
            p = subprocess.Popen(cmd, cwd=cwd, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env)
        except OSError as e:
            raise OpError(str(e)) from e
        try:
            return Ops._wait(p, progress)
        finally:
            if p.poll() is None:
                p.terminate()
                try:
                    p.wait(5)
                except subprocess.TimeoutExpired:
                    p.kill()
                    p.wait()
            p.stdout.close()
            p.stderr.close()
            if list_file:
                os.unlink(list_file)

    @staticmethod
    def _wait(p, progress):
        out, err, line = [], [], b""
        streams = {p.stdout: out, p.stderr: err}
        percent, text = 0, ""
        progress(0, "", True)
        while streams:
            for s in select.select(list(streams), [], [], 0.2)[0]:
                data = os.read(s.fileno(), 1 << 16)
                if not data:
                    del streams[s]
                    continue
                if s is p.stderr:
                    err.append(data)
                    continue
                # progress is written with backspaces, all other lines end with \n
                parts = re.split(rb"([\b\r\n]+)", line + data)
                line = parts.pop()
                for i in range(0, len(parts), 2):
                    m = PERCENT.match(parts[i].decode("utf-8", "replace"))
                    if m:
                        percent, text = min(100, int(m.group(1))), m.group(2) or text
                    elif b"\n" in parts[i + 1]:
                        out.append(parts[i].rstrip() + b"\n" * parts[i + 1].count(b"\n"))
            progress(percent, text)
        out.append(line)
        return [p.wait(), b"".join(out).decode("utf-8", "replace"), b"".join(err).decode("utf-8", "replace")]


# ---------- calls ----------

class Local:
    """Operations in this process"""
    root = False

    def call(self, name, *args, progress=None):
        return getattr(Ops, name)(*args, Progress(progress))

    def close(self):
        pass


class Remote:
    """Operations in a server process with root access"""
    root = True

    def __init__(self, su="su"):
        self.lock = threading.Lock()
        env = {k: os.environ[k] for k in ("PATH", "HOME", "PREFIX", "TMPDIR", "LANG") if k in os.environ}
        cmd = "unset LD_PRELOAD; " + "".join("export %s=%s; " % (k, shlex.quote(v)) for k, v in env.items())
        cmd += "exec %s %s --server" % (shlex.quote(sys.executable), shlex.quote(os.path.abspath(__file__)))
        try:
            self.p = subprocess.Popen([su, "-c", cmd], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        except OSError as e:
            raise OpError("no_root") from e
        hello = self.p.stdout.readline()
        try:
            uid = json.loads(hello)["uid"]
        except (ValueError, KeyError, TypeError):
            self.close()
            raise OpError("no_root") from None
        if uid != 0:
            self.close()
            raise OpError("no_root")

    def call(self, name, *args, progress=None):
        with self.lock:
            self._send([name, args])
            progress = Progress(progress)
            cancelled = False
            while True:
                line = self.p.stdout.readline()
                if not line:
                    raise OpError("root_closed")
                m = json.loads(line)
                if "p" in m:
                    if not cancelled:
                        try:
                            progress(*m["p"], True)
                        except Cancelled:
                            cancelled = True
                            self._send("cancel")
                elif "r" in m:
                    return m["r"]
                elif m.get("cancelled"):
                    raise Cancelled()
                elif "errno" in m:
                    raise OSError(m["errno"], m["text"], m.get("file"))
                else:
                    raise OpError(m["text"])

    def _send(self, m):
        try:
            self.p.stdin.write(json.dumps(m).encode() + b"\n")
            self.p.stdin.flush()
        except OSError as e:
            raise OpError("root_closed") from e

    def close(self):
        try:
            self.p.stdin.close()
            self.p.wait(3)
        except (OSError, subprocess.TimeoutExpired):
            self.p.kill()


def server():
    os.umask(0o022)  # some versions of su have umask 0
    out = sys.stdout.buffer
    lock = threading.Lock()

    def send(m):
        with lock:
            out.write(json.dumps(m).encode() + b"\n")
            out.flush()
    calls = queue.Queue()
    cancel = threading.Event()

    def reader():
        for line in sys.stdin.buffer:
            m = json.loads(line)
            if m == "cancel":
                cancel.set()
            else:
                cancel.clear()
                calls.put(m)
        cancel.set()  # the main program was closed
        calls.put(None)
    threading.Thread(target=reader, daemon=True).start()
    send({"uid": os.getuid()})

    def progress(percent, text):
        send({"p": [percent, text]})
        return not cancel.is_set()
    while True:
        m = calls.get()
        if m is None:
            return
        try:
            send({"r": getattr(Ops, m[0])(*m[1], Progress(progress))})
        except Cancelled:
            send({"cancelled": True})
        except OSError as e:
            send({"errno": e.errno or errno.EIO, "text": e.strerror or str(e), "file": e.filename if isinstance(e.filename, str) else None})
        except Exception as e:
            send({"text": str(e) or type(e).__name__})


if __name__ == "__main__" and sys.argv[1:] == ["--server"]:
    server()
