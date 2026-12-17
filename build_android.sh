#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if ! command -v docker >/dev/null || ! docker info >/dev/null; then
    echo "需要可用的 Docker 引擎才能构建 Release APK" >&2
    exit 1
fi
image=fabernovel/android:api-35-v1.12.0@sha256:4473ed0e543044d2e4818055a64b6d55056e4bd03c985cebca44238fc49f6e36
mkdir -p build/container build/mobile build/gradle-cache build/signing
chmod 700 build/signing
if [[ -z "${WEATHER_RELAY_URL:-}" && -f build/relay-url ]]; then
    WEATHER_RELAY_URL=$(<build/relay-url)
fi
export WEATHER_RELAY_URL="${WEATHER_RELAY_URL:-}"
docker run --rm --platform linux/amd64 --user "$(id -u):$(id -g)" \
  -e WEATHER_RELAY_URL -e HOME=/tmp/weather -e GRADLE_USER_HOME=/cache -e ANDROID_USER_HOME=/keys \
  -v "$PWD/src/android:/workspace/src/android:ro" -v "$PWD/tests/android:/work/tests/android:ro" \
  -v "$PWD/build/mobile:/output" -v "$PWD/build/signing:/keys" -v "$PWD/build/gradle-cache:/cache" \
  -v "$PWD/build/container:/work/src" --entrypoint /bin/bash "$image" -ec '
  mkdir -p /tmp/weather /work/src/android
  cd /work/src/android
  tar -C /workspace/src/android --exclude=build --exclude=.gradle --exclude=.kotlin --exclude=local.properties -cf - . | tar xf -
  java -Duser.home=/tmp/weather -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain --no-daemon --no-watch-fs -Pkotlin.compiler.execution.strategy=in-process :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
  apk=app/build/outputs/apk/release/app-release.apk
  tools=${ANDROID_HOME:-$ANDROID_SDK_ROOT}/build-tools/35.0.0
  java -jar "$tools/lib/apksigner.jar" verify "$apk"
  cp "$tools/aapt" /tmp/aapt
  mkdir -p /tmp/lib64
  cp "$tools/lib64/libc++.so" /tmp/lib64/
  chmod +x /tmp/aapt
  metadata=$(/tmp/aapt dump badging "$apk")
  if grep -q application-debuggable <<<"$metadata"; then exit 1; fi
  # AGP 8.10 emits profiles for API 31+ and 28–30 in separate directories.
  profiles=app/build/outputs/apk/release/baselineProfiles
  mkdir -p /output/api31 /output/api28
  cp "$profiles/0/app-release.dm" /output/api31/weather.dm
  cp "$profiles/1/app-release.dm" /output/api28/weather.dm
  cp "$apk" /output/weather.apk
'

# Optional, explicit device smoke test. Never select a connected device implicitly.
if [[ -n "${WEATHER_TEST_SERIAL:-}" ]]; then
  device=(adb -s "$WEATHER_TEST_SERIAL")
  ./install_android.sh "$WEATHER_TEST_SERIAL"
  "${device[@]}" shell am start -W -S --user 0 -n weather.sky/.MainActivity
  sleep 6
  "${device[@]}" shell pidof weather.sky >/dev/null
  "${device[@]}" shell dumpsys window | grep 'mCurrentFocus=.*weather.sky'
  receivers=$("${device[@]}" shell dumpsys package weather.sky)
  for provider in Small Medium Large; do
    grep -F "weather.sky/.$provider" <<<"$receivers" >/dev/null
  done
fi
