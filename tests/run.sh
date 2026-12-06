#!/bin/bash
# Runs the extension's tests on the JVM: the extension's sources and the tests are compiled against android.jar, and
# run with small fakes of the Android classes they use (tests/fakes) ahead of it on the class path -- android.jar's
# own classes only throw. Blitzer.de's server is faked too (DownloadTest.Conn): nothing goes online.
#
#   tests/run.sh                 all tests
#   tests/run.sh RouteTest ...   some
#
# ANDROID_JAR points at an android.jar (default: the newest platform under $ANDROID_HOME).
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${ANDROID_JAR:-}" ]; then
    ANDROID_JAR=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)
fi
[ -f "$ANDROID_JAR" ] || { echo "no android.jar (set ANDROID_JAR)"; exit 2; }
OUT=build/tests
rm -rf "$OUT" && mkdir -p "$OUT/main" "$OUT/fakes" "$OUT/tests"
JAVAC="javac -nowarn -encoding UTF-8 -source 11 -target 11 -Xlint:-options"
$JAVAC -cp "$ANDROID_JAR" -d "$OUT/main" $(find extensions/blitzer/src/main/java -name '*.java')
$JAVAC -cp "$ANDROID_JAR" -d "$OUT/fakes" $(find tests/fakes -name '*.java')
$JAVAC -cp "$OUT/fakes:$OUT/main:$ANDROID_JAR" -d "$OUT/tests" $(find tests/java -name '*.java')
TESTS=("$@")
[ ${#TESTS[@]} -eq 0 ] && TESTS=(DownloadTest RouteTest BudgetTest Step2Test WazeTest TimesTest TextTest ReportTest CardTest HorizonTest LevelTest SpeedTest LookTest)
failed=()
for t in "${TESTS[@]}"; do
    echo "== $t"
    set +e
    # In a zone other than Germany's by default: Blitzer.de's days and times must not depend on the phone's zone.
    timeout 600 java -Duser.timezone="${TEST_TZ:-America/New_York}" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$OUT/fakes:$OUT/tests:$OUT/main:$ANDROID_JAR" \
        "io.github.tro123n.blitzer.$t" > "$OUT/$t.log" 2>&1
    rc=$?
    set -e
    grep -v "^Picked up" "$OUT/$t.log" || true
    [ $rc -eq 0 ] || failed+=("$t")
done
if [ ${#failed[@]} -gt 0 ]; then
    echo "FAILED: ${failed[*]}"
    exit 1
fi
echo "All tests passed: ${TESTS[*]}"
