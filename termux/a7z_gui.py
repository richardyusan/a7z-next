# A7z-next for Termux: client of the Termux:GUI plugin (JSON protocol 0)
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# SPDX-License-Identifier: LGPL-2.1-or-later
"""Small client for the Termux:GUI plugin.

It needs only the standard library. In comparison with the "termuxgui" package:
 - views are created in batches, so long lists appear much faster;
 - the program stops, if the plugin was closed;
 - nothing is sent to an activity that isn't shown: the plugin would keep it forever.
"""
import base64
import collections
import json
import os
import secrets
import select
import socket
import struct
import subprocess
import threading

MATCH = "MATCH_PARENT"
WRAP = "WRAP_CONTENT"

CREATE = {
    "text": "createTextView", "button": "createButton", "edit": "createEditText", "image": "createImageView",
    "check": "createCheckbox", "spinner": "createSpinner", "progress": "createProgressBar", "space": "createSpace",
    "scroll": "createNestedScrollView", "hscroll": "createHorizontalScrollView", "refresh": "createSwipeRefreshLayout",
}


class GuiError(Exception):
    pass


class GuiClosed(GuiError):
    """The plugin or the main window was closed"""


class Stopped(GuiError):
    """The window isn't shown now, so views can't be created"""


def color(rgb, alpha=0xFF):
    """0xRRGGBB -> color of Android"""
    return (alpha << 24) | rgb


class V:
    """Description of a view: kind, properties and children"""
    __slots__ = ("kind", "p", "kids", "id")

    def __init__(self, kind, *kids, **p):
        self.kind, self.p, self.kids, self.id = kind, p, [k for k in kids if k is not None], None


class Gui:
    """Connection to the plugin"""

    def __init__(self):
        self.windows = {}
        self.modal = []
        self._calls = collections.deque()
        self._events = collections.deque()
        self._buf = b""
        self._wake_r, self._wake_w = os.pipe()
        os.set_blocking(self._wake_r, False)
        os.set_blocking(self._wake_w, False)
        self._main, self._event = self._connect()

    # ---------- connection ----------

    @staticmethod
    def _connect():
        names = [secrets.token_hex(24), secrets.token_hex(24)]
        servers = []
        try:
            for name in names:
                s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
                servers.append(s)
                s.bind("\0" + name)
                s.listen(1)
            args = ["broadcast", "-n", "com.termux.gui/.GUIReceiver", "--es", "mainSocket", names[0],
                    "--es", "eventSocket", names[1]]
            for am, timeout in (("termux-am", 6), ("am", 12)):
                try:
                    subprocess.run([am] + args, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                                   stderr=subprocess.DEVNULL, timeout=30)
                except (OSError, subprocess.TimeoutExpired):
                    continue
                res = []
                try:
                    for s in servers:
                        s.settimeout(timeout)
                        res.append(s.accept()[0])
                except socket.timeout:
                    for c in res:
                        c.close()
                    continue
                for c in res:
                    c.settimeout(None)
                    uid = struct.unpack("3i", c.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))[1]
                    if uid != os.getuid():
                        raise GuiError("The program that answered isn't the Termux:GUI plugin")
                res[0].sendall(b"\x01")  # JSON protocol, version 0
                if res[0].recv(1) != b"\0":
                    raise GuiError("Termux:GUI doesn't support this protocol")
                return res
            raise GuiError("No answer from the Termux:GUI plugin")
        finally:
            for s in servers:
                s.close()

    def close(self):
        self._main.close()
        self._event.close()

    @staticmethod
    def _pack(method, params):
        data = json.dumps({"method": method, "params": params}).encode()
        return len(data).to_bytes(4, "big") + data

    def _write(self, data):
        try:
            self._main.sendall(data)
        except OSError as e:
            raise GuiClosed(str(e)) from e

    def _read(self):
        def exact(n):
            parts = []
            while n:
                try:
                    part = self._main.recv(min(n, 1 << 20))
                except OSError as e:
                    raise GuiClosed(str(e)) from e
                if not part:
                    raise GuiClosed("The plugin was closed")
                parts.append(part)
                n -= len(part)
            return b"".join(parts)
        return json.loads(exact(int.from_bytes(exact(4), "big")))

    def send(self, method, **params):
        self._write(self._pack(method, params))

    def ask(self, method, **params):
        self.send(method, **params)
        return self._read()

    def toast(self, text, long=False):
        self.send("toast", text=text, long=long)

    # ---------- events ----------

    def call(self, fn, *args):
        """It runs function in the main thread. It can be called from any thread."""
        self._calls.append((fn, args))
        try:
            os.write(self._wake_w, b"\0")
        except OSError:
            pass

    def _fill(self, timeout):
        ready = select.select([self._event, self._wake_r], [], [], timeout)[0]
        if self._wake_r in ready:
            try:
                os.read(self._wake_r, 4096)
            except OSError:
                pass
        if self._event in ready:
            try:
                data = self._event.recv(1 << 16)
            except OSError as e:
                raise GuiClosed(str(e)) from e
            if not data:
                raise GuiClosed("The plugin was closed")
            self._buf += data
            while len(self._buf) >= 4:
                n = int.from_bytes(self._buf[:4], "big")
                if len(self._buf) < 4 + n:
                    break
                self._events.append(json.loads(self._buf[4:4 + n]))
                self._buf = self._buf[4 + n:]

    def pump(self, timeout=None):
        """It waits for one event and calls the handler. @return False, if there was no event"""
        if not self._events and not self._calls:
            self._fill(timeout)
        elif not self._events:
            self._fill(0)
        if self._calls:
            fn, args = self._calls.popleft()
            fn(*args)
            return True
        if self._events:
            self._dispatch(self._events.popleft())
            return True
        return False

    def _dispatch(self, e):
        value = e.get("value")
        if not isinstance(value, dict) or value.get("aid") is None:
            if e["type"] == "config":
                for w in list(self.windows.values()):
                    w.on_config(value)
            return
        w = self.windows.get(value["aid"])
        if w is None:
            return
        kind = e["type"]
        if kind == "create":
            # the system destroyed the window in background and made it again: it has no views
            w.recreated = w.created
            w.created = True
        elif kind == "start":
            w.shown = True
            if w.recreated:
                w.recreated = False
                w.on_recreate()
            else:
                w.on_start()
        elif kind == "stop":
            w.shown = False
        elif kind == "destroy":
            if value.get("finishing"):
                w.closed = True
                w.shown = False
                self.windows.pop(w.aid, None)
                w.on_closed()
        elif kind in ("text", "itemselected"):
            # state of a field must not be lost
            w.dispatch(kind, value)
        elif self.modal and self.modal[-1] is not w:
            pass  # a second tap that came before the dialog
        elif kind == "back":
            w.on_back()
        elif kind in ("click", "longClick", "refresh"):
            w.dispatch(kind, value)


class Window:
    """Activity. The first window makes a new task, other windows are in the same task."""

    def __init__(self, gui, theme, main=None, dialog=False):
        self.gui, self.dialog = gui, dialog
        self.handlers = {}
        self.values = {}
        self.closed = False
        self.shown = True
        self.created = self.recreated = False
        p = {"canceloutside": False, "intercept": True, "dialog": dialog, "pip": False}
        if main is None:
            self.aid, self.tid = gui.ask("newActivity", **p)
        else:
            self.tid = main.tid
            self.aid = gui.ask("newActivity", tid=self.tid, **p)
        if self.aid in (-1, "-1"):
            raise GuiError("Could not open a window")
        gui.windows[self.aid] = self
        self.send("setTheme", **theme)
        self.send("setInputMode", mode="resize")

    def on_start(self):
        pass

    def on_recreate(self):
        self.finish()

    def on_back(self):
        self.finish()

    def on_closed(self):
        pass

    def on_config(self, config):
        pass

    def send(self, method, **params):
        if not self.closed and self.shown:
            self.gui.send(method, aid=self.aid, **params)

    def config(self):
        if self.closed or not self.shown:
            raise Stopped()
        return self.gui.ask("getConfiguration", aid=self.aid)

    def text_of(self, view):
        """Text of a field. The window must be active."""
        if self.closed or not self.shown:
            raise Stopped()
        return self.gui.ask("getText", aid=self.aid, id=view.id)

    def finish(self):
        self.send("finishActivity")

    def dispatch(self, kind, value):
        vid = value.get("id")
        if kind == "text":
            self.values[vid] = value.get("text", "")
        elif kind == "itemselected":
            self.values[vid] = value.get("selected")
        elif kind == "click" and "set" in value:
            self.values[vid] = value["set"]
        fn = self.handlers.get((kind, vid))
        if fn is not None:
            fn()

    def set(self, view, **p):
        """It changes properties of a view that exists"""
        if view.id is not None and not self.closed and self.shown:
            out = []
            self._props(view, p, out)
            self.gui._write(b"".join(out))

    def clear(self, view):
        self.send("deleteChildren", id=view.id)
        for k in view.kids:
            self._forget(k)
        view.kids = []

    def _forget(self, view):
        for kind in ("click", "longClick", "refresh", "text", "itemselected"):
            self.handlers.pop((kind, view.id), None)
        self.values.pop(view.id, None)
        for k in view.kids:
            self._forget(k)

    def add(self, views, parent=None):
        """It creates views with all children. Each level is one batch."""
        if self.closed or not self.shown:
            raise Stopped()
        level = [(v, parent) for v in views]
        while level:
            out = []
            for v, par in level:
                p = {"aid": self.aid}
                if par is not None:
                    p["parent"] = par.id
                if par is parent:
                    p["visibility"] = 0  # it's shown, when all its children are ready
                k = v.kind
                if k in ("col", "row"):
                    method = "createLinearLayout"
                    p["vertical"] = k == "col"
                else:
                    method = CREATE[k]
                if k in ("text", "button", "edit", "check"):
                    p["text"] = v.p.get("text", "")
                if k == "edit":
                    p.update(singleline=v.p.get("single", False), line=v.p.get("line", True), blockinput=False,
                             type=v.p.get("type", "text"))
                elif k == "check":
                    p["checked"] = v.p.get("checked", False)
                elif k in ("scroll", "hscroll"):
                    p.update(fillviewport=v.p.get("fill", False), nobar=False, snapping=False)
                out.append(self.gui._pack(method, p))
            # answers are small, but they must be read before the socket is full
            for i in range(0, len(out), 200):
                self.gui._write(b"".join(out[i:i + 200]))
                for v, _ in level[i:i + 200]:
                    v.id = self.gui._read()
            if any(v.id in (-1, "-1") for v, _ in level):
                self.shown = False
                raise Stopped()
            out = []
            for v, par in level:
                # text was sent already. The default weight is 1 in the plugin.
                p = {"weight": 0} if par is not None and par.kind in ("col", "row") else {}
                p.update((k, x) for k, x in v.p.items() if k != "text")
                self._props(v, p, out)
                if v.kind in ("edit", "check"):
                    self.values[v.id] = v.p.get("text" if v.kind == "edit" else "checked", "" if v.kind == "edit" else False)
            self.gui._write(b"".join(out))
            level = [(k, v) for v, _ in level for k in v.kids]
        for v in views:
            if v.p.get("visible", True):
                self.set(v, visible=True)
        if parent is not None:
            parent.kids.extend(views)

    def _props(self, v, p, out):
        def msg(method, **q):
            out.append(self.gui._pack(method, dict(q, aid=self.aid, id=v.id)))
        for key, value in p.items():
            if key == "w":
                msg("setWidth", width=value, px=p.get("px", False))
            elif key == "h":
                msg("setHeight", height=value, px=p.get("px", False))
            elif key == "weight":
                msg("setLinearLayoutParams", weight=value, position=None)
            elif key in ("margin", "pad"):
                method = "setMargin" if key == "margin" else "setPadding"
                name = "margin" if key == "margin" else "padding"
                if isinstance(value, int):
                    msg(method, **{name: value})
                else:  # left, top, right, bottom
                    for d, x in zip(("left", "top", "right", "bottom"), value):
                        if x:
                            msg(method, **{name: x, "dir": d})
            elif key == "size":
                msg("setTextSize", size=value)
            elif key == "color":
                msg("setTextColor", color=value)
            elif key == "tint":
                msg("setBackgroundColor", color=value)
            elif key == "gravity":
                msg("setGravity", horizontal=value[0], vertical=value[1])
            elif key == "image":
                msg("setImage", img=value if isinstance(value, str) else base64.b64encode(value).decode())
            elif key == "visible":
                msg("setVisibility", vis=2 if value else 0)
            elif key == "progress":
                msg("setProgress", progress=value)
            elif key == "items":
                msg("setList", list=value)
            elif key == "item":
                msg("selectItem", item=value)
            elif key == "refreshing":
                msg("setRefreshing", refresh=value)
            elif key == "scroll":
                msg("setScrollPosition", x=0, y=value, soft=False)
            elif key == "focus":
                msg("requestFocus", forcesoft=value)
            elif key == "click":
                self.handlers["click", v.id] = value
                if v.kind not in ("button", "check"):
                    msg("sendClickEvent", send=True)
            elif key == "hold":
                self.handlers["longClick", v.id] = value
                msg("sendLongClickEvent", send=True)
            elif key == "on_refresh":
                self.handlers["refresh", v.id] = value
            elif key == "on_text":
                self.handlers["text", v.id] = value
            elif key == "on_item":
                self.handlers["itemselected", v.id] = value
            elif key == "watch" and value:
                msg("sendTextEvent", send=True)
            elif key == "text":
                msg("setText", text=value)


class Dialog(Window):
    """Modal dialog. run() returns the result, or None if it was closed."""

    def __init__(self, gui, theme, main):
        super().__init__(gui, theme, main, dialog=True)
        self.result = None

    def done(self, result=None):
        self.result = result
        self.finish()
        self.closed = True
        self.gui.windows.pop(self.aid, None)

    def on_back(self):
        self.done(None)

    def run(self):
        self.gui.modal.append(self)
        try:
            while not self.closed:
                self.gui.pump()
        finally:
            self.gui.modal.remove(self)
        return self.result


def in_thread(fn):
    t = threading.Thread(target=fn, daemon=True)
    t.start()
    return t
