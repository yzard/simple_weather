#!/usr/bin/env bash
# Install the signed local build and its matching Android Runtime profile.
set -euo pipefail
cd "$(dirname "$0")"
if [[ $# != 1 || -z "$1" ]]; then
    echo "Usage: ./install_android.sh DEVICE_SERIAL" >&2
    exit 2
fi
device=(adb -s "$1")
sdk=$("${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
if [[ ! "$sdk" =~ ^[0-9]+$ ]] || (( sdk < 26 )); then
    echo "Unsupported Android API level: $sdk" >&2
    exit 1
fi
apk=build/mobile/weather.apk
if (( sdk < 28 )); then
    exec "${device[@]}" install --user 0 -r "$apk"
fi
if (( sdk >= 31 )); then
    profile=build/mobile/api31/weather.dm
else
    profile=build/mobile/api28/weather.dm
fi
if [[ ! -s "$profile" ]]; then
    echo "Missing $profile. Rebuild with ./build_android.sh." >&2
    exit 1
fi
exec "${device[@]}" install-multiple --user 0 -r "$apk" "$profile"
