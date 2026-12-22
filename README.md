# Simple Weather

English · [简体中文](README.zh-CN.md)

Simple Weather brings the look and feel of **iOS Weather** to Android. Animated skies, collapsing cards, hourly forecasts, precipitation charts and home screen widgets closely follow the iOS design. Unfold a phone to see conditions and the forecast side by side. This independent project uses different data sources, so forecasts may differ from Apple Weather.

**[Download the latest APK](https://github.com/yzard/simple_weather/releases/latest/download/weather.apk)** · [All releases and SHA-256 checksums](https://github.com/yzard/simple_weather/releases)

Install on Android 8.0 or later. **No Docker or server required.** The interface follows your system language, using Chinese for Chinese locales and English elsewhere. On Android 13 or later, choose English or Chinese in Android’s per-app language settings.

Moving from a debug build? Export your cities before uninstalling it. The first official release uses a different signing key. Uninstalling clears local data, so set up widgets and alerts again. Subsequent official releases install over the previous version.

**Install just the APK.** It includes a [Baseline Profile](https://developer.android.com/topic/performance/baselineprofiles/manually-create-measure) for the forecast and scrolling code. Simple Weather stages it in the background after the first screen appears. Android decides when to compile it, often while idle and charging. A fresh sideload may still run uncompiled on first launch. No ADB command is required.

For optional install-time compilation with ADB, download the optional `weather-profiles.zip` and `weather.apk` from the **same release**. Extract the ZIP beside the APK. On Android 12 or later run `adb install-multiple -r weather.apk api31/weather.dm`. On Android 9–11 use `api28/weather.dm` instead. Android can then precompile scrolling code during installation. Tapping the APK alone still works.

| Phone · 384 dp | Unfolded layout · 768 dp |
| :---: | :---: |
| <img src="docs/images/en-phone.png" width="260" alt="Shanghai forecast, hourly conditions and daily temperature ranges"> | <img src="docs/images/en-fold.png" width="520" alt="Shanghai in two panes with current conditions and an independent forecast column"> |

Both screenshots show a simulated Shanghai forecast 13 minutes before sunset in the Android 15 emulator. The hourly row marks sunset with a downward arrow and clear nights with a crescent and stars. The wide screenshot simulates the available space on an unfolded phone. Tap either image to see the original resolution.

## Home screen widgets

| Forecast widgets · 2×2, 2×4 and 4×4 | Next-hour precipitation |
| :---: | :---: |
| <img src="docs/images/en-widgets.png" width="320" alt="Shanghai widgets showing current conditions, hourly weather and the five-day forecast"> | <img src="docs/images/en-rain.png" width="320" alt="Simulated precipitation timing and minute bars in all three widget sizes"> |

Captured in **Locations → ⋯ → About → Previews & Tests** using the same simulated Shanghai forecast. The precipitation preview uses sample minute-by-minute rates.

## Explore the forecast

- **Swipe between places.** Open the list at bottom right to search for a city. With location enabled, the arrow marks your local forecast. Fixed cities work without location permission. Swipe left on a saved city and tap the red **Delete** button to remove it.
- **Scroll for details.** Cards collapse to a single line as they reach the top. Tap a day for hourly trends, sunset for daylight hours or the Moon for a phase calendar. Wide windows can show two independently scrollable panes.
- **Open the map** at bottom left. Switch between radar, forecast precipitation, wind, temperature, AQI and PM2.5. Pinch to zoom. A blank radar area can mean missing coverage.
- **Add a widget** from your launcher's widget picker under Weather. Choose current conditions (2 × 2), six hours (4 columns × 2 rows), or a five-day outlook (4 × 4). Rain and snow can replace the hourly view with a precipitation chart.
- **Customize the app** in Locations → ⋯. Choose Units to change temperature and other measurements, or Notifications to manage alerts. In About, tap the version number four times to reveal Previews & Tests. It stays unlocked on this installation.

## Refresh and sources

Saved weather appears first. Missing or expired forecasts load on demand. Minute precipitation and visible map and climate cards load automatically. Selected locations, installed widgets and subscriptions can update in the background. Routine jobs handle up to four places an hour, with a rolling limit of 96 city attempts per installation per day. Opening the app or waking the screen with widgets installed checks whether a forecast is due. Each city has a one-hour cooldown, including after a failed attempt. See the [request and rate limit audit](docs/api-requests.md) in Chinese.

For matching locations, daily high, low and conditions use official reports via the [WMO World Weather Information Service](https://worldweather.wmo.int). Tap the daily source below the map footer for dates and fields. Other fields use Open-Meteo, or MET Norway when unavailable. The latter receives coordinates rounded to three decimal places. In fallback mode, unavailable probabilities, UV, gusts and visibility may be absent. [Sources and usage limits](docs/credits.md)

## Optional Docker relay

The standalone APK supports forecasts, maps, widgets and periodic checks for alerts and precipitation. Run the relay on a NAS or server if you want the phone to learn about bulletin or radar updates sooner. The phone listens over HTTPS long polling and decides locally when to notify you. A relay cannot wake a force-stopped app.

```sh
docker pull ghcr.io/yzard/simple_weather:latest
```

Follow the [deployment and pairing guide](docs/relay.md) to configure HTTPS, authorize a device fingerprint and subscribe. Official APKs have no preset relay. Your relay receives subscribed coordinates and alert types.

## Build from source

Android changes on `main` or manual dispatch on that branch trigger the [APK release workflow](.github/workflows/release-apk.yml). After tests, lint and signature checks pass, it publishes `weather.apk` and `weather.apk.sha256` to GitHub Releases. The following steps are for local builds only.

Install Docker with Linux amd64 support and the Android platform tools. Run from the checkout root. The first build downloads the SDK image and Gradle dependencies. The repository includes 25 local HEVC sky clips.

```sh
./build_android.sh
./install_android.sh YOUR_DEVICE_SERIAL
```

The installer pairs the APK with its matching baseline profile on Android 9 and later. This lets Android precompile forecast and scrolling code at install time. Keep the APK and both profile directories from the same build together under `build/mobile/`. Android 8 uses the APK alone.

The build script runs release unit tests, lint, assembly and signature verification. It signs locally with the Android debug key under `build/signing/`. Keep that key private and backed up for compatible updates. Set `WEATHER_TEST_SERIAL` to install and smoke-test a specific device during the build.

## Location and alerts

In Locations → ⋯ → Edit List, use Location Permissions to open Android app settings. Choose approximate or precise location under Permissions → Location where supported. With automatic following enabled, opening or resuming the app, including via a widget, requests a one-time fix. Simply viewing a widget does not request location.

Search terms go to geocoding services. Weather providers receive coordinates for the requested places. Widgets and subscriptions reuse saved coordinates, which may be precise. An optional [self-hosted relay](docs/relay.md) receives subscribed coordinates and alert types. Public builds have no preset relay.

The next-hour chart extrapolates recent radar echoes where possible. Otherwise it estimates intensity from 15-minute forecasts. Precipitation onset, clearing times and severe alert delivery depend on data coverage, network conditions and Android background restrictions. Force-stopping the app interrupts monitoring. Follow local authorities for emergency guidance.

[Data and artwork credits](docs/credits.md) · [Verification](docs/verification.md) · [Android source](src/android) · [Relay source](src/relay)

## License

Simple Weather’s source code is available under the [MITNC-1.0 License](LICENSE). [Third-party data and artwork](docs/credits.md) remain subject to their respective terms.
