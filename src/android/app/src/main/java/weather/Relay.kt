package weather.sky

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.io.*
import java.net.*
import java.security.*
import java.time.*
import kotlinx.coroutines.*
import org.json.*

private val DEFAULT_RELAY = BuildConfig.DEFAULT_RELAY

fun relayBaseUrl(input: String): String? {
    val url =
        try {
            URI(input.trim())
        } catch (_: URISyntaxException) {
            return null
        }
    val host = url.host ?: return null
    if (
        !url.scheme.equals("https", true) ||
            url.rawUserInfo != null ||
            url.rawQuery != null ||
            url.rawFragment != null ||
            url.port == 0 ||
            url.port > 65535 ||
            url.rawAuthority.endsWith(":")
    )
        return null
    val path = url.rawPath.trimEnd('/')
    if (
        path.isNotEmpty() &&
            path.drop(1).split('/').any {
                it == "." || it == ".." || !it.matches(Regex("[A-Za-z0-9._~-]+"))
            }
    )
        return null
    if (path.endsWith("/v1/events") || path.endsWith("/health")) return null
    val port = if (url.port == -1 || url.port == 443) "" else ":${url.port}"
    return "https://${host.lowercase()}$port$path"
}

private fun Context.savedRelay() = store().getString("relay_base_url", null) ?: DEFAULT_RELAY

private const val STATE = "weather_monitor"
private const val LIVE_ID = 3140

private fun Context.subscriptionFile() = AtomicFile(File(noBackupFilesDir, "monitor.json"))

fun String.sha256() =
    MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString("") {
        "%02x".format(it)
    }

private fun Context.installKey(base: String): String {
    val key = if (base == DEFAULT_RELAY) "install-key" else "install-key:" + base.sha256()
    val prefs = store()
    prefs.getString(key, null)?.let {
        return it
    }
    val token =
        ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    check(prefs.edit().putString(key, token).commit())
    return token
}

fun Context.useCloud() = store().getBoolean("cloud", false)

fun Context.configureCloud() {
    val intent = Intent(this, DeliveryService::class.java)
    val cities = JSONArray()
    if (useCloud())
        saved()
            .distinctBy { it.key }
            .filter { rainOn(it) || subscribed(it) }
            .forEach {
                cities.put(
                    JSONObject()
                        .put("place", it.toString())
                        .put("rain", rainOn(it))
                        .put("weather", subscribed(it))
                )
            }
    val base = savedRelay()
    val snapshot =
        JSONObject().put("base_url", base).put("secret", installKey(base)).put("cities", cities)
    val file = subscriptionFile()
    val stream = file.startWrite()
    try {
        stream.write(snapshot.toString().toByteArray())
        file.finishWrite(stream)
    } catch (error: IOException) {
        file.failWrite(stream)
        throw error
    }
    if (cities.length() == 0) stopService(intent) else startForegroundService(intent)
}

private fun poll(base: String, token: String, request: JSONObject): JSONObject {
    val connection = URL("$base/v1/events").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8000
        connection.readTimeout = 55000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        reserveRequest(Provider.Relay, 1, false)
        connection.outputStream.use { it.write(request.toString().toByteArray()) }
        connection.checkThrottle(Provider.Relay)
        if (connection.responseCode == 403) throw SecurityException(localText("未配对", "Not paired"))
        checkResponse(connection.responseCode)
        return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally {
        connection.disconnect()
    }
}

private fun checkResponse(status: Int) {
    if (status != 200) throw IOException("HTTP $status")
}

@Composable
fun CloudSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(context.useCloud()) }
    var status by remember { mutableStateOf("") }
    var address by remember { mutableStateOf(context.savedRelay()) }
    val base = relayBaseUrl(address)
    val busy = status == localText("正在验证…", "Verifying…")
    val secret = remember(base) { base?.let { context.installKey(it) } }
    Column(Modifier.fillMaxWidth()) {
        Text(localText("公网天气推送", "Weather Relay"), fontSize = 21.sp)
        OutlinedTextField(
            address,
            {
                address = it
                status = ""
            },
            Modifier.fillMaxWidth(),
            label = { Text(localText("中继地址 · Base URL", "Relay Base URL")) },
            enabled = !enabled && !busy,
            singleLine = true,
            isError = base == null,
        )
        if (!enabled && DEFAULT_RELAY.isNotEmpty())
            TextButton(
                {
                    address = DEFAULT_RELAY
                    status = ""
                },
                enabled = !busy,
            ) {
                Text(localText("恢复默认地址", "Restore Default"))
            }
        if (secret == null || base == null) {
            Text(
                localText(
                    "请输入 HTTPS 基础地址，不含接口名、查询参数或账号。",
                    "Enter an HTTPS base URL without an endpoint, query or credentials.",
                ),
                color = MaterialTheme.colorScheme.error,
            )
            return@Column
        }
        Text(localText("设备指纹", "Device Fingerprint"), fontSize = 13.sp)
        Text(secret.sha256(), fontSize = 12.sp)
        Text(
            localText(
                "在中继授权此指纹后连接。仅向所选中继发送已订阅城市的坐标和提醒类型。保持常驻通知会增加耗电。",
                "Authorize this fingerprint on your relay. Only subscribed coordinates and alert types are sent. Continuous monitoring uses more battery.",
            ),
            fontSize = 14.sp,
        )
        TextButton(
            {
                if (enabled) {
                    context.store().edit().putBoolean("cloud", false).apply()
                    context.updateWatch()
                    enabled = false
                    status = localText("已断开", "Disconnected")
                } else
                    scope.launch {
                        status = localText("正在验证…", "Verifying…")
                        val reply =
                            withContext(Dispatchers.IO) {
                                try {
                                    val result =
                                        poll(
                                            base,
                                            secret,
                                            JSONObject()
                                                .put("lat", 0)
                                                .put("lon", 0)
                                                .put("weather", false)
                                                .put("rain", false)
                                                .put("sample", ""),
                                        )
                                    if (result.optBoolean("paired")) localText("已连接", "Connected")
                                    else localText("中继响应异常", "Invalid relay response")
                                } catch (_: SecurityException) {
                                    localText("设备尚未授权", "Device not authorized")
                                } catch (_: IOException) {
                                    localText("连接失败", "Connection failed")
                                } catch (_: JSONException) {
                                    localText("中继响应异常", "Invalid relay response")
                                }
                            }
                        status = reply
                        if (reply == localText("已连接", "Connected")) {
                            enabled = true
                            context
                                .store()
                                .edit()
                                .putString("relay_base_url", base)
                                .putBoolean("cloud", true)
                                .apply()
                            context.updateWatch()
                        }
                    }
            },
            enabled = !busy,
        ) {
            Text(
                if (enabled) localText("断开公网中继", "Disconnect Relay")
                else localText("连接公网中继", "Connect Relay")
            )
        }
        if (status.isNotEmpty()) Text(status)
        Text(
            localText(
                "在城市页面的气象预警设置中开启降水或预警通知。强行停止后需重新打开天气。",
                "Enable precipitation or weather alerts for a city. Reopen Weather after a force stop.",
            )
        )
        TextButton(
            onClick = {
                val channel = if (enabled) STATE else WATCH
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(
                    NotificationChannel(
                        channel,
                        if (enabled) localText("实时监测", "Live Monitoring")
                        else localText("监测状态", "Monitoring Status"),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel)
                )
            }
        ) {
            Text(localText("管理常驻通知", "Manage Status Notification"))
        }
        Text(
            localText(
                "仅关闭此类别即可隐藏运行状态，降水和气象预警仍可单独接收。",
                "Hide this channel to keep only precipitation and weather warnings.",
            )
        )
    }
}

class DeliveryService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?) = null

    private fun status(text: String) =
        Notification.Builder(this, STATE)
            .setContentTitle(localText("天气提醒", "Weather Notifications"))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    3130,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        manager.createNotificationChannel(
            NotificationChannel(
                STATE,
                localText("实时监测", "Live Monitoring"),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        startForeground(LIVE_ID, status(localText("后台服务运行中", "Background service running")))
        scope.coroutineContext.cancelChildren()
        val config =
            try {
                JSONObject(String(subscriptionFile().readFully()))
            } catch (_: IOException) {
                stopSelf()
                return START_NOT_STICKY
            } catch (_: JSONException) {
                stopSelf()
                return START_NOT_STICKY
            }
        val subscriptions = config.getJSONArray("cities")
        if (subscriptions.length() == 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        repeat(subscriptions.length()) { i ->
            val setting = subscriptions.getJSONObject(i)
            scope.launch {
                listen(
                    config.optString("base_url", DEFAULT_RELAY),
                    config.getString("secret"),
                    setting,
                )
            }
        }
        return START_STICKY
    }

    private suspend fun listen(base: String, secret: String, setting: JSONObject) {
        val place = city(setting.getString("place"))
        val request =
            JSONObject()
                .put("lat", place.lat)
                .put("lon", place.lon)
                .put("weather", setting.getBoolean("weather"))
                .put("rain", setting.getBoolean("rain"))
        val journal = getSharedPreferences("receipt", MODE_PRIVATE)
        request.put("sample", journal.getString(place.key, ""))
        var nextRain = 0L
        var nextAlert = 0L

        while (currentCoroutineContext().isActive) {
            val response =
                try {
                    poll(base, secret, request)
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                } catch (_: SecurityException) {
                    android.util.Log.w(
                        "DeliveryService",
                        localText("配对已失效，请重新授权", "Pairing expired. Authorize again."),
                    )
                    delay(60000)
                    null
                }
            currentCoroutineContext().ensureActive()
            val sample = response?.optString("sample").orEmpty()
            if (sample.isNotEmpty() && sample != request.optString("sample")) {
                request.put("sample", sample)
                journal.edit().putString(place.key, sample).apply()
                val type = sample.substringAfter('/')
                if (setting.getBoolean(if (type == "warning") "weather" else "rain"))
                    showTest(place, type)
            }
            val now = System.currentTimeMillis()
            if (
                setting.getBoolean("weather") && (response?.has("cap") == true || now >= nextAlert)
            ) {
                dispatch(place, "weather")
                nextAlert = now + 300000
                if (response?.has("cap") == true) request.put("cap", response.getString("cap"))
            }
            if (setting.getBoolean("rain") && (response?.has("scan") == true || now >= nextRain)) {
                dispatch(place, "rain")
                nextRain = now + 180000
                if (response?.has("scan") == true) request.put("scan", response.getString("scan"))
            }
            delay(if (response == null) 15000 else 500)
        }
    }

    private fun dispatch(place: City, kind: String) {
        sendBroadcast(
            Intent(this, RefreshReceiver::class.java)
                .putExtra("city", place.toString())
                .putExtra("kind", kind)
        )
    }

    private fun showTest(place: City, type: String) {
        val (id, label) =
            when (type) {
                "rain_start" -> 3151 to localText("降雨开始", "Rain starts")
                "rain_end" -> 3152 to localText("降雨结束", "Rain ends")
                "warning" -> 3153 to localText("极端天气预警", "Severe Weather Alert")
                else -> return
            }
        if (
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        )
            return
        val channel = if (id == 3153) "weather_cap_v1" else "precipitation"
        manager.createNotificationChannel(
            NotificationChannel(
                channel,
                if (id == 3153) localText("气象预警", "Weather Alerts")
                else localText("降水开始和结束", "Precipitation Starts and Stops"),
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        manager.notify(
            place.key,
            id,
            Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle(localText("【测试】", "[Test] ") + place.displayName + " · " + label)
                .setContentText(localText("公网链路测试 · 非真实天气事件", "Relay test · Simulated event"))
                .setTimeoutAfter(120000)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this,
                        id,
                        Intent(this, MainActivity::class.java).putExtra("alert", place.toString()),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
                .build(),
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val place =
            context.saved().firstOrNull { it.toString() == intent.getStringExtra("city") } ?: return
        if (!context.useCloud()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.getStringExtra("kind")) {
                    "weather" ->
                        if (context.subscribed(place))
                            context.sendNotices(place, context.updatedBulletin(place).signals)
                    "rain" ->
                        if (context.rainOn(place)) {
                            val result = context.requestOutlook(place)
                            if (context.rainOn(place)) context.rainNotice(place, result, false)
                        }
                }
            } catch (_: IOException) {} catch (_: JSONException) {} catch (
                _: IllegalArgumentException) {} finally {
                pending.finish()
            }
        }
    }
}
