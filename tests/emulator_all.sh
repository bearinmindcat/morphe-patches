#!/bin/bash
# Inside the emulator runner: each patched Maps in emulator-apks/ in turn --
#   renamed  this bundle with only bearinmind's package name change (installs beside the emulator's own Maps)
#   both     both bundles in one run
#   seq      this bundle on bearinmind's finished APK
#   mount    this bundle alone as a root "mount" install over Google's own Maps (Google's signature, stock manifest)
#   old      this bundle alone on the emulator's own Maps, years older: most hooks are not found there, and Maps and
#            Blitzer.de must run all the same, with the settings' Diagnose saying what is missing
set -u
adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist

# The emulator's own Maps, patched right away (Morphe's CLI and this bundle are in tools/ and bundle/).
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
cli=$(ls tools/*-all.jar 2>/dev/null | head -1)
mpp=$(ls bundle/*.mpp 2>/dev/null | head -1)
if [ -n "$cli" ] && [ -n "$mpp" ] && ls emulator-apks/system-maps/* > /dev/null 2>&1; then
    CLI_JAR="$cli" OURS_MPP="$mpp" THEIRS_MPP="" APKM_DIR=emulator-apks/system-maps OUT_DIR=other-version bash tests/patch_test.sh
    old=$(ls other-version/*/ours.apk 2>/dev/null | head -1)
    [ -n "$old" ] && mv "$old" emulator-apks/old.apk
fi

for v in renamed both seq; do
    apk="emulator-apks/$v.apk"
    [ -f "$apk" ] || { echo "no $apk"; continue; }
    echo "===== $v ====="
    bash tests/emulator.sh "$apk" "emulator-results/$v" || echo "emulator run $v ended with $?"
done

# As a root "mount" install of this bundle alone: Google's own Maps installed with its signature, the patched APK
# mounted over it (the stock manifest: started by the start hook, settings in the host screen). It takes the
# emulator's own Maps out of the system image first.
apkm=$(ls emulator-apks/*.apkm 2>/dev/null | head -1)
if [ -f emulator-apks/ours.apk ] && [ -n "$apkm" ]; then
    echo "===== mount ====="
    MOUNT_APKM="$apkm" bash tests/emulator.sh emulator-apks/ours.apk emulator-results/mount || echo "emulator run mount ended with $?"
fi

# The old version, as an ordinary install: once the emulator's own Maps is out of the system image, after a reboot
# (no mounts left) and without the mount run's Maps.
if [ -f emulator-apks/old.apk ]; then
    echo "===== old ====="
    adb reboot
    adb wait-for-device
    until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
    sleep 10
    adb uninstall com.google.android.apps.maps > /dev/null 2>&1
    if adb shell pm list packages | tr -d '\r' | grep -qx "package:com.google.android.apps.maps"; then
        mkdir -p emulator-results/old
        echo "setup failed: the emulator's own Maps is still in the system image" | tee emulator-results/old/setup-failed.txt
    else
        bash tests/emulator.sh emulator-apks/old.apk emulator-results/old || echo "emulator run old ended with $?"
    fi
fi
exit 0
