#!/usr/bin/env python3
# A7z-next for Termux: file manager of 7-Zip with touch interface
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# 7-Zip: Copyright (C) 1999-2026 Igor Pavlov - https://www.7-zip.org
# SPDX-License-Identifier: LGPL-2.1-or-later
"""File manager with the look of 7-Zip in Termux. It needs the Termux:GUI plugin and the package 7zip."""
import base64
import fnmatch
import json
import os
import posixpath
import shutil
import struct
import subprocess
import sys
import time

from a7z_gui import MATCH, WRAP, Dialog, Gui, GuiClosed, GuiError, Stopped, V, Window, color, in_thread
from a7z_lang import tr, use_language
from a7z_ops import Cancelled, Local, OpError, Remote, natural

VERSION = "26.06.0"
HOME_PAGE = "https://github.com/richardyusan/a7z-next"
HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = os.path.join(os.environ.get("XDG_CONFIG_HOME") or os.path.expanduser("~/.config"), "a7z-next", "termux.json")
SHARED = os.environ.get("EXTERNAL_STORAGE") or "/storage/emulated/0"

# dark theme of A7z-next. Lists and fields of the plugin have white text, so there is no light theme.
WINDOW, TEXT, DIM = color(0x14151C), color(0xEDEEF6), color(0xA5A8BC)
ACCENT, ON_ACCENT, FIELD, RED = color(0xFFB74D), color(0x2B1B00), color(0x34374A), color(0xFF8A80)
THEME = {"statusBarColor": WINDOW, "colorPrimary": WINDOW, "windowBackground": WINDOW, "textColor": TEXT, "colorAccent": ACCENT}
DIALOG_THEME = dict(THEME, windowBackground=color(0x20222D))

IMAGES = set("jpg jpeg jfif png gif webp bmp heic heif avif ico".split())
AUDIO = set("mp3 m4a aac ogg opus flac wav wma amr mid midi".split())
VIDEO = set("mp4 mkv webm avi mov 3gp wmv flv mpg mpeg m4v".split())
ARCHIVES = set(
    "7z zip rar 001 cab iso xz txz lzma tar cpio bz2 bzip2 tbz2 tbz gz gzip tgz tpz z taz lzh lha rpm deb arj vhd vhdx "
    "wim swm esd fat ntfs dmg hfs xar squashfs apfs zst tzst jar run ext ext2 ext3 ext4 img vdi vmdk qcow qcow2 "
    "lz4 br xpi ear war aar apks xapk apkm obb".split())
TEXTS = set(
    "txt log md markdown rst csv tsv ini cfg conf config properties prop toml yaml yml json json5 jsonc xml xsd xsl htm html xhtml "
    "css scss sass less js mjs cjs jsx ts tsx vue svelte php c h cc cpp cxx hpp hxx inl m mm cs java kt kts groovy gradle scala "
    "swift go rs dart zig d pas vb vbs py pyw pyi rb pl pm lua tcl r jl ex exs erl hs ml clj lisp el scm sh bash zsh fish bat "
    "cmd ps1 awk sed asm s mak mk cmake sql srt vtt ass lrc tex bib diff patch rc reg inf nfo smali pro aidl plist strings po "
    "svg gitignore gitattributes editorconfig env lst list m3u m3u8 service desktop".split())
TEXT_NAMES = {"makefile", "dockerfile", "readme", "license", "copying", "changelog", "authors", "todo", "gradlew", "hosts", "fstab"}
OUTSIDE = set("pdf doc docx xls xlsx ppt pptx odt ods odp epub apk exe msi".split()) | AUDIO | VIDEO

CHUNK, PAGE = 24, 400
TEXT_LIMIT, IMAGE_LIMIT = 1 << 20, 24 << 20
MAX_PIXELS = 24_000_000


def ext(name):
    return os.path.splitext(name)[1][1:].lower()


def is_text(name):
    return ext(name) in TEXTS or name.lower() in TEXT_NAMES or (name.startswith(".") and name.count(".") == 1)


def icon_of(item):
    e = ext(item.name)
    if item.dir:
        return "folder"
    if e in ARCHIVES:
        return "archive"
    if e in IMAGES:
        return "image"
    if e in AUDIO:
        return "audio"
    if e in VIDEO:
        return "video"
    if e == "apk":
        return "app"
    if e == "pdf":
        return "pdf"
    if e in ("txt", "log", "md"):
        return "text"
    return "code" if is_text(item.name) else "file"


def size_text(n):
    """1234567 -> 1 234 567, as in 7-Zip"""
    return "" if n is None else format(n, ",").replace(",", " ")


def short_size(n):
    for unit in ("bytes", "KB", "MB", "GB"):
        if n < 10000:
            return "%s %s" % (size_text(int(n)), unit)
        n /= 1024
    return "%s TB" % size_text(int(n))


def icon_data(name, cache={}):
    if name not in cache:
        with open(os.path.join(HERE, "icons", name + ".png"), "rb") as f:
            cache[name] = base64.b64encode(f.read()).decode()
    return cache[name]


def line_image(width):
    """PNG: gray line with height 1"""
    import zlib

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, 1, 8, 2, 0, 0, 0)) +
            chunk(b"IDAT", zlib.compress(b"\0" + b"\x34\x37\x4a" * width)) + chunk(b"IEND", b""))


def image_size(d):
    """Width and height from the header of an image, or None"""
    try:
        if d[:8] == b"\x89PNG\r\n\x1a\n":
            return struct.unpack(">II", d[16:24])
        if d[:3] == b"GIF":
            return struct.unpack("<HH", d[6:10])
        if d[:2] == b"BM":
            w, h = struct.unpack("<ii", d[18:26])
            return w, abs(h)
        if d[:4] == b"RIFF" and d[8:12] == b"WEBP":
            if d[12:16] == b"VP8X":
                return int.from_bytes(d[24:27], "little") + 1, int.from_bytes(d[27:30], "little") + 1
            if d[12:16] == b"VP8L":
                n = int.from_bytes(d[21:25], "little")
                return (n & 0x3FFF) + 1, (n >> 14 & 0x3FFF) + 1
            w, h = struct.unpack("<HH", d[26:30])
            return w & 0x3FFF, h & 0x3FFF
        if d[:2] == b"\xff\xd8":
            i = 2
            while i + 9 < len(d):
                if d[i] != 0xFF:
                    i += 1
                    continue
                m = d[i + 1]
                if 0xC0 <= m <= 0xCF and m not in (0xC4, 0xC8, 0xCC):
                    h, w = struct.unpack(">HH", d[i + 5:i + 9])
                    return w, h
                i += 2 if m == 0xFF or 0xD0 <= m <= 0xD8 or m == 1 else 2 + int.from_bytes(d[i + 2:i + 4], "big")
    except (struct.error, IndexError):
        pass
    return None


class Item:
    __slots__ = ("name", "dir", "size", "time", "mode", "link", "encrypted")

    def __init__(self, name, is_dir=False, size=0, mtime="", mode=0, link=None, encrypted=False):
        self.name, self.dir, self.size, self.time, self.mode, self.link, self.encrypted = name, is_dir, size, mtime, mode, link, encrypted

    def key(self):
        return self.name, self.dir, self.size, self.time, self.link


class Folder:
    """Folder of the file system"""
    archive = None

    def __init__(self, path):
        self.path = os.path.normpath(path)

    @property
    def title(self):
        return self.path if self.path.endswith("/") else self.path + "/"

    @property
    def fs_path(self):
        return self.path

    def items(self, ops):
        return [Item(n, d, s, time.strftime("%Y-%m-%d %H:%M", time.localtime(t)) if t else "", m, link)
                for n, d, s, t, m, link in ops.call("list", self.path)]

    def child(self, item):
        return Folder(os.path.join(self.path, item.name))

    def parent(self):
        """@return parent folder and name of this folder there"""
        return (None, "") if self.path == "/" else (Folder(os.path.dirname(self.path)), os.path.basename(self.path))


class Archive:
    """Archive that was opened. The list of items is read once, and again after changes."""

    def __init__(self, path, kind="", password="", temp=None):
        self.path, self.kind, self.password, self.temp = path, kind, password, temp
        self.props, self.dirs, self.encrypted, self.hidden = {}, {"": {}}, False, False

    @property
    def switches(self):
        # 7z doesn't ask for password, if the switch is set
        return ["-p" + self.password] + (["-t" + self.kind] if self.kind else [])

    def load(self, ops, progress=None):
        code, out, err = ops.call("sevenzip", ["l", "-slt"] + self.switches + ["--", self.path], None, None, progress=progress)
        if "password" in err.lower() or "password" in out.lower() and code:
            raise PasswordError()
        head, sep, body = out.partition("\n----------\n")
        if not sep:
            raise OpError(error_lines(err) or error_lines(out) or tr("The file isn't an archive"))
        self.props = dict(x.split(" = ", 1) for x in head.rpartition("\n--\n")[2].splitlines() if " = " in x)
        self.dirs, self.encrypted = {"": {}}, False
        for block in body.split("\n\n"):
            p = dict(x.split(" = ", 1) for x in block.splitlines() if " = " in x)
            path = p.get("Path")
            if path is None:
                continue
            path = path.strip("/")
            if not path:
                continue
            is_dir = p.get("Folder") == "+" or p.get("Attributes", "").startswith("D")
            size = p.get("Size", "")
            folder, name = posixpath.split(path)
            self._dir(folder)
            crypted = p.get("Encrypted") == "+"
            self.encrypted |= crypted
            item = Item(name, is_dir, 0 if is_dir else int(size) if size.isdigit() else None,
                        p.get("Modified", "")[:16], 0, p.get("Symbolic Link") or None, crypted)
            if is_dir:
                self._dir(path)
            self.dirs[folder][name] = item
        return err

    def _dir(self, path):
        """It adds folder with parent folders: some archives have no items for them"""
        if path not in self.dirs:
            self.dirs[path] = {}
            folder, name = posixpath.split(path)
            self._dir(folder)
            self.dirs[folder].setdefault(name, Item(name, True))


class ArcFolder:
    """Folder in archive. outer: folder that contains the archive, name: name of the archive there"""

    def __init__(self, archive, inner, outer, name):
        self.archive, self.inner, self.outer, self.name = archive, inner, outer, name

    @property
    def title(self):
        return self.outer.title + self.name + "/" + (self.inner + "/" if self.inner else "")

    @property
    def fs_path(self):
        return self.outer.fs_path

    def items(self, _):
        if self.inner not in self.archive.dirs:
            self.inner = ""  # the folder was deleted
        return list(self.archive.dirs[self.inner].values())

    def path_of(self, item):
        return posixpath.join(self.inner, item.name)

    def child(self, item):
        return ArcFolder(self.archive, self.path_of(item), self.outer, self.name)

    def parent(self):
        if self.inner:
            folder, name = posixpath.split(self.inner)
            return ArcFolder(self.archive, folder, self.outer, self.name), name
        return self.outer, self.name


class PasswordError(Exception):
    pass


def error_lines(text):
    """Messages of 7z without empty lines"""
    return "\n".join(x.strip() for x in text.splitlines() if x.strip())


class MainWindow(Window):
    def __init__(self, app):
        super().__init__(app.gui, THEME)
        self.app = app

    def on_start(self):
        self.app.on_start()

    def on_recreate(self):
        self.app.build()

    def on_back(self):
        self.app.back()

    def on_closed(self):
        raise GuiClosed()

    def on_config(self, config):
        self.app.on_config(config)


class App:
    def __init__(self, gui):
        self.gui = gui
        self.config = {"favorites": [], "hidden": True, "sort": "name", "reverse": False, "dir": "", "history": [],
                       "format": "7z", "level": 5}
        try:
            with open(CONFIG, encoding="utf-8") as f:
                self.config.update(json.load(f))
        except (OSError, ValueError):
            pass
        self.local = Local()
        self.ops = self.local
        self.remote = None
        self.temps = []
        self.clip = None
        self.folder = None
        self.items, self.selected, self.rows = [], set(), {}
        self.scrolls = {}
        self.job = None
        self.dirty = False
        self.window = MainWindow(self)
        c = self.window.config()
        use_language(c.get("language", "en"))
        self.on_config(c)
        self.window.send("setTaskDescription", label="A7z-next", img=icon_data("app_icon"))

    def on_config(self, c):
        self.screen_w, self.screen_h = c.get("screenwidth", 360), c.get("screenheight", 640)
        self.density = c.get("density", 2.0)

    def save_config(self):
        try:
            os.makedirs(os.path.dirname(CONFIG), exist_ok=True)
            with open(CONFIG + ".tmp", "w", encoding="utf-8") as f:
                json.dump(self.config, f, indent=1)
            os.replace(CONFIG + ".tmp", CONFIG)
        except OSError:
            pass

    # ---------- main loop ----------

    def run(self, path):
        self.build()
        self.guard(self.open_path, path)
        while True:
            try:
                if self.job is None:
                    self.gui.pump()
                else:
                    delay = next(self.job, None)
                    if delay is None:
                        self.job = None
                    self.gui.pump(delay or 0)
            except Stopped:
                self.job = None
                self.dirty = True

    def close(self):
        for t in self.temps:
            self.drop(t)
        self.save_config()
        if self.remote:
            self.remote.close()

    def guard(self, fn, *args):
        """It calls function and shows errors"""
        try:
            return fn(*args)
        except Cancelled:
            return None
        except PasswordError:
            self.message(tr("Wrong password?"))
        except (OSError, OpError) as e:
            self.message(self.error_text(e))
        return None

    def error_text(self, e):
        if isinstance(e, OSError):
            return (e.strerror or str(e)) + ("\n" + str(e.filename) if e.filename else "")
        return {
            "7z": tr("The program 7z wasn't found. Run in Termux:") + "\npkg install 7zip",
            "no_root": tr("No root access. The device must be rooted, and Termux must be allowed in Magisk, KernelSU or APatch."),
            "root_closed": tr("The process with root access was closed."),
            "too_big": tr("The file is too big."),
            "copy_into_itself": tr("You cannot copy the folder into itself."),
        }.get(str(e), str(e))

    def on_start(self):
        """The window is visible again: files could be changed by other programs"""
        if self.folder is None:
            return
        if self.dirty:
            self.dirty = False
            self.refresh()
        elif not self.gui.modal and not self.folder.archive:
            try:
                new = {i.key() for i in self.visible(self.folder.items(self.ops))}
            except (OSError, OpError):
                return
            if new != {i.key() for i in self.items}:
                self.refresh()

    # ---------- main window ----------

    def build(self):
        tools = [("add", "Add", self.add), ("extract", "Extract", self.extract), ("test", "Test", self.test),
                 ("copy", "Copy", self.copy), ("move", "Move", self.move), ("delete", "Delete", self.delete), ("info", "Info", self.info)]
        menus = [("File", self.menu_file), ("Edit", self.menu_edit), ("View", self.menu_view), ("Favorites", self.menu_favorites),
                 ("Tools", self.menu_tools), ("Help", self.menu_help)]

        def on(fn):
            return lambda: self.guard(fn)
        self.path_icon = V("image", w=30, h=MATCH, margin=(4, 0, 6, 0), image=icon_data("folder"))
        self.path_text = V("text", w=0, weight=1, h=MATCH, gravity=(0, 1), size=14)
        self.heads = {k: V("text", size=13, color=DIM, gravity=(0 if k == "name" else 2, 1), h=MATCH, click=lambda k=k: self.sort_by(k),
                           w=0 if k == "name" else 64 if k == "size" else 92, weight=1 if k == "name" else 0) for k in ("name", "size", "time")}
        self.list = V("col", h=WRAP)
        self.scroll = V("scroll", self.list)
        self.swipe = V("refresh", self.scroll, h=0, weight=1, on_refresh=self.on_refresh)
        self.status = V("text", w=0, weight=1, gravity=(0, 1), size=14, pad=(14, 0, 0, 0))
        self.sel_close = V("text", text="\u2715", w=52, size=18, gravity=(1, 1), visible=False, click=lambda: self.select(set()))
        self.sel_all = V("text", text=tr("All"), w=WRAP, pad=(6, 0, 10, 0), size=14, color=ACCENT, gravity=(1, 1), visible=False,
                         click=lambda: self.select(set(range(len(self.items)))))

        def line():
            return V("image", h=1, image=line_image(self.screen_w))
        root = V(
            "col",
            V("hscroll", V("row", *[V("text", text=tr(n), w=WRAP, h=46, size=15, gravity=(1, 1), pad=(13, 0, 13, 0), click=on(fn))
                                    for n, fn in menus]), h=46),
            V("row", *[V("col", V("image", h=30, margin=(0, 4, 0, 0), image=icon_data(i)),
                         V("text", text=tr(n), size=11, h=WRAP, gravity=(1, 0)), w=0, weight=1, click=on(fn)) for i, n, fn in tools], h=56),
            line(),
            V("row", V("text", text="\u2191", w=46, size=22, color=ACCENT, gravity=(1, 1), click=on(self.up)),
              V("row", self.path_icon, self.path_text, w=0, weight=1, click=on(self.menu_places)),
              V("text", text="\u25be", w=46, size=20, color=DIM, gravity=(1, 1), click=on(self.menu_places)), h=46),
            line(),
            V("row", *self.heads.values(), h=32, pad=(12, 0, 12, 0)),
            line(),
            self.swipe,
            line(),
            V("row", self.sel_close, self.sel_all, self.status,
              V("text", text="\u22ee", w=52, size=22, gravity=(1, 1), click=on(self.menu_context)), h=48),
        )
        self.window.add([root])
        if self.folder:
            self.refresh()

    def on_refresh(self):
        self.window.set(self.swipe, refreshing=False)
        self.guard(self.reload)

    def visible(self, items):
        return items if self.config["hidden"] else [i for i in items if not i.name.startswith(".")]

    def open(self, folder, focus=""):
        """It shows folder. @raise OSError"""
        items = self.visible(folder.items(self.ops))
        if self.folder is not None and self.window.shown and self.rows:
            self.scrolls[self.folder.title] = self.gui.ask("getScrollPosition", aid=self.window.aid, id=self.scroll.id)[1]
        same = self.folder is not None and self.folder.title == folder.title
        old = {self.items[i].name for i in self.selected} if same else set()
        self.leave(self.folder, folder)
        self.folder, self.items = folder, items
        self.sort()
        self.selected = {i for i, x in enumerate(self.items) if x.name in old}
        if not folder.archive:
            self.config["dir"] = folder.path
            h = self.config["history"]
            self.config["history"] = [folder.path] + [x for x in h if x != folder.path][:19]
        self.show(self.scrolls.get(folder.title, 0) if focus or same else 0)

    def leave(self, old, new):
        """It deletes temporary files of archives that were closed"""
        used = []
        while new is not None and new.archive:
            used.append(new.archive)
            new = new.outer
        while old is not None and old.archive:
            if old.archive not in used and old.archive.temp:
                self.drop(old.archive.temp)
            old = old.outer

    def reload(self):
        a = self.folder.archive
        if a:
            self.load_archive(a)
        self.open(self.folder)

    def refresh(self):
        """It draws the folder again. If the folder was deleted, it opens the parent folder."""
        folder = self.folder
        while folder is not None:
            try:
                return self.open(folder)
            except (OSError, OpError):
                folder = folder.parent()[0]
        return self.open(Folder(os.path.expanduser("~")))

    def sort(self):
        key = self.config["sort"]

        def value(i):
            n = natural(i.name)
            return {"size": (i.size or 0, n), "time": (i.time, n), "type": (ext(i.name), n)}.get(key, n)
        if key != "none":
            self.items.sort(key=value, reverse=self.config["reverse"])
        self.items.sort(key=lambda i: not i.dir)

    def sort_by(self, key):
        if self.config["sort"] == key:
            self.config["reverse"] = not self.config["reverse"]
        else:
            # as in 7-Zip: new and big files are first
            self.config.update(sort=key, reverse=key in ("size", "time"))
        names = {self.items[i].name for i in self.selected}
        self.sort()
        self.selected = {i for i, x in enumerate(self.items) if x.name in names}
        self.show(0)

    def show(self, scroll):
        w, root = self.window, self.ops.root
        w.set(self.path_text, text=self.shorten(self.folder.title, (self.screen_w - 140) // 8), color=RED if root else TEXT)
        w.set(self.path_icon, image=icon_data("archive" if self.folder.archive else "root" if root else "folder"))
        for k, n in (("name", "Name"), ("size", "Size"), ("time", "Modified")):
            mark = (" \u25be" if self.config["reverse"] else " \u25b4") if self.config["sort"] == k else ""
            w.set(self.heads[k], text=tr(n) + mark)
        self.show_status()
        if not w.shown:
            raise Stopped()
        w.clear(self.list)
        self.rows = {}
        w.set(self.scroll, scroll=0)
        self.job = self.fill(scroll, PAGE)

    def fill(self, scroll, limit):
        """It adds rows in parts, so the first files are visible at once"""
        w = self.window
        if not self.rows and self.folder.parent()[0]:
            w.add([self.row("folder_up", "..", "", self.up)], self.list)
        need = scroll / self.density / 48 + self.screen_h / 48
        while len(self.rows) < min(len(self.items), limit):
            n = len(self.rows)
            part = list(range(n, min(len(self.items), limit, n + (max(CHUNK, int(need) + 1) if n == 0 else CHUNK))))
            views = {}
            for i in part:
                x = self.items[i]
                on = i in self.selected
                views[i] = self.row("check" if on else icon_of(x), self.name_text(x), self.info_text(x),
                                    lambda i=i: self.guard(self.tap, i), lambda i=i: self.toggle(i), on)
            w.add(list(views.values()), self.list)
            self.rows.update(views)
            if scroll and len(self.rows) >= min(len(self.items), need):
                yield 0.15  # the new rows must get their size first
                w.set(self.scroll, scroll=int(scroll))
                scroll = 0
            yield 0
        rest = len(self.items) - len(self.rows)
        if rest > 0:
            more = V("text", h=52, gravity=(1, 1), color=ACCENT, size=15, text=tr("Show more") + " (%s)" % size_text(rest))

            def show_more():
                w.send("deleteView", id=more.id)
                self.job = self.fill(0, len(self.rows) + PAGE)
            more.p["click"] = show_more
            w.add([more], self.list)

    def row(self, icon, name, info, tap, hold=None, on=False):
        p = {"hold": hold} if hold else {}
        return V("row", V("image", w=36, margin=6, image=icon_data(icon)),
                 V("text", text=name, w=0, weight=1, gravity=(0, 1), size=15, **({"color": ACCENT} if on else {})),
                 V("text", text=info, gravity=(2, 1), size=12, color=DIM, pad=(6, 0, 12, 0)) if info else None,
                 h=48, click=tap, **p)

    def shorten(self, text, n):
        n = max(n, 8)
        return text if len(text) <= n else "\u2026" + text[-(n - 1):]

    def name_text(self, i):
        name = i.name.encode("utf-8", "replace").decode() + ("*" if i.encrypted else "") + (" \u2192 " + i.link if i.link else "")
        n = max(24, 2 * (self.screen_w - 160) // 8)
        return name if len(name) <= n else name[:n - 12] + "\u2026" + name[-11:]

    @staticmethod
    def info_text(i):
        return (size_text(i.size) + "\n" if not i.dir else "") + i.time

    # ---------- selection ----------

    def toggle(self, i):
        self.select(self.selected ^ {i})

    def select(self, new):
        changed, self.selected = new ^ self.selected, new
        for i in changed:
            if i in self.rows:
                on = i in new
                self.window.set(self.rows[i].kids[0], image=icon_data("check" if on else icon_of(self.items[i])))
                self.window.set(self.rows[i].kids[1], color=ACCENT if on else TEXT)
        self.show_status()

    def show_status(self):
        n = len(self.selected)
        text = "%d / %d %s" % (n, len(self.items), tr("object(s) selected"))
        if n:
            text += "    " + size_text(sum(self.items[i].size or 0 for i in self.selected))
        self.window.set(self.status, text=text)
        self.window.set(self.sel_close, visible=n > 0)
        self.window.set(self.sel_all, visible=n > 0)

    def chosen(self):
        """Selected items. @raise OpError, if there are no such items"""
        if not self.selected:
            raise OpError(tr("You must select one or more files.") + "\n" + tr("Hold a file to select it."))
        return [self.items[i] for i in sorted(self.selected)]

    def back(self):
        if self.selected:
            self.select(set())
        elif self.folder and self.folder.parent()[0]:
            self.guard(self.up)
        elif self.confirm("A7z-next", tr("Do you want to close the program?")):
            raise GuiClosed()

    def up(self):
        folder, name = self.folder.parent()
        if folder:
            self.open(folder, name)

    # ---------- dialogs ----------

    def wait_shown(self):
        """Android doesn't open windows of programs in background"""
        self.gui.modal.append(None)
        try:
            while not self.window.shown:
                self.gui.pump()
        finally:
            self.gui.modal.remove(None)

    def new_dialog(self, title, body, buttons):
        """buttons: (text, function, is default). The body is scrolled, if it doesn't fit."""
        self.wait_shown()
        d = Dialog(self.gui, DIALOG_THEME, self.window)
        views = [V("button", text=text, w=WRAP, margin=(6, 0, 0, 0), tint=ACCENT if main else FIELD, color=ON_ACCENT if main else TEXT,
                   click=(lambda fn=fn: self.guard(fn, d))) for text, fn, main in buttons]
        root = V("col", V("text", text=title, size=18, color=ACCENT, pad=(0, 0, 0, 10)) if title else None,
                 V("scroll", V("col", *body, h=WRAP), h=WRAP, weight=1),
                 V("row", V("space", w=0, weight=1), *views, h=WRAP, margin=(0, 8, 0, 0)) if views else None,
                 w=min(self.screen_w - 40, 460), h=WRAP, pad=(18, 16, 14, 10))
        d.add([root])
        return d

    def message(self, text, title="A7z-next"):
        self.new_dialog(title, [V("text", text=text[:20000], size=15)], [(tr("OK"), lambda d: d.done(), True)]).run()

    def confirm(self, title, text):
        return bool(self.new_dialog(title, [V("text", text=text, size=15)], [
            (tr("No"), lambda d: d.done(False), False), (tr("Yes"), lambda d: d.done(True), True)]).run())

    def choose(self, title, items, cancel=True):
        """items: (icon or None, text, value) or None for a line"""
        d = None
        body = []
        for i in items:
            if i is None:
                body.append(V("image", h=1, margin=(0, 4, 0, 4), image=line_image(self.screen_w)))
                continue
            icon, text, value = i
            body.append(V("row", V("image", w=28, margin=(0, 8, 14, 8), image=icon_data(icon)) if icon else None,
                          V("text", text=text, w=0, weight=1, size=16, gravity=(0, 1)), h=46, click=lambda value=value: d.done(value)))
        d = self.new_dialog(title, body, [(tr("Cancel"), lambda d: d.done(), False)] if cancel else [])
        return d.run()

    def menu(self, title, items):
        """items: (icon or None, text, function) or None for a line"""
        fn = self.choose(title, items)
        if fn:
            fn()

    def field(self, text="", **p):
        """Text field. Its value is always known."""
        return V("edit", text=text, watch=True, single=p.pop("single", True), size=16, **p)

    def prompt(self, title, label, text="", password=False):
        edit = self.field(text, single=False, type="textPassword") if password else self.field(text)
        d = self.new_dialog(title, [V("text", text=label, size=14, color=DIM), edit], [
            (tr("Cancel"), lambda d: d.done(), False), (tr("OK"), lambda d: d.done(d.values[edit.id]), True)])
        d.set(edit, focus=True)
        return d.run()

    def password(self, name):
        p = self.prompt(tr("Enter password"), name, password=True)
        if p is None:
            raise Cancelled()
        return p

    def spinner(self, items, index=0):
        return V("spinner", items=items, item=index, h=44)

    def label(self, text):
        return V("text", text=text, size=13, color=DIM, margin=(0, 8, 0, 0))

    def folder_field(self, path):
        """Field with the button "...", that opens a list of folders. @return (field, view)"""
        edit = self.field(path, w=0, weight=1)

        def browse():
            d = self.gui.modal[-1]
            p = self.guard(self.choose_folder, d.values.get(edit.id) or self.folder.fs_path)
            if p:
                d.set(edit, text=p)
                d.values[edit.id] = p
        return edit, V("row", edit, V("button", text="\u2026", w=52, tint=FIELD, click=browse), h=WRAP)

    def choose_folder(self, path):
        while not self.ops.call("is_dir", path) and path != "/":
            path = os.path.dirname(path) or "/"
        while True:
            names = sorted((n for n, is_dir, *_ in self.ops.call("list", path) if is_dir), key=natural)
            r = self.choose(self.shorten(path, 34), [("check", tr("Use this folder"), "."), ("folder_up", "..", "..")] +
                            [("folder", n, n + "/") for n in names[:300]])
            if r is None:
                return None
            if r == ".":
                return path
            path = os.path.normpath(os.path.join(path, r))

    def task(self, title, fn, *args):
        """It runs function in a thread and shows progress. The last argument of the function is a callback for progress."""
        state = {"percent": -1, "text": "", "cancel": False}
        result = []

        def progress(percent, text):
            state["percent"], state["text"] = percent, text
            self.gui.call(lambda: None)
            return not state["cancel"]

        def work():
            try:
                r = (fn(*args, progress), None)
            except BaseException as e:
                r = (None, e)
            self.gui.call(result.append, r)

        def cancel(_=None):
            state["cancel"] = True
        in_thread(work)
        start, d, old = time.monotonic(), None, None
        self.gui.modal.append(None)  # the main window must not get taps
        try:
            while not result:
                self.gui.pump(0.25)
                if d is not None and d.closed:
                    self.gui.modal.remove(d)
                    d = None
                    cancel()
                if d is None and not result and not state["cancel"] and time.monotonic() - start > 0.5 and self.window.shown:
                    bar = V("progress", h=24)
                    name = V("text", text="", size=13, h=54, color=DIM)
                    clock = V("text", text="", size=13, color=DIM)
                    d = self.new_dialog(title, [bar, clock, name], [(tr("Cancel"), cancel, False)])
                    d.on_back = cancel
                    self.gui.modal.append(d)
                    old = None
                now = (state["percent"], state["text"], int(time.monotonic() - start))
                if d is not None and now != old and not result:
                    old = now
                    d.set(bar, progress=max(0, now[0]))
                    p = "%d%%    " % now[0] if now[0] >= 0 else ""
                    d.set(clock, text=p + "%02d:%02d" % divmod(now[2], 60) + ("    " + tr("Stopping...") if state["cancel"] else ""))
                    d.set(name, text=self.shorten(now[1], 100))
        finally:
            state["cancel"] = True
            if d is not None:
                self.gui.modal.remove(d)
                if not d.closed:
                    d.done()
            self.gui.modal.remove(None)
        value, error = result[0]
        if error is not None:
            raise error
        return value

    def op(self, title, name, *args):
        return self.task(title, lambda *a: self.ops.call(name, *a[:-1], progress=a[-1]), *args)

    # ---------- archives ----------

    def sevenzip(self, title, args, names=None, cwd=None):
        """It runs 7z with progress. @return output. @raise PasswordError or OpError"""
        code, out, err = self.op(title, "sevenzip", args, names, cwd)
        if code == 255:
            raise Cancelled()
        if "Wrong password" in err or "encrypted archive" in err:
            raise PasswordError()
        if code > 1:
            raise OpError(error_lines(err) or error_lines(out) or "7z: %d" % code)
        if code == 1 and error_lines(err):
            self.message(error_lines(err), tr("Warnings"))
        return out

    def with_password(self, name, password, fn):
        """It calls fn(password) again, until the password is right"""
        while True:
            try:
                return fn(password)
            except PasswordError:
                if password:
                    self.message(tr("Wrong password?"), name)
                password = self.password(name)

    def load_archive(self, a):
        def load(password):
            a.hidden |= bool(password) and not a.password  # the list of files is encrypted too
            a.password = password
            return self.task(tr("Opening..."), a.load, self.ops)
        return self.with_password(os.path.basename(a.path), a.password, load)

    def new_temp(self, where=None):
        t = self.ops.call("temp", where)
        self.temps.append((self.ops, t))
        return t

    def drop(self, temp):
        for t in [t for t in self.temps if temp in (t, t[1])]:
            self.temps.remove(t)
            try:
                t[0].call("drop", t[1])
            except (OSError, OpError):
                pass

    def open_archive(self, item, kind=""):
        """@raise OpError, if the file isn't an archive"""
        outer, temp = self.folder, None
        if outer.archive:
            temp, path = self.extract_temp(item)
        else:
            path = os.path.join(outer.path, item.name)
        a = Archive(path, kind, temp=temp)
        try:
            self.load_archive(a)
        except BaseException:
            if temp:
                self.drop(temp)
            raise
        self.open(ArcFolder(a, "", outer, item.name))

    def extract_temp(self, item):
        """It extracts file from the opened archive to a temporary folder. @return folder, path"""
        f = self.folder
        t = self.new_temp()

        def run(password):
            f.archive.password = password
            self.sevenzip(tr("Extracting"), ["x", "-y", "-o" + t] + f.archive.switches + ["--", f.archive.path], [f.path_of(item)])
        try:
            self.with_password(item.name, f.archive.password, run)
        except BaseException:
            self.drop(t)
            raise
        return t, os.path.join(t, f.path_of(item))

    def extract_to(self, items, dest, conflict=None):
        """It extracts items of the opened folder of archive: paths are relative to this folder"""
        f = self.folder
        if conflict is None:
            conflict = self.ask_conflict([i.name for i in items], dest)
        t = self.new_temp(dest)

        def run(password):
            f.archive.password = password
            self.sevenzip(tr("Extracting"), ["x", "-y", "-o" + t] + f.archive.switches + ["--", f.archive.path], [f.path_of(i) for i in items])
        try:
            self.with_password(f.name, f.archive.password, run)
            self.op(tr("Extracting"), "copy", [os.path.join(t, f.path_of(i)) for i in items], dest, True, conflict)
        finally:
            self.drop(t)

    def ask_conflict(self, names, dest):
        """@return what to do with files that exist: overwrite, skip or rename. @raise Cancelled"""
        found = [n for n, e in zip(names, self.ops.call("exists", [os.path.join(dest, n) for n in names])) if e]
        if not found:
            return "overwrite"
        text = tr("The folder already has these files:") + "\n" + "\n".join(found[:5]) + ("\n\u2026 (%d)" % len(found) if len(found) > 5 else "")
        r = self.choose(tr("Confirm File Replace"), [(None, text, ""), None, ("check", tr("Replace all"), "overwrite"),
                                                     ("file", tr("Skip all"), "skip"), ("copy", tr("Auto Rename"), "rename")])
        if not r:
            raise Cancelled()
        return r

    def writable(self):
        """It checks that the opened archive can be changed"""
        a = self.folder.archive
        if a.temp or self.folder.outer.archive:
            raise OpError(tr("The archive is inside of another archive. Extract it first to change it."))
        return a

    def update_archive(self, title, args, names=None, cwd=None):
        """It runs 7z that changes the opened archive and reads the list again"""
        a = self.writable()
        sw = ["-p" + a.password] + (["-mhe=on"] if a.hidden else []) if a.password else []
        self.sevenzip(title, args[:1] + sw + args[1:], names, cwd)
        self.reload()

    def add_to_archive(self, paths):
        """It adds files to the opened folder of archive"""
        a, inner = self.writable(), self.folder.inner
        if not inner:
            dirs = {os.path.dirname(p.rstrip("/")) for p in paths}
            if len(dirs) == 1:
                return self.update_archive(tr("Compressing"), ["a", "-snl", "--", a.path], [os.path.basename(p.rstrip("/")) for p in paths], dirs.pop())
        t = self.ops.call("stage", paths, inner)
        self.temps.append((self.ops, t))
        try:
            top = [inner.split("/")[0]] if inner else [os.path.basename(p.rstrip("/")) for p in paths]
            self.update_archive(tr("Compressing"), ["a", "--", a.path], top, t)
        finally:
            self.drop(t)

    # ---------- commands of the toolbar ----------

    def add(self):
        if self.folder.archive:
            self.writable()
            if self.clip and self.confirm(tr("Add"), tr("Add the copied files to this archive?") + "\n\n" + "\n".join(i.name for i in self.clip["items"][:8])):
                return self.paste()
            if not self.clip:
                raise OpError(tr("To add files to this archive, copy them first (Edit > Copy), then open the archive and paste."))
            return None
        items = self.chosen()
        base = os.path.splitext(items[0].name)[0] if len(items) == 1 and not items[0].dir else items[0].name if len(items) == 1 else \
            os.path.basename(self.folder.path) or "Archive"
        formats = ["7z", "zip", "tar", "tar.gz", "tar.xz", "wim"]
        if len(items) == 1 and not items[0].dir:
            formats += ["gz", "bz2", "xz"]
            base_name = items[0].name
        else:
            base_name = base
        fmt = self.config["format"] if self.config["format"] in formats else "7z"
        name = self.field(base + "." + fmt)
        d = None

        def on_format():
            f = d.values.get(kind.id)
            if f:
                b = d.values[name.id]
                for x in sorted(formats, key=len, reverse=True):
                    if b.endswith("." + x):
                        b = b[:-len(x) - 1]
                        break
                b = base_name if f in ("gz", "bz2", "xz") else base if b == base_name else b
                if b + "." + f != d.values[name.id]:
                    d.values[name.id] = b + "." + f
                    d.set(name, text=b + "." + f)
        levels = [(0, "Store"), (1, "Fastest"), (3, "Fast"), (5, "Normal"), (7, "Maximum"), (9, "Ultra")]
        level_names = ["%d - %s" % (n, tr(t)) for n, t in levels]
        methods = ["*", "LZMA2", "LZMA", "PPMd", "BZip2", "Deflate"]
        dicts = ["*", "1m", "4m", "16m", "32m", "64m", "128m", "256m"]
        volumes = [tr("No"), "10m", "25m", "100m", "650m", "700m", "1000m", "2000m", "4092m"]
        modes = [tr("Add and replace files"), tr("Update and add files"), tr("Synchronize files")]
        kind = V("spinner", items=formats, item=formats.index(fmt), h=44, on_item=on_format)
        level = self.spinner(level_names, [n for n, _ in levels].index(self.config["level"]) if self.config["level"] in dict(levels) else 3)
        method, dic, volume, mode = self.spinner(methods), self.spinner(dicts), self.spinner(volumes), self.spinner(modes)
        password, repeat = self.field(single=False, type="textPassword"), self.field(single=False, type="textPassword")
        names = V("check", text=tr("Encrypt file names"), size=15)
        remove = V("check", text=tr("Delete files after compression"), size=15)
        params = self.field()

        def ok(d):
            v = d.values
            if v[password.id] != v[repeat.id]:
                return self.message(tr("Passwords do not match"))
            if not v[name.id].strip() or "/" in v[name.id]:
                return self.message(tr("Incorrect name"))
            return d.done({k: v.get(x.id) for k, x in dict(name=name, kind=kind, level=level, method=method, dict=dic, volume=volume, mode=mode,
                                                           password=password, names=names, remove=remove, params=params).items()})

        def pair(a, x, b, y):
            return V("row", V("col", self.label(a), x, w=0, weight=1, h=WRAP), V("col", self.label(b), y, w=0, weight=1, h=WRAP), h=WRAP)
        d = self.new_dialog(tr("Add to Archive"), [
            self.label(tr("Archive")), name, pair(tr("Archive format"), kind, tr("Compression level"), level),
            pair(tr("Compression method"), method, tr("Dictionary size"), dic), pair(tr("Update mode"), mode, tr("Split to volumes, bytes"), volume),
            self.label(tr("Password")), password, self.label(tr("Repeat password")), repeat, names, remove,
            self.label(tr("Parameters")), params], [(tr("Cancel"), lambda d: d.done(), False), (tr("OK"), ok, True)])
        r = d.run()
        if r is None:
            return None
        fmt = r["kind"] or fmt
        lv = levels[level_names.index(r["level"])][0] if r["level"] in level_names else 5
        self.config.update(format=fmt, level=lv)
        self.save_config()
        return self.compress(items, r["name"].strip(), fmt, lv, r, modes)

    def compress(self, items, name, fmt, level, r, modes):
        folder = self.folder.path
        types = {"gz": "gzip", "bz2": "bzip2", "tar.gz": "gzip", "tar.xz": "xz"}
        sw = ["-t" + types.get(fmt, fmt)]
        if fmt not in ("tar", "wim"):
            sw.append("-mx=%d" % level)
        if fmt in ("7z", "zip"):
            m, dic = r.get("method") or "*", r.get("dict") or "*"
            if m != "*":
                sw.append(("-m0=" if fmt == "7z" else "-mm=") + m)
            if dic != "*":
                sw.append("-md=" + dic)
            if r.get("password"):
                sw.append("-p" + r["password"])
                if fmt == "7z" and r.get("names"):
                    sw.append("-mhe=on")
                if fmt == "zip":
                    sw.append("-mem=AES256")
        if r.get("volume") and r["volume"][0].isdigit():
            sw.append("-v" + r["volume"])
        sw += (r.get("params") or "").split()
        mode = modes.index(r["mode"]) if r.get("mode") in modes else 0
        cmd = [["a"], ["u"], ["u", "-uq0"]][mode]
        names, cwd, temp = [i.name for i in items], folder, None
        target = os.path.join(folder, name)
        try:
            if fmt.startswith("tar."):
                # two steps: tar, then compression of tar
                temp = self.new_temp(folder)
                tar = name[:-len(fmt) - 1] + ".tar" if name.endswith("." + fmt) else name + ".tar"
                self.sevenzip(tr("Compressing"), ["a", "-ttar", "-snl", "--", os.path.join(temp, tar)], names, cwd)
                names, cwd = [tar], temp
            links = ["-snl"] if fmt in ("7z", "zip", "tar", "wim") else []
            self.sevenzip(tr("Compressing"), cmd + sw + links + ["--", target], names, cwd)
        finally:
            if temp:
                self.drop(temp)
        if r.get("remove"):
            self.op(tr("Delete"), "delete", [os.path.join(folder, i.name) for i in items])
        self.selected = set()
        self.refresh()

    def extract(self):
        if self.folder.archive:
            f = self.folder
            items = [self.items[i] for i in sorted(self.selected)] or f.items(None)
            r = self.extract_dialog(f.outer.fs_path, os.path.splitext(f.name)[0], False)
            if r:
                self.extract_to(items, r["path"], {1: "overwrite", 2: "skip", 3: "rename"}.get(r["mode"]))
                self.after_extract(r["path"])
            return
        items = [i for i in self.chosen() if not i.dir]
        if not items:
            raise OpError(tr("You must select one or more files."))
        one = len(items) == 1
        r = self.extract_dialog(self.folder.path, self.base(items[0].name) if one else "*", True)
        if not r:
            return
        password = r["password"]
        for i in items:
            path = os.path.join(self.folder.path, i.name)
            dest = r["path"].replace("*", self.base(i.name))
            mode = r["mode"]
            if mode == 0:
                a = Archive(path, password=password)
                self.load_archive(a)
                password = a.password
                files = [posixpath.join(d, n) for d, x in a.dirs.items() for n, y in x.items() if not y.dir]
                mode = {"overwrite": 1, "skip": 2, "rename": 3}[self.ask_conflict(files, dest)]
            args = ["e" if r["flat"] else "x", "-y", ["-aoa", "-aoa", "-aos", "-aou"][mode], "-o" + dest]

            def run(p, path=path, args=args):
                self.sevenzip(tr("Extracting"), args + ["-p" + p, "--", path])
                return p
            password = self.with_password(i.name, password, run)
        self.after_extract(r["path"] if one else self.folder.path)

    def after_extract(self, path):
        self.gui.toast(tr("Extracted to:") + "\n" + path)
        self.selected = set()
        self.refresh()

    @staticmethod
    def base(name):
        """name of folder for archive: a.tar.gz -> a"""
        b = os.path.splitext(name)[0]
        return (b[:-4] if b.lower().endswith(".tar") else b) or name

    def extract_dialog(self, folder, name, with_password):
        path, row = self.folder_field(os.path.join(folder, name))
        modes = [tr("Ask before overwrite"), tr("Overwrite without prompt"), tr("Skip existing files"), tr("Auto rename")]
        mode = self.spinner(modes)
        flat = V("check", text=tr("No pathnames"), size=15)
        password = self.field(single=False, type="textPassword")
        body = [self.label(tr("Extract to:")), row, self.label(tr("Overwrite mode")), mode]
        if with_password:
            body += [flat, self.label(tr("Password")), password]

        def ok(d):
            p = os.path.expanduser(d.values[path.id].strip())
            if not p:
                return self.message(tr("Incorrect name"))
            m = d.values.get(mode.id)
            return d.done({"path": os.path.normpath(os.path.join(folder, p)), "mode": modes.index(m) if m in modes else 0,
                           "flat": with_password and d.values[flat.id], "password": d.values.get(password.id) or ""})
        return self.new_dialog(tr("Extract"), body, [(tr("Cancel"), lambda d: d.done(), False), (tr("OK"), ok, True)]).run()

    def test(self):
        if self.folder.archive:
            f = self.folder
            jobs = [(f.name, f.archive.path, f.archive.password, [f.path_of(self.items[i]) for i in sorted(self.selected)] or None)]
        else:
            jobs = [(i.name, os.path.join(self.folder.path, i.name), "", None) for i in self.chosen() if not i.dir]
        res = []
        for name, path, password, names in jobs:
            out = self.with_password(name, password, lambda p, path=path, names=names: self.sevenzip(tr("Testing"), ["t", "-p" + p, "--", path], names))
            keys = ("Files", "Folders", "Size", "Compressed", "Everything is Ok")
            res.append(name + "\n" + "\n".join(x for x in out.splitlines() if x.startswith(keys)))
        if res:
            self.message("\n\n".join(res), tr("Test"))

    def copy(self):
        self.copy_or_move(False)

    def move(self):
        self.copy_or_move(True)

    def copy_or_move(self, move):
        items = self.chosen()
        if move and self.folder.archive:
            self.writable()
        path, row = self.folder_field(self.folder.fs_path)
        title = tr("Move") if move else tr("Copy")

        def ok(d):
            p = os.path.expanduser(d.values[path.id].strip())
            return d.done(os.path.normpath(os.path.join(self.folder.fs_path, p))) if p else self.message(tr("Incorrect name"))
        text = items[0].name if len(items) == 1 else "%d %s" % (len(items), tr("object(s) selected"))
        dest = self.new_dialog(title, [V("text", text=text, size=14), self.label(tr("Move to:") if move else tr("Copy to:")), row],
                               [(tr("Cancel"), lambda d: d.done(), False), (tr("OK"), ok, True)]).run()
        if dest:
            self.transfer(items, dest, move)
            self.selected = set()
            self.refresh()

    def transfer(self, items, dest, move):
        """It copies or moves items of the opened folder to a folder of the file system"""
        if self.folder.archive:
            self.extract_to(items, dest)
            if move:
                self.update_archive(tr("Delete"), ["d", "--", self.folder.archive.path], [self.folder.path_of(i) for i in items])
            return
        same = os.path.normpath(dest) == self.folder.path
        if same and move:
            return
        conflict = "rename" if same else self.ask_conflict([i.name for i in items], dest)
        self.op(tr("Move") if move else tr("Copy"), "copy", [os.path.join(self.folder.path, i.name) for i in items], dest, move, conflict)

    def delete(self):
        items = self.chosen()
        if self.folder.archive:
            self.writable()
        if len(items) > 1:
            text = tr("Are you sure you want to delete these {} items?").format(len(items))
        elif items[0].dir:
            text = tr("Are you sure you want to delete the folder '{}' and all its contents?").format(items[0].name)
        else:
            text = tr("Are you sure you want to delete '{}'?").format(items[0].name)
        if not self.confirm(tr("Confirm Delete"), text):
            return
        self.selected = set()
        if self.folder.archive:
            self.update_archive(tr("Delete"), ["d", "--", self.folder.archive.path], [self.folder.path_of(i) for i in items])
            return
        try:
            self.op(tr("Delete"), "delete", [os.path.join(self.folder.path, i.name) for i in items])
        finally:
            self.refresh()

    def info(self):
        f = self.folder
        lines = []
        if f.archive:
            items = [self.items[i] for i in sorted(self.selected)]
            for i in items[:50]:
                lines.append("\n".join(x for x in (i.name, not i.dir and tr("Size") + ": " + size_text(i.size), i.time and tr("Modified") + ": " + i.time) if x))
            if not items:
                lines = [f.name] + ["%s: %s" % (k, size_text(int(v)) if v.isdigit() else v) for k, v in f.archive.props.items() if k != "Path" and v]
                lines += ["", "%s: %d" % (tr("Files"), sum(not i.dir for x in f.archive.dirs.values() for i in x.values())),
                          "%s: %d" % (tr("Folders"), len(f.archive.dirs) - 1)]
            return self.message("\n".join(lines) if not items else "\n\n".join(lines), tr("Properties"))
        items = [self.items[i] for i in sorted(self.selected)]
        paths = [os.path.join(f.path, i.name) for i in items] or [f.path]
        if len(paths) == 1:
            p = self.ops.call("info", paths[0])
            lines = [paths[0], ""]
            if "link" in p:
                lines.append("\u2192 " + p["link"])
            lines += [tr("Modified") + ": " + time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(p["mtime"])),
                      tr("Permissions") + ": %s (%s)" % (p["mode"], p["octal"]),
                      tr("Owner") + ": %s (%d) : %s (%d)" % (p.get("user", "?"), p["uid"], p.get("group", "?"), p["gid"])]
            if "context" in p:
                lines.append("SELinux: " + p["context"])
            if "total" in p:
                lines.append(tr("Free space") + ": %s / %s" % (short_size(p["free"]), short_size(p["total"])))
        if items:
            files, dirs, size = self.op(tr("Properties"), "total", paths)
            lines += [tr("Size") + ": %s (%s)" % (size_text(size), short_size(size)), "%s: %d" % (tr("Files"), files), "%s: %d" % (tr("Folders"), dirs)]
        return self.message("\n".join(lines), tr("Properties"))

    # ---------- opening of files ----------

    def tap(self, i):
        if self.selected:
            return self.toggle(i)
        return self.open_item(self.items[i])

    def open_item(self, item, mode="auto"):
        if item.dir:
            return self.open(self.folder.child(item))
        if mode == "auto":
            if ext(item.name) in IMAGES:
                mode = "image"
            elif is_text(item.name):
                mode = "edit"
            elif ext(item.name) in OUTSIDE:
                mode = "outside"
            else:
                try:
                    return self.open_archive(item)
                except (OpError, OSError) as e:
                    if ext(item.name) in ARCHIVES or str(e) == "7z":
                        raise
                mode = self.choose(item.name, [(None, tr("The file isn't an archive. Open it as:"), "")] + [
                    ("text", tr("Text"), "edit"), ("image", tr("Image"), "image"), ("app", tr("Open Outside"), "outside")])
                if not mode:
                    return None
        if mode == "image":
            return self.view_images(item)
        if mode == "outside":
            return self.open_outside(item)
        return self.edit_text(item)

    def with_file(self, item, fn):
        """It calls fn(path). File of an archive is extracted to a temporary folder."""
        if not self.folder.archive:
            return fn(os.path.join(self.folder.path, item.name))
        temp, path = self.extract_temp(item)
        try:
            return fn(path)
        finally:
            self.drop(temp)

    def open_outside(self, item):
        if not shutil.which("termux-open"):
            raise OpError(tr("The program {} wasn't found.").format("termux-open"))
        if self.folder.archive:
            path = self.extract_temp(item)[1]  # the other program needs the file, so it's deleted at the end
        else:
            path = os.path.join(self.folder.path, item.name)
        if self.ops.root:
            path = self.ops.call("share", [path], os.getuid())[0]
            self.temps.append((self.local, os.path.dirname(path)))
        subprocess.run(["termux-open", path], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)

    def edit_text(self, item):
        def show(path):
            data = base64.b64decode(self.ops.call("read", path, TEXT_LIMIT))
            readonly = bool(self.folder.archive and (self.folder.archive.temp or self.folder.outer.archive))
            changed = Notepad(self, item.name, path, data, readonly).run()
            if changed and self.folder.archive:
                if self.confirm(tr("Update archive"), tr("The file '{}' was modified.\nDo you want to update it in the archive?").format(item.name)):
                    self.add_to_archive([path])
            elif changed:
                self.refresh()
        self.with_file(item, show)

    def view_images(self, item):
        images = [i for i in self.items if not i.dir and ext(i.name) in IMAGES]
        if item not in images:
            images = [item]
        ImageViewer(self, images, images.index(item)).run()

    def load_image(self, item):
        """@return data of image for the plugin, width, height"""
        def read(path):
            return base64.b64decode(self.ops.call("read", path, IMAGE_LIMIT))
        data = self.with_file(item, read)
        size = image_size(data)
        if size and size[0] * size[1] > MAX_PIXELS:
            # Android can't draw such bitmaps
            try:
                import io
                from PIL import Image
                im = Image.open(io.BytesIO(data))
                im.thumbnail((4096, 4096))
                out = io.BytesIO()
                im.convert("RGB").save(out, "JPEG", quality=90)
                return out.getvalue(), size[0], size[1]
            except ImportError:
                raise OpError(tr("The image is too big:") + " %d x %d\npkg install python-pillow" % size) from None
        return (data,) + (size or (0, 0))

    # ---------- clipboard ----------

    def clip_set(self, move):
        items = self.chosen()
        if move and self.folder.archive:
            self.writable()
        self.clip = {"folder": self.folder, "items": items, "move": move}
        self.select(set())
        self.gui.toast("%d %s" % (len(items), tr("object(s) in the clipboard")))

    def paste(self):
        c = self.clip
        if not c:
            raise OpError(tr("The clipboard is empty."))
        here = self.folder
        if here.archive:
            self.writable()
            if c["folder"].archive:
                raise OpError(tr("Extract the files first, then add them to this archive."))
            paths = [os.path.join(c["folder"].path, i.name) for i in c["items"]]
            self.add_to_archive(paths)
            if c["move"]:
                self.op(tr("Delete"), "delete", paths)
        else:
            src = c["folder"]
            if src.archive and src.archive.temp and not os.path.exists(src.archive.path):
                raise OpError(tr("The archive was closed."))
            self.folder = src
            try:
                self.transfer(c["items"], here.path, c["move"])
            finally:
                self.folder = here
        if c["move"]:
            self.clip = None
        self.refresh()

    # ---------- menus ----------

    def menu_file(self):
        n = len(self.selected)
        one = self.items[next(iter(self.selected))] if n == 1 else None
        fs = not self.folder.archive
        items = []
        if one:
            items += [(icon_of(one), tr("Open"), lambda: self.open_item(one))]
            if not one.dir:
                items += [("archive", tr("Open Inside"), lambda: self.open_archive(one)),
                          ("app", tr("Open Outside"), lambda: self.open_outside(one)),
                          ("text", tr("Open as text"), lambda: self.edit_text(one)),
                          ("image", tr("Open as image"), lambda: self.view_images(one))]
            items += [None, ("text", tr("Rename"), self.rename)]
        if n:
            items += [("copy", tr("Copy To..."), self.copy), ("move", tr("Move To..."), self.move), ("delete", tr("Delete"), self.delete), None]
            if fs:
                items += [("add", tr("Add to archive..."), self.add), ("add", tr("Add to \"{}\"").format(self.quick_name() + ".7z"), lambda: self.quick("7z")),
                          ("add", tr("Add to \"{}\"").format(self.quick_name() + ".zip"), lambda: self.quick("zip"))]
            items += [("extract", tr("Extract..."), self.extract), ("test", tr("Test"), self.test)]
            if fs:
                items += [("info", "CRC / SHA", self.menu_hash)]
            items += [None]
        items += [("folder", tr("Create Folder"), self.create_folder)]
        if fs:
            items += [("file", tr("Create File"), self.create_file)]
        items += [("info", tr("Properties"), self.info)]
        if fs and self.ops.root:
            items += [("root", tr("Permissions..."), self.permissions)]
        items += [None, (None, tr("Exit"), self.exit)]
        self.menu(tr("File"), items)

    def menu_context(self):
        if self.selected:
            self.menu_file()
        else:
            paste = [("add", tr("Paste") + " (%d)" % len(self.clip["items"]), self.paste)] if self.clip else []
            self.menu(tr("Menu"), paste + [("folder", tr("Create Folder"), self.create_folder), ("file", tr("Create File"), self.create_file),
                                           ("check", tr("Select All"), self.select_all), ("info", tr("Properties"), self.info),
                                           (None, tr("Refresh"), self.reload)])

    def select_all(self):
        self.select(set(range(len(self.items))))

    def select_mask(self, on):
        m = self.prompt(tr("Select") if on else tr("Deselect"), tr("Mask:"), "*")
        if m:
            found = {i for i, x in enumerate(self.items) if fnmatch.fnmatchcase(x.name.lower(), m.lower())}
            self.select(self.selected | found if on else self.selected - found)

    def menu_edit(self):
        items = []
        if self.selected:
            items += [("move", tr("Cut"), lambda: self.clip_set(True)), ("copy", tr("Copy"), lambda: self.clip_set(False))]
        if self.clip:
            items += [("add", tr("Paste") + " (%d)" % len(self.clip["items"]), self.paste)]
        self.menu(tr("Edit"), items + ([None] if items else []) + [
            ("check", tr("Select All"), self.select_all), (None, tr("Deselect All"), lambda: self.select(set())),
            (None, tr("Invert Selection"), lambda: self.select(set(range(len(self.items))) - self.selected)),
            (None, tr("Select..."), lambda: self.select_mask(True)), (None, tr("Deselect..."), lambda: self.select_mask(False))])

    def menu_view(self):
        def sort(key):
            def run():
                self.config.update(sort=key, reverse=key in ("size", "time"))
                self.refresh()
            return run

        def hidden():
            self.config["hidden"] = not self.config["hidden"]
            self.refresh()
        c = self.config
        items = [("check" if c["sort"] == k else None, tr(n), sort(k)) for k, n in
                 (("name", "Name"), ("type", "Type"), ("time", "Modified"), ("size", "Size"), ("none", "Unsorted"))]
        items += [None, ("check" if c["hidden"] else None, tr("Hidden files"), hidden), None,
                  ("root", tr("Open Root Folder"), lambda: self.open(Folder("/"))), ("folder_up", tr("Up One Level"), self.up),
                  ("folder", tr("Folders History..."), self.history), (None, tr("Refresh"), self.reload)]
        self.menu(tr("View"), items)
        self.save_config()

    def history(self):
        p = self.choose(tr("Folders History"), [("folder", x, x) for x in self.config["history"]])
        if p:
            self.open_path(p)

    def places(self):
        home = os.path.expanduser("~")
        res = [("phone", tr("Internal storage"), SHARED), ("folder", tr("Downloads"), os.path.join(SHARED, "Download")), ("code", "Termux home", home),
               ("folder", "Termux usr", os.environ.get("PREFIX", "/data/data/com.termux/files/usr")), ("root", tr("Root folder") + " /", "/")]
        try:
            res[1:1] = [("phone", tr("SD card") + " " + n, "/storage/" + n) for n in sorted(os.listdir("/storage")) if "-" in n]
        except OSError:
            pass
        return [x for x in res if x[2] == "/" or os.path.isdir(x[2])]

    def menu_places(self):
        def typed():
            p = self.prompt(tr("Open folder"), tr("Path:"), self.folder.title if not self.folder.archive else self.folder.fs_path)
            if p:
                self.open_path(p.strip())
        self.menu(tr("Open folder"), [(i, t, lambda p=p: self.open_path(p)) for i, t, p in self.places()] +
                  [("folder", p, lambda p=p: self.open_path(p)) for p in self.config["favorites"]] + [None, ("text", tr("Enter path..."), typed)])

    def menu_favorites(self):
        fav = self.config["favorites"]
        here = self.folder.fs_path

        def change():
            if here in fav:
                fav.remove(here)
            else:
                fav.append(here)
            self.save_config()
        self.menu(tr("Favorites"), [("folder", p, lambda p=p: self.open_path(p)) for p in fav] + ([None] if fav else []) +
                  [("delete" if here in fav else "add", tr("Remove this folder from favorites") if here in fav else tr("Add folder to favorites"), change)])

    def menu_tools(self):
        root = self.ops.root
        items = [("check" if root else "root", tr("Root access"), self.toggle_root)]
        if root and not self.folder.archive:
            items += [("root", tr("Remount for writing"), lambda: self.remount(True)),
                      ("root", tr("Remount as read-only"), lambda: self.remount(False))]
        self.menu(tr("Tools"), items + [None, ("test", tr("Benchmark"), self.benchmark), ("info", tr("Version of 7-Zip"), self.version)])

    def menu_help(self):
        self.menu(tr("Help"), [("text", tr("Contents..."), lambda: self.message(tr("HELP"), tr("Help"))), ("info", tr("About A7z-next..."), self.about)])

    def about(self):
        self.message("A7z-next %s - Termux:GUI\n\nCopyright \u00a9 2026 richardyusan\n%s\n\n7-Zip\nCopyright \u00a9 1999-2026 Igor Pavlov\n"
                     "https://www.7-zip.org\n\n%s\n\nTermux:GUI: tareksander, https://github.com/termux/termux-gui" %
                     (VERSION, HOME_PAGE, tr("This is an unofficial port. 7-Zip is free software: GNU LGPL + unRAR restriction.")), tr("About"))

    def version(self):
        code, out, err = self.op("7-Zip", "sevenzip", ["i"], None, None)
        self.message("\n".join(out.strip().splitlines()[:3]) or err, "7-Zip")

    def benchmark(self):
        code, out, err = self.op(tr("Benchmark"), "sevenzip", ["b", "2"], None, None)
        res = []
        for x in out.splitlines():
            f = x.split()
            if x.startswith("Avr:") and len(f) >= 8:
                res += ["%s: %s MIPS" % (tr("Compressing"), size_text(int(f[4]))), "%s: %s MIPS" % (tr("Decompressing"), size_text(int(f[-1])))]
            elif x.startswith("Tot:"):
                res += ["%s: %s MIPS" % (tr("Total Rating"), size_text(int(f[-1])))]
            elif "Threads:" in x or x.startswith("RAM"):
                res.append(" ".join(f))
        self.message("\n".join(res) or error_lines(err or out), tr("Benchmark"))

    def exit(self):
        raise GuiClosed()

    # ---------- other commands ----------

    def quick_name(self):
        items = self.chosen()
        return (items[0].name if items[0].dir else self.base(items[0].name)) if len(items) == 1 else os.path.basename(self.folder.path) or "Archive"

    def quick(self, fmt):
        self.compress(self.chosen(), self.quick_name() + "." + fmt, fmt, 5, {}, [])

    def menu_hash(self):
        items = self.chosen()
        kind = self.choose("CRC / SHA", [(None, x, x) for x in ("CRC32", "CRC64", "XXH64", "MD5", "SHA1", "SHA256", "SHA384", "SHA512", "SHA3-256", "BLAKE2sp", "*")])
        if not kind:
            return
        out = self.sevenzip(tr("Checksum calculating..."), ["h", "-scrc" + kind], [i.name for i in items], self.folder.path)
        lines = [x.strip() for x in out.splitlines()]
        start = next((i for i, x in enumerate(lines) if x.startswith("Size:") or x.startswith("Files:") or x.startswith("Folders:")), 0)
        text = "\n".join(x for x in lines[start:] if x)
        name = items[0].name if len(items) == 1 else "%d %s" % (len(items), tr("object(s) selected"))
        self.message(name + "\n\n" + "\n".join(" ".join(x.split()) for x in text.splitlines()), kind)

    def rename(self):
        item = self.chosen()[0]
        name = self.prompt(tr("Rename"), tr("New name:"), item.name)
        if not name or name == item.name:
            return
        if "/" in name or name in (".", ".."):
            raise OpError(tr("Incorrect name"))
        f = self.folder
        if f.archive:
            self.update_archive(tr("Rename"), ["rn", "-spd", "--", f.archive.path, f.path_of(item), posixpath.join(f.inner, name)])
        else:
            self.ops.call("rename", os.path.join(f.path, item.name), os.path.join(f.path, name))
            self.selected = set()
            self.refresh()

    def create_folder(self):
        name = self.prompt(tr("Create Folder"), tr("Folder name:"), tr("New Folder"))
        if not name:
            return
        f = self.folder
        if f.archive:
            t = self.new_temp()
            try:
                self.ops.call("mkdir", os.path.join(t, name))
                self.add_to_archive([os.path.join(t, name.split("/")[0])])
            finally:
                self.drop(t)
        else:
            self.ops.call("mkdir", os.path.join(f.path, name))
            self.refresh()

    def create_file(self):
        if self.folder.archive:
            raise OpError(tr("Files can be created only in folders."))
        name = self.prompt(tr("Create File"), tr("File name:"), tr("New File") + ".txt")
        if name:
            self.ops.call("touch", os.path.join(self.folder.path, name))
            self.refresh()

    def open_path(self, path):
        """It opens folder or file"""
        path = os.path.abspath(os.path.expanduser(path or "/"))
        if self.ops.call("is_dir", path) or not os.path.basename(path):
            self.selected = set()
            return self.open(Folder(path))
        self.open(Folder(os.path.dirname(path)))
        item = next((i for i in self.items if i.name == os.path.basename(path)), None)
        if item is None:
            raise OpError(tr("There is no such file:") + "\n" + path)
        return self.open_item(item)

    # ---------- root access ----------

    def toggle_root(self):
        if self.ops.root:
            self.remote.close()
            self.remote, self.ops = None, self.local
        else:
            self.remote = self.task(tr("Root access"), lambda progress: Remote())
            self.ops = self.remote
            self.gui.toast(tr("Root access is on. Be careful with system files."), True)
        self.temps = [t for t in self.temps if t[0] is self.ops or t[0] is self.local]
        while self.folder.archive:
            self.folder = self.folder.outer
        self.refresh()

    def remount(self, write):
        p = self.ops.call("remount", self.folder.path, write)
        self.gui.toast(p + ": " + ("rw" if write else "ro"))

    def permissions(self):
        items = self.chosen()
        paths = [os.path.join(self.folder.path, i.name) for i in items]
        p = self.ops.call("info", paths[0])
        mode, uid, gid = self.field(p["octal"], type="number", single=False), self.field(str(p["uid"]), type="number", single=False), \
            self.field(str(p["gid"]), type="number", single=False)
        deep = V("check", text=tr("Apply to all items in folders"), size=15)

        def ok(d):
            try:
                m = int(d.values[mode.id], 8)
                if not 0 <= m <= 0o7777:
                    raise ValueError()
                return d.done([m, int(d.values[uid.id]), int(d.values[gid.id]), d.values[deep.id]])
            except ValueError:
                return self.message(tr("Incorrect number"))
        body = [V("text", text=items[0].name if len(items) == 1 else "%d %s" % (len(items), tr("object(s) selected")), size=14),
                self.label(tr("Permissions") + " (%s)" % p["mode"]), mode, self.label(tr("Owner") + " (%s)" % p.get("user", "?")), uid,
                self.label(tr("Group") + " (%s)" % p.get("group", "?")), gid] + ([deep] if any(i.dir for i in items) else [])
        r = self.new_dialog(tr("Permissions..."), body, [(tr("Cancel"), lambda d: d.done(), False), (tr("OK"), ok, True)]).run()
        if r:
            self.op(tr("Permissions..."), "chmod", paths, *r)
            self.refresh()


class Page(Window):
    """Full screen window over the main window"""

    def __init__(self, app):
        app.wait_shown()
        super().__init__(app.gui, THEME, app.window)
        self.app = app
        self.result = None

    def done(self):
        self.finish()
        self.closed = True
        self.gui.windows.pop(self.aid, None)

    def run(self):
        self.gui.modal.append(self)
        try:
            while not self.closed:
                try:
                    self.gui.pump()
                except Stopped:
                    pass
        finally:
            self.gui.modal.remove(self)
        return self.result

    def on_back(self):
        self.app.guard(self.leave)

    def leave(self):
        self.done()

    def bar(self, title, *buttons):
        return V("row", V("text", text="\u2190", w=50, size=22, color=ACCENT, gravity=(1, 1), click=self.on_back), title,
                 *[V("text", text=t, w=WRAP, size=15, color=ACCENT, gravity=(1, 1), pad=(10, 0, 12, 0), click=lambda fn=fn: self.app.guard(fn))
                   for t, fn in buttons], h=50)


class Notepad(Page):
    """Editor of small text files. It keeps encoding and line ends of the file."""

    def __init__(self, app, name, path, data, readonly):
        super().__init__(app)
        self.name, self.path, self.readonly = name, path, readonly
        self.bom, self.encoding = next(((b, e) for b, e in ((b"\xef\xbb\xbf", "utf-8"), (b"\xff\xfe", "utf-16-le"), (b"\xfe\xff", "utf-16-be"))
                                        if data.startswith(b)), (b"", "utf-8"))
        try:
            text = data[len(self.bom):].decode(self.encoding)
        except UnicodeDecodeError:
            self.bom, self.encoding = b"", "latin-1"  # each byte is kept
            text = data.decode("latin-1")
        self.crlf = "\r\n" in text and text.count("\r\n") == text.count("\n")
        self.saved = text.replace("\r\n", "\n") if self.crlf else text
        self.build()

    def build(self, text=None):
        self.edit = V("edit", text=self.saved if text is None else text, type="textMultiLine", line=False, h=0, weight=1, gravity=(0, 0), size=14,
                      pad=(12, 6, 12, 6))
        title = V("text", text=self.app.shorten(self.name, 26), w=0, weight=1, size=16, gravity=(0, 1))
        self.info = V("text", text="", size=12, color=DIM, h=26, gravity=(0, 1), pad=(12, 0, 0, 0))
        buttons = [(tr("Find"), self.find)] + ([] if self.readonly else [(tr("Replace"), self.replace), (tr("Save"), self.save)])
        self.add([V("col", self.bar(title, *buttons), V("image", h=1, image=line_image(self.app.screen_w)), self.edit, self.info)])
        self.show_info(self.saved)

    def on_recreate(self):
        self.build()

    def show_info(self, text):
        self.set(self.info, text="%s: %d    %s%s    %s%s" % (
            tr("Lines"), text.count("\n") + 1, self.encoding.upper(), " BOM" if self.bom else "", "CRLF" if self.crlf else "LF",
            "    " + tr("read-only") if self.readonly else ""))

    def save(self):
        text = self.text_of(self.edit)
        data = text.replace("\n", "\r\n") if self.crlf else text
        try:
            data = self.bom + data.encode(self.encoding)
        except UnicodeEncodeError:
            self.encoding, self.bom = "utf-8", b""
            data = data.encode("utf-8")
        self.app.ops.call("write", self.path, base64.b64encode(data).decode())
        self.saved, self.result = text, True
        self.show_info(text)
        self.gui.toast(tr("Saved"))

    def leave(self):
        if not self.readonly and self.text_of(self.edit) != self.saved:
            r = self.app.choose(tr("Save changes?"), [("check", tr("Save"), "save"), ("delete", tr("Don't save"), "no")])
            if r is None:
                return
            if r == "save":
                self.save()
        self.done()

    def find(self):
        q = self.app.prompt(tr("Find"), tr("Find what:"))
        if not q:
            return
        found = [(n, x) for n, x in enumerate(self.text_of(self.edit).split("\n"), 1) if q.lower() in x.lower()]
        self.app.message("\n".join("%d: %s" % (n, x.strip()[:200]) for n, x in found[:300]) or tr("Not found"), "%s: %d" % (q, len(found)))

    def replace(self):
        old = self.app.prompt(tr("Replace"), tr("Find what:"))
        if not old:
            return
        new = self.app.prompt(tr("Replace"), tr("Replace with:"))
        if new is None:
            return
        text = self.text_of(self.edit)
        self.set(self.edit, text=text.replace(old, new))
        self.gui.toast("%s: %d" % (tr("Replaced"), text.count(old)))


class ImageViewer(Page):
    """Images of the folder with buttons for zoom, next and previous image"""

    def __init__(self, app, items, index):
        super().__init__(app)
        self.items, self.index, self.zoom = items, index, 1
        self.app.guard(self.build)

    def build(self):
        item = self.items[self.index]
        self.title = V("text", text="", w=0, weight=1, size=15, gravity=(0, 1))
        self.image = V("image", w=MATCH, h=MATCH)
        self.area = V("hscroll", V("scroll", self.image, fill=True, w=WRAP, h=MATCH), fill=True, h=0, weight=1)
        root = V("col", self.bar(self.title), self.area,
                 V("row", *[V("text", text=t, w=0, weight=1, size=24, gravity=(1, 1), color=ACCENT, click=lambda fn=fn: self.app.guard(fn))
                            for t, fn in (("\u25c0", lambda: self.go(-1)), ("\u2212", lambda: self.scale(0.5)), ("+", lambda: self.scale(2)),
                                          ("\u25b6", lambda: self.go(1)))], h=54))
        self.add([root])
        self.load(item)

    def on_recreate(self):
        self.app.guard(self.build)

    def load(self, item):
        self.set(self.title, text=self.app.shorten(item.name, 30))
        data, w, h = self.app.load_image(item)
        self.set(self.image, image=data)
        self.set(self.title, text="%s\n%d / %d%s" % (self.app.shorten(item.name, 30), self.index + 1, len(self.items), "    %d x %d" % (w, h) if w else ""))
        self.zoom = 1
        self.scale(1)

    def go(self, step):
        i = self.index + step
        if 0 <= i < len(self.items):
            self.index = i
            self.load(self.items[i])

    def scale(self, k):
        self.zoom = max(1, min(8, self.zoom * k))
        if self.closed or not self.shown:
            return
        w, h = self.gui.ask("getDimensions", aid=self.aid, id=self.area.id)
        if w and h:
            self.set(self.image, w=int(w * self.zoom), h=int(h * self.zoom), px=True)


def main(argv):
    if argv and argv[0] in ("-h", "--help", "--version"):
        print("A7z-next %s for Termux:GUI\nCopyright (C) 2026 richardyusan - %s\n7-Zip: Copyright (C) 1999-2026 Igor Pavlov\n\n"
              "Usage: a7z [folder or archive]" % (VERSION, HOME_PAGE))
        return 0
    try:
        gui = Gui()
    except GuiError as e:
        print("%s\n\nInstall the app Termux:GUI from the same source as Termux (F-Droid or GitHub), open it once, "
              "and allow it to work in background:\nhttps://github.com/termux/termux-gui/releases\nhttps://f-droid.org/packages/com.termux.gui/" % e,
              file=sys.stderr)
        return 1
    app = None
    try:
        app = App(gui)
        path = argv[0] if argv else app.config["dir"]
        app.run(path if path and os.path.exists(path) else SHARED if os.access(SHARED, os.R_OK) else os.path.expanduser("~"))
    except (GuiClosed, KeyboardInterrupt):
        pass
    finally:
        if app:
            app.close()
        gui.close()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
