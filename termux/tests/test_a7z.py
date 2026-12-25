#!/usr/bin/env python3
# A7z-next for Termux: tests. They need the program 7z or 7zz.
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# SPDX-License-Identifier: LGPL-2.1-or-later
import base64
import os
import shutil
import stat
import sys
import tempfile
import threading
import time
import unittest

sys.path[:0] = [os.path.dirname(os.path.abspath(__file__)), os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
tempfile.tempdir = tempfile.mkdtemp()
os.environ["XDG_CONFIG_HOME"] = tempfile.mkdtemp()

import a7z  # noqa: E402
from a7z_ops import Cancelled, Local, OpError, Remote, natural  # noqa: E402
from fake_plugin import FakePlugin  # noqa: E402


class Files(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, True)

    def path(self, *names):
        return os.path.join(self.dir, *names)

    def write(self, name, data="data"):
        p = self.path(name)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "wb") as f:
            f.write(data if isinstance(data, bytes) else data.encode())
        return p

    def read(self, *names):
        with open(self.path(*names), "rb") as f:
            return f.read()

    def tree(self, *names):
        top = self.path(*names)
        return sorted(os.path.relpath(os.path.join(d, x), top) for d, dirs, files in os.walk(top) for x in dirs + files)


class OpsTest(Files):
    ops = Local()

    def call(self, *args, **kw):
        return self.ops.call(*args, **kw)

    def test_folder(self):
        self.write("b.txt", "12345")
        self.write(".hidden")
        self.write("dir/x")
        os.symlink("dir", self.path("link"))
        os.symlink("nothing", self.path("broken"))
        items = {x[0]: x for x in self.call("list", self.dir)}
        self.assertEqual(set(items), {"b.txt", ".hidden", "dir", "link", "broken"})
        self.assertEqual(items["b.txt"][1:3], [False, 5])
        self.assertEqual((items["link"][1], items["link"][5]), (True, "dir"))
        self.assertEqual((items["broken"][1], items["broken"][5]), (False, "nothing"))
        self.assertEqual(self.call("total", [self.dir]), [5, 2, 5 + 4 + 4 + len("dir") + len("nothing")])
        with self.assertRaises(OSError):
            self.call("list", self.path("no"))

    def test_copy_and_move(self):
        self.write("src/a.txt", "aaa")
        self.write("src/sub/b.txt", "bbb")
        os.symlink("a.txt", self.path("src/link"))
        os.chmod(self.path("src/a.txt"), 0o640)
        self.call("copy", [self.path("src")], self.path("dst"), False, "overwrite")
        self.assertEqual(self.tree("dst", "src"), ["a.txt", "link", "sub", "sub/b.txt"])
        self.assertEqual(os.readlink(self.path("dst/src/link")), "a.txt")
        self.assertEqual(stat.S_IMODE(os.stat(self.path("dst/src/a.txt")).st_mode), 0o640)
        self.assertEqual(int(os.stat(self.path("dst/src/a.txt")).st_mtime), int(os.stat(self.path("src/a.txt")).st_mtime))
        # conflicts
        self.write("src/a.txt", "new")
        self.call("copy", [self.path("src")], self.path("dst"), False, "skip")
        self.assertEqual(self.read("dst/src/a.txt"), b"aaa")
        self.call("copy", [self.path("src/a.txt")], self.path("dst/src"), False, "rename")
        self.assertEqual((self.read("dst/src/a.txt"), self.read("dst/src/a_1.txt")), (b"aaa", b"new"))
        # moving with skipped files keeps them
        self.call("copy", [self.path("src")], self.path("dst"), True, "skip")
        self.assertEqual(self.tree("src"), ["a.txt", "link", "sub", "sub/b.txt"])
        self.call("copy", [self.path("src")], self.path("dst"), True, "overwrite")
        self.assertFalse(os.path.exists(self.path("src")))
        self.assertEqual(self.read("dst/src/a.txt"), b"new")
        # copy to the same folder
        self.call("copy", [self.path("dst/src")], self.path("dst"), False, "rename")
        self.assertEqual(self.tree("dst", "src_1"), self.tree("dst", "src"))
        with self.assertRaises(OpError):
            self.call("copy", [self.path("dst")], self.path("dst/src/sub"), False, "overwrite")
        self.assertFalse([x for x in self.tree() if x.endswith(".tmp")])

    def test_cancel(self):
        self.write("big", b"x" * (5 << 20))
        with self.assertRaises(Cancelled):
            self.call("copy", [self.path("big")], self.path("to"), False, "overwrite", progress=lambda p, t: False)
        self.assertEqual(self.tree("to"), [])

    def test_changes(self):
        self.write("a", "1")
        self.write("b", "2")
        with self.assertRaises(FileExistsError):
            self.call("rename", self.path("a"), self.path("b"))
        self.call("rename", self.path("a"), self.path("c"))
        self.call("mkdir", self.path("x/y"))
        self.call("touch", self.path("x/y/z"))
        with self.assertRaises(FileExistsError):
            self.call("touch", self.path("x/y/z"))
        self.write("out/keep")
        os.symlink(self.path("out"), self.path("x/link"))
        self.call("delete", [self.path("x"), self.path("b")])
        self.assertEqual(self.tree(), ["c", "out", "out/keep"])
        self.call("write", self.path("c"), base64.b64encode(b"long text").decode())
        self.call("write", self.path("c"), base64.b64encode(b"short").decode())
        self.assertEqual(base64.b64decode(self.call("read", self.path("c"), 100)), b"short")
        with self.assertRaises(OpError):
            self.call("read", self.path("c"), 4)
        self.write("d/file")
        self.call("chmod", [self.path("d")], 0o750, None, None, True)
        self.assertEqual([stat.S_IMODE(os.stat(self.path(x)).st_mode) for x in ("d", "d/file")], [0o750, 0o640])

    def test_archive(self):
        self.write("src/a.txt", "a")
        self.write("src/@list", "at")
        self.write("src/-x [1].txt", "dash")
        self.write("src/d r/\u0444 \u65e5.txt", "unicode")
        os.makedirs(self.path("src/empty"))
        arc = self.path("x.7z")
        seen = []
        r = self.call("sevenzip", ["a", "-snl", "--", arc], ["a.txt", "@list", "-x [1].txt", "d r", "empty"], self.path("src"),
                      progress=lambda p, t: seen.append(p))
        self.assertEqual(r[0], 0, r)
        self.assertTrue(seen)
        a = a7z.Archive(arc)
        a.load(self.ops)
        self.assertEqual(set(a.dirs), {"", "d r", "empty"})
        self.assertEqual(set(a.dirs[""]), {"a.txt", "@list", "-x [1].txt", "d r", "empty"})
        self.assertEqual((a.dirs["d r"]["\u0444 \u65e5.txt"].size, a.dirs[""]["empty"].dir), (7, True))
        r = self.call("sevenzip", ["x", "-y", "-o" + self.path("out"), "--", arc], ["d r", "@list"], None)
        self.assertEqual((r[0], self.tree("out")), (0, ["@list", "d r", "d r/\u0444 \u65e5.txt"]))
        # files are added to a folder of the archive
        t = self.call("stage", [self.path("src/a.txt"), self.path("src/d r")], "p/q")
        r = self.call("sevenzip", ["a", "--", arc], ["p"], t)
        self.assertEqual(r[0], 0, r)
        self.call("drop", t)
        self.assertFalse(os.path.exists(t))
        a.load(self.ops)
        self.assertEqual(set(a.dirs["p/q"]), {"a.txt", "d r"})
        self.assertEqual((a.dirs["p/q"]["a.txt"].size, a.dirs["p/q"]["a.txt"].link), (1, None))
        self.assertEqual(self.call("sevenzip", ["d", "--", arc], ["p", "a.txt"], None)[0], 0)
        a.load(self.ops)
        self.assertEqual(set(a.dirs[""]), {"@list", "-x [1].txt", "d r", "empty"})

    def test_passwords(self):
        self.write("a.txt", "a")
        for name, sw in (("h.7z", ["-mhe=on"]), ("e.7z", []), ("e.zip", [])):
            self.assertEqual(self.call("sevenzip", ["a", "-psecret"] + sw + ["--", self.path(name)], ["a.txt"], self.dir)[0], 0)
        a = a7z.Archive(self.path("h.7z"))
        self.assertRaises(a7z.PasswordError, a.load, self.ops)
        a.password = "wrong"
        self.assertRaises(a7z.PasswordError, a.load, self.ops)
        a.password = "secret"
        a.load(self.ops)
        self.assertEqual(list(a.dirs[""]), ["a.txt"])
        a = a7z.Archive(self.path("e.zip"))
        a.load(self.ops)
        self.assertTrue(a.encrypted and a.dirs[""]["a.txt"].encrypted)
        a = a7z.Archive(self.write("bad.7z", b"not an archive" * 9))
        self.assertRaises(OpError, a.load, self.ops)


@unittest.skipIf(os.getuid(), "the server must be started by root")
class RootTest(OpsTest):
    """The same tests with the server process"""

    @classmethod
    def setUpClass(cls):
        su = os.path.join(tempfile.mkdtemp(), "su")
        with open(su, "w") as f:
            f.write('#!/bin/sh\nexec sh "$@"\n')
        os.chmod(su, 0o700)
        cls.ops = Remote(su)
        cls.su = su

    @classmethod
    def tearDownClass(cls):
        cls.ops.close()

    def test_cancel(self):
        """The server stops 7z: the test of speed takes much longer"""
        start = time.monotonic()
        with self.assertRaises(Cancelled):
            self.call("sevenzip", ["b", "50"], None, None, progress=lambda p, t: time.monotonic() - start < 0.5)
        self.assertLess(time.monotonic() - start, 5)
        self.assertEqual(self.call("is_dir", "/"), True)

    def test_no_root(self):
        self.assertRaises(OpError, Remote, "/nothing/su")
        self.assertRaises(OpError, Remote, "/bin/false")


class FunctionsTest(unittest.TestCase):
    def test_functions(self):
        self.assertEqual(sorted(["b10", "a", "b9", "B1", ""], key=natural), ["", "a", "B1", "b9", "b10"])
        self.assertEqual(a7z.size_text(1234567), "1 234 567")
        self.assertEqual(a7z.App.base("x.tar.gz"), "x")
        self.assertEqual(a7z.App.base("x.7z"), "x")
        self.assertEqual(a7z.image_size(a7z.line_image(33)), (33, 1))


class WindowTest(Files):
    """The program works with the replacement of the plugin"""

    def setUp(self):
        super().setUp()
        self.ui = FakePlugin()
        self.write("home/alpha.txt", "one\r\ntwo\r\n")
        self.write("home/docs/readme.md", "# readme")
        self.write("home/docs/deep/file.bin", b"\0\1\2" * 100)
        self.write("home/pic.png", a7z.line_image(20))
        self.write("home/other.png", a7z.line_image(30))
        # the program remembers settings of the previous test
        if os.path.exists(a7z.CONFIG):
            os.remove(a7z.CONFIG)
        self.result = []
        self.thread = threading.Thread(target=lambda: self.result.append(a7z.main([self.path("home")])), daemon=True)
        self.thread.start()
        self.ui.main_window("alpha.txt", "docs", "pic.png", "0 / 4")

    def tearDown(self):
        self.ui.stopped.clear()
        self.ui._send("destroy", aid=0, finishing=True)
        self.thread.join(10)
        self.assertEqual((self.result, self.ui.errors), ([0], []))
        self.assertEqual([x for x in os.listdir(tempfile.gettempdir()) if x.startswith(".a7z")], [])

    def extracted(self):
        self.ui.wait(lambda: any("Extracted" in t for t in self.ui.toasts), "message about the end")
        self.ui.main_window("0 / ")

    def test_browse_and_compress(self):
        ui = self.ui
        ui.tap("docs")
        ui.main_window("readme.md", "deep", "home/docs/")
        ui.back()
        ui.main_window("alpha.txt", "0 / 4")
        ui.hold("docs")
        ui.main_window("1 / 4")
        ui.tap("alpha.txt")
        ui.main_window("2 / 4")
        ui.tap("Add")
        ui.dialog("Add to Archive")
        ui.pick("7z", "zip")
        ui.wait(lambda: "home.zip" in ui.texts(), "new extension")
        ui.tap("OK")
        ui.main_window("home.zip", "0 / 5")
        ui.tap("home.zip")
        ui.main_window("home.zip/", "docs", "0 / 2")
        ui.tap("docs")
        ui.tap("readme.md")  # the notepad opens the file of the archive
        ui.wait(lambda: "# readme" in ui.texts())
        ui.type(0, "# changed")
        ui.tap("Save")
        ui.back()
        ui.dialog("Update archive")
        ui.tap("Yes")
        ui.main_window("home.zip/docs/", "readme.md", "9\n")
        ui.hold("readme.md")
        ui.main_window("1 / 2")
        ui.tap("Extract")
        ui.dialog("Extract")
        ui.type(0, self.path("out"))
        ui.tap("OK")
        self.extracted()
        self.assertEqual((self.read("out/readme.md"), self.tree("out")), (b"# changed", ["readme.md"]))
        ui.hold("deep")
        ui.main_window("1 / 2")
        ui.tap("Delete")
        ui.dialog("Confirm Delete")
        ui.tap("Yes")
        ui.main_window("0 / 1")
        ui.tap("\u22ee")
        ui.dialog("Menu")
        ui.tap("Create Folder")
        ui.dialog("Create Folder")
        ui.type(0, "made")
        ui.tap("OK")
        ui.main_window("made", "0 / 2")
        ui.back()
        ui.main_window("home.zip/", "0 / 2")
        ui.tap("Info")
        ui.dialog("Properties")
        ui.tap("OK")
        ui.tap("Test")
        ui.dialog("Test")
        self.assertIn("Everything is Ok", " ".join(ui.texts()))
        ui.tap("OK")
        ui.main_window("home.zip/")
        ui.back()
        ui.main_window("home.zip", "0 / 5")

    def test_conflict_and_password(self):
        ui = self.ui
        ui.hold("alpha.txt")
        ui.tap("Add")
        ui.dialog("Add to Archive")
        ui.type(1, "secret")
        ui.type(2, "other")
        ui.tap("OK")
        ui.find("Passwords do not match")
        ui.tap("OK")
        ui.dialog("Add to Archive")
        ui.type(2, "secret")
        ui.tap("Encrypt file names")
        ui.tap("OK")
        ui.main_window("alpha.7z", "0 / 5")
        ui.tap("alpha.7z")
        ui.dialog("Enter password")
        ui.type(0, "bad")
        ui.tap("OK")
        ui.find("Wrong password?")
        ui.tap("OK")
        ui.dialog("Enter password")
        ui.type(0, "secret")
        ui.tap("OK")
        ui.main_window("alpha.7z/", "alpha.txt", "0 / 1")
        self.write("home/alpha.txt", "newer")
        ui.tap("Extract")
        ui.dialog("Extract")
        ui.type(0, self.path("home"))
        ui.tap("OK")
        ui.dialog("Confirm File Replace")
        ui.tap("Auto Rename")
        self.extracted()
        self.assertEqual((self.read("home/alpha.txt"), self.read("home/alpha_1.txt")), (b"newer", b"one\r\ntwo\r\n"))
        ui.hold("alpha.txt*")
        ui.main_window("1 / 1")
        ui.tap("File")
        ui.dialog("File")
        ui.tap("Rename")
        ui.dialog("Rename")
        ui.type(0, "beta.txt")
        ui.tap("OK")
        ui.main_window("beta.txt*")

    def test_clipboard_and_archive(self):
        ui = self.ui
        ui.hold("alpha.txt")
        ui.tap("File")
        ui.dialog("File")
        ui.tap("Add to \"alpha.7z\"")
        ui.main_window("alpha.7z", "0 / 5")
        ui.hold("docs")
        ui.main_window("1 / 5")
        ui.tap("Edit")
        ui.dialog("Edit")
        ui.tap("Copy")
        ui.main_window("0 / 5")
        ui.tap("alpha.7z")
        ui.main_window("alpha.7z/", "0 / 1")
        ui.tap("Edit")
        ui.dialog("Edit")
        ui.tap("Paste (1)")
        ui.main_window("docs", "0 / 2")
        ui.tap("docs")
        ui.main_window("deep", "alpha.7z/docs/")
        ui.tap("Edit")
        ui.dialog("Edit")
        ui.tap("Paste (1)")
        ui.main_window("deep", "docs", "0 / 3")
        ui.hold("deep")
        ui.main_window("1 / 3")
        ui.tap("Copy")
        ui.dialog("Copy")
        ui.type(0, self.path("target"))
        ui.tap("OK")
        ui.main_window("0 / 3")
        self.assertEqual(self.tree("target"), ["deep", "deep/file.bin"])

    def test_notepad_and_images(self):
        ui = self.ui
        ui.tap("alpha.txt")
        ui.find("CRLF", False)
        ui.type(0, "one\nTWO\n")
        ui.back()
        ui.dialog("Save changes?")
        ui.tap("Save")
        ui.main_window("alpha.txt")
        self.assertEqual(self.read("home/alpha.txt"), b"one\r\nTWO\r\n")
        ui.tap("pic.png")
        ui.find("2 / 2    20 x 1", False)
        ui.tap("\u25c0")
        ui.find("1 / 2    30 x 1", False)
        ui.tap("+")
        ui.back()
        ui.main_window("pic.png")
        ui.tap("Help")
        ui.dialog("Help")
        ui.tap("About A7z-next...")
        ui.find("richardyusan", False)
        self.assertIn("Igor Pavlov", " ".join(ui.texts()))
        ui.tap("OK")
        ui.tap("Copy")
        ui.find("You must select", False)
        ui.tap("OK")
        ui.main_window("0 / 4")

    def test_background(self):
        """Nothing is sent to a stopped window. The list is drawn again after start."""
        ui = self.ui
        ui.stopped.add(0)
        ui._send("stop", aid=0, finishing=False)
        self.write("home/new.txt")
        ui.stopped.clear()
        ui._send("start", aid=0, finishing=False)
        ui.main_window("new.txt", "0 / 5")
        ui.activities[0]["views"], ui.activities[0]["root"] = {}, None  # the system destroyed the window
        ui._send("stop", aid=0, finishing=False)
        ui._send("destroy", aid=0, finishing=False)
        ui._send("create", aid=0, finishing=False)
        ui._send("start", aid=0, finishing=False)
        ui.main_window("new.txt", "Name", "0 / 5")

    def test_long_list(self):
        for i in range(900):
            self.write("many/f%d" % i)
        ui = self.ui
        ui.tap("\u25be")
        ui.dialog("Open folder")
        ui.tap("Enter path...")
        ui.find("Path:")
        ui.type(0, self.path("many"))
        ui.tap("OK")
        ui.main_window("f0", "f399", "0 / 900", "Show more (500)")
        self.assertNotIn("f400", ui.texts())
        ui.tap("Show more (500)")
        ui.main_window("f799", "Show more (100)")
        ui.tap("Edit")
        ui.dialog("Edit")
        ui.tap("Select All")
        ui.main_window("900 / 900")
        ui.back()
        ui.main_window("0 / 900")


def load_tests(loader, tests, pattern):
    unittest.addModuleCleanup(shutil.rmtree, tempfile.tempdir, True)
    return tests


if __name__ == "__main__":
    unittest.main()
