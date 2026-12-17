# Optional weather relay · 可选天气中继

[English README](../README.md) · [中文说明](../README.zh-CN.md)

The [public relay](../src/relay/public.py) pairs with one installation. The Android foreground service opens HTTPS long polls for subscribed locations. It receives changes to alert bulletins and radar timestamps. The phone checks precipitation estimates before sending local notifications. The relay cannot restart a force-stopped app.

1. In **Locations → ⋯ → Notifications**, enter your HTTPS base URL, for example `https://relay.example/weather`. Copy the device fingerprint shown for this address.
2. In `src/relay/private/config.toml`, set `device_hash = "REPLACE_WITH_DEVICE_FINGERPRINT"`. Restrict read access to the service account. Keep this file out of version control.
3. Review [compose.yaml](../src/relay/compose.yaml). Set `RELAY_DOMAIN`, `RELAY_UID` and `RELAY_GID`. Create the external network `docker_weather_network` and attach your reverse proxy. The sample uses proxy-specific discovery labels. If configuring manually, preserve the path prefix when forwarding to `weather_relay:8787`.
4. From `src/relay`, run `docker compose pull` and `docker compose up -d`. Check `curl -fsS https://relay.example/weather/health`. A health check alone does not verify device pairing.
5. Tap **Connect Relay** and enable alerts for the desired cities. Android may display a foreground-service notification. Use **Manage Status Notification** to manage the status channel separately.

Set `RELAY_PATH` without a leading slash to change the default path. Keep the client and proxy in sync. To prefill the address at build time, set `WEATHER_RELAY_URL` or save the address in `build/relay-url`. The environment variable takes precedence. Set it to an empty string to ignore a local URL for a standalone build. The address is embedded in the APK. Never put credentials in it.

## 中文设置步骤

公网中继支持一台配对设备。手机通过前台服务发起 HTTPS 长轮询，获取预警公告和雷达时间变化，再在本机判断降水提醒。系统强行停止应用后，中继无法主动唤醒它。

1. 在「位置列表 → ⋯ → 通知」输入 HTTPS 基础地址，例如 `https://relay.example/weather`，复制此地址下的设备指纹。不要附加接口名、查询参数或账号。
2. 在 `src/relay/private/config.toml` 写入 `device_hash = "替换为设备指纹"`，仅允许服务账号读取，切勿提交到 Git。
3. 在 [Compose 配置](../src/relay/compose.yaml)对应的环境中设置 `RELAY_DOMAIN`、`RELAY_UID` 和 `RELAY_GID`。创建外部网络 `docker_weather_network`，接入反向代理。示例标签依赖代理的自动发现功能。手动配置时，保留完整路径并转发到 `weather_relay:8787`，无需映射宿主机端口。
4. 在 `src/relay` 下执行 `docker compose pull` 和 `docker compose up -d`，访问 `/weather/health` 确认可达，再用手机验证配对。
5. 点「连接公网中继」并开启所需城市的提醒。可通过「管理常驻通知」单独管理状态通知，保留降水和气象预警通知。

更改路径时设置不带前导斜线的 `RELAY_PATH`，同步修改代理和客户端。构建时可通过环境变量 `WEATHER_RELAY_URL` 或本地文件 `build/relay-url` 预填地址，环境变量优先，显式设为空字符串可忽略本地地址。地址会写入 APK，请勿包含凭据。
