package weather.sky

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.shredzone.commons.suncalc.*

private val phaseNames
    get() =
        listOf(
            localText("新月", "New Moon"),
            localText("娥眉月", "Waxing Crescent"),
            localText("上弦月", "First Quarter"),
            localText("盈凸月", "Waxing Gibbous"),
            localText("满月", "Full Moon"),
            localText("亏凸月", "Waning Gibbous"),
            localText("下弦月", "Last Quarter"),
            localText("残月", "Waning Crescent"),
        )

data class Moon(val phase: Int, val lit: Double, val waxing: Boolean)

fun moonAt(time: ZonedDateTime): Moon {
    val light = MoonIllumination.compute().on(time).execute()
    val later = MoonIllumination.compute().on(time.plusMinutes(5)).execute()
    val waxing = later.fraction > light.fraction
    // The four principal phases name a local calendar day. Between those dates,
    // the illuminated fraction and its trend distinguish crescent from gibbous.
    val day = time.toLocalDate()
    val closest = light.closestPhase
    val principal =
        closest.ordinal % 2 == 0 &&
            MoonPhase.compute()
                .on(day.atStartOfDay(time.zone))
                .phase(closest)
                .execute()
                .time
                .withZoneSameInstant(time.zone)
                .toLocalDate() == day
    val phase =
        when {
            principal -> closest
            waxing && light.fraction < .5 -> MoonPhase.Phase.WAXING_CRESCENT
            waxing -> MoonPhase.Phase.WAXING_GIBBOUS
            light.fraction >= .5 -> MoonPhase.Phase.WANING_GIBBOUS
            else -> MoonPhase.Phase.WANING_CRESCENT
        }
    return Moon(phase.ordinal, light.fraction, waxing)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Astronomy(
    place: City,
    data: Forecast,
    solarDetails: Boolean,
    companion: (@Composable () -> Unit)?,
    closeDetails: () -> Unit,
) {
    val now = data.displayTime.atZone(data.zone)
    val today = now.toLocalDate()
    val view = remember(now, place) { moonView(now, place) }
    val moon = view.moon
    val start = today.atStartOfDay(data.zone)
    val times =
        remember(now, place) {
            MoonTimes.compute()
                .on(now)
                .at(place.lat, place.lon)
                .limit(Duration.ofHours(30))
                .execute()
        }
    val full =
        remember(now) {
            MoonPhase.compute()
                .on(now)
                .phase(MoonPhase.Phase.FULL_MOON)
                .execute()
                .time
                .withZoneSameInstant(data.zone)
        }
    val hm = DateTimeFormatter.ofPattern("HH:mm")
    fun hour(t: ZonedDateTime?) = t?.withZoneSameInstant(data.zone)?.format(hm) ?: "—"
    val sun =
        remember(start, place) {
            SunTimes.compute().on(start).at(place.lat, place.lon).oneDay().execute()
        }
    val day = data.days.first()
    val total =
        when {
            sun.isAlwaysUp -> 1440L
            sun.isAlwaysDown -> 0L
            else -> Duration.between(day.rise, day.set).toMinutes()
        }
    var calendar by remember { mutableStateOf(false) }

    val rise = times.rise
    val set = times.set
    val rising = rise != null && (set == null || rise.isBefore(set))
    val daysUntilFull = java.time.temporal.ChronoUnit.DAYS.between(today, full.toLocalDate())
    val phaseLabel: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(12.dp)) {
                drawCircle(
                    Color.White.copy(.54f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                )
                drawArc(Color.White.copy(.54f), if (moon.waxing) -90f else 90f, 180f, true)
            }
            Spacer(Modifier.width(5.dp))
            Text(
                phaseNames[moon.phase],
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(.62f),
            )
        }
    }
    if (companion != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                GlassCard {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 148.dp).clickable {
                            calendar = true
                        },
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        phaseLabel()
                        Box(Modifier.align(Alignment.CenterHorizontally)) {
                            LunarDisc(view, 108.dp)
                        }
                        Text(
                            (if (rising) localText("月出  ", "Moonrise  ")
                            else localText("月落  ", "Moonset  ")) + hour(if (rising) rise else set),
                            fontSize = 13.sp,
                        )
                    }
                }
            }
            Box(Modifier.weight(1f)) { companion() }
        }
    } else
        ForecastSurface(14.dp, 9.dp) {
            Column(Modifier.fillMaxWidth().clickable { calendar = true }) {
                phaseLabel()
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MeasurementLine(
                            localText("照明比例", "Illumination"),
                            "${(moon.lit*100).roundToInt()}%",
                        )
                        HorizontalDividerLine()
                        MeasurementLine(
                            if (rising) localText("月出", "Moonrise") else localText("月落", "Moonset"),
                            hour(if (rising) rise else set),
                        )
                        HorizontalDividerLine()
                        MeasurementLine(
                            localText("下次满月", "Next Full Moon"),
                            if (daysUntilFull == 0L) localText("今天", "Today")
                            else (if (usesChinese) "$daysUntilFull 天后" else "In $daysUntilFull d"),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    LunarDisc(view, 104.dp)
                }
            }
        }
    if (solarDetails)
        GlassCard {
            Text(localText("月落  ", "Moonset  ") + hour(times.set))
            TextButton(onClick = closeDetails) {
                Text(localText("收起日照详情", "Hide daylight details"))
            }
            Text(
                (if (usesChinese) "日照时长  ${total/60} 小时 ${total%60} 分钟"
                else "Daylight  ${total/60} h ${total%60} min"),
                fontSize = 17.sp,
            )
            if (sun.isAlwaysUp || sun.isAlwaysDown)
                Text(
                    if (sun.isAlwaysUp)
                        localText("极昼 · 太阳全天在地平线上方", "Polar day · Sun above the horizon all day")
                    else localText("极夜 · 太阳全天在地平线下方", "Polar night · Sun below the horizon all day")
                )
            else
                Canvas(Modifier.fillMaxWidth().height(66.dp)) {
                    val horizon = size.height * .75f
                    drawLine(
                        Color.White.copy(.45f),
                        Offset(0f, horizon),
                        Offset(size.width, horizon),
                        1.dp.toPx(),
                    )
                    val minutes = FloatArray(97) { i -> i * 15f }
                    val dawn = day.rise.toLocalTime().toSecondOfDay() / 60f
                    val dusk = day.set.toLocalTime().toSecondOfDay() / 60f
                    fun point(m: Float): Offset {
                        val phase = (m - dawn) / max(1f, dusk - dawn)
                        return Offset(
                            m / 1440 * size.width,
                            horizon -
                                .63f * size.height * sin(PI * phase.coerceIn(-.1f, 1.1f)).toFloat(),
                        )
                    }
                    for (i in 1..96) drawLine(
                        if (minutes[i] in dawn..dusk) Color(0xffffd37a) else Color.White.copy(.4f),
                        point(minutes[i - 1]),
                        point(minutes[i]),
                        2.dp.toPx(),
                    )
                    drawCircle(Color.White, 4.dp.toPx(), point(now.hour * 60f + now.minute))
                }
            if (!sun.isAlwaysUp && !sun.isAlwaysDown)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(localText("日出 ", "Rise ") + clock(day.rise), fontSize = 13.sp)
                    Text(localText("正午 ", "Noon ") + hour(sun.noon), fontSize = 13.sp)
                    Text(localText("日落 ", "Set ") + clock(day.set), fontSize = 13.sp)
                }
            if (sun.rise != null && sun.set != null) Horizon(place, start)
        }
    if (calendar)
        ModalBottomSheet(
            onDismissRequest = { calendar = false },
            sheetState = rememberModalBottomSheetState(true),
        ) {
            var selected by remember { mutableStateOf(today) }
            val month = YearMonth.from(selected)
            val samples =
                remember(month, data.zone, place) {
                    (1..month.lengthOfMonth()).map {
                        moonView(month.atDay(it).atTime(12, 0).atZone(data.zone), place)
                    }
                }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton({ selected = selected.minusMonths(1) }) {
                        Text(localText("上月", "Previous month"))
                    }
                    Text(
                        (if (usesChinese) "${month.year} 年 ${month.monthValue} 月"
                        else
                            "${month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH))}"),
                        fontSize = 22.sp,
                    )
                    TextButton({ selected = selected.plusMonths(1) }) {
                        Text(localText("下月", "Next month"))
                    }
                }
                Row {
                    localText("一二三四五六日", "MTWTFSS").forEach {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(it.toString())
                        }
                    }
                }
                val skip = month.atDay(1).dayOfWeek.value - 1
                repeat((skip + samples.size + 6) / 7) { r ->
                    Row {
                        repeat(7) { c ->
                            val i = r * 7 + c - skip
                            Box(
                                Modifier.weight(1f).height(60.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (i in samples.indices)
                                    Column(
                                        Modifier.fillMaxSize()
                                            .background(
                                                if (i + 1 == selected.dayOfMonth) Color(0x55338cff)
                                                else Color.Transparent,
                                                RoundedCornerShape(12.dp),
                                            )
                                            .clickable { selected = month.atDay(i + 1) },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        LunarDisc(samples[i], 25.dp)
                                        Text((i + 1).toString())
                                    }
                            }
                        }
                    }
                }
                val sample = samples[selected.dayOfMonth - 1].moon
                Text(
                    (if (usesChinese)
                        "${selected.dayOfMonth}日中午  ·  ${phaseNames[sample.phase]}  ·  照明 ${(100*sample.lit).roundToInt()}%"
                    else
                        "Noon on ${selected.dayOfMonth}  ·  ${phaseNames[sample.phase]}  ·  ${(100*sample.lit).roundToInt()}% lit")
                )
                Text(
                    localText("下次满月  ", "Next Full Moon  ") +
                        full.format(
                            DateTimeFormatter.ofPattern(localText("M月d日 HH:mm", "MMM d HH:mm"))
                        ),
                    fontSize = 13.sp,
                )
                TextButton({ selected = today }) { Text(localText("回到今天", "Today")) }
            }
        }
}

data class Normal(val high: Double, val low: Double, val rain: Double)

class Climate(raw: String) {
    val daily = JSONObject(raw).getJSONObject("daily")
    private val times = daily.getJSONArray("time")
    private val high = daily.getJSONArray("temperature_2m_max")
    private val low = daily.getJSONArray("temperature_2m_min")
    private val rain = daily.getJSONArray("precipitation_sum")
    private val indices =
        (0 until times.length()).filter { !high.isNull(it) && !low.isNull(it) && !rain.isNull(it) }
    private val byMonth = indices.groupBy { times.getString(it).substring(5, 7).toInt() }

    private fun normal(rows: List<Int>, years: Int): Normal {
        require(rows.isNotEmpty() && years > 0)
        return Normal(
            rows.sumOf { high.getDouble(it) } / rows.size,
            rows.sumOf { low.getDouble(it) } / rows.size,
            rows.sumOf { rain.getDouble(it) } / years,
        )
    }

    val monthly =
        (1..12).map { month ->
            val complete =
                byMonth
                    .getValue(month)
                    .groupBy { times.getString(it).take(4).toInt() }
                    .filter { (year, list) ->
                        list.size == YearMonth.of(year, month).lengthOfMonth()
                    }
            require(complete.size >= 25)
            normal(complete.values.flatten(), complete.size)
        }

    fun ranked(date: LocalDate): List<Pair<String, Normal>> =
        byMonth
            .getValue(date.monthValue)
            .filter { times.getString(it).takeLast(2).toInt() == date.dayOfMonth }
            .map { times.getString(it).take(4) to normal(listOf(it), 1) }
            .sortedByDescending { it.second.high }

    fun on(date: LocalDate): Normal {
        val rows =
            byMonth.getValue(date.monthValue).filter {
                times.getString(it).takeLast(2).toInt() == date.dayOfMonth
            }
        return normal(rows, rows.size)
    }
}

private val archiveLock = Mutex()

suspend fun loadClimate(context: Context, city: City): Climate =
    archiveLock.withLock { readClimate(context, city) }

private suspend fun readClimate(context: Context, city: City) =
    withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "era5-1991-2020-${city.key}.json")
        if (file.isFile)
            runCatching { Climate(file.readText()) }
                .getOrNull()
                ?.let {
                    return@withContext it
                }
        if (context.openMeteoPaused()) throw ForecastLimited(Long.MAX_VALUE)
        // A 30-year archive exceeds one minute's quota. Fetch each decade once.
        val combined = JSONObject()
        for (year in listOf(1991, 2001, 2011)) {
            ensureActive()
            val part = File(context.cacheDir, "era5-$year-${city.key}.json")
            val url =
                "https://archive-api.open-meteo.com/v1/archive?latitude=${city.lat}&longitude=${city.lon}&start_date=$year-01-01&end_date=${year+9}-12-31&models=era5&timezone=auto&daily=temperature_2m_max,temperature_2m_min,precipitation_sum"
            val decade =
                (if (part.isFile) runCatching { JSONObject(part.readText()) }.getOrNull() else null)
                ?: run {
                    val body =
                        try {
                            fetch(url)
                        } catch (limited: ForecastLimited) {
                            if (limited.waitMillis !in 1..60000) throw limited
                            delay(limited.waitMillis + 100)
                            fetch(url)
                        }
                    JSONObject(body).getJSONObject("daily").also {
                        runCatching { part.writeText(it.toString()) }
                    }
                }
            for (key in
                listOf("time", "temperature_2m_max", "temperature_2m_min", "precipitation_sum")) {
                val rows = decade.getJSONArray(key)
                val output =
                    combined.optJSONArray(key)
                        ?: org.json.JSONArray().also { combined.put(key, it) }
                repeat(rows.length()) { output.put(rows.get(it)) }
            }
        }
        val raw = JSONObject().put("daily", combined).toString()
        Climate(raw).also { runCatching { file.writeText(raw) } }
    }

@Composable
fun ClimateCard(
    place: City,
    data: Forecast,
    f: Boolean,
    climate: Climate?,
    error: Boolean,
    retry: () -> Unit,
) {
    var month by remember(place) { mutableIntStateOf(data.displayTime.monthValue - 1) }
    GlassCard {
        Text(localText("历史气候  ·  1991–2020", "Climate  ·  1991–2020"), fontSize = 16.sp)
        val history = climate
        if (history == null) {
            if (error)
                TextButton(retry) { Text(localText("历史气候暂不可用 · 重试", "Climate history unavailable · Retry")) }
            else Box(Modifier.padding(vertical = 15.dp)) { PlaceholderBar(146.dp, 14.dp) }
            return@GlassCard
        }
        val normal = history.on(data.displayTime.toLocalDate())
        val diff = ((data.days.first().high - normal.high) * (if (f) 1.8 else 1.0)).roundToInt()
        val label =
            if (diff == 0) localText("与常年同期持平", "near average")
            else
                (if (usesChinese) "比常年同期${if(diff>0)"高" else "低"} ${abs(diff)}°"
                else "${abs(diff)}° ${if(diff>0)"above" else "below"} average")
        Text((if (usesChinese) "今日预报最高温$label" else "Today's high is $label"), fontSize = 19.sp)
        fun t(n: Double) = temperature(n.roundToInt(), f)
        Text(
            (if (usesChinese) "往年同日平均  ${t(normal.low)} – ${t(normal.high)}"
            else "Average for this date  ${t(normal.low)} – ${t(normal.high)}"),
            fontSize = 14.sp,
        )
        var expanded by remember { mutableStateOf(false) }
        TextButton({ expanded = !expanded }) {
            Text(
                if (expanded) localText("收起排行", "Hide rankings")
                else localText("逐年同日 · 极值排行", "Records for this date")
            )
        }
        if (expanded) {
            val ranks = history.ranked(data.displayTime.toLocalDate())
            var year by remember { mutableIntStateOf(0) }
            val record = ranks[year.coerceIn(ranks.indices)]
            Text(
                (if (usesChinese)
                    "最高 ${t(ranks.first().second.high)} · 最低 ${t(ranks.minOf{it.second.low})} · 最多降水 ${measure(Metric.Amount,ranks.maxOf{it.second.rain})}"
                else
                    "High ${t(ranks.first().second.high)} · Low ${t(ranks.minOf{it.second.low})} · Wettest ${measure(Metric.Amount,ranks.maxOf{it.second.rain})}")
            )
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ranks.forEachIndexed { i, row ->
                    FilterChip(
                        i == year,
                        { year = i },
                        { Text(row.first) },
                        Modifier.padding(end = 5.dp),
                    )
                }
            }
            Text(
                (if (usesChinese)
                    "${record.first} 年 · 最高温排名 ${1+ranks.count{it.second.high>record.second.high}} / ${ranks.size}"
                else
                    "${record.first} · High ranked ${1+ranks.count{it.second.high>record.second.high}} / ${ranks.size}")
            )
            Text(
                (if (usesChinese)
                    "${t(record.second.low)} – ${t(record.second.high)}   降水 ${measure(Metric.Amount,record.second.rain)}"
                else
                    "${t(record.second.low)} – ${t(record.second.high)}   Precip. ${measure(Metric.Amount,record.second.rain)}")
            )
        }
        DividerLine()
        var rain by remember { mutableStateOf(false) }
        Row {
            FilterChip(!rain, { rain = false }, { Text(localText("气温", "Temperature")) })
            Spacer(Modifier.width(8.dp))
            FilterChip(rain, { rain = true }, { Text(localText("降水", "Precipitation")) })
        }
        val selected = history.monthly[month]
        val unit =
            if (rain) measure(Metric.Amount, selected.rain)
            else "${t(selected.low)} – ${t(selected.high)}"
        Text(
            (if (usesChinese) "${month+1} 月常年平均  $unit"
            else
                "${java.time.Month.of(month+1).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)} average  $unit"),
            fontSize = 17.sp,
        )
        val max = history.monthly.maxOf { if (rain) it.rain else it.high }
        val min = if (rain) 0.0 else history.monthly.minOf { it.low }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            history.monthly.forEachIndexed { i, m ->
                Column(
                    Modifier.weight(1f).clickable { month = i },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.fillMaxWidth().height(94.dp)) {
                        val x = center.x
                        fun y(n: Double) =
                            6.dp.toPx() +
                                (size.height - 12.dp.toPx()) *
                                    ((max - n) / (max - min).coerceAtLeast(.1)).toFloat()
                        val brush =
                            Brush.verticalGradient(
                                if (rain) listOf(Color(0xff4ddfee), Color(0xff338aff))
                                else listOf(Color(0xffff9d55), Color(0xffffdb67), Color(0xff51dce9))
                            )
                        drawLine(
                            brush,
                            Offset(x, y(if (rain) m.rain else m.high)),
                            Offset(x, y(if (rain) 0.0 else m.low)),
                            9.dp.toPx(),
                            StrokeCap.Round,
                            alpha = if (i == month) 1f else .57f,
                        )
                    }
                    Text(
                        (i + 1).toString(),
                        fontSize = 13.sp,
                        color = Color.White.copy(if (i == month) 1f else .68f),
                    )
                }
            }
        }
        Text(
            localText("ERA5 再分析 · Open-Meteo", "ERA5 reanalysis · Open-Meteo"),
            fontSize = 12.sp,
            color = Color.White.copy(.75f),
        )
    }
}
