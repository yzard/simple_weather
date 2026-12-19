package weather.sky

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.net.URL
import java.time.*
import kotlinx.coroutines.*

internal const val WATCH = "monitoring"
private const val RAIN = "precipitation"

fun Context.rainOn(city: City) = store().getBoolean("rain:" + city.key, false)

fun Context.liveOn(city: City) = subscribed(city) && store().getBoolean("live:" + city.key, false)

fun Context.updateWatch() {
    val service = Intent(this, WatchService::class.java)
    configureCloud()
    if (!useCloud() && saved().any { rainOn(it) || liveOn(it) }) startForegroundService(service)
    else stopService(service)
}

fun Context.removeWatch(city: City) {
    store()
        .edit()
        .remove("live:" + city.key)
        .remove("rain:" + city.key)
        .remove("state:" + city.key)
        .apply()
    subscribe(city, false)
    updateWatch()
}

fun transition(previous: Boolean?, forecast: Outlook): String? {
    if (previous != null && previous != forecast.wet)
        return if (forecast.wet) localText("降水已开始", "Precipitation has started")
        else localText("降水已结束", "Precipitation has stopped")
    if (forecast.change?.let { it <= 10 } == true) return forecast.caption()
    return null
}

class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?) = null

    private fun open(city: City?) =
        PendingIntent.getActivity(
            this,
            city?.key?.hashCode() ?: 0,
            Intent(this, MainActivity::class.java)
                .putExtra("alert", city?.toString())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun banner(body: String) =
        Notification.Builder(this, WATCH)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentTitle(localText("天气提醒运行中", "Weather alerts active"))
            .setContentText(body)
            .setContentIntent(open(null))
            .build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        manager.createNotificationChannel(
            NotificationChannel(
                WATCH,
                localText("监测状态", "Monitoring Status"),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        manager.createNotificationChannel(
            NotificationChannel(
                RAIN,
                localText("降水开始和结束", "Precipitation Starts and Stops"),
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        startForeground(3110, banner(localText("正在检查已订阅的位置", "Checking subscribed locations")))
        scope.coroutineContext.cancelChildren()
        for (city in saved()) {
            if (rainOn(city))
                scope.launch {
                    while (isActive && rainOn(city)) {
                        val forecast = runCatching { requestOutlook(city) }.getOrNull()
                        ensureActive()
                        if (forecast != null && rainOn(city)) rainNotice(city, forecast)
                        delay(if (forecast == null) 60000 else 300000)
                    }
                }
            if (liveOn(city))
                scope.launch {
                    val base = store().getString("relay", "").orEmpty()
                    while (isActive && liveOn(city)) {
                        try {
                            if (base.isEmpty()) {
                                sendNotices(city, updatedBulletin(city).signals)
                                delay(120000)
                            } else {
                                URL("$base/watch/${city.key}")
                                    .openConnection()
                                    .apply {
                                        connectTimeout = 8000
                                        readTimeout = 45000
                                        reserveRequest(Provider.Relay, 1, false)
                                        checkThrottle(Provider.Relay)
                                    }
                                    .getInputStream()
                                    .bufferedReader()
                                    .use { stream ->
                                        while (isActive && liveOn(city)) {
                                            val line = stream.readLine() ?: break
                                            ensureActive()
                                            if (line == "data: refresh") {
                                                val signals = updatedBulletin(city).signals
                                                ensureActive()
                                                sendNotices(city, signals)
                                                store()
                                                    .edit()
                                                    .putLong(
                                                        "push:" + city.key,
                                                        System.currentTimeMillis(),
                                                    )
                                                    .apply()
                                            }
                                        }
                                    }
                                delay(15000)
                            }
                        } catch (e: Exception) {
                            ensureActive()

                            delay(30000)
                        }
                    }
                }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

@Composable
fun LiveSettings(city: City, enabled: Boolean) {
    val c = LocalContext.current
    var relay by remember { mutableStateOf(c.store().getString("relay", "").orEmpty()) }
    var active by remember { mutableStateOf(c.liveOn(city)) }
    var last by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        while (active) {
            last = c.store().getLong("push:" + city.key, 0)
            delay(1500)
        }
    }
    if (!enabled) return
    if (c.useCloud()) {
        Text(
            localText(
                "已启用公网中继 · WMO 公告变更后自动复核",
                "Relay active · Rechecks when WMO bulletins change",
            )
        )
        return
    }
    val valid =
        relay.isEmpty() ||
            relay == "http://127.0.0.1:8765" ||
            runCatching {
                    val url = URL(relay)
                    url.protocol == "https" &&
                        url.host.isNotBlank() &&
                        url.userInfo == null &&
                        url.query == null &&
                        url.ref == null
                }
                .getOrDefault(false)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(localText("持续监测预警", "Monitor Alerts"), Modifier.weight(1f))
        Switch(
            active,
            { value ->
                c.store()
                    .edit()
                    .putBoolean("live:" + city.key, value)
                    .putString("relay", relay)
                    .apply()
                if (!value) {
                    last = 0L
                    c.store().edit().remove("push:" + city.key).apply()
                }
                active = value
                c.updateWatch()
            },
            enabled = valid,
        )
    }
    OutlinedTextField(
        relay,
        { relay = it.trim().trimEnd('/') },
        enabled = !active,
        singleLine = true,
        label = { Text(localText("共享中继地址（可选）", "Shared Relay URL (optional)")) },
        isError = !valid,
    )
    Text(
        localText(
            "留空时每 2 分钟查询。填写自建 HTTPS 服务后，所有持续监测城市的坐标将发送到该服务，接收变更推送。保持常驻通知会增加耗电。",
            "Leave blank to check every 2 minutes. A custom HTTPS relay receives coordinates for all monitored cities. Continuous monitoring uses more battery.",
        ),
        fontSize = 13.sp,
    )
    if (active && relay.isNotEmpty())
        Text(
            if (last > 0)
                localText("最近推送 ", "Last event ") +
                    clock(
                        LocalDateTime.ofInstant(Instant.ofEpochMilli(last), ZoneId.systemDefault())
                    )
            else localText("等待中继推送…", "Waiting for relay…")
        )
}

@Composable
fun RainSettings(city: City) {
    val c = LocalContext.current
    var on by remember(city) { mutableStateOf(c.rainOn(city)) }
    fun change(value: Boolean) {
        if (!value)
            for (id in 3111..3113) c.getSystemService(NotificationManager::class.java)
                .cancel(city.key, id)
        on = value
        c.store()
            .edit()
            .putBoolean("rain:" + city.key, value)
            .remove("state:" + city.key + "at")
            .remove("state:" + city.key + "next")
            .apply()
        c.updateWatch()
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) change(true)
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(localText("降水提醒", "Precipitation Alerts"), Modifier.weight(1f))
        Text(localText("开始和结束提醒", "Start and stop alerts"), fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Switch(
            on,
            { v ->
                if (
                    v &&
                        Build.VERSION.SDK_INT >= 33 &&
                        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                )
                    grant.launch(Manifest.permission.POST_NOTIFICATIONS)
                else change(v)
            },
        )
    }
    if (on)
        Text(
            localText(
                "约每 5 分钟检查一次，预计变化前 10 分钟内提醒。系统休眠或网络可能延迟。",
                "Checks about every 5 minutes and warns up to 10 minutes ahead. Sleep and network conditions may delay alerts.",
            ),
            fontSize = 12.sp,
        )
}

internal fun showRainForecast(code: Int, forecast: Outlook?): Boolean =
    code in 51..67 ||
        code in 71..77 ||
        code in 80..86 ||
        code in 95..99 ||
        forecast?.rates?.any { it >= .1 } == true

internal fun needsMinuteForecast(code: Int, hours: List<Hour>): Boolean =
    showRainForecast(code, null) || hours.take(2).any {
        showRainForecast(it.code, null) || (it.metrics[Metric.Amount] ?: 0) > 0
    }

@Composable
internal fun RainCard(
    city: City,
    data: Forecast,
    active: Boolean,
    onVisibility: (Boolean) -> Unit,
    warning: (@Composable () -> Unit)?,
) {
    val code = data.code
    val visibility by rememberUpdatedState(onVisibility)
    val context = LocalContext.current
    var result by remember(city) { mutableStateOf<Outlook?>(null) }
    var failed by remember(city) { mutableStateOf(false) }
    LaunchedEffect(city, data, active) {
        if (!active) return@LaunchedEffect
        while (isActive) {
            val saved = withContext(Dispatchers.IO) { context.cachedOutlook(city, data) }
            val expected = needsMinuteForecast(code, data.upcoming)
            result = saved
            failed = false
            if (saved == null && expected) {
                delay(450)
                result = withContext(Dispatchers.IO) {
                    runCatching { context.requestOutlook(city) }.getOrNull()
                }
                failed = result == null
            }
            delay(if (failed) 60_000L else 300_000L)
        }
    }

    val visible = showRainForecast(code, result)
    LaunchedEffect(visible) { visibility(visible) }
    if (!visible) {
        warning?.invoke()
        return
    }
    val snow = data.snowSoon()
    val kind = if (snow) localText("降雪", "Snow") else localText("降雨", "Rain")
    var expanded by remember(city) { mutableStateOf(false) }
    RainSurface(weatherScene(city, data)) {
        val o = result
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (snow) {
                    Symbol(73, true, 20.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    if (snow) localText("降雪预报", "Snow Forecast")
                    else localText("☂  降雨预报", "☂  Rain Forecast"),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                )
            }
            if (o == null) {
                if (failed)
                    Text(
                        localText("分钟预报暂不可用，将自动重试", "Minute forecast unavailable. Retrying automatically."),
                        fontSize = 13.sp,
                    )
                else Box(Modifier.padding(vertical = 12.dp)) { PlaceholderBar(128.dp, 12.dp) }
            } else {
                Text(o.periodText(kind), fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(6.dp))
                MinuteChart(o, snow, warning != null)
                if (expanded)
                    Text(
                        (if (o.radar) localText("RainViewer · 雷达外推", "RainViewer · Radar estimate")
                        else
                            localText(
                                "Open-Meteo · 15 分钟模型分段估计",
                                "Open-Meteo · 15-minute estimate",
                            )) +
                            localText(" · 峰值 ", " · Peak ") +
                            measure(Metric.Amount, o.rates.max()) +
                            "/h",
                        fontSize = 12.sp,
                    )
            }
        }
        if (warning != null) {
            Spacer(Modifier.height(7.dp))
            HorizontalDividerLine()
            Spacer(Modifier.height(6.dp))
            warning()
        }
    }
}

fun Context.rainNotice(city: City, o: Outlook, demo: Boolean = false) {
    if (!demo) updateWidgetOutlook(city, o)
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            RAIN,
            localText("降水开始和结束", "Precipitation Starts and Stops"),
            NotificationManager.IMPORTANCE_HIGH,
        )
    )
    val open =
        PendingIntent.getActivity(
            this,
            city.key.hashCode(),
            Intent(this, MainActivity::class.java)
                .putExtra("alert", city.toString())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val key = (if (demo) "demo:" else "state:") + city.key
    val prev =
        store().getBoolean(key, false).takeIf { o.start - store().getLong(key + "at", 0) in 1..900 }
    val text = transition(if (demo) o.wet else prev, o)
    val upcoming = if (o.wet) "停" else "始"
    val send =
        text != null &&
            (demo ||
                prev != null && prev != o.wet ||
                store().getString(key + "next", "") != upcoming)
    if (
        send &&
            (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED)
    ) {
        manager.notify(
            city.key,
            if (demo) if (o.wet) 3113 else 3112 else 3111,
            Notification.Builder(this, RAIN)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle(
                    (if (demo) localText("【测试】", "[Test] ") else "") +
                        city.displayName +
                        " · " +
                        text
                )
                .setContentText(
                    if (demo) localText("模拟降水，仅用于验证提醒", "Simulated precipitation for testing")
                    else if (o.radar) localText("雷达外推估计", "Radar estimate")
                    else localText("15 分钟模型估计", "15-minute estimate")
                )
                .setContentIntent(open)
                .setTimeoutAfter(900000)
                .setAutoCancel(true)
                .build(),
        )
    }
    store()
        .edit()
        .putBoolean(key, o.wet)
        .putLong(key + "at", o.start)
        .putString(
            key + "next",
            if (text != null && (prev == null || prev == o.wet)) upcoming else "",
        )
        .apply()
}

@Composable
internal fun RainTestItems(close: () -> Unit) {
    val context = LocalContext.current
    var ending by remember { mutableStateOf(false) }
    fun sample(wet: Boolean) {
        context.rainNotice(
            context.selected(),
            Outlook(Instant.now().epochSecond, List(60) { if ((it < 8) == wet) .6 else 0.0 }, true),
            true,
        )
        close()
    }
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) sample(ending)
        }
    for (wet in listOf(false, true)) {
        DropdownMenuItem(
            text = {
                Text(
                    if (wet) localText("测试雨停提醒", "Test End Alert")
                    else localText("测试降水开始提醒", "Test Start Alert")
                )
            },
            onClick = {
                if (
                    Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                ) {
                    ending = wet
                    grant.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else sample(wet)
            },
        )
    }
}
