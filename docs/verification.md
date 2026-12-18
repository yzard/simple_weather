# Verification · 验证方法

## Automated checks

Run from the repository root. Android tasks run inside Docker. Video checks require FFmpeg and ffprobe. The Python relay tests use local fixtures and a loopback server.

```sh
./build_android.sh
bash tests/android/check_weather_videos.sh
python3 -B -m unittest discover -s tests -p 'test_*.py'
```

Release reports are under `build/container/android/app/build/reports/`. Keep signing material, local configuration, device IDs and captures of personal locations out of Git.

## Manual checks · 手动验证

| Check | Expected result |
| --- | --- |
| 首次启动拒绝定位 | 仍可查看上海和其他固定城市，应用不会在每次恢复时反复弹出权限申请 |
| 允许大致位置 | 「我的位置」排在首位，固定城市仍可切换 |
| 允许精确位置 | 在模拟器发送一个已知测试点，打开应用后检查本地页。再移动超过 100 米，返回应用核对保存位置变化 |
| 从精确改回大致 | 等待成功定位，确认本地页使用新的大致位置。仅看小组件时不请求新位置 |
| 上滑后反向拖动 | 观察大温度淡出、吸顶标题、十日卡片圆角。回到顶部时温度和第一张卡片互不遮挡 |
| 窗口从 384 dp 扩至 768 dp | 由单栏切换到双栏，左右两栏可以独立滚动，选中的城市保持不变 |
| 离线打开并恢复网络 | 显示已有预报和缓存提示，返回前台时按缓存有效期和限额补取数据 |
| 位置列表 | 各卡片按当地天气显示动态背景，文字保持固定。菜单保留编辑列表、通知、单位、关于。 |
| 预览与测试 | 全新安装在「关于」点三次版本号仍隐藏，第四次显示。重新打开应用后仍可见。在固定城市检查天气效果、小组件和带测试标记的通知。测试消息无法验证真实气象事件的送达 |

## Scroll measurement

Use the same saved city, units, screen size, power mode and gestures. Let the forecast settle. Return to the top before each round. These coordinates are for a 1248 × 1972 display. Only run with the forecast in the foreground.

```sh
adb -s YOUR_DEVICE_SERIAL shell '
  focused() { dumpsys window | grep mCurrentFocus | grep -q weather.sky; }
  focused || exit 2
  input swipe 410 300 410 1630 180
  sleep 1.5
  dumpsys gfxinfo weather.sky reset >/dev/null
  for direction in up down up down; do
    focused || exit 2
    if [ "$direction" = up ]; then
      input swipe 820 1540 820 395 700
    else
      input swipe 820 395 820 1540 700
    fi
    sleep .55
  done
  dumpsys gfxinfo weather.sky | grep -E "Total frames rendered:|Janky frames:|percentile:"
'
```

Repeat three times per build. Divide the sum of janky frames by the sum of rendered frames. Compare frame-time percentiles alongside the ratio. Android's frame deadlines, network updates and video decoding can vary between runs.

### Fold 8 · 1.8.6 → 1.8.7

Three rounds per build on the same 1248 × 1972 screen with power saving enabled, Beijing selected and Celsius units. Both builds used live forecasts. No settings were changed to improve the benchmark.

| Build | Round 1 | Round 2 | Round 3 | Combined | P95 by round |
| --- | ---: | ---: | ---: | ---: | --- |
| 1.8.6 | 90/291 | 16/316 | 78/319 | 184/926 (19.87%) | 32, 27, 12 ms |
| 1.8.7 | 88/283 | 61/262 | 25/314 | 174/859 (20.26%) | 32, 24, 12 ms |

The faster second-round P95 did not translate into a lower overall jank rate. The difference between rounds is larger than the difference between builds. Treat this as a device observation, not evidence of a speedup.

同一台 Fold 8 保持省电模式，固定北京和摄氏度，每个版本各测三轮。采用实时天气，未锁定预报快照。新版第二轮 P95 帧耗时有所下降，但三轮合计卡顿率略高，尚未验证实机流畅度提升。

### Android 15 emulator · fixed forecast

A separate check used the same Shanghai cache on both builds, networking off, host GPU rendering, system animations disabled and one warm-up swipe pair. At 768 × 1664 px the vertical gestures ran between y = 1300 and y = 350 at x = 500. Three rounds recorded 38/786 (4.83%) on 1.8.6 and 42/778 (5.40%) on 1.8.7. P95 values were 17, 17 and 18 ms on 1.8.6 and 17, 17 and 17 ms on 1.8.7. Emulator results should be compared within this setup only.

模拟器复用同一份上海缓存，关闭网络和系统动画，预热后测三轮。两版三轮 P95 的中位数均为 17 毫秒，旧版第三轮为 18 毫秒。此结果仅适用于该模拟器配置。

### Fold 8 · 1.8.7 → 1.8.8

Both runs used Beijing in °C at 1248 × 1972 with the existing power saving mode. From a cold activity launch, switch to Beijing and run four rounds of the swipe sequence above without the initial return-to-top gesture. Allow 0.6 seconds before each reset. Capture `dumpsys gfxinfo weather.sky framestats` after each round. Live content changed between runs. The second run included a cache notice and a weather warning.

| Build | First round | Round 2 | Round 3 | Round 4 | Total janky / app frames |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1.8.7 | 165/283 | 12/318 | 1/319 | 39/320 | 217/1240 (17.50%) |
| 1.8.8 | 43/127 | 45/129 | 17/125 | 21/124 | 126/505 (24.95%) |

On Android 14 and newer the video can present frames independently of the app window. The denominator for the window's jank rate changed substantially. The first round had 70 → 24 slow draw-command submissions. The app's per-round P95 frame times were 32, 22, 13, 8 ms → 31, 24, 10, 9 ms.

To sample active gestures, use consecutive rows in each framestats history with both Flags zero, both InputEventId nonzero and an IntendedVsync gap greater than zero and below 100 ms. Compute gaps in FrameCompleted for these pairs. The nearest-rank P95 across the four histories was 25.12 → 21.76 ms. Gaps over 25 ms fell from 11/212 to 7/302. These histories cover only the last portion of each round. They measure app completion timing, not on-screen presentation or input-to-display latency.

首次滑动时提交绘制命令偏慢的次数减少。四轮合并的输入相关帧完成间隔 P95 降低，但预热后各轮表现不一致。视频独立合成后，应用窗口统计的总帧数减少，系统记录的卡顿比例上升。实机两次测试的预警内容也有变化，不能据此断定所有场景都更流畅。

The Android 15 emulator used the same offline Shanghai fixture on both builds with animations enabled. It reported 43/785 and 44/803 janky app frames. A separate playback check on 1.8.8 found 812 dropped video frames out of 817 on the software decoder. These emulator counts cannot establish playback smoothness on hardware. The Fold player logged repeated playback starts 14 seconds apart. Actual video presentation FPS was not measured.

模拟器离线复用了相同的上海预报样本。软件解码 4K 视频时大量丢帧，模拟器结果仅供布局和功能验证。Fold 上记录到视频循环播放，未测量视频实际显示帧率。

### Fold 8 · first vertical swipe · 1.8.8 → 1.8.9

Use the same saved Beijing page, Celsius, 1248 × 1972 screen and power saving mode. End the app process before each trial and launch the saved city directly. Wait three seconds after the activity starts, reset gfxinfo, swipe from (820, 1540) to (820, 395) over 700 ms, wait 450 ms and capture framestats. Do not scroll to warm up first. Only count trials with the weather page in the foreground for the gesture. The phone used live forecasts. Each run started a fresh app process, leaving disk and system caches intact.

| Build | ART status | Janky frames per first swipe | P95 per trial (ms) |
| --- | --- | --- | --- |
| 1.8.8 | verify | 15/62, 6/63, 1/63, 11/62 | 27, 28, 20, 25 |
| 1.8.9 | speed-profile, install-dm | 7/63, 24/64, 48/64, 4/64 | 21, 17, 13, 18 |

| All four first swipes | 1.8.8 | 1.8.9 |
| --- | ---: | ---: |
| Frame time P95 | 27.39 ms | 20.83 ms |
| Frame time P99 | 32.97 ms | 38.39 ms |
| Frames taking over 16.667 ms | 96/250 (38.4%) | 38/255 (14.9%) |
| Input-related completion gaps over 25 ms | 15/158 (9.5%) | 7/162 (4.3%) |
| Frames given under 10 ms | 23/250 | 116/255 |
| Android janky frames | 33/250 (13.2%) | 83/255 (32.5%) |

Use the first app framestats block per run, Flags = 0, and nearest-rank percentiles across all four trials. Frame time is FrameCompleted minus IntendedVsync. The fixed threshold approximates one 60 Hz frame interval. Android also records a deadline per frame. Count the short budgets using FrameDeadline minus IntendedVsync. In the third 1.8.9 trial all 64 frames had about 8.3 ms to finish. The input-related calculation uses the adjacent-row filter described above. These are app timings, not a measurement of the display's actual presentation times.

The new build improved typical first-swipe timings and reduced long gaps. The recorded deadline miss rate and P99 were worse. Four live trials cannot separate the effects of compilation, rendering changes, power management and network updates.

在 Fold 8 上每轮重新启动应用进程，进入北京天气后等待 3 秒，直接测第一次上滑。新版的 P95 帧耗时和超过 16.667 毫秒的帧占比下降，P99 帧耗时及系统的动态超时率上升。两次测试中系统分配给每帧的时间不同。以上结果仅代表这四轮实测。

Run `bash tests/android/check_install.sh` after the build to verify the packaged profiles and API selection. After running `./install_android.sh YOUR_DEVICE_SERIAL`, check `adb -s YOUR_DEVICE_SERIAL shell dumpsys package weather.sky` for the app's ART compilation status. The Fold reported `speed-profile` with reason `install-dm`. Installing the APK alone may produce a different result.

### Investigating the 32.5% first-swipe result · Fold 8

Replaying the saved per-frame records with `GpuCompleted >= FrameDeadline` reproduces the Android counts exactly. Both builds recorded a 16.67 ms frame interval and an 8.33 ms workload target. The effective deadline relative to IntendedVsync varied. The [Android HWUI tracker](https://github.com/aosp-mirror/platform_frameworks_base/blob/master/libs/hwui/JankTracker.cpp#L176-L211) adjusts deadlines for queued frames. The raw dumps do not establish which OEM scheduling decision caused each adjustment.

| Recorded budget | 1.8.8 misses / frames | 1.8.9 misses / frames |
| --- | ---: | ---: |
| Under 10 ms | 21/23 | 83/116 |
| At least 10 ms | 12/227 | 0/139 |
| All | 33/250 | 83/255 |

The proportion of frames with short deadlines rose from 9.2% to 45.5%. Miss rates within both groups went down. Most of the overall increase came from the third 1.8.9 run, which had 48 misses in 64 frames even though its slowest frame took 16.14 ms. The 64.81 ms outlier occurred in a different run.

The only three 1.8.9 frames over 25 ms were consecutive in run one. The first took 57.10 ms from IssueDrawCommandsStart to SwapBuffers and finished at 64.81 ms. The next waited 38.36 ms from SyncQueued to IssueDrawCommandsStart and finished at 51.06 ms. The third began handling input 28.40 ms after IntendedVsync and finished at 38.39 ms. These timestamps locate the stall and its aftermath. They cannot identify the specific driver operation in the original run.

For subsequent traces, join the FrameTimelineVsyncId values from the first app history to surface_frame_token in Perfetto's actual_frame_timeline_slice. Select the weather activity's VRI layer, excluding the splash and video layers. Compare [FrameTimeline presentation and queueing](https://perfetto.dev/docs/data-sources/frametimeline) separately from gfxinfo. Queued frames can increase touch latency even when presentation is regular. Keep raw system traces local.

To recalculate app timing, capture a fresh short gesture after a gfxinfo reset and save one complete dump per trial. The history is bounded. The script reads the first history only, ignores flagged rows and uses nearest-rank percentiles. Do not combine files from different versions in one invocation.

```sh
adb -s YOUR_DEVICE_SERIAL shell dumpsys gfxinfo weather.sky framestats > build/swipe-1.txt
python3 tests/android/scroll_report.py build/swipe-*.txt
python3 -B -m unittest discover -s tests/android -p 'test_*.py'
```

两版的目标工作时间均为 8.33 毫秒。1.8.9 中实际截止时间不足 10 毫秒的帧占比从 9.2% 增至 45.5%。虽然两组各自的超时率均下降，总超时率反而上升。第三轮有 48 帧超时，最慢一帧仅 16.14 毫秒。另一次滑动中，渲染线程提交阶段停顿约 57 毫秒，随后两帧受到影响。原始记录无法确定当时具体是哪条驱动调用引起停顿。

### Fold 8 follow-up · 1.9.0

The dashboard now fades the header and cards without a separate alpha buffer, skips fully clipped card bodies and keeps clipping at the card corners. While either forecast column is moving, the dashboard holds back optional air, climate and map UI updates. Alert delivery is unchanged.

Four first swipes per build used the same Beijing launch, three-second wait and 700 ms swipe on the 1248 × 1972 display with power saving on. Only the app process was restarted. Live forecasts and system caches could vary.

| Without tracing | Android misses | P95 | P99 | Maximum | Over 25 ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1.8.9 | 83/255 (32.55%) | 20.83 ms | 38.39 ms | 64.81 ms | 3 |
| 1.9.0 | 83/259 (32.05%) | 20.95 ms | 25.63 ms | 31.39 ms | 5 |

All five long frames occurred in the third 1.9.0 swipe. The new build missed 79/109 short deadlines and 4/150 longer ones. The smaller maximum is encouraging, but the sample does not demonstrate fewer stalls or a consistent improvement in the Android miss rate.

Three additional Perfetto runs per build used the same gesture. Keep these results separate because tracing can affect timing.

| With tracing | Android misses | Short budgets | Late Present | P95 | Maximum |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1.8.9 | 74/191 (38.74%) | 95 | 4/191 | 16.19 ms | 25.15 ms |
| 1.9.0 | 36/195 (18.46%) | 36 | 4/195 | 22.15 ms | 32.26 ms |

Within the sampled RenderThread windows, recorded `flush layers` slices fell from 32 to zero. The longest `vkAllocateMemory` slice fell from 8.50 to 1.99 ms. One new rendering slice still took 21.7 ms including 10.8 ms in Vulkan finish. On-time frames marked Buffer Stuffing remained frequent (175 and 186 respectively). The lower traced miss rate coincided with fewer short budgets. Late presentation counts were unchanged.

四次无追踪首滑中，1.9.0 最慢帧降至 31.39 毫秒，超过 25 毫秒的帧从 3 帧增至 5 帧，系统超时帧数仍为 83。另做的三轮追踪中，两版各有 4 帧延迟显示。新版减少了合成图层的开销，但仍有渲染等待和缓冲排队，尚不能确认整体卡顿率已稳定下降。

### Fold 8 first-swipe rendering · 1.9.1

An experimental full-card layer reduced the maximum frame duration to 19.37 ms but missed 134/257 deadlines (52.14%) in the four untraced runs. Perfetto showed Buffer Stuffing on 184/195 frames. We removed that approach. Instead, weather symbols are rasterized at display density and reused until their code, daylight state or size changes. Pinned titles move with a layer transform. Only entering or leaving the pinned state changes title placement. The 4K background, display settings, gesture physics and frame rate policy are unchanged.

We repeated the Beijing test on the same display with power saving on. Each process started three seconds before a 700 ms swipe from (820,1540) to (820,395). Four runs per build used gfxinfo alone. Three separate runs per build also recorded Perfetto. Live forecasts, device load and frame budgets can vary.

The report now measures IssueDrawCommandsStart to SwapBuffers. This includes CPU work and waits. For narrower timing, match each app frame token to the RenderThread slice named `DrawFrames <token>` in the same process and measure the nested `Vulkan finish frame` slice. Count Buffer Stuffing and Late Present independently in FrameTimeline. A pending FrameCompleted field containing the eight-byte placeholder 0x2020202020202020 was excluded from one baseline dump, matching Android's completed frame count.

| Four untraced first swipes | Android misses | Issue to swap P95 | Frame P95 | Frame P99 | Max | Over 25 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1.9.0 | 83/254 (32.68%) | 14.79 ms | 23.31 ms | 27.86 ms | 29.32 ms | 8 |
| 1.9.1 | 76/258 (29.46%) | 9.04 ms | 17.93 ms | 21.15 ms | 26.10 ms | 1 |

The four 1.9.1 runs missed 18/67, 4/64, 39/63 and 15/64 frames. Under 10 ms the miss counts were 77/101 before and 75/121 after. The per-run spread is too large to predict an individual swipe.

| Three traced first swipes | Android misses | DrawFrames P95 | Vulkan finish P95 | Buffer Stuffing | Late Present |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1.9.0 | 74/191 | 10.58 ms | 5.40 ms | 161/191 | 3/191 |
| 1.9.1 | 41/197 | 14.52 ms | 6.30 ms | 191/197 | 2/197 |

Only 43 traced frames had a short budget on 1.9.1 versus 95 previously. Queueing increased and the tail of Vulkan submission got worse, despite shorter untraced frame times. We have no evidence of a consistent queue reduction. The Fold returned HTTP 429 from Open-Meteo during testing. These results cover cached forecasts and do not verify a successful live refresh. A separate manual check switched the pinned hourly controls to wind and back, then reversed the scroll to restore the full header.

本轮在省电模式下分别测试 1.9.0 和 1.9.1。无追踪首滑的系统超时率从 32.68% 降至 29.46%，超过 25 毫秒的帧从 8 帧降至 1 帧。追踪时缓冲排队和 Vulkan 提交耗时仍有回退。数据源当时已达到每日限额，测试覆盖缓存页面，未验证刷新成功时的表现。

### Regional forecasts and request limits · 1.9.2

On 17 December 2026 the installed Fold APK matched the local release SHA-256. Cold opening cached Beijing made no forecast request. Two forced runs of the periodic Android job refreshed four then three distinct saved locations. The first two concurrent Open-Meteo attempts hit rate limiting. The remaining five skipped that provider and all seven results combined national daily fields with MET Norway. Beijing displayed China Meteorological Administration attribution by day and a local wind warning. The US alert path issued two requests.

Reopening cached Beijing used the cache. Returning to My Location found a missing cache entry, queued a background forecast and populated the page through MET Norway while Open-Meteo was paused. A subsequent screen wake logged SCREEN_ON without a forecast request. The device locked, so this run did not verify USER_PRESENT, natural hourly scheduling or delivery during an actual severe event.

On 17 December 2026, a public-coordinate probe queried 119 points with the [MET Norway Locationforecast](https://api.met.no/weatherapi/locationforecast/2.0/documentation) and [WMO SWIC](https://severeweather.wmo.int/note.html) endpoints. Both returned parseable JSON for every point. SWIC returned 32 matching features at 21 points and 98 empty sets. The XML fetches yielded 30 distinct CAP URLs. An empty set, duplicate polygons or expired notices do not establish safety or countrywide coverage.

The [WMO World Weather Information Service](https://worldweather.wmo.int/en/dataguide.html) directory had a city with forecast availability within about 25 km for 74 of the points before country matching. This is an upper bound on automatic daily substitutions. We queried nearby city reports for the initial 23 points and obtained 20 forecasts with dated rows. Manila, Mexico City and São Paulo had no listed forecast city within 150 km. A US NWS active-alert point request for New York returned a valid empty feature collection.

| Sample region | Location codes tested |
| --- | --- |
| East and Southeast Asia | CN HK MO TW JP KR BN KH ID LA MY MM PH SG TH TL VN |
| North America, Central America and Caribbean | US CA MX AG BS BB BZ CR CU DM DO SV GD GT HT HN JM NI PA KN LC VC TT |
| South America | AR BO BR CL CO EC GY PY PE SR UY VE |
| Europe and nearby areas | AL AD AT BY BE BA BG HR CY CZ DK EE FI FR DE GR HU IS IE IT LV LI LT LU MT MD MC ME NL MK NO PL PT RO RU SM RS SK SI ES SE CH UA GB VA XK |
| Middle East and Caucasus | AE AM AZ BH EG GE IL IR IQ JO KW LB OM PS QA SA SY TR YE |
| Oceania | AU NZ |

To reproduce the Android checks, use an already saved city. Compare the WeatherRefresh and WeatherQuota log tags across cold launches and a screen wake. Invoke JobScheduler job 5912 to test the periodic path without waiting an hour, then rerun the job immediately to check per-city admission. The missing-city job is 5913. Keep device logs, private coordinates and raw system traces out of source control.

### Bilingual APK · 1.10.0

On 17 December 2026 the Docker release build completed with 97 passing JVM tests. Android lint reported 0 errors, 77 warnings and 1 hint. The local signing script rejected a different certificate without replacing the previous signed file. The standalone build had an empty relay URL. Its APK verified with v2 and v3 signatures and the installed Android 15 emulator package matched its SHA-256 checksum. This verifies local signing, not GitHub publication.

With location denied and Shanghai selected, the emulator displayed the English home page, location menu and widget previews. Changing the per-app locale to Chinese retained the city and temperature unit. Both languages were captured at 1120 × 2720 for all three widget sizes and simulated precipitation. Switching back to English, the home page displayed one column at 384 dp and two at 768 dp. Base map labels loaded in English. The temperature overlay was unavailable during provider throttling. These are in-app gallery screenshots, not screenshots of a physical launcher.

### First swipe on Fold · 1.10.2 首次滑动

The earlier 34.03% reading was 114 missed deadlines out of 335 frames **across three up/down pairs** on 1.10.1. It did not isolate first contact. Repeat the 700 ms first-swipe procedure above with two batches of six separate process launches per configuration. Start on the same cached My Location page in portrait at 1248 × 1972 with power saving enabled. Install each signed standalone APK without a dex metadata sidecar. Keep the screen and saved data unchanged. Run the report once per version with one fresh dump per launch.

```sh
python3 tests/android/scroll_report.py build/swipe-{1..12}.txt
python3 -B -m unittest discover -s tests/android -p 'test_scroll_report.py'
```

The report selects the first five complete, unflagged frames separately from each dump. The animation interval runs from AnimationStart to PerformTraversalsStart. The 1/60 s threshold is constant across trials even when Android changes the per-frame deadline. In three separate traces on 1.10.1 the main thread was running for 18.6, 16.7 and 27.5 ms during the longest initial animation intervals. This locates CPU work before rendering but does not isolate a single function.

| 12 first swipes per configuration | 1.10.1 APK | 1.10.2 APK | 1.10.2 APK + API 31 profile |
| --- | ---: | ---: | ---: |
| First five frames, animation P95 (ms) | 28.09 | 22.55 | 7.61 |
| First five frames, duration P95 (ms) | 37.81 | 33.54 | 15.41 |
| All frames, P95 / P99 / max (ms) | 18.17 / 31.46 / 40.59 | 17.90 / 30.54 / 35.86 | 14.63 / 17.35 / 20.52 |
| Over 1/60 s | 59/762 | 49/764 | 10/771 |
| Over 25 ms | 14 | 20 | 0 |
| Misses with budget under 10 ms | 251/274 | 293/356 | 489/585 |
| Total Android misses | 251/762 (32.94%) | 301/764 (39.40%) | 489/771 (63.42%) |
| Late Present, three separate traces | 4/191 | 3/189 | 6/193 |
| Buffer Stuffing, same traces | 182/191 | 180/189 | 167/193 |

The repeated three-pair test after restarting the app had 597/1011 misses on the original APK and 640/1013 on the new standalone APK. A preliminary build without background preparation had 16 frames over 25 ms in 768 first-swipe frames, with a maximum of 34.25 ms. The runs do not establish a consistent standalone improvement. Live content, CPU load and deadline mix can change between launches.

普通安装时，前五帧动画耗时下降，但超过 25 毫秒的帧数增加。额外安装同版本编译配置后，系统显示 speed-profile，12 次首滑都没有超过 25 毫秒的帧。约 8.3 毫秒的短时限帧占比从 36% 上升到 76%，系统超时率随之上升。跟踪样本仍显示队列积压，无法据此认定显示延迟或系统卡顿率已改善。
