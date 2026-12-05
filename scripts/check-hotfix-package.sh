#!/usr/bin/env bash
set -euo pipefail

apk=app/build/outputs/apk/release/app-release.apk
previous_url=https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/download/v0.5.32/TerraUnlocked-v0.5.32.apk
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl -fLsS --retry 3 --max-time 90 "$previous_url" -o "$tmp/previous.apk"
printf '%s  %s\n' '5c649ec8ea7870a65db0708d81d32b12a3628e6e6e7c9dc71e93c32018bbb59c' "$tmp/previous.apk" | sha256sum -c
cert() {
  "$TERRA_APKSIGNER" verify --print-certs "$1" |
    awk '/certificate SHA-256 digest:/ {print $NF}'
}
previous_signer=$(cert "$tmp/previous.apk")
new_signer=$(cert "$apk")
[[ -n "$previous_signer" && "$new_signer" == "$previous_signer" ]]
badging="$(dirname "$TERRA_APKSIGNER")/aapt"
old_package=$("$badging" dump badging "$tmp/previous.apk" | awk '/^package:/ {print}')
new_package=$("$badging" dump badging "$apk" | awk '/^package:/ {print}')
[[ "$old_package" == "package: name='com.terraunlocked' versionCode='161' versionName='0.5.32'"* ]]
[[ "$new_package" == "package: name='com.terraunlocked' versionCode='162' versionName='0.5.33'"* ]]
printf 'Verified matching APK certificates and package, with versionCode 161 -> 162.\n'
sha256sum "$apk"
