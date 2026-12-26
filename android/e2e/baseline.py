"""One-off: walk the app as it is now and photograph each screen."""
import sys
import time
from pathlib import Path

from device import PKG, Device, adb, sh

d = Device(Path(sys.argv[1]))
adb("install", "-r", "-g", sys.argv[2], timeout=300)
print(d.launch())
time.sleep(4)
d.shot("00-first")
for i in range(8):
    print(i, d.labels()[:40])
    if d.find("Browse", timeout=1):
        break
    if not d.find("Finish & Open App", timeout=0.5):
        for _ in range(6):
            sh("input swipe 500 1700 500 500 120")
        time.sleep(0.6)
        for n in d.nodes():
            if n.cls.endswith("CheckBox") and not n.checked:
                d.tap_at(*n.center)
    d.shot(f"01-onboarding-{i}")
    b = d.find("Continue", timeout=1) or d.find("Finish & Open App", timeout=1)
    if b:
        d.tap_at(*b.center)
    time.sleep(1)
for tab in ("Protection", "Browse", "Activity", "Settings"):
    try:
        d.tap(tab)
        time.sleep(2)
        d.shot("10-" + tab.lower())
    except AssertionError as e:
        print(e)
for i in (2, 3, 4):
    sh("input swipe 500 1700 500 400 200")
    time.sleep(1)
    d.shot(f"11-settings-{i}")
d.tap("Browse")
time.sleep(1)
print(sh(f"dumpsys meminfo {PKG} | head -45"))
print(sh("dumpsys webviewupdate | head -20", check=False))
sh("cmd uimode night yes")
time.sleep(2)
d.shot("20-browse-dark")
d.tap("Protection")
time.sleep(1.5)
d.shot("20-protection-dark")
sh("cmd uimode night no")
for _ in range(6):
    d.stop()
    time.sleep(1.5)
    print(d.launch().strip().splitlines()[-3:])
