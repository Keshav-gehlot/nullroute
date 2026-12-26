"""A quick look at the minified release build, after test_browser.py has gone through the debug one:
shrinking can only break things there, and only its speed is worth quoting."""
from __future__ import annotations

import os
import re
import statistics
import time
from pathlib import Path

import pytest

from device import PKG, Device, adb, sh
from fakeweb import AD_HOSTS, Site

ADS = "|".join(re.escape(h) for h in AD_HOSTS)


@pytest.fixture(scope="module")
def web(tmp_path_factory):
    return Site(tmp_path_factory.mktemp("tls"))


@pytest.fixture(scope="module")
def phone(web):
    d = Device(Path(os.environ.get("SHOTS", "shots")))
    adb("uninstall", PKG, check=False)
    adb("install", "-g", os.environ["NULLROUTE_RELEASE_APK"], timeout=300)
    flags = d.shots / "webview-command-line"
    flags.write_text(web.webview_flags())
    adb("push", str(flags), "/data/local/tmp/webview-command-line")
    d.launch()
    d.tap("Start browsing", timeout=30)
    assert d.find("Search or type a URL", timeout=15), d.labels()
    return d


def test_blocks_like_the_debug_build(phone, web):
    phone.open_url("https://news.test/")
    deadline = time.time() + 30
    while "news.test/app.js" not in web.hits and time.time() < deadline:
        time.sleep(0.5)
    time.sleep(2)
    assert "news.test/app.js" in web.hits, web.hits
    assert web.reached(ADS) == []
    n = phone.find("Shields on,", exact=False)
    assert int(re.search(r"(\d+) blocked", n.desc)[1]) >= 6
    phone.shot("40-release")


def test_ad_blocker_checks_and_settings_work_when_minified(phone, web):
    phone.open_url("https://wall.test/")
    assert phone.find("The story", timeout=20), phone.labels()
    time.sleep(2)
    assert phone.find("Please disable your ad blocker", timeout=1) is None
    phone.tap("Menu")
    phone.tap("Settings")
    for page in ("Shields and privacy", "Filter lists", "Privacy and your data"):
        n = phone.find(page, timeout=3)
        if n is None:
            sh("input swipe 500 1800 500 700 250")
            time.sleep(0.5)
        phone.tap(page)
        time.sleep(1.5)
        phone.back()
    phone.back()


def test_speed(phone, web, capsys):
    sh(f"cmd package compile -m speed-profile -f {PKG}", timeout=240, check=False)  # what a phone does overnight
    times = []
    for _ in range(8):
        phone.stop()
        time.sleep(1.5)
        times.append(int(re.search(r"TotalTime: (\d+)", phone.launch())[1]))
        time.sleep(2)
    log = adb("logcat", "-d", "-s", "NullRoute:I")
    mem = sh(f"dumpsys meminfo {PKG}")
    with capsys.disabled():
        print(f"\nrelease cold start ms: {times} median {statistics.median(times)}")
        print("release memory:", re.search(r"TOTAL PSS:\s+\d+", mem)[0])
        print("\n".join(log.strip().splitlines()[-6:]))
    assert PKG not in adb("logcat", "-d", "-b", "crash")
