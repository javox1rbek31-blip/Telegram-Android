#!/bin/bash
# Emulator check: installs over the old build, then opens the app several times and fails on a
# Java crash, a native crash or a freeze (ANR) of the app.
set -u
PKG=org.telegram.messenger.beta
adb install /tmp/old.apk >/dev/null
adb install -r /tmp/app.apk || { echo "::error::the new APK does not install over the old one"; exit 1; }
# first start: let the app set itself up and the emulator settle before counting anything
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 45
adb logcat -c
for i in 1 2 3 4 5; do
  adb shell am force-stop $PKG
  sleep 2
  adb shell am start -W -n $PKG/org.telegram.ui.LaunchActivity >/dev/null || true
  sleep 20
  adb shell input swipe 500 1500 500 500 300; sleep 2; adb shell input swipe 500 500 500 1500 300; sleep 3
  if adb shell pidof $PKG >/dev/null; then echo "::notice::start $i: app still running"; else echo "::warning::start $i: app process gone"; fi
done
adb logcat -d > /tmp/logcat.txt
adb shell dumpsys activity exit-info $PKG > /tmp/exitinfo.txt 2>/dev/null || true
fail=0
if grep -A2 "FATAL EXCEPTION" /tmp/logcat.txt | grep -q "Process: $PKG"; then
  fail=1; grep -A14 "FATAL EXCEPTION" /tmp/logcat.txt | sed 's/^/::error::/' | head -40
fi
if grep -E "Fatal signal [0-9]+" /tmp/logcat.txt | grep -q "messenger"; then  # the process name is cut short in this line
  fail=1; grep -E "Fatal signal|Abort message|#0[0-9] pc" /tmp/logcat.txt | sed 's/^/::error::/' | head -30
fi
if grep -q "ANR in $PKG" /tmp/logcat.txt; then
  fail=1; grep -A6 "ANR in $PKG" /tmp/logcat.txt | sed 's/^/::error::/' | head -20
fi
grep -E "reason=|description=" /tmp/exitinfo.txt | head -12 | sed 's/^/::notice::exit /' || true
[ $fail -eq 0 ] && echo "::notice::5 starts with no crash or freeze"
exit $fail
