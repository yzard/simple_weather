# Simple Weather

English · [简体中文](README.zh-CN.md)

A Chinese-language Android weather app for phones and foldables. Check the next hour of rain or snow, compare cities, and explore weather maps. Built with Kotlin and Jetpack Compose for Android 8.0 and later.

| Phone · 384 dp | Unfolded layout · 768 dp |
| :---: | :---: |
| <img src="docs/images/phone.png" width="260" alt="Shanghai forecast, hourly conditions and daily temperature ranges"> | <img src="docs/images/fold.png" width="520" alt="Shanghai in two panes with current conditions and an independent forecast column"> |

Captured in the Android 15 emulator with Shanghai selected. The wide screenshot simulates the available space on an unfolded phone. Tap either image to see the original resolution.

## Explore the forecast

- **Swipe between places.** Open the list at bottom right to search for a city. With location enabled, the arrow marks your local forecast. Fixed cities work without location permission.
- **Scroll for details.** Cards collapse to a single line as they reach the top. Tap a day for hourly trends, sunset for daylight hours or the Moon for a phase calendar. Wide windows can show two independently scrollable panes.
- **Open the map** at bottom left. Switch between radar, forecast precipitation, wind, temperature, AQI and PM2.5. Pinch to zoom. A blank radar area can mean missing coverage.
- **Add a widget** from your launcher's widget picker under 天气. Choose current conditions (2 × 2), six hours (4 columns × 2 rows), or a five-day outlook (4 × 4). Rain and snow can replace the hourly view with a precipitation chart.
- **Customize the app** in 位置列表 → ⋯. Choose 单位 for units, 通知 for alerts, or 预览与测试 for weather effects, widgets and test notifications.

## Build and install

Install Docker with Linux amd64 support and the Android platform tools. Run from the checkout root. The first build downloads the SDK image and Gradle dependencies. The repository includes 25 local HEVC sky clips.

```sh
./build_android.sh
./install_android.sh YOUR_DEVICE_SERIAL
```

The installer pairs the APK with its matching baseline profile on Android 9 and later. This lets Android precompile forecast and scrolling code at install time. Keep the APK and both profile directories from the same build together under `build/mobile/`. Android 8 uses the APK alone.

The build script runs release unit tests, lint, assembly and signature verification. It signs locally with the Android debug key under `build/signing/`. Keep that key private and backed up for compatible updates. Set `WEATHER_TEST_SERIAL` to install and smoke-test a specific device during the build.

## Location and alerts

In 位置列表 → ⋯ → 编辑列表, use 定位权限与精度 to open Android app settings. Choose approximate or precise location under Permissions → Location where supported. With automatic following enabled, opening or resuming the app, including via a widget, requests a one-time fix. Simply viewing a widget does not request location.

Search terms go to geocoding services. Weather providers receive coordinates for the requested places. Widgets and subscriptions reuse saved coordinates, which may be precise. An optional [self-hosted relay](docs/relay.md) receives subscribed coordinates and alert types. Public builds have no preset relay.

The next-hour chart extrapolates recent radar echoes where possible. Otherwise it estimates intensity from 15-minute forecasts. Precipitation onset, clearing times and severe alert delivery depend on data coverage, network conditions and Android background restrictions. Force-stopping the app interrupts monitoring. Follow local authorities for emergency guidance.

[Data and artwork credits](docs/credits.md) · [Verification](docs/verification.md) · [Android source](src/android) · [Relay source](src/relay)
