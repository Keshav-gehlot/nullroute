#!/usr/bin/env bash
# What the emulator job runs: the full suite on the debug build, then a short one on the release build.
cd "$(dirname "$0")" || exit 1
apk=../app/build/outputs/apk
mkdir -p ../../out
export SHOTS=../../out NULLROUTE_APK=$apk/debug/app-debug.apk NULLROUTE_RELEASE_APK=$apk/release/app-release.apk
ls -l $apk/*/*.apk > ../../out/sizes.txt
python3 -m pytest -v --tb=short test_browser.py 2>&1 | tee ../../out/out.log | grep -E 'PASSED|FAILED|ERROR'; debug=${PIPESTATUS[0]}
adb logcat -d -t 4000 > ../../out/logcat.txt
python3 -m pytest -v --tb=short test_release.py 2>&1 | tee ../../out/release.log | tail -30; release=${PIPESTATUS[0]}
adb logcat -d -t 2000 > ../../out/logcat-release.txt
exit $((debug + release))
