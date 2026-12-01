#!/bin/bash
# Runs a patched Maps on the emulator and records what happens, for tests/check_emulator.py:
# installs it with every permission, puts the phone in Duisburg, opens the map there, moves a little, opens
# Blitzer.de's settings and their Diagnose page, starts navigation and drives a few hundred metres -- with
# screenshots, UI dumps and the log of each step in OUT.
#
#   tests/emulator.sh <patched apk> <out dir>
set -uo pipefail
APK=$1
OUT=$2
mkdir -p "$OUT"
# The package the APK installs as: com.google.android.apps.maps, or what a package name change made of it.
AAPT2=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
PKG=$("$AAPT2" dump packagename "$APK" 2>/dev/null | tr -d '\r' | tail -1)
[ -n "$PKG" ] || PKG=com.google.android.apps.maps
echo "package: $PKG" | tee "$OUT/package-name.txt"
step() { echo "[$(date +%T)] $*"; adb shell log -t BlitzerTest "\"STEP $*\"" 2>/dev/null; }
raw_dump() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/$1.xml" > /dev/null 2>&1
}
# Taps "Wait" on a system "... isn't responding" dialog while one is up (the emulator's own apps, starved while Maps
# runs under ARM translation, are not what is tested).
unblock() {
    for _ in 1 2 3; do
        raw_dump unblock
        grep -qE "isn&apos;t responding|isn't responding|reagiert nicht" "$OUT/unblock.xml" 2>/dev/null || return 0
        python3 - "$OUT/unblock.xml" <<'EOF2' | { read -r x y && [ -n "$x" ] && adb shell input tap "$x" "$y"; }
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node [^>]*>', xml):
    node = m.group(0)
    if re.search(r' text="(Wait|Warten)"', node):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
EOF2
        sleep 2
    done
}
shot() { unblock; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
dump() { unblock; raw_dump "$1"; }
fix() { adb emu geo fix "$2" "$1" > /dev/null 2>&1; }   # lat lng (geo fix takes longitude first)
# Taps the element whose text is $1, else the first whose text contains it (from a fresh UI dump); false when none.
tap_text() {
    dump tap
    python3 - "$OUT/tap.xml" "$1" <<'EOF' | { read -r x y && [ -n "$x" ] && adb shell input tap "$x" "$y"; }
import html, re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
nodes = []
for m in re.finditer(r'<node [^>]*>', xml):
    node = m.group(0)
    t = re.search(r' text="([^"]*)"', node)
    d = re.search(r' content-desc="([^"]*)"', node)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if b:
        nodes.append((html.unescape(t.group(1)) if t else '', html.unescape(d.group(1)) if d else '', b))
want = sys.argv[2]
hit = next((n for n in nodes if want in (n[0], n[1])), None) or next((n for n in nodes if want in n[0] or want in n[1]), None)
if hit:
    x1, y1, x2, y2 = map(int, hit[2].groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
EOF
}
# What Maps shows about a route, from the UI dump $1: guidance (navigation runs), route (a route came: its time and
# Start, Preview or Steps), no-location (Maps asks where to start: it has no location of its own), no-route (the route
# screen, without a time for any travel mode), cannot (Maps says it cannot get an answer or a route), "tap <label>" (a
# notice to tap away first) or unknown.
route_state() {
    python3 - "$OUT/$1.xml" "${2:-}" <<'EOF'
import html, re, sys
try:
    xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
except OSError:
    xml = ''
texts = [html.unescape(t) for t in re.findall(r' (?:text|content-desc)="([^"]+)"', xml)]
joined = '\n'.join(texts)
timed = re.search(r'\b\d+\s*(min|Min\.?|hr|Std\.?)(\b|$)', joined)
guiding = re.search(r'(Close|Exit|End) navigation|Navigation beenden|^(Exit|Beenden|Re-center|Zentrieren)$', joined, re.M)
preview = any(t in ('Start', 'Starten', 'Preview', 'Vorschau', 'Steps', 'Schritte') for t in texts)
if timed and guiding:
    print('guidance')
elif timed and preview:
    print('tap Start' if sys.argv[2] == 'guide' and 'Start' in texts else
          ('tap Starten' if sys.argv[2] == 'guide' and 'Starten' in texts else 'route'))
elif any(t in ('Choose start location', 'Startpunkt wählen', 'Startort auswählen') for t in texts):
    print('no-location')
elif any(re.match(r'(Driving|Transit|Walking|Bicycling) mode:\s*$', t) for t in texts):
    print('no-route')
elif re.search(r"connect to Maps|keine Verbindung|No route|Keine Route|find a route|calculate", joined, re.I):
    print('cannot')
else:
    for label in ('Dismiss', 'Schließen', 'Got it', 'Verstanden', 'OK', 'Continue', 'Weiter', 'Accept', 'Akzeptieren',
                  'Not now', 'Nicht jetzt', 'Skip', 'Überspringen', 'No thanks', 'Nein danke'):
        if label in texts:
            print('tap ' + label)
            break
    else:
        print('unknown')
EOF
}
# Waits up to $2 seconds for Maps to settle on a route screen, tapping notices away (and Start on a route, with $3 =
# guide), then keeps the state in $OUT/$1.txt, with the screen's texts, a screenshot and a UI dump.
settle() {
    local name=$1 until=$(( $(date +%s) + ${2:-150} )) mode=${3:-} state=unknown taps=0
    while [ "$(date +%s)" -lt "$until" ]; do
        dump "$name"
        state=$(route_state "$name" "$mode")
        case "$state" in
            "tap "*)
                [ $taps -lt 8 ] || { state=unknown; sleep 5; continue; }
                taps=$((taps + 1))
                echo "$name: tap ${state#tap }"
                tap_text "${state#tap }"
                state=unknown
                sleep 5 ;;
            guidance|cannot) break ;;
            route|no-location) [ "$mode" = guide ] && { sleep 5; continue; }; break ;;
            *) sleep 5 ;;
        esac
    done
    echo "$name: $state"
    { echo "$state"; python3 -c "import html,re,sys; print(' | '.join(html.unescape(t) for t in re.findall(r' (?:text|content-desc)=\"([^\"]+)\"', open(sys.argv[1], errors='replace').read())[:30]))" "$OUT/$name.xml" 2>/dev/null; } > "$OUT/$name.txt"
    shot "$name"
}
# Navigation from where the phone is (51.4836, 6.7860), as a car's navigation link starts it.
navigation() {
    adb shell am start -W -a android.intent.action.VIEW -d "google.navigation:q=51.4700,6.8350\&mode=d" \
        -n "$PKG/com.google.android.maps.MapsActivity" > "$OUT/$1-start.txt" 2>&1
    sleep 10
    settle "$1" 150 guide
}
# The phone moves a little around $1 $2, so that every location client has a fresh fix.
wander() {
    for i in $(seq 1 ${3:-8}); do
        fix "$(python3 -c "print($1 + $i * 0.00005)")" "$(python3 -c "print($2 + $i * 0.00008)")"
        sleep 2
    done
}

step "setup"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put secure location_mode 3
adb shell cmd location set-location-enabled true 2>/dev/null
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard 2>/dev/null
# The emulator's launcher is not needed (every screen is opened by intent) and goes unresponsive under load.
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher > /dev/null 2>&1
adb uninstall "$PKG" > /dev/null 2>&1

step "install"
if [ -n "${MOUNT_APKM:-}" ]; then
    # As Morphe Manager's root "mount" install: Google's own Maps of the same version is installed (keeping Google's
    # signature, so Google's servers answer, and the stock manifest, so none of our manifest entries exist), and the
    # patched APK is bind-mounted over its base.apk, for every zygote too, then compiled again.
    rm -rf /tmp/apkm && mkdir -p /tmp/apkm && unzip -q -o "$MOUNT_APKM" -d /tmp/apkm
    splits=(/tmp/apkm/base.apk /tmp/apkm/split_config.arm64_v8a.apk)
    for s in xxhdpi en de; do [ -f "/tmp/apkm/split_config.$s.apk" ] && splits+=("/tmp/apkm/split_config.$s.apk"); done
    boot() {
        adb wait-for-device
        until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
        adb root > /dev/null 2>&1
        sleep 3
        adb wait-for-device
        until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
    }
    boot
    # The emulator's own Maps is a system app signed with another key than Google's release: it goes first, from
    # the writable system image (-writable-system), so Google's APKM can be installed as on a phone.
    if adb shell pm list packages -s | tr -d '\r' | grep -qx "package:$PKG"; then
        sys=$(adb shell pm path "$PKG" | tr -d '\r' | head -1 | sed 's/package://')
        echo "system Maps: $sys" | tee "$OUT/remount.txt"
        adb shell avbctl disable-verification >> "$OUT/remount.txt" 2>&1
        adb remount >> "$OUT/remount.txt" 2>&1
        if grep -qiE "reboot|verity" "$OUT/remount.txt"; then
            adb reboot
            boot
            adb remount >> "$OUT/remount.txt" 2>&1
        fi
        adb shell rm -rf "$(dirname "$sys")" >> "$OUT/remount.txt" 2>&1
        adb reboot
        boot
        adb shell pm path "$PKG" >> "$OUT/remount.txt" 2>&1
        cat "$OUT/remount.txt"
    fi
    adb install-multiple -r -g "${splits[@]}" > "$OUT/install.txt" 2>&1
    stock=$(adb shell pm path "$PKG" | tr -d '\r' | grep '/base.apk' | head -1 | sed 's/package://')
    echo "stock base: $stock" | tee -a "$OUT/install.txt"
    if [ -z "$stock" ]; then
        echo "setup failed: Google's Maps could not be installed" | tee "$OUT/setup-failed.txt"
        cat "$OUT/install.txt"
        exit 0
    fi
    # A control first: Google's own Maps, unpatched, on this emulator -- does its map draw, does a route come, does
    # navigation start? The same steps then run on the patched Maps, so a difference is the patch's.
    step "stock control"
    adb logcat -c
    adb logcat -v threadtime > "$OUT/stock-logcat.txt" 2>&1 &
    STOCKLOG=$!
    fix 51.4800 6.7800
    adb shell am start -W -a android.intent.action.VIEW -d "geo:51.48,6.78?z=14" -n "$PKG/com.google.android.maps.MapsActivity" > /dev/null 2>&1
    sleep 35
    for label in "Accept" "Skip" "Got it" "OK" "Not now"; do tap_text "$label" && sleep 3; done
    wander 51.4800 6.7800
    shot 00-stock-map
    fix 51.4836 6.7860
    wander 51.4836 6.7860
    navigation 00-stock-navigation
    adb shell am force-stop "$PKG"
    kill $STOCKLOG 2>/dev/null
    adb push "$APK" /data/local/tmp/patched.apk > /dev/null
    adb shell "mkdir -p /data/adb/morphe && mv /data/local/tmp/patched.apk /data/adb/morphe/$PKG.apk && \
        chmod 644 /data/adb/morphe/$PKG.apk && chown system:system /data/adb/morphe/$PKG.apk && \
        chcon u:object_r:apk_data_file:s0 /data/adb/morphe/$PKG.apk && \
        mount -o bind /data/adb/morphe/$PKG.apk $stock && \
        for z in \$(pidof zygote zygote64); do nsenter -t \$z -m -- mount -o bind /data/adb/morphe/$PKG.apk $stock; done; \
        pm compile --reset $PKG > /dev/null 2>&1; am force-stop $PKG; echo mounted" >> "$OUT/install.txt" 2>&1
else
    adb install -r -g "$APK" > "$OUT/install.txt" 2>&1
fi
cat "$OUT/install.txt"
adb shell appops set "$PKG" android:mock_location allow 2>/dev/null
adb shell dumpsys package "$PKG" | grep -E "versionName|tro123n" > "$OUT/package.txt"

adb logcat -c
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT=$!

step "map"
fix 51.4800 6.7800
# Straight to Maps' own screen: an alias of it takes the same links, and would bring up a chooser.
MAPS="$PKG/com.google.android.maps.MapsActivity"
adb shell am start -W -a android.intent.action.VIEW -d "geo:51.48,6.78?z=14" -n "$MAPS" > "$OUT/start.txt" 2>&1
sleep 40
shot 01-map-start
dump 01-map-start
# Past a first-run screen, if Maps shows one (Accept, Skip, Got it, Not now ...).
for label in "Accept" "Akzeptieren" "Skip" "Überspringen" "Got it" "OK" "Not now" "Nicht jetzt" "Agree" "Zustimmen"; do
    tap_text "$label" && sleep 3
done
for i in $(seq 1 12); do
    fix "$(python3 -c "print(51.48 + $i * 0.0003)")" "$(python3 -c "print(6.78 + $i * 0.0005)")"
    sleep 2
done
sleep 20
shot 02-map
dump 02-map

step "zoom out"
adb shell input swipe 500 1200 500 1400 300 2>/dev/null
adb shell input keyevent KEYCODE_ZOOM_OUT 2>/dev/null
sleep 10
shot 03-map-moved

step "card long press"
tap_text "Blitzer.de" && sleep 2
shot 04-card-tap

# Blitzer.de's settings at page $1: our activity where the manifest declares it, else in the licences screen's place.
settings() {
    local extra=()
    [ -n "${1:-}" ] && extra=(--es io.github.tro123n.blitzer.page "$1")
    adb shell am start -W -n "$PKG/io.github.tro123n.blitzer.BlitzerSettings" "${extra[@]}" > "$OUT/settings-start.txt" 2>&1
    if grep -q "does not exist" "$OUT/settings-start.txt"; then
        adb shell am start -W -a io.github.tro123n.blitzer.SETTINGS \
            -n "$PKG/com.google.android.libraries.social.licenses.LicenseActivity" "${extra[@]}" >> "$OUT/settings-start.txt" 2>&1
    fi
}

step "settings"
settings
sleep 6
shot 05-settings
dump 05-settings
adb shell input swipe 500 1500 500 400 400
sleep 2
shot 06-settings-scrolled
dump 06-settings-scrolled
# The search over every setting: "Sperrung" finds the closure settings of their page.
settings
sleep 4
tap_text "Einstellung suchen" && sleep 1
adb shell input text Sperrung
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 1
shot 06-settings-search
dump 06-settings-search

step "diagnose"
settings blitzer_diag
sleep 5
shot 07-diagnose
dump 07-diagnose

step "settings toggle"
settings blitzer_map
sleep 4
tap_text "Neue Meldungen markieren" && sleep 2
tap_text "Neue Meldungen markieren" && sleep 2
shot 08-settings-map
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK

step "navigation"
fix 51.4836 6.7860
wander 51.4836 6.7860
navigation 09-navigation
step "drive"
for i in $(seq 1 30); do
    fix "$(python3 -c "print(51.4836 - $i * 0.0004)")" "$(python3 -c "print(6.7860 + $i * 0.0016)")"
    sleep 2
done
shot 10-driving
dump 10-driving
sleep 10

step "end"
adb shell am force-stop "$PKG"
sleep 2
kill "$LOGCAT" 2>/dev/null
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1

# With bearinmind's settings in this Maps: Blitzer.de's rows on its "Waze & external data source" page, and the switch
# that leaves Waze's alerts to Blitzer.de (bearinmind's Waze pins and chime off). The page is not exported: as root.
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
adb logcat -c
adb shell am start -W -n "$PKG/org.ungoogled.ui.CustomizationActivity" --es org.ungoogled.ui.page waze > /tmp/waze-page-start.txt 2>&1
cat /tmp/waze-page-start.txt
if ! grep -qiE "Error|does not exist|Exception" /tmp/waze-page-start.txt; then
    step "bearinmind's waze page"
    mv /tmp/waze-page-start.txt "$OUT/waze-page-start.txt"
    sleep 8
    shot 12-waze-page
    dump 12-waze-page
    tap_text "Waze-Meldungen nur über Blitzer.de" && sleep 8
    shot 13-waze-page-only
    dump 13-waze-page-only
    adb shell cat "/data/data/$PKG/shared_prefs/ungoogled_ui.xml" > "$OUT/their-prefs.xml" 2>&1
    adb shell cat "/data/data/$PKG/shared_prefs/blitzer_de.xml" > "$OUT/our-prefs.xml" 2>&1
    adb logcat -d -v threadtime > "$OUT/waze-page-logcat.txt" 2>&1
    adb shell am force-stop "$PKG"
fi
echo "done: $(ls "$OUT" | wc -l) files"
