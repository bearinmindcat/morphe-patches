#!/bin/bash
# Inside the emulator runner: each patched Maps in emulator-apks/ in turn --
#   renamed  this bundle with only bearinmind's package name change (installs beside the emulator's own Maps)
#   both     both bundles in one run
#   seq      this bundle on bearinmind's finished APK
#   mount    this bundle alone as a root "mount" install over Google's own Maps (Google's signature, stock manifest)
set -u
adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist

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

exit 0
