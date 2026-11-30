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
# Last, as a root "mount" install of this bundle alone (Google's signature: Google's servers answer, so the map,
# routes and navigation work there; the stock manifest: started by the start hook, settings in the host screen).
apkm=$(ls emulator-apks/*.apkm 2>/dev/null | head -1)
if [ -f emulator-apks/ours.apk ] && [ -n "$apkm" ]; then
    echo "===== mount ====="
    MOUNT_APKM="$apkm" bash tests/emulator.sh emulator-apks/ours.apk emulator-results/mount || echo "emulator run mount ended with $?"
fi
exit 0
