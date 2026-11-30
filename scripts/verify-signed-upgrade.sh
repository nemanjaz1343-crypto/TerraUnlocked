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
  'https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/download/v0.5.17/TerraUnlocked-v0.5.17.apk' \
  -o "$work/previous.apk"
printf '%s  %s\n' 'f18a0e5cd5aa459b03f145fca303d3363526d79d2eb9adb3e73ff54846755f18' "$work/previous.apk" | sha256sum -c

signer=$(find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1)
test -x "$signer"
cert() { "$signer" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
previous_cert=$(cert "$work/previous.apk")
test -n "$previous_cert"
test "$(cert "$candidate")" = "$previous_cert"
test_apk=$(find app/build/outputs/apk/androidTest -name '*release*androidTest.apk' -o -name '*release*test.apk' | head -1)
test -f "$test_apk"
if [[ "$(cert "$test_apk" || true)" = "$previous_cert" ]]; then
  cp "$test_apk" "$work/test.apk"
else
  "$signer" sign --ks "$TERRA_KEYSTORE_PATH" --ks-key-alias "$TERRA_KEY_ALIAS" \
    --ks-pass env:TERRA_KEYSTORE_PASSWORD --key-pass env:TERRA_KEY_PASSWORD \
    --out "$work/test.apk" "$test_apk"
fi
test "$(cert "$work/test.apk")" = "$previous_cert"

instrument() {
  adb shell am instrument -w -r -e signedUpgrade true -e expectedVersion "$version" \
    -e class "com.terraunlocked.BetaUpgradeInstrumentedTest#$1" \
    com.terraunlocked.test/androidx.test.runner.AndroidJUnitRunner | tee "$output/$1.txt"
  grep -Eq 'OK \(1 test\)' "$output/$1.txt"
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
instrument seedPreviousRelease
launch baseline
pan_sample baseline
adb install -r "$candidate"
instrument verifyUpdatedRelease
launch upgraded
pan_sample upgraded
adb uninstall com.terraunlocked.test
adb uninstall "$package"
adb install "$candidate"
launch clean
sha256sum "$candidate" | tee "$output/candidate-sha256.txt"
