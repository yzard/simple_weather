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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.window.layout.FoldingFeature
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun Dashboard(
    place: City,
    data: Forecast,
    f: Boolean,
    hinge: FoldingFeature?,
    error: Boolean,
    fullMap: Boolean,
    setMap: (Boolean) -> Unit,
    refresh: () -> Unit,
    select: (Day) -> Unit,
    choose: (City) -> Unit,
) {
    val primary = rememberScrollState()
    val secondary = rememberScrollState()
    val scrolling =
        remember(primary, secondary) {
            { primary.isScrollInProgress || secondary.isScrollInProgress }
        }
    var air by remember(place) { mutableStateOf<Pair<Int, Double>?>(null) }
    LaunchedEffect(place, data) {
        val result =
            withContext(Dispatchers.IO) {
                runCatching {
                        val url =
                            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${place.lat}&longitude=${place.lon}&current=$AIR_FIELDS"
                        val result = JSONObject(fetch(url)).getJSONObject("current")
                        (if (data.chinaAir()) chinaIndex(result, -1) ?: return@runCatching null
                        else result.getInt("us_aqi")) to result.getDouble("pm2_5")
                    }
                    .getOrNull()
            }
        awaitForecastIdle(scrolling)
        air = result
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    var report by remember(place) { mutableStateOf<Bulletin?>(null) }
    var loadingAlerts by remember(place) { mutableStateOf(true) }
    var attempts by remember(place) { mutableIntStateOf(0) }
    LaunchedEffect(place, data, attempts) {
        loadingAlerts = true
        val incoming = runCatching { bulletin(place) }.getOrNull()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        report = incoming
        loadingAlerts = false
        if (incoming != null) context.sendNotices(place, incoming.signals)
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
            attempts++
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
                    else listOf("优", "良", "敏感人群不健康", "不健康", "非常不健康", "危险")[airLevel(aqi)]
                var expanded by remember(place) { mutableStateOf(false) }
                FoldingSurface(14.dp, 8.dp, true, "空气质量", null) {
                    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                        if (!cn) Text("空气质量", fontSize = 12.sp, color = Color.White.copy(.65f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "$aqi - $level",
                                Modifier.weight(1f),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (expanded) Text("收起", color = Color.White.copy(.65f))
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
                            "当前空气质量指数（" + (if (cn) "中国" else "美国") + "）为 $aqi。",
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                        )
                        if (expanded)
                            Text(
                                "CAMS 模型估算  ·  PM2.5  $particles µg/m³",
                                fontSize = 12.sp,
                                color = Color.White.copy(.7f),
                            )
                    }
                    if (expanded) AirTrend(place, aqi, cn)
                }
            }
    }
    val header: @Composable (Boolean) -> Unit = { wide ->
        if (error || data.age() > 90)
            TextButton(onClick = refresh) {
                Text("缓存 · ${clock(data.updated)}   重试", color = Color.White)
            }
        CardSplash(data.scene())

        RainCard(place, data, { wet = it }, if (report?.signals.isNullOrEmpty()) null else alerts)
        if (data.chinaAir()) airCard()
        FoldingSurface(0.dp, 7.dp, true, "逐小时预报", { ModeSwitch(mode) { mode = it } }) {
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
        LaunchedEffect(place, retry) {
            climateError = false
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
                        ?.let { Triple("日照", it, "当地太阳周期") }
                        ?: if (data.daylight)
                            Triple("日落", clock(today.set), "日出  ${clock(today.rise)}")
                        else
                            Triple(
                                "日出",
                                clock(
                                    if (data.displayTime > today.set)
                                        data.days.getOrNull(1)?.rise ?: today.rise
                                    else today.rise
                                ),
                                "日落  ${clock(today.set)}",
                            ),
                    Triple(
                        "紫外线指数",
                        "$uv",
                        when {
                            uv < 3 -> "低"
                            uv < 6 -> "中等"
                            uv < 8 -> "高"
                            uv < 11 -> "很高"
                            else -> "极高"
                        } + " · 今日最高",
                    ),
                    Triple("体感温度", t(data.value("apparent_temperature")), "实际气温 ${t(data.temp)}"),
                    Triple(
                        "历史平均",
                        delta?.let { (if (it > 0) "+" else "") + "$it°" } ?: "—",
                        normal?.let { "同期最高 " + t(it.high.roundToInt()) } ?: "暂无同期数据",
                    ),
                    amount?.let {
                        Triple(
                            "降水量",
                            measure(Metric.Amount, it.amount),
                            it.label +
                                (it.next?.let { n -> " · 未来24小时 " + measure(Metric.Amount, n) }
                                    ?: ""),
                        )
                    },
                    Triple(
                        "能见度",
                        measure(Metric.Visibility, data.value("visibility") / 1000.0),
                        "水平能见距离",
                    ),
                    Triple(
                        "湿度",
                        "${data.value("relative_humidity_2m")}%",
                        if (data.current.has("dew_point_2m")) "露点 ${t(data.value("dew_point_2m"))}"
                        else "相对湿度",
                    ),
                    Triple("气压", measure(Metric.Pressure, data.value("pressure_msl")), "海平面"),
                )
                .filterNotNull()
        val prominent = data.feelsDifferent()
        val metricCard: @Composable (Triple<String, String, String>) -> Unit =
            { (title, value, caption) ->
                Box(
                    Modifier.fillMaxWidth()
                        .then(
                            if (title == "日落" || title == "日出" || title == "日照")
                                Modifier.clickable { solarDetails = !solarDetails }
                            else Modifier
                        )
                ) {
                    GlassCard {
                        Column(Modifier.fillMaxWidth().heightIn(min = 148.dp)) {
                            Text(title, color = Color.White.copy(.75f), fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(value, fontSize = 26.sp, fontWeight = FontWeight.Light)
                            if (title == "气压") PressureDial(data.value("pressure_msl"))
                            if (title == "日落" || title == "日出") SolarCurve(data)
                            if (title == "体感温度" && prominent) FeelsScale(data, f)
                            Spacer(Modifier.height(11.dp))
                            if (title == "紫外线指数")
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
        ClimateCard(place, data, f, climate, climateError) { retry++ }
        TextButton(onClick = refresh, modifier = Modifier.fillMaxWidth()) {
            Text("Open-Meteo  ·  ${clock(data.updated)} 更新  ↻", color = Color.White)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton(
                onClick = { context.openWeb("https://www.eso.org/public/images/eso0932a/") }
            ) {
                Text("星空改编自 ESO/S. Brunier", color = Color.White.copy(.75f), fontSize = 12.sp)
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
                    Text("暂时无法获取天气 · 轻触重试", color = Color.White)
                }
            GlassCard {
                Text("逐小时预报", fontSize = 13.sp, color = Color.White.copy(.7f))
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
                Text("十日天气预报", fontSize = 13.sp, color = Color.White.copy(.7f))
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

@Composable
fun Symbol(code: Int, day: Boolean, width: Dp) {
    // Rasterize at display density once. Leave room for rays outside the nominal box.
    val pixels = with(LocalDensity.current) { width.roundToPx().coerceAtLeast(1) }
    val padding = (pixels + 19) / 20
    val icon =
        remember(code, day, pixels) {
            val side = pixels + padding * 2
            ImageBitmap(side, side).also {
                Canvas(it).nativeCanvas.symbol(code, day, side / 2f, side / 2f, pixels.toFloat())
            }
        }
    Canvas(Modifier.size(width)) { drawImage(icon, IntOffset(-padding, -padding)) }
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
                "风向   ${value(values.first())} → ${value(values.last())}   ·   0° 为北",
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
                Text("${h.time.hour}时")
                Symbol(h.code, h.day, 25.dp)
                Text(value(values[i]), fontSize = 14.sp)
            }
        }
    }
}
