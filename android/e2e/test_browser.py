"""NullRoute on a real Android: installs the app, browses a hostile local web and checks what a
person would see and which servers were really contacted.

    NULLROUTE_APK=app-debug.apk SHOTS=out pytest android/e2e/test_browser.py -v
"""
from __future__ import annotations

import os
import re
import statistics
import time
from pathlib import Path

import pytest

from device import PKG, Device, adb, sh
from fakeweb import AD_HOSTS, Site

SHOTS = Path(os.environ.get("SHOTS", "shots"))
ADS = "|".join(re.escape(h) for h in AD_HOSTS)


@pytest.fixture(scope="session")
def web(tmp_path_factory):
    return Site(tmp_path_factory.mktemp("tls"))


@pytest.fixture(scope="session")
def phone(web):
    d = Device(SHOTS)
    apk = os.environ.get("NULLROUTE_APK")
    if apk:
        adb("install", "-r", "-g", apk, timeout=300)
    sh(f"pm clear {PKG}")
    flags = SHOTS / "webview-command-line"
    flags.write_text(web.webview_flags())
    adb("push", str(flags), "/data/local/tmp/webview-command-line")
    sh("settings put global development_settings_enabled 1; settings put system screen_off_timeout 1800000; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    d.launch()
    assert d.find("Start browsing", timeout=30), d.labels()
    d.shot("01-welcome")
    d.tap("Start browsing")
    assert d.find("Search or type a URL", timeout=15), d.labels()
    time.sleep(3)
    d.shot("02-new-tab")
    return d


@pytest.fixture(autouse=True)
def fresh(phone, web):
    """Each test starts with one new tab and an empty log of who was contacted."""
    web.hits.clear()
    sh(f"am start -W -a {PKG}.NEW_TAB -n {PKG}/.ui.MainActivity")


def visit(d: Device, address: str, mark: str, ready: str = "document.readyState === 'complete'") -> str:
    """Opens a page in a tab of its own. [mark] goes into the address, to tell this tab's page from older ones."""
    d.open_url(f"https://{address}?{mark}")
    d.until(f"location.search === '?{mark}' && {ready}", f"?{mark}")  # an empty document is "complete" too
    return f"?{mark}"


def switch(d: Device) -> None:
    """Taps the topmost switch on screen."""
    n = next(n for n in d.nodes() if n.checkable)
    d.tap_at(*n.center)


def shields(d: Device) -> int:
    n = d.find("Shields on,", exact=False)
    assert n, d.labels()
    return int(re.search(r"(\d+) blocked", n.desc)[1])


def tabs(d: Device) -> int:
    n = d.find(" open tabs", exact=False)
    assert n, d.labels()
    return int(n.desc.split()[0])


def shown_host(d: Device, host: str, timeout: float = 15) -> bool:
    """The address bar names this site."""
    return d.find(host, timeout=timeout) is not None


# ---- it is a browser ------------------------------------------------------------------------------

def test_page_loads_and_fills_the_screen(phone, web):
    visit(phone, "news.test/", "first", "window.app === 'ran' && document.readyState === 'complete'")
    assert shown_host(phone, "news.test")
    time.sleep(1)
    phone.shot("03-page")
    page = next(n for n in phone.nodes() if n.cls == "android.webkit.WebView")
    bar = phone.find("Reload")
    assert page.box[3] <= bar.box[1] + 4, "the bar sits under the page, not on top of it"
    width, height = map(int, re.search(r"(\d+)x(\d+)", sh("wm size"))[0].split("x"))
    assert (page.box[3] - page.box[1]) / height > 0.82, page.box


def test_the_bar_steps_aside_while_reading(phone, web):
    visit(phone, "news.test/", "read")
    def page():
        return next(n for n in phone.nodes() if n.cls == "android.webkit.WebView").box
    before = page()
    for _ in range(2):
        sh("input swipe 540 1700 540 700 300")
        time.sleep(0.8)
    assert page()[3] > before[3] + 60, "scrolling down gives the page the whole screen"
    phone.shot("03-reading")
    sh("input swipe 540 900 540 1700 300")
    time.sleep(1)
    assert page()[3] == before[3] and phone.find("Menu", timeout=3), "and scrolling up brings the bar back"


def test_ads_never_leave_the_phone(phone, web):
    page = visit(phone, "news.test/", "ads", "window.app === 'ran' && document.readyState === 'complete'")
    time.sleep(1.5)
    assert web.reached(ADS) == []
    assert not phone.js("!!window.adNetworkRan", page)
    assert phone.js("getComputedStyle(document.getElementById('slot')).display", page) == "none"
    assert phone.js("getComputedStyle(document.getElementById('adframe')).display", page) == "none"
    assert shields(phone) >= 6
    agent = web.headers["news.test/"]["user-agent"]
    assert "wv" not in agent and "Version/4.0" not in agent and "Mobile" in agent
    assert web.headers["news.test/"]["sec-gpc"] == "1"
    phone.tap("Shields on,", exact=False)
    assert phone.find("stopped on this page", timeout=5)
    time.sleep(0.8)
    phone.shot("04-shields")
    phone.back()


def test_shields_can_be_switched_off_for_one_site(phone, web):
    visit(phone, "news.test/two", "switch")
    phone.tap("Shields on,", exact=False)
    switch(phone)
    assert phone.find("Shields are off for", exact=False, timeout=5), phone.labels()
    phone.back()
    visit(phone, "news.test/", "off", "!!window.adNetworkRan")
    assert web.reached(ADS)
    phone.tap("Shields off")
    switch(phone)
    phone.back()
    assert phone.find("Shields on,", exact=False, timeout=8)


def test_typing_an_address_and_a_search(phone, web):
    phone.tap("Search or type a URL")
    time.sleep(1.5)
    phone.shot("05-typing-empty")
    phone.type("news.test/two")
    time.sleep(1)
    phone.shot("05-typing")
    sh("input keyevent KEYCODE_ENTER")
    phone.until("document.title === 'Second story'", "news.test/two")
    # Typing the start of a visited name completes it.
    sh(f"am start -W -a {PKG}.NEW_TAB -n {PKG}/.ui.MainActivity")
    phone.tap("Search or type a URL")
    time.sleep(0.8)
    phone.type("new")
    time.sleep(1.2)
    phone.shot("05-completing")
    sh("input keyevent KEYCODE_ENTER")
    assert shown_host(phone, "news.test")


def test_back_and_links_in_new_tabs(phone, web):
    page = visit(phone, "news.test/", "links")
    before = tabs(phone)
    phone.tap_in_page("#next", page)
    phone.until("document.title === 'Second story'", "news.test/two")
    time.sleep(1)
    assert shields(phone) == 0, "a page without ads starts from zero"
    phone.back()
    phone.until("document.title.startsWith('Morning')", page)
    phone.tap_in_page("#other", page)
    phone.until("document.title === 'Other site'", "other.test")
    assert tabs(phone) == before + 1
    phone.back()  # its first page: the tab closes and the one that opened it is back
    assert shown_host(phone, "news.test")
    assert tabs(phone) == before


def test_a_link_from_another_app_returns_there(phone, web):
    sh("input keyevent KEYCODE_HOME")
    visit(phone, "other.test/page", "fromapp")
    phone.back()
    time.sleep(1.5)
    top = sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'", check=False)
    assert PKG not in top, top


# ---- hostile pages ------------------------------------------------------------------------------------

def test_pop_unders_and_click_layers(phone, web):
    page = visit(phone, "movies.test/", "pop")
    before = tabs(phone)
    phone.tap_in_page("#play", page)
    time.sleep(2.5)
    phone.shot("06-popup-blocked")
    assert tabs(phone) == before, "no tab opened"
    assert web.reached(r"landing\.test|spin\.test") == []
    assert phone.js("getComputedStyle(document.getElementById('layer')).display", page) == "none"
    phone.tap_in_page("#play", page)
    phone.until("document.title === 'playing'", page)


def test_a_page_cant_send_the_tab_to_an_advertiser(phone, web):
    page = visit(phone, "movies.test/", "wander")
    phone.tap_in_page("#play", page)
    time.sleep(4)
    assert web.reached(r"spin\.test") == []
    assert shown_host(phone, "movies.test")


def test_a_pasted_pop_under_loader_never_runs(phone, web):
    page = visit(phone, "pasted.test/", "pasted", "window.after")
    assert phone.js("window.loader === undefined", page), "the loader's code ran"
    assert shields(phone) == 1
    phone.until("window.heard === 'hello'", page)  # a frame made of a data: address is still a frame


def test_ad_blocker_checks_are_passed(phone, web):
    page = visit(phone, "wall.test/", "wall", "document.title === 'checked'")
    assert phone.js("window.seen", page) == {"failed": 0, "loader": True, "ima": True, "gpt": True}
    assert phone.js("!document.getElementById('wall')", page)
    assert web.reached(ADS) == []


def test_sign_in_windows_still_open(phone, web):
    page = visit(phone, "login.test/", "login")
    before = tabs(phone)
    phone.tap_in_page("#go", page)
    phone.until("document.title === 'Google sign-in'", "accounts.google.com")
    assert tabs(phone) == before + 1


def test_confirm_dialogs(phone, web):
    page = visit(phone, "ask.test/", "ask")
    phone.tap_in_page("#go", page)
    assert phone.find("ask.test says", timeout=8)
    phone.shot("07-dialog")
    phone.tap("OK")
    phone.until("document.title === 'said true'", page)


# ---- safe connections ------------------------------------------------------------------------------------

def test_a_bad_certificate_stops_the_page(phone, web):
    phone.open_url("https://badcert.test/")
    assert phone.find("This connection isn't safe", timeout=15), phone.labels()
    phone.shot("08-bad-certificate")
    assert web.reached(r"badcert\.test/$") == []
    phone.tap("Details")
    phone.tap("Open badcert.test anyway")
    phone.until("document.title === 'Bad cert'", "badcert.test")


def test_a_bad_certificate_inside_a_page_only_costs_that_part(phone, web):
    """1.0 put "Connection blocked" over the whole page for this."""
    sh(f"am force-stop {PKG}")  # forget the exception made above
    visit(phone, "mixed.test/", "mixed", "document.querySelector('h1').innerText === 'Fine page'")
    time.sleep(2)
    assert phone.find("This connection isn't safe", timeout=1) is None
    assert shown_host(phone, "mixed.test")
    phone.shot("09-bad-part")


def test_http_only_sites_ask_first(phone, web):
    phone.open_url("http://plain.test/")
    assert phone.find("plain.test has no secure version", timeout=25), phone.labels()
    phone.shot("10-http-only")
    phone.tap("Open anyway")
    phone.until("document.title === 'Plain'", "plain.test")
    assert phone.find("Not secure", timeout=5)


# ---- things a browser has ---------------------------------------------------------------------------------

def test_full_screen_video(phone, web):
    page = visit(phone, "video.test/", "video")
    phone.tap_in_page("#go", page)
    phone.until("!!document.fullscreenElement", page)
    if phone.find("Got it", timeout=4):  # Android explains full screen once per app
        phone.tap("Got it")
    time.sleep(1)
    assert phone.find("Menu", timeout=1) is None, "nothing over the video"
    phone.shot("11-full-screen")
    phone.back()
    phone.until("!document.fullscreenElement", page)
    assert phone.find("Menu", timeout=5) and shown_host(phone, "video.test")


def test_downloads(phone, web):
    page = visit(phone, "news.test/", "file")
    phone.tap_in_page("#file", page)
    assert phone.find("Download this file?", timeout=10), phone.labels()
    assert phone.find("report.pdf", timeout=1)
    phone.shot("11-download")
    phone.back()
    # The same file behind a link that opens a new tab leaves no empty tab behind.
    before = tabs(phone)
    phone.tap_in_page("#filetab", page)
    assert phone.find("Download this file?", timeout=10), phone.labels()
    phone.back()
    assert shown_host(phone, "news.test") and tabs(phone) == before


def test_a_server_that_asks_for_a_password(phone, web):
    phone.open_url("https://router.test/?login")
    assert phone.find("Sign in to router.test", timeout=15), phone.labels()
    for text in ("admin", "wrong"):
        phone.type(text)
        sh("input keyevent KEYCODE_ENTER")
    time.sleep(1.5)
    assert phone.find("Sign in to router.test", timeout=10), "a wrong password gets another chance"
    phone.type("admin")
    sh("input keyevent KEYCODE_ENTER")
    phone.type("letmein")
    phone.shot("07-sign-in")
    sh("input keyevent KEYCODE_ENTER")
    phone.until("document.title === 'Router'", "?login")


def test_copy_protected_video_asks_first(phone, web):
    page = visit(phone, "film.test/", "film")
    if not phone.find("film.test wants to play", exact=False, timeout=6):
        pytest.skip(f"no copy protection on this emulator: {phone.js('document.title', page)}")
    assert phone.js("document.title", page) == "waiting"
    phone.tap("Allow")
    phone.until("document.title === 'allowed'", page)


def test_tab_grid_with_previews(phone, web):
    for address, mark in (("news.test/", "g1"), ("other.test/page", "g2"), ("news.test/two", "g3")):
        visit(phone, address, mark)
        time.sleep(1)
        phone.tap(" open tabs", exact=False)
        time.sleep(1)
        phone.tap("Done")
    phone.tap(" open tabs", exact=False)
    assert phone.find("Second story", timeout=8), phone.labels()
    time.sleep(1)
    phone.shot("12-tabs")
    phone.tap("Done")
    before = tabs(phone)
    phone.tap(" open tabs", exact=False)
    phone.tap("Close Second story")
    phone.tap("Undo", timeout=5)  # brings it back and opens it
    phone.shot("12-tabs-undo")
    phone.tap("Done")
    assert tabs(phone) == before
    phone.tap(" open tabs", exact=False)
    phone.tap("Close Second story")
    phone.tap("Done")
    assert tabs(phone) == before - 1


def test_menu_history_and_settings(phone, web):
    visit(phone, "other.test/page", "menu")
    phone.tap("Menu")
    assert phone.find("New private tab", timeout=8)
    time.sleep(0.8)
    phone.shot("13-menu")
    phone.tap("History")
    assert phone.find("Other site", timeout=8), phone.labels()
    time.sleep(0.6)
    phone.shot("14-history")
    phone.back()
    phone.tap("Menu")
    phone.tap("Settings")
    assert phone.find("Search engine", timeout=8)
    time.sleep(0.6)
    phone.shot("15-settings")
    phone.back()
    assert shown_host(phone, "other.test"), "back leads to the page, not out of the app"


def test_find_in_page(phone, web):
    visit(phone, "news.test/two", "find")
    phone.tap("Menu")
    phone.tap("Find")
    time.sleep(1)
    phone.type("lazy")
    assert phone.find("1/12", timeout=8), phone.labels()
    phone.shot("16-find")
    phone.tap("Close find")


def private_visit(d: Device, address: str, mark: str) -> str:
    sh(f"am start -W -a {PKG}.NEW_PRIVATE_TAB -n {PKG}/.ui.MainActivity")
    assert d.find("Private tab", timeout=8)
    d.tap("Search or type a URL")
    time.sleep(1)
    d.type(f"{address}?{mark}")
    sh("input keyevent KEYCODE_ENTER")
    d.until(f"location.search === '?{mark}' && document.readyState === 'complete'", f"?{mark}")
    return f"?{mark}"


def test_private_tabs_leave_nothing(phone, web):
    stored = "document.cookie + (localStorage.getItem('who') || '')"
    page = visit(phone, "store.test/", "normal")
    phone.js("document.cookie = 'who=normal; max-age=9999'; localStorage.setItem('who', 'normal')", page)
    hidden = private_visit(phone, "store.test/", "hidden")
    assert phone.js(stored, hidden) == "", "a private tab doesn't see the normal session"
    phone.js("document.cookie = 'who=secret; max-age=9999'; localStorage.setItem('who', 'secret')", hidden)
    assert phone.js(stored, page) == "who=normalnormal"
    # Clearing the site clears it for the session this tab belongs to, and only there.
    phone.tap("Shields on,", exact=False)
    phone.tap("Clear cookies and data for this site")
    phone.back()
    phone.until("document.cookie === ''", hidden)
    assert phone.js(stored, page) == "who=normalnormal"
    phone.js("document.cookie = 'who=secret; max-age=9999'; localStorage.setItem('who', 'secret')", hidden)
    phone.tap(" open tabs", exact=False)
    time.sleep(1)
    phone.tap("Close all")
    time.sleep(2)
    phone.tap("Done")
    phone.tap("Menu")
    phone.tap("History")
    time.sleep(1)
    assert not [n for n in phone.nodes() if "?hidden" in n.text], "nothing private in history"
    phone.back()
    again = private_visit(phone, "store.test/", "again")
    assert phone.js(stored, again) == "", "the next private tab starts with nothing"
    phone.tap(" open tabs", exact=False)
    time.sleep(1)
    phone.tap("Close all")
    time.sleep(1)
    phone.tap("Done")


def test_turning_the_phone_keeps_the_page(phone, web):
    page = visit(phone, "news.test/two", "turn")
    phone.js("window.mark = 7", page)
    sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
    time.sleep(2.5)
    phone.shot("17-landscape")
    kept = phone.js("window.mark", page)
    sh("settings put system user_rotation 0")
    time.sleep(2)
    assert kept == 7


def test_tabs_come_back_after_the_app_was_killed(phone, web):
    page = visit(phone, "other.test/page", "killed")
    sh("input keyevent KEYCODE_HOME")
    time.sleep(2)
    phone.stop()
    phone.launch()
    phone.until("document.title === 'Other site'", page)
    assert shown_host(phone, "other.test")


def test_dark_mode(phone, web):
    sh("cmd uimode night yes")
    time.sleep(3)
    phone.shot("18-new-tab-dark")
    visit(phone, "news.test/", "dark", "matchMedia('(prefers-color-scheme: dark)').matches")
    phone.shot("19-page-dark")
    sh("cmd uimode night no")
    time.sleep(2)


# ---- the rest of the phone ---------------------------------------------------------------------------------

def test_blocking_in_other_apps(phone, web):
    sh(f"appops set {PKG} ACTIVATE_VPN allow")
    phone.tap("Menu")
    phone.tap("Protect other apps")
    assert phone.find("Only this browser is protected", timeout=8)
    phone.shot("20-protection-off")
    switch(phone)
    if phone.find("Allow", timeout=4):  # notifications, asked for once
        phone.tap("Allow")
    assert phone.find("Ads and trackers are blocked in every app", timeout=30), phone.labels()
    time.sleep(2)
    # The shell is just another app: a tracker's name leads nowhere, an ordinary one still works.
    blocked = sh("ping -c1 -W3 googleads.g.doubleclick.net", check=False)
    allowed = sh("ping -c1 -W3 example.com", check=False)
    phone.shot("21-protection-on")
    phone.tap("Activity")
    seen = phone.find("googleads.g.doubleclick.net", timeout=8)
    phone.shot("22-activity")
    phone.back()
    switch(phone)
    assert phone.find("Only this browser is protected", timeout=15)
    phone.back()
    assert "PING googleads" not in blocked or "(0.0.0.0)" in blocked or "127.0.0.1" in blocked, blocked
    assert "PING example.com" in allowed, allowed
    assert seen


# ---- numbers -------------------------------------------------------------------------------------------------

def test_start_up_and_memory(phone, web, capsys):
    times = []
    for _ in range(6):
        phone.stop()
        time.sleep(1.5)
        times.append(int(re.search(r"TotalTime: (\d+)", phone.launch())[1]))
        time.sleep(1.5)
    mem = sh(f"dumpsys meminfo {PKG}")
    log = adb("logcat", "-d", "-s", "NullRoute:I")
    with capsys.disabled():
        print(f"\ncold start ms: {times} median {statistics.median(times)}")
        print("memory:", re.search(r"TOTAL PSS:\s+\d+", mem)[0])
        # Two things that depend on the WebView a phone has, for the record rather than as a verdict.
        part = web.headers.get("news.test/app.js", {})
        print("webview:", re.search(r"Current WebView package.*", sh("dumpsys webviewupdate"))[0])
        print("privacy signal on every request:", "sec-gpc" in part, "| app named in requests:", part.get("x-requested-with"))
        print("\n".join(log.strip().splitlines()[-6:]))
    crash = adb("logcat", "-d", "-b", "crash")
    assert PKG not in crash, crash[-3000:]
