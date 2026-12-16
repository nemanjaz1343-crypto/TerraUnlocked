#!/usr/bin/env bash
set -euo pipefail

apk=app/build/outputs/apk/release/app-release.apk
previous_url=https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/download/v0.5.38/TerraUnlocked-v0.5.38.apk
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl -fLsS --retry 3 --max-time 90 "$previous_url" -o "$tmp/previous.apk"
printf '%s  %s\n' '2314671a0daaa00d74a951dd9519cde6d735f4510ff1565deb79d6cf7902bfa0' "$tmp/previous.apk" | sha256sum -c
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
[[ "$old_package" == "package: name='com.terraunlocked' versionCode='167' versionName='0.5.38'"* ]]
[[ "$new_package" == "package: name='com.terraunlocked' versionCode='168' versionName='0.5.39'"* ]]
printf 'Verified matching APK certificates and package, with versionCode 167 -> 168.\n'
sha256sum "$apk"
