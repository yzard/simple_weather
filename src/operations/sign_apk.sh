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
    --ks-pass "file:$keys/password" --v4-signing-enabled false \
    --out "$stage/weather.apk" build/mobile/weather.apk
certificate=$("$signer" verify --print-certs "$stage/weather.apk")
expected=a9f52fdd8480f0a30ec5926ec1f2ffe80547952b5aab8d34f2e281f5a098bb7e
if ! grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$certificate"; then
    echo "Unexpected Simple Weather signing certificate" >&2
    exit 1
fi
mv "$stage/weather.apk" "$destination/weather.apk"
cd "$destination"
shasum -a 256 weather.apk >weather.apk.sha256
