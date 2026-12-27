"""Runs the Android browser's page script (assets/web/page.js) in a real Chromium.

The app hands the script a synchronous bridge object; here a small stand-in with the same
methods plays that part. What the bridge answers is covered by FilterPackTest.kt.

    pip install pytest playwright && playwright install chromium
    pytest android/web-tests -v
"""
from __future__ import annotations

import json
import re
from pathlib import Path

import pytest
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
WEB = ROOT / "android/app/src/main/assets/web"
EXT = ROOT / "extension/src"


def page_script(name: str) -> str:
    """The same assembly as Shields.kt."""
    read = lambda p: p.read_text(encoding="utf-8")
    library = read(EXT / "scriptlets/library.js").replace("/* __UBO__ */", read(EXT / "scriptlets/ubo.js"))
    return (read(WEB / "page.js").replace("__BRIDGE__", name).replace("/* __LIBRARY__ */", library)
            .replace("/* __FARBLE__ */", read(EXT / "shields/farble.js"))
            .replace("/* __YOUTUBE__ */", read(EXT / "shields/youtube-shield.js"))
            .replace("/* __ANTINAG__ */", read(WEB / "antinag.js")))


BRIDGE = """
window.nBridge = {
  rules: () => JSON.stringify(%s),
  hide: (page, tokens) => tokens.split(' ').filter((t) => ['.ad-slot', '#sponsor'].includes(t)).map((t) => t + '{display:none!important}').join('\\n'),
  blocks: (page, url, type) => /ads\\.test/.test(url),
  count: (url) => { (window.__counted ||= []).push(url); },
  popups: () => window.__popups || 0,
};
"""


@pytest.fixture(scope="module")
def chromium():
    with sync_playwright() as p:
        b = p.chromium.launch()
        yield b
        b.close()


@pytest.fixture
def visit(chromium):
    pages = []

    def go(html: str, headers: dict | None = None, shields: bool = True, **cfg):
        rules = {"css": ".own-ad{display:none!important}\n", "calls": [], "generic": True, "farble": False, "youtube": False, "nags": True, **cfg}
        ctx = chromium.new_context(viewport={"width": 400, "height": 800})
        pages.append(ctx)
        page = ctx.new_page()
        page.errors = []
        page.on("pageerror", lambda e: page.errors.append(str(e)))
        if shields:
            page.add_init_script(BRIDGE % json.dumps(rules) + page_script("nBridge"))

        def answer(route):
            url = route.request.url
            if url == "https://site.test/":
                route.fulfill(status=200, content_type="text/html", headers=headers or {}, body=html)
            elif url.endswith(".html"):
                route.fulfill(status=200, content_type="text/html", body="<p>frame</p>")
            elif "ads.test" in url:
                route.abort()
            else:
                route.fulfill(status=200, content_type="text/plain", body="ok")
        page.route("**/*", answer)
        page.goto("https://site.test/")
        return page
    yield go
    for c in pages:
        c.close()


shown = lambda page, sel: page.evaluate("(s) => getComputedStyle(document.querySelector(s)).display !== 'none'", sel)


def test_leaves_nothing_for_the_page_to_find(visit):
    names = "() => [...Object.getOwnPropertyNames(window), ...Object.getOwnPropertySymbols(window).map(String)].filter((n) => !/^\\d+$/.test(n)).sort()"
    clean = visit("<p>hi</p>", shields=False).evaluate(names)
    page = visit("<p>hi</p>", farble=True, youtube=True)
    assert page.evaluate(names) == clean
    assert page.evaluate("document.documentElement.outerHTML").lower().count("nullroute") == 0
    assert page.evaluate("WebSocket.toString() + Function.prototype.toString.call(WebSocket)").count("[native code]") == 2
    assert not page.errors


def test_hides_rules_for_what_is_on_the_page_even_later(visit):
    page = visit("<div class='own-ad'>a</div><div class='ad-slot'>b</div><div id='text'>c</div><div id='late'>d</div>")
    page.wait_for_timeout(120)
    assert not shown(page, ".own-ad") and not shown(page, ".ad-slot") and shown(page, "#text")
    page.evaluate("document.getElementById('late').className = 'x ad-slot'; document.body.insertAdjacentHTML('beforeend', '<section><i id=sponsor>e</i></section>')")
    page.wait_for_timeout(120)
    assert not shown(page, "#late") and not shown(page, "#sponsor")


def test_works_under_a_strict_content_security_policy(visit):
    page = visit("<div class='own-ad'>a</div>", {"Content-Security-Policy": "default-src 'none'"})
    assert not shown(page, ".own-ad")


def test_survives_a_page_that_replaces_its_style_sheets(visit):
    page = visit("<div class='own-ad'>a</div>")
    page.evaluate("document.adoptedStyleSheets = [new CSSStyleSheet()]; document.body.append(document.createElement('b'))")
    page.wait_for_timeout(120)
    assert not shown(page, ".own-ad")


def test_closes_the_holes_blocked_frames_and_pictures_leave(visit):
    page = visit("<iframe id=f1 src='https://x.ads.test/a.html'></iframe><iframe id=f2 src='https://ok.test/a.html'></iframe>"
                 "<img id=i1 src='https://ads.test/a.gif'>")
    page.wait_for_timeout(200)
    assert not shown(page, "#f1") and shown(page, "#f2") and not shown(page, "#i1")


def test_ad_sockets_go_nowhere(visit):
    page = visit("<p>x</p>")
    page.evaluate("window.__s = new WebSocket('wss://live.ads.test/feed')")
    assert page.evaluate("window.__s.url") == "wss://0.0.0.0/"
    assert page.evaluate("window.__counted") == ["https://live.ads.test/feed"]
    assert page.evaluate("window.__s instanceof WebSocket")


TRAP = "position:fixed;inset:0;z-index:99"


def test_an_invisible_layer_that_opened_an_ad_is_taken_away(visit):
    page = visit(f"<button id=play style='margin:300px 100px' onclick='window.__played = true'>Play</button>"
                 f"<div id=trap style='{TRAP}' onclick='window.__popups = (window.__popups || 0) + 1'></div>")
    page.mouse.click(120, 318)
    page.wait_for_timeout(500)
    assert not shown(page, "#trap") and not page.evaluate("window.__played")
    page.mouse.click(120, 318)
    assert page.evaluate("window.__played")


def test_an_invisible_link_over_the_page_is_stopped_at_once(visit):
    page = visit(f"<p>text</p><a id=trap href='https://landing.test/' target=_blank style='{TRAP}'></a>")
    page.mouse.click(150, 310)
    assert not shown(page, "#trap") and len(page.context.pages) == 1


def test_layers_with_a_purpose_stay(visit):
    page = visit(f"<div id=menu style='{TRAP};background:#fff'>Menu</div>")
    page.mouse.click(150, 310)
    page.wait_for_timeout(500)
    assert shown(page, "#menu")
    page = visit(f"<div id=player style='{TRAP}' onclick='window.__toggled = true'></div>")  # tap-to-pause, no ad
    page.mouse.click(150, 310)
    page.wait_for_timeout(500)
    assert shown(page, "#player") and page.evaluate("window.__toggled")


def test_ad_blocker_walls_come_down(visit):
    page = visit("<body style='overflow:hidden'><p id=story>story</p>"
                 f"<div id=wall style='{TRAP};background:#000c'><h2>Please disable your ad blocker to continue</h2></div>")
    page.wait_for_timeout(400)
    assert page.evaluate("document.getElementById('wall')") is None
    assert page.evaluate("getComputedStyle(document.body).overflowY") != "hidden"


def test_a_bait_taken_away_at_once_teaches_it_nothing(visit):
    """just-detect-adblock adds an element with ad-like names, measures it and removes it, over and over."""
    page = visit("<p>story</p>")
    look = """() => { const b = document.createElement('div'); b.className = 'ad-slot'; b.style.cssText = 'width:1px;height:1px;position:absolute';
        document.body.append(b); const h = b.offsetHeight; b.remove(); return h; }"""
    assert page.evaluate(look) == 1
    page.wait_for_timeout(150)
    assert page.evaluate(look) == 1


@pytest.mark.parametrize("mark", ["['popundersPerIP','0']", "decodeURI('wd%60andp%5EjZd')", "'BCEFGHIJKLMNOPQRTUVWXYZ123456789'"])
def test_a_pasted_pop_under_loader_never_runs(visit, mark):
    loader = f"<script>window.__ran = [{mark}]</script><script>window.__after = true</script>"
    page = visit(loader, noPopups=True)
    assert page.evaluate("[!!window.__ran, window.__after]") == [False, True]
    assert page.evaluate("window.__counted") == ["https://pop-under/"]
    assert visit(loader, noPopups=False).evaluate("!!window.__ran")


def test_the_app_answers_what_the_script_asks():
    """Both sides of the bridge name the same settings."""
    kotlin = (ROOT / "android/app/src/main/kotlin/io/github/keshavgehlot/nullroute/browser/Shields.kt").read_text(encoding="utf-8")
    answer = kotlin[kotlin.index("fun rules("):kotlin.index("fun hide(")]
    assert set(re.findall(r"cfg\.(\w+)", (WEB / "page.js").read_text(encoding="utf-8"))) == set(re.findall(r'\\"(\w+)\\":', answer))
    # A site where you allow pop-ups is the one place where the loaders may run.
    assert '\\"noPopups\\":${!p.popups}' in answer


def test_page_fixes_run_before_the_page(visit):
    page = visit("<script>window.__saw = window.canRunAds</script>", calls=[["set-constant", "canRunAds", "true"], ["no-window-open-if"]])
    assert page.evaluate("window.__saw") is True
    assert not page.errors


def test_does_nothing_where_shields_are_off(chromium):
    page = chromium.new_context().new_page()
    page.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body="<div class='own-ad'>a</div>"))
    page.add_init_script("window.nBridge = { rules: () => 'null' };" + page_script("nBridge"))
    page.goto("https://site.test/")
    assert shown(page, ".own-ad")
