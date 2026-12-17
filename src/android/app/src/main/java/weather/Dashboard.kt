package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.window.layout.FoldingFeature
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun Dashboard(
    place: City,
    data: Forecast,
    f: Boolean,
    hinge: FoldingFeature?,
    error: Boolean,
    active: Boolean,
    fullMap: Boolean,
    setMap: (Boolean) -> Unit,
    refresh: () -> Unit,
    select: (Day) -> Unit,
    choose: (City) -> Unit,
) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        prepareScroll()
    }
    val primary = rememberScrollState()
    val secondary = rememberScrollState()
    val scrolling =
        remember(primary, secondary) {
            { primary.isScrollInProgress || secondary.isScrollInProgress }
        }
    val context = androidx.compose.ui.platform.LocalContext.current
    var air by remember(place) { mutableStateOf<Pair<Int, Double>?>(null) }
    LaunchedEffect(place, data) {
        val result =
            withContext(Dispatchers.IO) {
                runCatching {
                        val saved =
                            context.store().getString("air:" + place.key, null)
                                ?: return@runCatching null
                        if (data.norway || data.age() > 120) return@runCatching null
                        val result = JSONObject(saved)
                        (if (data.chinaAir()) chinaIndex(result, -1) ?: return@runCatching null
                        else result.getInt("us_aqi")) to result.getDouble("pm2_5")
                    }
                    .getOrNull()
            }
        awaitForecastIdle(scrolling)
        air = result
    }
    var report by remember(place) { mutableStateOf<Bulletin?>(null) }
    var loadingAlerts by remember(place) { mutableStateOf(true) }
    val alertScope = rememberCoroutineScope()
    LaunchedEffect(place, data, active) {
        if (!active) return@LaunchedEffect
        report = context.storedBulletin(place)
        if (report?.incomplete != false) {
            loadingAlerts = report == null
            delay(650)
            val saved = report
            report = runCatching { context.demandBulletin(place) }.getOrElse { saved }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
        }
        loadingAlerts = false
    }
    var wet by remember(place, data.updated) { mutableStateOf(showRainForecast(data.code, null)) }
    val alerts: @Composable () -> Unit = {
        WarningCard(
            place,
            data.zone,
            report,
            loadingAlerts,
            wet && !report?.signals.isNullOrEmpty(),
        ) {
            alertScope.launch {
                loadingAlerts = true
                val incoming = runCatching { context.demandBulletin(place) }.getOrNull()
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (incoming != null) report = incoming
                loadingAlerts = false
                if (incoming != null) context.sendNotices(place, incoming.signals)
            }
        }
    }
    val today = data.days.first()
    fun t(n: Int) = temperature(n, f)
    var mode by remember(place) { mutableStateOf(ForecastMode.Conditions) }
    val airCard: @Composable () -> Unit = {
        air?.takeIf { it.first > 0 }
            ?.let { (aqi, particles) ->
                val cn = data.chinaAir()
                val level =
                    if (cn) chinaLevels[airLevel(aqi)]
                    else
                        listOf(
                            localText("优", "Excellent"),
                            localText("良", "Good"),
                            localText("敏感人群不健康", "Unhealthy for sensitive groups"),
                            localText("不健康", "Unhealthy"),
                            localText("非常不健康", "Very unhealthy"),
                            localText("危险", "Hazardous"),
                        )[airLevel(aqi)]
                var expanded by remember(place) { mutableStateOf(false) }
                FoldingSurface(14.dp, 8.dp, true, localText("空气质量", "Air Quality"), null) {
                    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                        if (!cn)
                            Text(
                                localText("空气质量", "Air Quality"),
                                fontSize = 12.sp,
                                color = Color.White.copy(.65f),
                            )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "$aqi - $level",
                                Modifier.weight(1f),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (expanded)
                                Text(localText("收起", "Collapse"), color = Color.White.copy(.65f))
                        }
                        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                            val colors =
                                listOf(
                                    Color(0xff59d986),
                                    Color(0xffeddb55),
                                    Color(0xfff79938),
                                    Color(0xffef4751),
                                    Color(0xffa35cd4),
                                    Color(0xff8f2349),
                                )
                            drawLine(
                                Brush.horizontalGradient(colors),
                                Offset(0f, center.y),
                                Offset(size.width, center.y),
                                4.dp.toPx(),
                                StrokeCap.Round,
                            )
                            val point =
                                Offset(size.width * (aqi / 300f).coerceIn(.012f, .988f), center.y)
                            drawCircle(Color.Black.copy(.55f), 5.dp.toPx(), point)
                            drawCircle(Color.White, 3.5.dp.toPx(), point)
                        }
                        Text(
                            localText("当前空气质量指数（", "Current AQI (") +
                                (if (cn) localText("中国", "CN") else localText("美国", "US")) +
                                (if (usesChinese) "）为 $aqi。" else ") is $aqi."),
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                        )
                        if (expanded)
                            Text(
                                (if (usesChinese) "CAMS 模型估算  ·  PM2.5  $particles µg/m³"
                                else "CAMS estimate · PM2.5  $particles µg/m³"),
                                fontSize = 12.sp,
                                color = Color.White.copy(.7f),
                            )
                    }
                    if (expanded) AirTrend(place, aqi, cn)
                }
            }
    }
    val header: @Composable (Boolean) -> Unit = { wide ->
        if (data.norway)
            Text(
                (if (usesChinese) "MET Norway · 备用预报 · ${data.zone.id} · 高低温按可用时段估算"
                else "MET Norway · Backup · ${data.zone.id} · Estimated highs and lows"),
                fontSize = 12.sp,
            )
        if (error || data.age() > 90)
            TextButton(onClick = refresh) {
                Text(
                    (if (usesChinese) "缓存 · ${clock(data.updated)}   重试"
                    else "Saved · ${clock(data.updated)}   Retry"),
                    color = Color.White,
                )
            }
        CardSplash(data.scene())

        RainCard(place, data, active, { wet = it }, if (report?.signals.isNullOrEmpty()) null else alerts)
        if (data.chinaAir()) airCard()
        FoldingSurface(
            0.dp,
            7.dp,
            true,
            localText("逐小时预报", "Hourly Forecast"),
            { ModeSwitch(mode) { mode = it } },
        ) {
            ForecastPanel(data, f, mode) { mode = it }
        }
        if (wide)
            WeatherMap(
                place,
                data,
                air?.first ?: 0,
                wet,
                true,
                f,
                active,
                fullMap,
                setMap,
                report?.signals.orEmpty(),
                scrolling,
                choose,
            )
    }
    val lower: @Composable (Boolean) -> Unit = { wide ->
        FoldingSurface(14.dp, 0.dp, pinHeader = false, heading = null, controls = null) {
            DailyPanel(data, f, mode, select)
        }
        if (!wide)
            WeatherMap(
                place,
                data,
                air?.first ?: 0,
                wet,
                false,
                f,
                active,
                fullMap,
                setMap,
                report?.signals.orEmpty(),
                scrolling,
                choose,
            )
        var solarDetails by remember(place) { mutableStateOf(false) }

        var climate by remember(place) { mutableStateOf<Climate?>(null) }
        var climateError by remember(place) { mutableStateOf(false) }
        var retry by remember(place) { mutableIntStateOf(0) }
        var climateVisible by remember(place) { mutableStateOf(false) }
        LaunchedEffect(place, retry, active, climateVisible) {
            if (!active || !climateVisible || climate != null) return@LaunchedEffect
            climateError = false
            // Avoid starting an archive download for pages crossed during a swipe.
            delay(1500)
            val result = runCatching { loadClimate(context, place) }.getOrNull()
            awaitForecastIdle(scrolling)
            climate = result
            climateError = result == null
        }
        val normal =
            remember(climate, data.displayTime) { climate?.on(data.displayTime.toLocalDate()) }
        val delta = normal?.let { ((today.high - it.high) * (if (f) 1.8 else 1.0)).roundToInt() }
        val amount = remember(data) { data.accumulation() }
        val uv = today.uv
        val entries =
            listOf(
                    remember(place, today) {
                            solarLabel(place, today.rise.toLocalDate().atStartOfDay(data.zone))
                        }
                        ?.let {
                            Triple(
                                localText("日照", "Daylight"),
                                it,
                                localText("当地太阳周期", "Local solar cycle"),
                            )
                        }
                        ?: if (data.daylight)
                            Triple(
                                localText("日落", "Sunset"),
                                clock(today.set),
                                (if (usesChinese) "日出  ${clock(today.rise)}"
                                else "Sunrise  ${clock(today.rise)}"),
                            )
                        else
                            Triple(
                                localText("日出", "Sunrise"),
                                clock(
                                    if (data.displayTime > today.set)
                                        data.days.getOrNull(1)?.rise ?: today.rise
                                    else today.rise
                                ),
                                (if (usesChinese) "日落  ${clock(today.set)}"
                                else "Sunset  ${clock(today.set)}"),
                            ),
                    if (data.norway) null
                    else
                        Triple(
                            localText("紫外线指数", "UV Index"),
                            "$uv",
                            when {
                                uv < 3 -> localText("低", "Low")
                                uv < 6 -> localText("中等", "Moderate")
                                uv < 8 -> localText("高", "High")
                                uv < 11 -> localText("很高", "Very High")
                                else -> localText("极高", "Extreme")
                            } + localText(" · 今日最高", " · Daily peak"),
                        ),
                    if (data.norway) null
                    else
                        Triple(
                            localText("体感温度", "Feels Like"),
                            t(data.value("apparent_temperature")),
                            (if (usesChinese) "实际气温 ${t(data.temp)}" else "Actual ${t(data.temp)}"),
                        ),
                    Triple(
                        localText("历史平均", "Averages"),
                        delta?.let { (if (it > 0) "+" else "") + "$it°" } ?: "—",
                        normal?.let {
                            localText("同期最高 ", "Average high ") + t(it.high.roundToInt())
                        } ?: localText("暂无同期数据", "No history available"),
                    ),
                    amount?.let {
                        Triple(
                            localText("降水量", "Precipitation"),
                            measure(Metric.Amount, it.amount),
                            it.label +
                                (it.next?.let { n ->
                                    localText(" · 未来24小时 ", " · Next 24 h ") +
                                        measure(Metric.Amount, n)
                                } ?: ""),
                        )
                    },
                    if (data.norway) null
                    else
                        Triple(
                            localText("能见度", "Visibility"),
                            measure(Metric.Visibility, data.value("visibility") / 1000.0),
                            localText("水平能见距离", "Horizontal range"),
                        ),
                    Triple(
                        localText("湿度", "Humidity"),
                        "${data.value("relative_humidity_2m")}%",
                        if (data.current.has("dew_point_2m"))
                            (if (usesChinese) "露点 ${t(data.value("dew_point_2m"))}"
                            else "Dew point ${t(data.value("dew_point_2m"))}")
                        else localText("相对湿度", "Relative humidity"),
                    ),
                    Triple(
                        localText("气压", "Pressure"),
                        measure(Metric.Pressure, data.value("pressure_msl")),
                        localText("海平面", "Sea level"),
                    ),
                )
                .filterNotNull()
        val prominent = data.feelsDifferent()
        val metricCard: @Composable (Triple<String, String, String>) -> Unit =
            { (title, value, caption) ->
                Box(
                    Modifier.fillMaxWidth()
                        .then(
                            if (
                                title == localText("日落", "Sunset") ||
                                    title == localText("日出", "Sunrise") ||
                                    title == localText("日照", "Daylight")
                            )
                                Modifier.clickable { solarDetails = !solarDetails }
                            else Modifier
                        )
                ) {
                    GlassCard {
                        Column(Modifier.fillMaxWidth().heightIn(min = 148.dp)) {
                            Text(title, color = Color.White.copy(.75f), fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(value, fontSize = 26.sp, fontWeight = FontWeight.Light)
                            if (title == localText("气压", "Pressure"))
                                PressureDial(data.value("pressure_msl"))
                            if (
                                title == localText("日落", "Sunset") ||
                                    title == localText("日出", "Sunrise")
                            )
                                SolarCurve(data)
                            if (title == localText("体感温度", "Feels Like") && prominent)
                                FeelsScale(data, f)
                            Spacer(Modifier.height(11.dp))
                            if (title == localText("紫外线指数", "UV Index"))
                                Box(
                                    Modifier.fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    Color.Green,
                                                    Color.Yellow,
                                                    Color.Red,
                                                    Color.Magenta,
                                                )
                                            )
                                        )
                                ) {
                                    Box(
                                        Modifier.fillMaxWidth((uv / 12f).coerceIn(.05f, 1f))
                                            .height(5.dp),
                                        contentAlignment = Alignment.CenterEnd,
                                    ) {
                                        Box(Modifier.size(5.dp).background(Color.White))
                                    }
                                }
                            Spacer(Modifier.height(10.dp))
                            Text(caption, fontSize = 13.sp)
                        }
                    }
                }
            }

        val rows: @Composable (List<Triple<String, String, String>>) -> Unit = { cards ->
            cards.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { card -> Box(Modifier.weight(1f)) { metricCard(card) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        val compact = prominent && data.mapLayer(air?.first ?: 0, wet) == Layer.Wind
        if (compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { metricCard(entries[2]) }
                Box(Modifier.weight(1f)) { WindSummary(data, true) }
            }
        } else if (prominent) rows(entries.subList(2, 4))
        if (!data.chinaAir()) airCard()
        if (!compact) WindSummary(data, false)
        val companion: (@Composable () -> Unit)? =
            if (compact) {
                { metricCard(entries.first()) }
            } else null
        Astronomy(place, data, solarDetails, companion) { solarDetails = false }
        rows(
            when {
                compact -> listOf(entries[1], entries[3]) + entries.drop(4)
                prominent -> entries.take(2) + entries.drop(4)
                else -> entries
            }
        )
        if (report?.signals.isNullOrEmpty()) alerts()
        MapFooter(place)
        NationalWeather(place, data, f)
        Box(Modifier.onGloballyPositioned { climateVisible = !it.boundsInWindow().isEmpty }) {
            ClimateCard(place, data, f, climate, climateError) { retry++ }
        }
        TextButton(onClick = refresh, modifier = Modifier.fillMaxWidth()) {
            Text(
                (if (data.norway) "MET Norway" else "Open-Meteo") +
                    "  ·  ${clock(data.updated)}  ↻",
                color = Color.White,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(
                onClick = { context.openWeb("https://www.eso.org/public/images/eso0932a/") }
            ) {
                Text(
                    localText("星空改编自 ESO/S. Brunier", "Sky adapted from ESO/S. Brunier"),
                    color = Color.White.copy(.75f),
                    fontSize = 12.sp,
                )
            }
            TextButton(
                onClick = { context.openWeb("https://creativecommons.org/licenses/by/4.0/") }
            ) {
                Text("CC BY 4.0", color = Color.White.copy(.75f), fontSize = 12.sp)
            }
        }
    }
    ForecastFrame(place, data, f, hinge, primary, secondary, header, lower)
}

@Composable
internal fun ForecastPlaceholder(
    place: City,
    f: Boolean,
    hinge: FoldingFeature?,
    error: Boolean,
    retry: () -> Unit,
) {
    ForecastFrame(
        place,
        null,
        f,
        hinge,
        rememberScrollState(),
        rememberScrollState(),
        {
            if (error)
                TextButton(onClick = retry, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        localText("暂时无法获取天气 · 轻触重试", "Weather unavailable · Tap to retry"),
                        color = Color.White,
                    )
                }
            GlassCard {
                Text(
                    localText("逐小时预报", "Hourly Forecast"),
                    fontSize = 13.sp,
                    color = Color.White.copy(.7f),
                )
                Row(
                    Modifier.fillMaxWidth().height(111.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(7) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(15.dp),
                        ) {
                            PlaceholderBar(24.dp, 9.dp)
                            PlaceholderBar(20.dp, 18.dp)
                            PlaceholderBar(17.dp, 10.dp)
                        }
                    }
                }
            }
        },
        {
            GlassCard {
                Text(
                    localText("十日天气预报", "10-Day Forecast"),
                    fontSize = 13.sp,
                    color = Color.White.copy(.7f),
                )
                repeat(10) { index ->
                    Row(
                        Modifier.fillMaxWidth().height(45.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        PlaceholderBar(36.dp, 12.dp)
                        PlaceholderBar(22.dp, 16.dp)
                        PlaceholderBar(21.dp, 10.dp)
                        PlaceholderBar(85.dp, 6.dp)
                        PlaceholderBar(21.dp, 10.dp)
                    }
                    if (index < 9) HorizontalDividerLine()
                }
            }
        },
    )
}

@Composable
internal fun PlaceholderBar(width: Dp, height: Dp) {
    Spacer(
        Modifier.size(width, height).background(Color.White.copy(.17f), RoundedCornerShape(6.dp))
    )
}

@Composable
private fun ForecastFrame(
    place: City,
    data: Forecast?,
    f: Boolean,
    hinge: FoldingFeature?,
    primary: ScrollState,
    secondary: ScrollState,
    header: @Composable (Boolean) -> Unit,
    lower: @Composable (Boolean) -> Unit,
) {
    CompositionLocalProvider(
        LocalPanelColor provides (data?.panelColor() ?: LocalPanelColor.current)
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val bounds = hinge?.bounds
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val bottom =
                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 82.dp
            val base = Modifier.fillMaxSize()
            val left = with(density) { bounds?.left?.toDp() ?: maxWidth * .47f }
            val middle = with(density) { bounds?.top?.toDp() ?: 0.dp }
            if (hinge?.orientation == FoldingFeature.Orientation.HORIZONTAL && middle > 100.dp) {
                Column(base) {
                    Box(Modifier.height(middle)) {
                        ForecastFeed(primary, place, data, f, top, 14.dp, true) { header(true) }
                    }
                    Spacer(Modifier.height(with(density) { hinge.bounds.height().toDp() }))
                    CardStack(
                        secondary,
                        Modifier.weight(1f),
                        PaddingValues(18.dp, 12.dp, 18.dp, bottom),
                    ) {
                        lower(true)
                    }
                }
            } else if (maxWidth >= 620.dp || left > 180.dp && bounds != null) {
                Row(base) {
                    Box(Modifier.width(left)) {
                        ForecastFeed(primary, place, data, f, top, bottom, true) { header(true) }
                    }
                    Spacer(Modifier.width(with(density) { bounds?.width()?.toDp() ?: 0.dp }))
                    CardStack(
                        secondary,
                        Modifier.weight(1f).padding(top = top + 10.dp).clipToBounds(),
                        PaddingValues(0.dp, 0.dp, 16.dp, bottom),
                    ) {
                        lower(true)
                    }
                }
            } else {
                ForecastFeed(primary, place, data, f, top, bottom, false) {
                    header(false)
                    lower(false)
                }
            }
        }
    }
}

@Composable
fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    ForecastSurface(14.dp, 11.dp, content)
}

@Composable
fun DividerLine() =
    HorizontalDivider(Modifier.padding(vertical = 11.dp), color = Color.White.copy(.24f))

internal data class SymbolKey(val code: Int, val day: Boolean, val pixels: Int) {
    val padding = (pixels + 19) / 20
    val side = pixels + padding * 2
}

// The pinned selector, original selector and forecast rows can share GPU textures.
// Eviction drops only the cache reference. Composed rows still own their icons.
private object SymbolCache : android.util.LruCache<SymbolKey, ImageBitmap>(2 * 1024 * 1024) {
    override fun sizeOf(key: SymbolKey, value: ImageBitmap) = value.width * value.height * 4

    override fun create(key: SymbolKey): ImageBitmap =
        ImageBitmap(key.side, key.side).also {
            Canvas(it).nativeCanvas.symbol(key.code, key.day, key.side / 2f, key.side / 2f, key.pixels.toFloat())
            it.prepareToDraw()
        }
}

@Composable
fun Symbol(code: Int, day: Boolean, width: Dp) {
    val pixels = with(LocalDensity.current) { width.roundToPx().coerceAtLeast(1) }
    val key = remember(code, day, pixels) { SymbolKey(code, day, pixels) }
    val icon = remember(key) { checkNotNull(SymbolCache.get(key)) }
    Canvas(Modifier.size(width)) { drawImage(icon, IntOffset(-key.padding, -key.padding)) }
}

internal class HourStripLayout(widthPx: Int, targetPx: Float, hours: Int) {
    val count = (widthPx / targetPx).roundToInt().coerceIn(1, hours)
    val columnPx = widthPx / count
    val viewportPx = columnPx * count
}

@Composable
private fun HourStrip(
    hours: List<Hour>,
    targetWidth: TextUnit,
    content: @Composable (Int, Hour) -> Unit,
) {
    if (hours.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val width = constraints.maxWidth
        val layout = HourStripLayout(width, with(density) { targetWidth.toPx() }, hours.size)
        // Center the whole viewport so pixel rounding never leaves a partial column at the edge.
        val state = rememberLazyListState()
        LazyRow(
            modifier = Modifier.width(with(density) { layout.viewportPx.toDp() }),
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state, snapPosition = SnapPosition.Start),
        ) {
            items(hours.size) { index ->
                Box(
                    Modifier.width(with(density) { layout.columnPx.toDp() }),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    content(index, hours[index])
                }
            }
        }
    }
}

fun unwrapDirections(input: List<Int>): List<Int> {
    val result = mutableListOf<Int>()
    for (angle in input) {
        val previous = result.lastOrNull() ?: angle
        result.add(previous + Math.floorMod(angle - previous + 180, 360) - 180)
    }
    return result
}

@Composable
fun DetailChart(hours: List<Hour>, f: Boolean) {
    if (hours.isEmpty()) return
    var metric by remember { mutableStateOf(Metric.Temp) }
    val available = Metric.entries.filter { field -> hours.all { it.metrics[field] != null } }
    if (available.isEmpty()) return
    val field = if (metric in available) metric else available.first()
    val values = hours.map { it.metrics.getValue(field) }
    fun value(n: Int) =
        if (field.unit == "°") temperature(n, f)
        else if (field == Metric.Direction) "$n°"
        else measure(field, if (field == Metric.Amount) n / 100.0 else n)
    Column(Modifier.padding(18.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            available.forEach { item ->
                FilterChip(
                    selected = field == item,
                    onClick = { metric = item },
                    label = { Text(item.title) },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        val curve = if (field == Metric.Direction) unwrapDirections(values) else values
        if (field == Metric.Direction)
            Text(
                (if (usesChinese)
                    "风向   ${value(values.first())} → ${value(values.last())}   ·   0° 为北"
                else
                    "Direction   ${value(values.first())} → ${value(values.last())}   ·   0° north"),
                fontSize = 15.sp,
            )
        else
            Text(
                "${field.title}   ${value(values.min())} – ${value(values.max())}",
                fontSize = 15.sp,
            )
        Canvas(Modifier.fillMaxWidth().height(112.dp).padding(10.dp)) {
            val low = curve.min()
            val span = max(1, curve.max() - low)
            repeat(5) {
                drawLine(
                    Color.White.copy(.16f),
                    Offset(0f, it * size.height / 4),
                    Offset(size.width, it * size.height / 4),
                )
            }
            val points =
                curve.mapIndexed { i, v ->
                    Offset(
                        size.width * i / max(1, hours.size - 1),
                        size.height * (1 - (v - low).toFloat() / span),
                    )
                }
            points.zipWithNext().forEach { (a, b) ->
                drawLine(Color(0xffffce68), a, b, 3.dp.toPx(), StrokeCap.Round)
            }
            points.forEach { drawCircle(Color.White, 2.dp.toPx(), it) }
        }
        DividerLine()
        HourStrip(hours, 80.sp) { i, h ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text((if (usesChinese) "${h.time.hour}时" else "${h.time.hour}:00"))
                Symbol(h.code, h.day, 25.dp)
                Text(value(values[i]), fontSize = 14.sp)
            }
        }
    }
}
