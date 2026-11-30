#!/bin/bash
# Inside the emulator runner: each patched Maps in emulator-apks/ in turn (this bundle with only bearinmind's
# package name change, then both bundles).
set -u
adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist
for v in renamed both; do
    apk="emulator-apks/$v.apk"
    [ -f "$apk" ] || { echo "no $apk"; continue; }
    echo "===== $v ====="
    bash tests/emulator.sh "$apk" "emulator-results/$v" || echo "emulator run $v ended with $?"
done
exit 0
