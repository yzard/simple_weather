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
