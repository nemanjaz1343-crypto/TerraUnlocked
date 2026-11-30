#!/usr/bin/env bash
set -euo pipefail

package=com.terraunlocked
output=app/build/reports/signed-beta
candidate=app/build/outputs/apk/release/app-release.apk
version=$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$output"
curl --fail --silent --show-error --location --retry 3 --max-time 90 \
  'https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/download/v0.5.21/TerraUnlocked-v0.5.21.apk' \
  -o "$work/previous.apk"
printf '%s  %s\n' '68e842fca7561621cbc27ca824267a7a02fbc7d451f02e38c520794ea9c5178a' "$work/previous.apk" | sha256sum -c

die() { echo "::error::$*" >&2; exit 1; }
signer="${TERRA_APKSIGNER:-$ANDROID_HOME/build-tools/35.0.0/apksigner}"
[[ -x "$signer" ]] || die "Android 35 build tools are required for APK verification"
echo "Signing tool: ${signer##*/build-tools/}"
find app/build/outputs/apk -type f -name '*.apk' -print
[[ -f "$candidate" ]] || die "Expected signed app APK is missing"
cert() {
  "$signer" verify --print-certs "$1" |
    awk 'tolower($0) ~ /certificate sha-256 digest:/ && length($NF)==64 {print $NF}'
}
previous_cert=$(cert "$work/previous.apk") || die "Previous APK verification failed"
[[ -n "$previous_cert" ]] || die "Previous certificate digest was not reported"
candidate_cert=$(cert "$candidate") || die "Candidate APK verification failed"
[[ "$candidate_cert" == "$previous_cert" ]] ||
  die "Candidate signer ($candidate_cert) differs from previous signer ($previous_cert)"
echo "Previous and candidate APK certificates match"
tests=()
mapfile -t tests < <(find app/build/outputs/apk/androidTest -type f -name '*.apk' -print)
[[ "${#tests[@]}" == 1 ]] || die "Expected one release QA APK, found ${#tests[@]}"
test_apk=${tests[0]}
if [[ "$(cert "$test_apk" || true)" = "$previous_cert" ]]; then
  cp "$test_apk" "$work/test.apk"
else
  "$signer" sign --ks "$TERRA_KEYSTORE_PATH" --ks-key-alias "$TERRA_KEY_ALIAS" \
    --ks-pass env:TERRA_KEYSTORE_PASSWORD --key-pass env:TERRA_KEY_PASSWORD \
    --out "$work/test.apk" "$test_apk"
fi
[[ "$(cert "$work/test.apk")" == "$previous_cert" ]] || die "QA APK signer differs from app signer"

instrument() {
  adb shell am instrument -w -r -e signedUpgrade true -e previousVersion 0.5.21 -e expectedVersion "$version" \
    -e class "com.terraunlocked.BetaUpgradeInstrumentedTest#$1" \
    com.terraunlocked.test/androidx.test.runner.AndroidJUnitRunner | tee "$output/$1.txt"
  grep -Eq 'OK \(1 test\)' "$output/$1.txt" || die "Instrumentation failed: $1"
  if grep -Eq '^INSTRUMENTATION_STATUS_CODE: -[34]' "$output/$1.txt"; then
    die "Instrumentation did not run: $1"
  fi
}
launch() {
  adb shell am force-stop "$package"
  adb shell am start -W -n "$package/.MainActivity" | tee "$output/$1-start.txt"
  grep -q 'Status: ok' "$output/$1-start.txt"
}
pan_sample() {
  local key=$1 size width height
  size=$(adb shell wm size | tr -d '\r' | tail -1 | awk '{print $NF}')
  width=${size%x*}
  height=${size#*x}
  sleep 5
  adb shell dumpsys gfxinfo "$package" reset >/dev/null
  for direction in 1 2 1 2 1 2; do
    local left=$((width/4)) right=$((3*width/4)) y=$((height/2))
    if [[ "$direction" == 1 ]]; then
      adb shell input swipe "$left" "$y" "$right" "$y" 700
    else
      adb shell input swipe "$right" "$y" "$left" "$y" 700
    fi
  done
  adb shell dumpsys gfxinfo "$package" framestats > "$output/$key-panning.txt"
}
adb install "$work/previous.apk"
adb install -t "$work/test.apk"
instrument prepareBaselineMap
launch baseline
pan_sample baseline
instrument seedPreviousRelease
instrument verifyOnDiskBeforeUpgrade
adb install -r "$candidate"
instrument verifyUpdatedRelease
launch upgraded
pan_sample upgraded
adb uninstall com.terraunlocked.test
adb uninstall "$package"
adb install "$candidate"
launch clean
sha256sum "$candidate" | tee "$output/candidate-sha256.txt"

benchmark_night() {
  local name=$1 file=$2
  adb install "$file"
  adb install -t "$work/test.apk"
  adb shell am instrument -w -r -e terraRenderBench true -e terraNightBench true \
    -e class 'com.terraunlocked.RenderPerformanceInstrumentedTest#controlledPanAndLayerAblations' \
    com.terraunlocked.test/androidx.test.runner.AndroidJUnitRunner | tee "$output/night-benchmark-$name.txt"
  grep -Eq 'OK \(1 test\)' "$output/night-benchmark-$name.txt" || die "Night rendering benchmark failed: $name"
  adb uninstall com.terraunlocked.test
  adb uninstall "$package"
}
adb shell getprop ro.kernel.qemu > "$output/render-emulator-properties.txt"
adb uninstall "$package"
benchmark_night previous "$work/previous.apk"
benchmark_night candidate "$candidate"
python3 - "$output" <<'PYTHON'
import json
from pathlib import Path
from statistics import median
import sys

output = Path(sys.argv[1])
groups = {}
for log in output.glob("night-benchmark-*.txt"):
    for line in log.read_text().splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: terra_benchmark="):
            row = json.loads(line.split("=", 1)[1])
            name = row["case"].rsplit("_", 1)[0]
            groups.setdefault(name, []).append(row)
names = ("previous", "grading", "streets", "water", "ambient", "off_again")
assert all(len(groups.get(name, ())) == 3 for name in names), "Expected three warm samples per configuration"
columns = ("p50_ms", "p95_ms", "p99_ms", "jank", "cpu_ms", "pss_kib")
summary = {name: {column: round(median(run[column] for run in groups[name]), 2)
                  for column in columns} for name in names}
(output / "night-benchmark-summary.json").write_text(json.dumps(summary, indent=2) + "\n")
print(json.dumps(summary, indent=2))
PYTHON
