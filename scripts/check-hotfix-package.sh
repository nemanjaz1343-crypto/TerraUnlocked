#!/usr/bin/env bash
set -euo pipefail

apk=app/build/outputs/apk/release/app-release.apk
previous_url=https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/download/v0.5.21/TerraUnlocked-v0.5.21.apk
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl -fLsS --retry 3 --max-time 90 "$previous_url" -o "$tmp/previous.apk"
printf '%s  %s\n' '68e842fca7561621cbc27ca824267a7a02fbc7d451f02e38c520794ea9c5178a' "$tmp/previous.apk" | sha256sum -c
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
[[ "$old_package" == "package: name='com.terraunlocked' versionCode='150' versionName='0.5.21'"* ]]
[[ "$new_package" == "package: name='com.terraunlocked' versionCode='151' versionName='0.5.22'"* ]]
printf 'Verified matching APK certificates and package, with versionCode 150 -> 151.\n'
sha256sum "$apk"
