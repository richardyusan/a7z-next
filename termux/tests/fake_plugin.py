# A7z-next for Termux: replacement of the Termux:GUI plugin for tests
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# SPDX-License-Identifier: LGPL-2.1-or-later
"""It answers as the plugin does (protocol of termux-gui 1.0.0) and keeps the views, so a test can tap them."""
import json
import os
import random
import socket
import stat
import tempfile
import threading
import time

METHODS = {
    # method: required parameters
    "setTheme": "statusBarColor colorPrimary windowBackground textColor colorAccent", "setInputMode": "mode", "setTaskDescription": "label img",
    "deleteView": "id", "deleteChildren": "id", "setTextSize": "id size", "setImage": "id img", "setMargin": "id margin", "setPadding": "id padding",
    "setLinearLayoutParams": "id weight", "setWidth": "id width", "setHeight": "id height", "setText": "id text", "setGravity": "id horizontal vertical",
    "setBackgroundColor": "id color", "setTextColor": "id color", "setProgress": "id progress", "setRefreshing": "id refresh",
    "requestFocus": "id", "setScrollPosition": "id x y", "setList": "id list", "setVisibility": "id vis", "selectItem": "id item",
    "sendClickEvent": "id send", "sendLongClickEvent": "id send", "sendTextEvent": "id send", "finishActivity": "",
}
GROUPS = {"LinearLayout", "NestedScrollView", "HorizontalScrollView", "SwipeRefreshLayout"}


class View:
    def __init__(self, kind, text="", checked=False):
        self.kind, self.text, self.checked = kind, text, checked
        self.kids, self.parent, self.events, self.items, self.visible = [], None, set(), [], True


class FakePlugin:
    """It puts the program "termux-am" to PATH. The program tells the names of sockets to this process."""

    def __init__(self):
        self.lock = threading.RLock()
        self.activities, self.toasts, self.errors = {}, [], []
        self.stopped = set()
        self.dir = tempfile.mkdtemp()
        self.fifo = os.path.join(self.dir, "fifo")
        os.mkfifo(self.fifo)
        am = os.path.join(self.dir, "termux-am")
        with open(am, "w") as f:
            f.write('#!/bin/sh\necho "$6 $9" > "%s"\n' % self.fifo)
        os.chmod(am, stat.S_IRWXU)
        os.environ["PATH"] = self.dir + os.pathsep + os.environ["PATH"]
        self.thread = threading.Thread(target=self._run, daemon=True)
        self.thread.start()

    def _run(self):
        with open(self.fifo) as f:
            main_name, event_name = f.read().split()
        self.main = socket.socket(socket.AF_UNIX)
        self.event = socket.socket(socket.AF_UNIX)
        self.main.connect("\0" + main_name)
        self.event.connect("\0" + event_name)
        assert self.main.recv(1) == b"\x01"
        self.main.sendall(b"\0")
        f = self.main.makefile("rb")
        while True:
            head = f.read(4)
            if len(head) < 4:
                self.event.close()
                return
            m = json.loads(f.read(int.from_bytes(head, "big")))
            with self.lock:
                try:
                    self._message(m["method"], m["params"])
                except Exception as e:
                    self.errors.append("%s: %r %s" % (m["method"], e, str(m["params"])[:200]))

    def _answer(self, value):
        data = json.dumps(value).encode()
        self.main.sendall(len(data).to_bytes(4, "big") + data)

    def _send(self, kind, **value):
        data = json.dumps({"type": kind, "value": value}).encode()
        try:
            self.event.sendall(len(data).to_bytes(4, "big") + data)
        except OSError:
            pass

    def _message(self, method, p):
        if method == "toast":
            self.toasts.append(p["text"])
        elif method == "newActivity":
            aid = max(self.activities, default=-1) + 1 if "last" not in self.__dict__ else self.last + 1
            self.last = aid
            self.activities[aid] = {"views": {}, "root": None, "dialog": bool(p.get("dialog"))}
            self._answer(aid if "tid" in p else [aid, 77])
            for e in ("create", "start", "resume"):
                self._send(e, aid=aid, finishing=False)
        elif method.startswith("create"):
            a = self.activities[p["aid"]]
            if p["aid"] in self.stopped:
                return self._answer(-1)
            kind = method[6:]
            v = View(kind, p.get("text", ""), p.get("checked", False))
            v.visible = p.get("visibility") != 0
            vid = random.randrange(1 << 30)
            if "parent" in p:
                parent = a["views"][p["parent"]]
                assert parent.kind in GROUPS, "parent is %s" % parent.kind
                assert parent.kind == "LinearLayout" or not parent.kids, "only one child in " + parent.kind
                parent.kids.append(v)
                v.parent = parent
            else:
                a["root"], a["views"] = v, {}
            if kind in ("Button", "Checkbox"):
                v.events.add("click")
            a["views"][vid] = v
            v.id = vid
            self._answer(vid)
        elif method == "getConfiguration":
            self._answer({"language": "en", "country": "US", "screenwidth": 393, "screenheight": 760, "density": 2.75})
        elif method == "getText":
            self._answer(self.activities[p["aid"]]["views"][p["id"]].text)
        elif method == "getDimensions":
            self._answer([1080, 1800])
        elif method == "getScrollPosition":
            self._answer([0, 0])
        else:
            for x in METHODS[method].split():
                assert x in p, "no parameter " + x
            a = self.activities.get(p["aid"])
            assert a is not None, "no activity"
            assert p["aid"] not in self.stopped, "the activity is stopped"
            if method == "finishActivity":
                del self.activities[p["aid"]]
                return self._send("destroy", aid=p["aid"], finishing=True)
            if "id" in p:
                self._change(method, p, a)
        return None

    def _change(self, method, p, a):
        v = a["views"][p["id"]]
        if method in ("deleteChildren", "deleteView"):
            for k in list(v.kids) if method == "deleteChildren" else [v]:
                self._remove(a, k)
        elif method == "setText":
            v.text = p["text"]
            if "text" in v.events:
                self._send("text", aid=p["aid"], id=p["id"], text=v.text)
        elif method == "setList":
            v.items, v.text = p["list"], p["list"][0]
            self._send("itemselected", aid=p["aid"], id=p["id"], selected=v.text)
        elif method == "selectItem":
            v.text = v.items[p["item"]]
            self._send("itemselected", aid=p["aid"], id=p["id"], selected=v.text)
        elif method == "setVisibility":
            v.visible = p["vis"] == 2
        elif method.startswith("send"):
            v.events.add({"sendClickEvent": "click", "sendLongClickEvent": "longClick", "sendTextEvent": "text"}[method])
        elif method in ("setWidth", "setHeight"):
            x = p.get("width", p.get("height"))
            assert isinstance(x, int) or x in ("MATCH_PARENT", "WRAP_CONTENT")
        elif method in ("setTextColor", "setTextSize", "setGravity"):
            assert v.kind in ("TextView", "Button", "EditText", "Checkbox"), v.kind

    def _remove(self, a, v):
        for k in list(v.kids):
            self._remove(a, k)
        v.parent.kids.remove(v)
        del a["views"][v.id]

    # ---------- functions for tests ----------

    def top(self):
        return max(self.activities)

    def _walk(self, v):
        if v is not None and v.visible:
            yield v
            for k in v.kids:
                yield from self._walk(k)

    def texts(self):
        with self.lock:
            return [v.text for v in self._walk(self.activities[self.top()]["root"]) if v.text]

    def wait(self, fn, what=""):
        end = time.monotonic() + 15
        while time.monotonic() < end:
            with self.lock:
                try:
                    r = fn()
                except (KeyError, ValueError, StopIteration):
                    r = None
            if self.errors:
                raise AssertionError(self.errors)
            if r:
                return r
            time.sleep(0.01)
        raise AssertionError("timeout: %s, window: %s" % (what, self.texts()))

    def find(self, text, exact=True):
        def look():
            for v in self._walk(self.activities[self.top()]["root"]):
                if v.text == text or not exact and text in v.text:
                    return v
            return None
        return self.wait(look, text)

    def tap(self, text, event="click"):
        """It taps the view that has the text"""
        def look():
            for v in self._walk(self.activities[self.top()]["root"]):
                if v.text == text:
                    while v is not None and event not in v.events:
                        v = v.parent
                    if v is not None:
                        return self.top(), v
            return None
        aid, v = self.wait(look, text)
        more = {}
        if v.kind == "Checkbox":
            v.checked = not v.checked
            more["set"] = v.checked
        self._send(event, aid=aid, id=v.id, **more)

    def hold(self, text):
        self.tap(text, "longClick")

    def type(self, n, text):
        """It writes text to the field number n of the window"""
        def look():
            f = [v for v in self._walk(self.activities[self.top()]["root"]) if v.kind == "EditText"]
            return f[n] if len(f) > n else None
        v = self.wait(look, "field %d" % n)
        with self.lock:
            v.text = text
            if "text" in v.events:
                self._send("text", aid=self.top(), id=v.id, text=text)

    def pick(self, old, new):
        v = self.wait(lambda: next(x for x in self._walk(self.activities[self.top()]["root"]) if x.kind == "Spinner" and x.text == old), old)
        assert new in v.items, v.items
        with self.lock:
            v.text = new
            self._send("itemselected", aid=self.top(), id=v.id, selected=new)

    def back(self):
        self._send("back", aid=self.top())

    def dialog(self, title):
        self.wait(lambda: self.activities[self.top()]["dialog"] and title in self.texts(), "dialog " + title)

    def main_window(self, *texts):
        """It waits for the main window with all these texts"""
        def look():
            t = self.texts()
            return self.top() == 0 and all(any(x in y for y in t) for x in texts)
        self.wait(look, "main window " + str(texts))
