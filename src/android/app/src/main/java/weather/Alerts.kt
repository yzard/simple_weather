package weather.sky

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import java.net.URLEncoder
import java.time.*
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.*
import org.json.JSONObject
import org.w3c.dom.Element

const val SWIC = "https://severeweather.wmo.int"
private const val CHANNEL = "weather_cap_v1"
private const val JOB = 3107

data class Signal(
    val id: String,
    val title: String,
    val event: String,
    val body: String,
    val area: String,
    val issuer: String,
    val level: Int,
    val sent: Instant,
    val expires: Instant?,
    val link: String,
    val geometry: JSONObject,
    val observedUntil: Instant?,
)

fun warningQuery(place: City): String {
    val filter =
        "INTERSECTS(wkb_geometry,POINT(${place.lon} ${place.lat})) AND row_type NOT IN ('POINT','BOUNDARY')"
    return "$SWIC/f/wfs?service=WFS&version=1.0.0&request=GetFeature&typeName=local_postgis:postgis_geojsons&outputFormat=application/json&maxFeatures=80&cql_filter=" +
        URLEncoder.encode(filter, "UTF-8")
}

fun parseCap(xml: String, link: String, geometry: JSONObject, now: Instant): Signal? {
    require(!xml.contains("<!DOCTYPE", ignoreCase = true))
    val builder =
        DocumentBuilderFactory.newInstance()
            .apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }
            .newDocumentBuilder()
    val root = builder.parse(xml.byteInputStream()).documentElement
    fun Element.field(key: String) =
        getElementsByTagNameNS("*", key).item(0)?.textContent?.trim().orEmpty()
    if (
        root.field("status") != "Actual" ||
            root.field("scope") != "Public" ||
            root.field("msgType") !in setOf("Alert", "Update")
    )
        return null
    val nodes = root.getElementsByTagNameNS("*", "info")
    val info =
        (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .filter { it.field("category") in listOf("Met", "Geo", "Env", "Fire", "Safety") }
            .maxByOrNull {
                when (it.field("language").take(2)) {
                    weatherLanguage -> 2
                    "en",
                    "zh" -> 1
                    else -> 0
                }
            } ?: return null
    val expires =
        info
            .field("expires")
            .takeIf { it.isNotEmpty() }
            ?.let { OffsetDateTime.parse(it).toInstant() }
    if (expires != null && expires <= now) return null
    val event = info.field("event")
    val issuer = info.field("senderName").ifBlank { root.field("sender") }
    val body =
        listOf(info.field("description"), info.field("instruction"))
            .filter(String::isNotEmpty)
            .distinct()
            .joinToString("\n\n")
    return Signal(
        root.field("sender") + ":" + root.field("identifier"),
        info.field("headline").ifBlank { event },
        event,
        body,
        info.field("areaDesc"),
        issuer,
        listOf("Unknown", "Minor", "Moderate", "Severe", "Extreme")
            .indexOf(info.field("severity"))
            .coerceAtLeast(0),
        OffsetDateTime.parse(root.field("sent")).toInstant(),
        expires,
        link,
        geometry,
        observationEnd(now, expires, root.field("sent")) { info.field(it) },
    )
}

data class Bulletin(val signals: List<Signal>, val incomplete: Boolean)

internal suspend fun worldBulletin(place: City): Bulletin =
    withContext(Dispatchers.IO) {
        val response = JSONObject(fetch(warningQuery(place)))
        val features = response.getJSONArray("features")
        val paths =
            (0 until features.length())
                .map { features.getJSONObject(it) }
                .distinctBy { it.getJSONObject("properties").getString("capurl") }
        val results =
            paths.take(12).chunked(4).flatMap { batch ->
                batch
                    .map { feature ->
                        async {
                            runCatching {
                                val path = feature.getJSONObject("properties").getString("capurl")
                                require(
                                    Regex("[a-zA-Z0-9_./-]+[.]xml").matches(path) && ".." !in path
                                )
                                val url = "$SWIC/v2/cap-alerts/$path"
                                parseCap(
                                    fetch(url),
                                    url,
                                    feature.getJSONObject("geometry"),
                                    Instant.now(),
                                )
                            }
                        }
                    }
                    .awaitAll()
            }
        Bulletin(
            results
                .mapNotNull { it.getOrNull() }
                .distinctBy { it.id }
                .sortedByDescending { it.level },
            results.any { it.isFailure } ||
                paths.size > 12 ||
                response.optInt("numberMatched", 0) > features.length(),
        )
    }

fun Context.subscribed(place: City) = store().getBoolean("sub:" + place.key, false)

fun Context.subscribe(place: City, value: Boolean): Boolean {
    val jobs = getSystemService(JobScheduler::class.java)
    if (value && jobs.getPendingJob(JOB) == null) {
        val job =
            JobInfo.Builder(JOB, ComponentName(this, AlertService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(900000)
                .build()
        if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS) return false
    }
    store().edit().putBoolean("sub:" + place.key, value).apply()
    if (!value) {
        getSystemService(NotificationManager::class.java).cancel(place.key, JOB)
        if (saved().none { subscribed(it) }) jobs.cancel(JOB)
    }
    return true
}

@Synchronized
fun Context.sendNotices(place: City, signals: List<Signal>) {
    if (signals.isEmpty() || !subscribed(place) || place !in saved()) return
    val manager = getSystemService(NotificationManager::class.java)
    if (
        !manager.areNotificationsEnabled() ||
            (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED)
    )
        return
    manager.createNotificationChannel(
        NotificationChannel(
            CHANNEL,
            localText("气象预警", "Weather Alerts"),
            NotificationManager.IMPORTANCE_HIGH,
        )
    )
    if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE)
        return
    val key = "seen:" + place.key
    val seen = store().getStringSet(key, emptySet()).orEmpty()
    val fresh = signals.filterNot { it.id in seen }
    val first = fresh.firstOrNull() ?: return
    val open =
        PendingIntent.getActivity(
            this,
            place.key.hashCode(),
            Intent(this, MainActivity::class.java)
                .putExtra("alert", place.toString())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val text = fresh.joinToString("\n") { it.title + " · " + it.issuer }
    val notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentTitle(
                place.displayName +
                    " · " +
                    first.event +
                    if (fresh.size > 1)
                        (if (usesChinese) " 等 ${fresh.size} 条预警" else " · ${fresh.size} alerts")
                    else ""
            )
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(
                (first.expires?.toEpochMilli()?.minus(System.currentTimeMillis()) ?: 3600000L)
                    .coerceIn(1000L, 86400000L)
            )
            .build()
    manager.notify(place.key, JOB, notification)
    store()
        .edit()
        .putStringSet(key, (seen.toList() + fresh.map { it.id }).takeLast(150).toSet())
        .apply()
}

class AlertService : JobService() {
    private var task: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        task =
            CoroutineScope(Dispatchers.Main).launch {
                var retry = false
                for (place in saved().filter { subscribed(it) }) {
                    ensureActive()
                    try {
                        val report = updatedBulletin(place)
                        sendNotices(place, report.signals)
                        retry = retry || report.incomplete
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        retry = true
                    }
                }
                jobFinished(params, retry)
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return true
    }
}

fun Context.openWeb(address: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(
                this,
                localText("请先安装浏览器", "Install a web browser first"),
                Toast.LENGTH_SHORT,
            )
            .show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WarningCard(
    place: City,
    zone: ZoneId,
    report: Bulletin?,
    loading: Boolean,
    embedded: Boolean,
    retry: () -> Unit,
) {
    val context = LocalContext.current
    var enabled by remember(place) { mutableStateOf(context.subscribed(place)) }
    var show by remember(place) { mutableStateOf(false) }
    val list = report?.signals.orEmpty()
    fun change(value: Boolean) {
        if (context.subscribe(place, value)) {
            enabled = value
            if (!value) {
                context.store().edit().remove("live:" + place.key).apply()
                context.updateWatch()
            }
            if (value) {
                context.sendNotices(place, list)
                if (context.useCloud()) context.updateWatch()
            }
        } else
            Toast.makeText(
                    context,
                    localText("系统未能安排后台检查", "Could not schedule background checks"),
                    Toast.LENGTH_LONG,
                )
                .show()
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) change(true)
            else
                Toast.makeText(
                        context,
                        localText("未启用通知，可在系统设置中打开", "Enable notifications in Settings"),
                        Toast.LENGTH_LONG,
                    )
                    .show()
        }
    val headline =
        when {
            list.isNotEmpty() -> list.first().title
            loading -> localText("正在查询区域预警…", "Checking local alerts…")
            report == null || report.incomplete -> localText("预警数据暂不可用", "Alerts unavailable")
            else -> localText("此坐标暂无匹配的预警", "No matching alerts for this location")
        }
    val headlineContent: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().clickable { show = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.severe_weather), null, tint = Color.White)
                Spacer(Modifier.width(5.dp))
                Text(
                    if (embedded) headline else localText("恶劣天气", "Severe Weather"),
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
            }
            if (!embedded) Text(headline, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2)
            Text(
                list.first().issuer.ifBlank { "WMO" },
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = Color.White.copy(.7f),
                maxLines = 1,
            )
        }
    }
    if (list.isNotEmpty()) {
        if (embedded) headlineContent()
        else
            FoldingSurface(14.dp, 10.dp, true, localText("天气提醒", "Weather Notifications"), null) {
                headlineContent()
            }
    } else
        GlassCard {
            Row(
                Modifier.fillMaxWidth().clickable { show = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (usesChinese)
                            "气象预警  ·  ${if (nwsCandidate(place)) "WMO + NWS" else "WMO"}"
                        else "Weather Alerts · ${if (nwsCandidate(place)) "WMO + NWS" else "WMO"}"),
                        color = if (list.isEmpty()) Color.White.copy(.76f) else Color(0xffffce67),
                        fontSize = 14.sp,
                    )
                    Text(headline, fontSize = 16.sp, maxLines = 3)
                }
                TextButton(onClick = { show = true }) {
                    Text(
                        if (list.isEmpty()) localText("设置", "Settings")
                        else (if (usesChinese) "${list.size} 条 ›" else "${list.size} ›"),
                        color = Color.White,
                    )
                }
            }
        }
    if (show)
        ModalBottomSheet(
            onDismissRequest = { show = false },
            sheetState = rememberModalBottomSheetState(true),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        place.displayName + localText(" · 预警通知", " · Alerts"),
                        Modifier.weight(1f),
                        fontSize = 22.sp,
                    )
                    Switch(
                        enabled,
                        { on ->
                            if (
                                on &&
                                    Build.VERSION.SDK_INT >= 33 &&
                                    context.checkSelfPermission(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                            )
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else change(on)
                        },
                    )
                }
                RainSettings(place)
                Text(
                    localText(
                        "开启后按保存的坐标定期检查，计划每 15 分钟一次。系统省电和网络可能延迟通知。请以当地政府和气象部门发布为准。",
                        "Checks saved coordinates about every 15 minutes. Battery and network restrictions may delay alerts. Follow local authorities and weather services.",
                    ),
                    fontSize = 14.sp,
                )
                if (
                    enabled &&
                        !context
                            .getSystemService(NotificationManager::class.java)
                            .areNotificationsEnabled()
                )
                    Text(
                        localText(
                            "系统通知已关闭，请在设置中开启。",
                            "Notifications are off. Enable them in Settings.",
                        ),
                        color = Color.Yellow,
                    )
                key(enabled) { LiveSettings(place, enabled) }
                if (list.isEmpty()) Text(headline, Modifier.padding(vertical = 12.dp))
                if (report?.incomplete == true)
                    Text(
                        localText("部分预警未能加载", "Some alerts could not be loaded"),
                        color = Color.Yellow,
                    )
                val format =
                    DateTimeFormatter.ofPattern(localText("MM月dd日 HH:mm", "MMM d HH:mm"))
                        .withZone(zone)
                list.forEach { notice ->
                    DividerLine()
                    Text(notice.title, fontSize = 19.sp)
                    val level =
                        listOf(
                            localText("未标注", "Unknown"),
                            localText("轻微", "Minor"),
                            localText("中等", "Moderate"),
                            localText("严重", "Severe"),
                            localText("极端", "Extreme"),
                        )[notice.level]
                    Text(
                        (if (usesChinese)
                            "${notice.issuer} · ${notice.area}\nCAP $level · 发布 ${format.format(notice.sent)}"
                        else
                            "${notice.issuer} · ${notice.area}\nCAP $level · Issued ${format.format(notice.sent)}"),
                        color = Color(0xffffcc66),
                    )
                    notice.expires?.let {
                        Text(
                            (if (usesChinese) "有效至 ${format.format(it)}"
                            else "Until ${format.format(it)}")
                        )
                    }
                    Text(notice.body, Modifier.padding(vertical = 10.dp))
                    TextButton(onClick = { context.openWeb(notice.link) }) {
                        Text(localText("查看原始公告", "Original bulletin"))
                    }
                    TextButton({
                        context.openWeb(
                            "https://www.bing.com/news/search?q=" +
                                Uri.encode(place.displayName + " " + notice.event)
                        )
                    }) {
                        Text(localText("搜索相关新闻 ↗", "Related news ↗"))
                    }
                }
                Text(
                    localText(
                        "世界气象组织 SWIC 汇集各地发布机构的预警。并非所有地区都提供完整数据，无匹配不表示没有风险。",
                        "WMO SWIC collects official warnings. Coverage varies. No matches does not mean there is no risk.",
                    )
                )
                Row {
                    TextButton(onClick = { context.openWeb(SWIC) }) {
                        Text(localText("全球预警地图", "Global warning map"))
                    }
                    TextButton(onClick = retry) { Text(localText("刷新", "Refresh")) }
                }
            }
        }
}
