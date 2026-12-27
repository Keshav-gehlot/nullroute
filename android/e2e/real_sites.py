"""Opens a few well-known sites and takes their picture, for a person to look at. Not a test: what a
site serves changes by the hour, and nobody's build should fail because of it."""
import os
import sys
import time
from pathlib import Path

from device import PKG, Device, adb, sh

SITES = ["https://en.wikipedia.org/wiki/Black_hole_(networking)", "https://www.theguardian.com/international", "https://m.youtube.com/"]

phone = Device(Path(os.environ.get("SHOTS", "shots")))
sh("rm -f /data/local/tmp/webview-command-line", check=False)  # back to the real internet
adb("uninstall", PKG, check=False)
adb("install", "-g", os.environ["NULLROUTE_RELEASE_APK"], timeout=300)
phone.launch()
phone.tap("Start browsing", timeout=30)
phone.find("Search or type a URL", timeout=15)
phone.shot("29-start")
for i, url in enumerate(sys.argv[1:] or SITES):
    phone.open_url(url)
    time.sleep(14)
    n = phone.find("Shields on,", exact=False, timeout=5)
    phone.shot(f"30-real-{i}")
    print(url, n.desc if n else phone.labels()[:12], flush=True)
phone.tap("Shields on,", exact=False)
time.sleep(1.5)
phone.shot("31-real-shields")
phone.back()
phone.open_url(SITES[0])
time.sleep(5)
phone.tap("open tabs", exact=False)
time.sleep(1.5)
phone.shot("32-real-tabs")
crash = adb("logcat", "-d", "-b", "crash", timeout=30)
# Only ours: the tool that reads the screen crashes on its own way out now and then.
print("crashes of the app:", crash[-3000:] if PKG in crash else "none", flush=True)
