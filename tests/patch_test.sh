#!/bin/bash
# Patches every Maps APKM (or APK) in $APKM_DIR four ways, as Morphe Manager would:
#   ours       this bundle alone
#   theirs     bearinmind's bundle alone (its default patches)
#   both       bearinmind's, then this one (two -p: one class loader for both, bearinmind's first on it)
#   both-rev   this one, then bearinmind's (ours first on the class loader)
#   renamed    this one plus only bearinmind's "Change package name": Blitzer.de alone, installable beside the
#              Maps built into the phone (what the emulator runs, as most phones cannot replace their Maps)
#   seq        this one on bearinmind's finished APK (theirs): patching Maps bearinmind already patched
# and leaves each run's APK, JSON report and log in $OUT_DIR/<apkm name>/, for tests/check_patch.py.
#
# Needs: CLI_JAR (morphe-cli), OURS_MPP, THEIRS_MPP, APKM_DIR, OUT_DIR. THEIRS_MPP may be empty: then only "ours".
set -uo pipefail
mkdir -p "$OUT_DIR"
for apkm in "$APKM_DIR"/*.apkm "$APKM_DIR"/*.apk; do
    [ -f "$apkm" ] || continue
    name=$(basename "$apkm"); name=${name%.apkm}; name=${name%.apk}
    dir="$OUT_DIR/$name"
    mkdir -p "$dir"
    runs=("ours")
    [ -n "${THEIRS_MPP:-}" ] && runs+=("theirs" "seq" "both" "both-rev" "renamed")
    for run in "${runs[@]}"; do
        input=$apkm
        case $run in
            ours) bundles=(-p "$OURS_MPP") ;;
            theirs) bundles=(-p "$THEIRS_MPP") ;;
            both) bundles=(-p "$THEIRS_MPP" -p "$OURS_MPP") ;;
            both-rev) bundles=(-p "$OURS_MPP" -p "$THEIRS_MPP") ;;
            renamed) bundles=(-p "$OURS_MPP" -e "Blitzer.de Morphe patch" -p "$THEIRS_MPP" -e "Change package name" --exclusive) ;;
            seq) bundles=(-p "$OURS_MPP"); input="$dir/theirs.apk" ;;
        esac
        [ -f "$input" ] || { echo "== $name: $run: no $input" | tee "$dir/$run.log"; continue; }
        echo "== $name: $run"
        start=$(date +%s)
        timeout 2400 java -Xmx6g -jar "$CLI_JAR" patch "${bundles[@]}" --continue-on-error \
            -o "$dir/$run.apk" -r "$dir/$run.json" -t "$dir/tmp-$run" "$input" > "$dir/$run.log" 2>&1
        echo "exit $? after $(( $(date +%s) - start )) s" | tee -a "$dir/$run.log"
        rm -rf "$dir/tmp-$run"
        grep -E "Blitzer.de: hook|SEVERE|failed|Failed" "$dir/$run.log" | head -40 || true
    done
done
