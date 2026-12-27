"""Drives NullRoute on an emulator or phone over adb: find things on screen by
their text or description, tap them, take screenshots, and run JavaScript in the
open page through WebView's DevTools socket (debug builds only)."""
from __future__ import annotations

import json
import re
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "io.github.keshavgehlot.nullroute"


def adb(*args: str, timeout: int = 60, check: bool = True) -> str:
    r = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {r.stderr.decode(errors='replace')[:400]}")
    return r.stdout.decode(errors="replace")


def sh(cmd: str, **kw) -> str:
    return adb("shell", cmd, **kw)


class Node:
    def __init__(self, el: ET.Element):
        a = el.attrib
        self.text, self.desc = a.get("text", ""), a.get("content-desc", "")
        self.id, self.cls = a.get("resource-id", ""), a.get("class", "")
        self.checked, self.enabled = a.get("checked") == "true", a.get("enabled") == "true"
        self.clickable, self.checkable = a.get("clickable") == "true", a.get("checkable") == "true"
        self.box = tuple(int(n) for n in re.findall(r"-?\d+", a.get("bounds", "[0,0][0,0]")))

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.box
        return (x1 + x2) // 2, (y1 + y2) // 2

    def __repr__(self) -> str:
        return f"<{self.cls.split('.')[-1]} {self.text or self.desc!r} {self.box}>"


class Device:
    def __init__(self, shots: Path):
        self.shots = shots
        shots.mkdir(parents=True, exist_ok=True)

    # ---- screen -----------------------------------------------------------
    def nodes(self) -> list[Node]:
        for _ in range(5):
            sh("uiautomator dump /sdcard/ui.xml", check=False)
            raw = sh("cat /sdcard/ui.xml", check=False)
            if raw.strip().startswith("<?xml"):
                return [Node(e) for e in ET.fromstring(raw).iter("node")]
            time.sleep(0.5)
        return []

    def find(self, label: str, exact: bool = True, timeout: float = 10) -> Node | None:
        end = time.time() + timeout
        while True:
            for n in self.nodes():
                for v in (n.text, n.desc):
                    if v and (v == label if exact else label.lower() in v.lower()):
                        return n
            if time.time() > end:
                return None
            time.sleep(0.3)

    def tap(self, label: str, exact: bool = True, timeout: float = 10) -> Node:
        n = self.find(label, exact, timeout)
        if n is None:
            self.shot("failed-to-find-" + re.sub(r"\W+", "-", label)[:40])
            raise AssertionError(f"{label!r} is not on screen; saw {self.labels()}")
        self.tap_at(*n.center)
        return n

    def gone(self, label: str, exact: bool = True, timeout: float = 10) -> bool:
        end = time.time() + timeout
        while self.find(label, exact, timeout=0):
            if time.time() > end:
                return False
            time.sleep(0.3)
        return True

    def labels(self) -> list[str]:
        return [v for n in self.nodes() for v in (n.text, n.desc) if v][:80]

    def tap_at(self, x: int, y: int) -> None:
        sh(f"input tap {x} {y}")
        time.sleep(0.6)

    def back(self) -> None:
        sh("input keyevent KEYCODE_BACK")
        time.sleep(0.6)

    def type(self, text: str) -> None:
        sh("input text " + "'" + text.replace(" ", "%s").replace("'", "") + "'")
        time.sleep(0.4)

    def shot(self, name: str) -> Path:
        out = self.shots / f"{name}.png"
        out.write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
        return out

    # ---- app ----------------------------------------------------------------
    def launch(self, *extra: str) -> str:
        return sh(f"am start -W -n {PKG}/.ui.MainActivity " + " ".join(extra))

    def get_started(self) -> None:
        """Past the welcome page. A phone that has only just booted sometimes loses the first tap."""
        for _ in range(4):
            n = self.find("Start browsing", timeout=30)
            assert n, self.labels()
            self.tap_at(*n.center)
            if self.find("Search or type a URL", timeout=8):
                return
        raise AssertionError(f"still on the welcome page: {self.labels()}")

    def open_url(self, url: str) -> None:
        sh(f"am start -W -a android.intent.action.VIEW -d '{url}' -n {PKG}/.ui.MainActivity")

    def stop(self) -> None:
        sh(f"am force-stop {PKG}")

    # ---- page ----------------------------------------------------------------
    def until(self, expression: str, url_part: str = "", timeout: float = 20):
        """Waits until [expression] is true in the open page."""
        end = time.time() + timeout
        value = None
        while time.time() < end:
            try:
                value = self.js(expression, url_part, timeout=5)
                if value:
                    return value
            except (AssertionError, OSError, RuntimeError, IndexError, KeyError) as e:
                value = e
            time.sleep(0.4)
        raise AssertionError(f"never true: {expression}; last {value!r}")

    def tap_in_page(self, selector: str, url_part: str = "") -> None:
        """A real finger tap on an element of the page."""
        x, y = self.js(f"(() => {{ const r = document.querySelector({selector!r}).getBoundingClientRect(); "
                       "const k = devicePixelRatio * visualViewport.scale; return [(r.x + r.width / 2) * k, (r.y + r.height / 2) * k]; })()", url_part)
        web = next(n for n in self.nodes() if n.cls == "android.webkit.WebView")
        self.tap_at(int(web.box[0] + x), int(web.box[1] + y))

    def js(self, expression: str, url_part: str = "", timeout: float = 20):
        """Evaluates [expression] in the open page (needs a debuggable build)."""
        import websocket  # pip install websocket-client

        pid = sh(f"pidof {PKG}").split()[0]
        adb("forward", "tcp:9333", f"localabstract:webview_devtools_remote_{pid}")
        end = time.time() + timeout
        while True:
            pages = json.load(urllib.request.urlopen("http://127.0.0.1:9333/json", timeout=10))
            hit = [p for p in pages if p.get("type") == "page" and url_part in p.get("url", "") and "webSocketDebuggerUrl" in p]
            if hit:
                break
            if time.time() > end:
                raise AssertionError(f"no page matching {url_part!r}: {[p.get('url') for p in pages]}")
            time.sleep(0.4)
        ws = websocket.create_connection(hit[0]["webSocketDebuggerUrl"].replace("localhost", "127.0.0.1"),
                                         timeout=timeout, suppress_origin=True)
        try:
            ws.send(json.dumps({"id": 1, "method": "Runtime.evaluate", "params": {
                "expression": expression, "returnByValue": True, "awaitPromise": True}}))
            while True:
                msg = json.loads(ws.recv())
                if msg.get("id") == 1:
                    res = msg["result"]
                    if "exceptionDetails" in res:
                        raise AssertionError(res["exceptionDetails"])
                    return res["result"].get("value")
        finally:
            ws.close()
