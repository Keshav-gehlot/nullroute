#!/usr/bin/env bash
# What the emulator job runs: the full suite on the debug build, a short one on the release build, then
# pictures of a few real sites. Every step has a time limit: an emulator that dies must not hold up the job.
cd "$(dirname "$0")" || exit 1
apk=../app/build/outputs/apk
out=../../out
mkdir -p $out
export SHOTS=$out NULLROUTE_APK=$apk/debug/app-debug.apk NULLROUTE_RELEASE_APK=$apk/release/app-release.apk
ls -l $apk/*/*.apk > $out/sizes.txt
timeout 25m python3 -u -m pytest -v --tb=short test_browser.py 2>&1 | tee $out/out.log; debug=${PIPESTATUS[0]}
timeout 60 adb logcat -d -t 4000 > $out/logcat.txt
timeout 10m python3 -u -m pytest -v --tb=short test_release.py 2>&1 | tee $out/release.log; release=${PIPESTATUS[0]}
timeout 60 adb logcat -d -t 2000 > $out/logcat-release.txt
timeout 5m python3 -u real_sites.py 2>&1 | tee $out/real.log || true
echo "debug suite: $debug, release suite: $release"
exit $((debug + release))
