#!/usr/bin/env bash
# Exercise API boundaries using the actual release artifacts and an isolated adb stub.
set -euo pipefail
cd "$(dirname "$0")/../.."
release=build/container/android/app/build/outputs/apk/release
if [[ "${1:-}" == --official ]]; then
    cmp build/mobile/weather.apk build/release/weather.apk
else
    cmp build/mobile/weather.apk "$release/app-release.apk"
fi
cmp build/mobile/api28/weather.dm "$release/baselineProfiles/1/"*.dm
cmp build/mobile/api31/weather.dm "$release/baselineProfiles/0/"*.dm
check_profile() {
    local profile=$1 version=$2
    local header
    header=$(unzip -p "$profile" primary.prof | od -An -tx1 | awk 'NR==1 {print $1 $2 $3 $4 $5 $6 $7 $8}')
    [[ "$header" == "$version" ]] || { echo "Unexpected profile format in $profile" >&2; exit 1; }
}
# The standalone installer reads these two assets without a .dm sidecar.
cmp <(unzip -p build/mobile/weather.apk assets/dexopt/baseline.prof) <(unzip -p build/mobile/api28/weather.dm primary.prof)
cmp <(unzip -p build/mobile/weather.apk assets/dexopt/baseline.profm) <(unzip -p build/mobile/api31/weather.dm primary.profm)
check_profile build/mobile/api28/weather.dm 70726f0030313000
check_profile build/mobile/api31/weather.dm 70726f0030313500

stub=$(mktemp -d "$PWD/build/install-test.XXXXXX")
trap 'rm "$stub/adb"; rmdir "$stub"' EXIT
cat >"$stub/adb" <<'STUB'
#!/usr/bin/env bash
if [[ "$*" == "-s test-device shell getprop ro.build.version.sdk" ]]; then
    printf '%s\r\n' "$TEST_SDK"
else
    echo "$*"
fi
STUB
chmod +x "$stub/adb"
export PATH="$stub:$PATH"
check_install() {
    local sdk=$1 expected=$2 result
    result=$(TEST_SDK="$sdk" ./install_android.sh test-device)
    [[ "$result" == "-s test-device $expected" ]] || { echo "API $sdk: $result" >&2; exit 1; }
}
check_install 26 'install --user 0 -r build/mobile/weather.apk'
check_install 27 'install --user 0 -r build/mobile/weather.apk'
for sdk in 28 30; do
    check_install "$sdk" 'install-multiple --user 0 -r build/mobile/weather.apk build/mobile/api28/weather.dm'
done
for sdk in 31 37; do
    check_install "$sdk" 'install-multiple --user 0 -r build/mobile/weather.apk build/mobile/api31/weather.dm'
done
if TEST_SDK=offline ./install_android.sh test-device 2>/dev/null; then exit 1; fi
if ./install_android.sh 2>/dev/null; then exit 1; fi
echo "Android profile packages and installer checks passed"
