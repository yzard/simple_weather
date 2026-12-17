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
| 离线打开并恢复网络 | 显示已有预报和缓存提示，返回前台时重新请求数据 |
| 预览与测试 | 在固定城市检查天气效果、小组件和带测试标记的通知。测试消息无法验证真实气象事件的送达 |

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
