#!/bin/bash
# Inside the emulator runner: each patched Maps in emulator-apks/ in turn (this bundle with only bearinmind's
# package name change, then both bundles).
set -u
adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist
# The emulator's own Maps, years older than the APKMs: patched after this run, to see the hooks in another version.
mkdir -p emulator-apks/system-maps
ver=$(adb shell dumpsys package com.google.android.apps.maps | tr -d '\r' | grep -m1 -o 'versionName=[^ ]*' | cut -d= -f2)
paths=$(adb shell pm path com.google.android.apps.maps | tr -d '\r' | sed 's/^package://')
if [ -n "$paths" ]; then
    rm -rf /tmp/system-maps && mkdir -p /tmp/system-maps
    for p in $paths; do adb pull "$p" /tmp/system-maps/ > /dev/null 2>&1; done
    n=$(ls /tmp/system-maps/*.apk 2>/dev/null | wc -l)
    if [ "$n" = 1 ]; then
        mv /tmp/system-maps/*.apk "emulator-apks/system-maps/maps-$ver.apk"
    elif [ "$n" -gt 1 ]; then
        (cd /tmp/system-maps && zip -q "$OLDPWD/emulator-apks/system-maps/maps-$ver.apkm" ./*.apk)
    fi
    echo "the emulator's own Maps $ver: $paths"
    ls -la emulator-apks/system-maps
fi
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
