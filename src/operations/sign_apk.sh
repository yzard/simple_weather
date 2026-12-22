#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

keys=${1:?Provide a directory containing release.p12 and password}
signer="${ANDROID_HOME:?}/build-tools/35.0.0/apksigner"
destination=build/release
mkdir -p "$destination"
stage=$(mktemp -d "$destination/.sign-XXXXXX")
trap 'rm -rf "$stage"' EXIT
"$signer" sign --ks "$keys/release.p12" --ks-type PKCS12 --ks-key-alias weather \
    --ks-pass "file:$keys/password" --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
    --out "$stage/weather.apk" build/mobile/weather-unsigned.apk
report=$("$signer" verify --verbose --print-certs "$stage/weather.apk")
for scheme in 2 3; do
    grep -Eq "^Verified using v$scheme scheme .*: true$" <<<"$report" || {
        echo "Missing APK v$scheme signature" >&2
        exit 1
    }
done
grep -Fxq 'Number of signers: 1' <<<"$report"
expected=a9f52fdd8480f0a30ec5926ec1f2ffe80547952b5aab8d34f2e281f5a098bb7e
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$report" || {
    echo "Unexpected release signing certificate" >&2
    exit 1
}
metadata=$("${signer%/*}/aapt" dump badging "$stage/weather.apk")
expected_code=$(awk '$1 == "versionCode" {print $3}' src/android/app/build.gradle.kts)
if (( expected_code <= 37 )) || [[ "$metadata" != "package: name='weather.sky' versionCode='$expected_code'"* ||
    "$metadata" == *application-debuggable* ]]; then
    echo "Invalid APK package, version code or debug flag" >&2
    exit 1
fi
mv "$stage/weather.apk" "$destination/weather.apk"
cd "$destination"
shasum -a 256 weather.apk >weather.apk.sha256
