package weather.sky

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalDateTime
import kotlin.math.*

internal enum class ForecastMode(private val chinese: String, private val english: String) {
    Conditions("天气状况", "Conditions"),
    Rain("降水", "Precipitation"),
    Wind("风", "Wind");

    val title
        get() = localText(chinese, english)
}

private val cyan = Color(0xff55d4fc)
private val teal = Color(0xff42d6cb)
private val precipitationGap = 2.67.dp

internal data class ForecastSlot(val hour: Hour, val solar: LocalDateTime?, val sunrise: Boolean)

internal fun forecastSlots(data: Forecast): List<ForecastSlot> = buildList {
    val events =
        data.days
            .filter { it.rise != it.set }
            .flatMap { listOf(it.rise to true, it.set to false) }
            .sortedBy { it.first }
    data.upcoming.forEachIndexed { i, h ->
        add(ForecastSlot(h, null, false))
        val end = h.time.plusHours(1)
        val start = if (i == 0) data.displayTime else h.time
        events
            .filter { it.first > start && it.first <= end }
            .forEach { (time, rise) -> add(ForecastSlot(h, time, rise)) }
    }
}

internal fun dayAmount(hours: List<Hour>): Double? {
    if (hours.isEmpty() || hours.any { Metric.Amount !in it.metrics }) return null
    return hours.sumOf { it.metrics.getValue(Metric.Amount) } / 100.0
}

private fun speed(n: Int) = measure(Metric.Wind, n).substringBefore(' ')

private fun speedUnit() = measure(Metric.Wind, 0).substringAfter(' ')

private val modeWidth = 37.dp
private val modeHeight = 26.dp

internal fun modeOffset(position: Float, cellPixels: Int) = (position * cellPixels).roundToInt()

// The selector uses a 20-unit canvas, independent of the hourly forecast symbols.
private object ModePaths {
    val sun = Path().apply {
        moveTo(11.9f, 5.9f)
        cubicTo(14.9f, 1.8f, 21.3f, 5.7f, 18.1f, 10.6f)
        quadraticTo(16.7f, 7.9f, 13.6f, 7.4f)
        close()
    }

    val drop = Path().apply {
        moveTo(10f, 2.4f)
        cubicTo(11.1f, 3.8f, 15.1f, 9.2f, 15.1f, 12.3f)
        cubicTo(15.1f, 19.3f, 4.9f, 19.3f, 4.9f, 12.3f)
        cubicTo(4.9f, 9.2f, 8.9f, 3.8f, 10f, 2.4f)
        close()
    }

    val wind = Path().apply {
        moveTo(2.7f, 7.4f)
        cubicTo(5.3f, 6.3f, 8.1f, 7.9f, 10.2f, 7.1f)
        cubicTo(13.2f, 5.4f, 9.8f, 1.7f, 8.1f, 4.7f)
        moveTo(2.6f, 10.6f)
        cubicTo(8.6f, 8.2f, 12.8f, 13.2f, 16.4f, 10.6f)
        cubicTo(19.1f, 8.1f, 15.2f, 4.8f, 13.6f, 8.1f)
        moveTo(2.7f, 13.6f)
        cubicTo(4.6f, 12.5f, 8.8f, 12.3f, 10.6f, 13.9f)
        cubicTo(12.6f, 16.2f, 9.1f, 17.9f, 8.2f, 15.5f)
    }
}

@Composable
private fun ModeSymbol(option: ForecastMode, selected: Boolean, snow: Boolean) {
    val width = 20.dp
    if (option == ForecastMode.Rain && snow) {
        val pixels = with(LocalDensity.current) { width.roundToPx() }
        val icon = rememberSymbol(SymbolKey(73, true, pixels))
        Canvas(Modifier.size(width)) {
            drawImage(icon, topLeft = Offset(center.x - icon.width / 2f, center.y - icon.height / 2f))
        }
        return
    }
    Canvas(Modifier.size(width)) {
        scale(size.width / 20f, pivot = Offset.Zero) {
            when (option) {
                ForecastMode.Conditions -> {
                    drawPath(ModePaths.sun, if (selected) Color(0xffffcc00) else Color.White)
                    drawCircle(Color.White, 2.8f, Offset(3.8f, 12.3f))
                    drawCircle(Color.White, 4.7f, Offset(7.8f, 10.4f))
                    drawCircle(Color.White, 3.5f, Offset(12.2f, 11.6f))
                    drawRect(Color.White, Offset(3.8f, 11.6f), Size(8.4f, 3.5f))
                }
                ForecastMode.Rain -> drawPath(ModePaths.drop, if (selected) Color(0xff00bce5) else Color.White)
                ForecastMode.Wind ->
                    drawPath(
                        ModePaths.wind,
                        Color.White.copy(.88f),
                        style = Stroke(1.2f, cap = StrokeCap.Round),
                    )
            }
        }
    }
}

@Composable
internal fun ModeSwitch(mode: ForecastMode, snow: Boolean, change: (ForecastMode) -> Unit) {
    val position by
        animateFloatAsState(
            mode.ordinal.toFloat(),
            tween(235),
            label = localText("选项位置", "Option position"),
        )
    val trailingPosition by
        animateFloatAsState(mode.ordinal.toFloat(), tween(330), label = "Selector stretch")
    val glass = remember { if (Build.VERSION.SDK_INT >= 33) createSelectorGlass() else null }
    val stretch by remember { derivedStateOf { abs(position - trailingPosition).coerceAtMost(.5f) } }
    Box(
        Modifier.clip(RoundedCornerShape(22.dp))
            .graphicsLayer {
                renderEffect =
                    if (stretch < .001f) null
                    else glass?.render(
                        2.dp.roundToPx() + (position + .5f) * modeWidth.roundToPx(),
                        size.height / 2f,
                        modeHeight.roundToPx() / 2f,
                        stretch,
                    )
            }
            .background(Color.White.copy(.055f))
            .padding(2.dp)
    ) {
        Box(
            Modifier.offset { IntOffset(modeOffset(position, modeWidth.roundToPx()), 0) }
                .size(modeWidth, modeHeight)
                .padding(horizontal = 1.dp)
                .graphicsLayer {
                    scaleX = 1f + stretch
                    scaleY = 1f + stretch * .38f
                    alpha = 1f - stretch * .85f
                }
                .background(Color.White.copy(.24f), RoundedCornerShape(18.dp))
        )
        Row {
            ForecastMode.entries.forEach { option ->
                Box(
                    Modifier.size(modeWidth, modeHeight)
                        .semantics {
                            contentDescription = option.title
                            selected = option == mode
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { change(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    ModeSymbol(option, option == mode, snow)
                }
            }
        }
    }
}

@Composable
internal fun ForecastPanel(
    data: Forecast,
    f: Boolean,
    mode: ForecastMode,
    change: (ForecastMode) -> Unit,
) {
    val slots = remember(data) { forecastSlots(data) }
    val scroll = rememberLazyListState()
    val caption =
        when (mode) {
            ForecastMode.Conditions ->
                if (f) localText("气温 (°F)", "Temperature (°F)")
                else localText("气温 (°C)", "Temperature (°C)")
            ForecastMode.Rain -> localText("强度 · 降水概率", "Intensity · Chance")
            ForecastMode.Wind ->
                (if (usesChinese) "风速 (${speedUnit()}) · 阵风" else "Wind (${speedUnit()}) · Gusts")
        }
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    mode.title,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                )
                Text(caption, fontSize = 12.sp, lineHeight = 15.sp, color = Color.White.copy(.75f))
            }
            ModeSwitch(mode, data.snowSoon(), change)
        }
    }
    Spacer(Modifier.height(7.dp))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val layout =
            HourStripLayout(
                constraints.maxWidth,
                with(density) { 51.sp.toPx() },
                max(1, slots.size),
            )
        val column = with(density) { layout.columnPx.toDp() }
        val height = with(density) { 96.sp.toDp().coerceAtLeast(96.dp) }
        LazyRow(
            Modifier.align(Alignment.Center).width(with(density) { layout.viewportPx.toDp() }),
            state = scroll,
            flingBehavior =
                androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(
                    scroll,
                    snapPosition = androidx.compose.foundation.gestures.snapping.SnapPosition.Start,
                ),
        ) {
            itemsIndexed(slots) { i, slot ->
                Column(
                    Modifier.width(column).height(height),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        slot.solar?.let(::clock)
                            ?: if (i == 0) localText("现在", "Now")
                            else
                                (if (usesChinese) "${slot.hour.time.hour}时"
                                else "${slot.hour.time.hour}:00"),
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Crossfade(
                        mode,
                        animationSpec = tween(285, delayMillis = 55),
                        label = localText("小时预报", "Hourly Forecast"),
                    ) { choice ->
                        HourReading(slot, choice, slots.getOrNull(i + 1)?.hour, f)
                    }
                }
            }
        }
    }
}

@Composable
private fun HourReading(slot: ForecastSlot, mode: ForecastMode, next: Hour?, f: Boolean) {
    val h = slot.hour
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                slot.solar != null ->
                    Canvas(Modifier.size(24.dp)) {
                        drawArc(
                            Color(0xffffcf38),
                            180f,
                            180f,
                            true,
                            Offset(size.width * .25f, size.height * .38f),
                            Size(size.width * .5f, size.height * .5f),
                        )
                        for (i in 0..4) {
                            val a = (i * PI / 4).toFloat()
                            val dir = Offset(cos(a), -sin(a))
                            val origin = Offset(center.x, size.height * .63f)
                            drawLine(
                                Color.Yellow,
                                origin + dir * size.width * .31f,
                                origin + dir * size.width * .44f,
                                1.3.dp.toPx(),
                            )
                        }
                        for (y in listOf(.67f, .8f)) drawLine(
                            Color.White,
                            Offset(0f, size.height * y),
                            Offset(size.width, size.height * y),
                            1.4.dp.toPx(),
                        )
                    }
                mode == ForecastMode.Conditions ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(precipitationGap),
                    ) {
                        Symbol(h.iconCode, h.day, 26.dp)
                        if (h.rain >= 30)
                            Text("${h.rain}%", color = cyan, fontSize = 11.sp, lineHeight = 12.sp)
                    }
                mode == ForecastMode.Rain ->
                    Canvas(
                        Modifier.fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .fillMaxWidth(.60f)
                            .clip(RoundedCornerShape(5.dp))
                    ) {
                        drawRect(Color.Black.copy(.09f))
                        for (i in 1..2) drawLine(
                            Color.White.copy(.15f),
                            Offset(0f, size.height * i / 3),
                            Offset(size.width, size.height * i / 3),
                            1f,
                        )
                        val amount = h.metrics[Metric.Amount] ?: return@Canvas
                        if (amount > 0) {
                            val level = (sqrt(amount / 600f)).coerceIn(.09f, 1f)
                            drawRect(
                                Brush.verticalGradient(listOf(Color(0xff228bdf), cyan)),
                                Offset(0f, size.height * (1 - level)),
                                Size(size.width, size.height * level),
                            )
                        }
                    }
                else ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            h.metrics[Metric.Wind]?.let(::speed) ?: "—",
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                        )
                        Text(speedUnit(), fontSize = 11.sp, lineHeight = 14.sp)
                    }
            }
        }
        when {
            slot.solar != null ->
                Text(
                    if (slot.sunrise) localText("日出", "Sunrise") else localText("日落", "Sunset"),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                )
            mode == ForecastMode.Conditions ->
                Text(
                    temperature(h.temp, f),
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                )
            mode == ForecastMode.Rain ->
                Text(
                    if (h.rain >= 0) "${h.rain}%" else "—",
                    color = if (h.rain > 0) cyan else Color.White.copy(.4f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            else -> WindPlot(listOf(h, next ?: h), Modifier.fillMaxWidth().height(20.dp))
        }
    }
}

@Composable
private fun WindPlot(hours: List<Hour>, modifier: Modifier) {
    Canvas(modifier) {
        if (hours.size < 2) return@Canvas
        for (i in 0 until hours.lastIndex) {
            fun point(index: Int, metric: Metric): Offset? {
                val v = hours[index].metrics[metric] ?: return null
                return Offset(
                    index * size.width / hours.lastIndex,
                    size.height * (.92f - .87f * (v / 55f).coerceIn(0f, 1f)),
                )
            }
            val a = point(i, Metric.Wind) ?: continue
            val b = point(i + 1, Metric.Wind) ?: continue
            val g = point(i, Metric.Gust) ?: a
            val h = point(i + 1, Metric.Gust) ?: b
            drawPath(
                Path().apply {
                    moveTo(g.x, g.y)
                    lineTo(h.x, h.y)
                    lineTo(b.x, size.height)
                    lineTo(a.x, size.height)
                    close()
                },
                teal.copy(.22f),
            )
            drawLine(teal, a, b, 2.dp.toPx())
        }
    }
}

@Composable
internal fun DailyPanel(data: Forecast, f: Boolean, mode: ForecastMode, select: (Day) -> Unit) {
    val days = remember(data) { data.hours.groupBy { it.time.toLocalDate() } }
    Crossfade(
        mode,
        animationSpec = tween(285, delayMillis = 55),
        label = localText("十日预报", "10-Day Forecast"),
    ) { option ->
        Column(Modifier.fillMaxWidth()) {
            data.days.forEachIndexed { i, d ->
                val hours = days[data.displayTime.toLocalDate().plusDays(i.toLong())].orEmpty()
                if (i > 0) HorizontalDividerLine()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 45.dp).clickable { select(d) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (i == 0) localText("今天", "Today") else d.label(),
                        Modifier.weight(1.18f),
                        fontSize = 15.sp,
                    )
                    when (option) {
                        ForecastMode.Conditions -> {
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(precipitationGap),
                            ) {
                                Symbol(d.code, true, 20.dp)
                                if (d.rain >= 30)
                                    Text(
                                        "${d.rain}%",
                                        color = cyan,
                                        fontSize = 11.sp,
                                        lineHeight = 12.sp,
                                    )
                            }
                            Text(
                                temperature(d.low, f),
                                Modifier.weight(.91f),
                                fontSize = 15.sp,
                                color = Color.White.copy(.55f),
                                textAlign = TextAlign.End,
                            )
                            Canvas(
                                Modifier.weight(1.74f).padding(horizontal = 13.dp).height(12.dp)
                            ) {
                                drawContext.canvas.nativeCanvas.rangeBar(
                                    data,
                                    d,
                                    0f,
                                    size.height / 2,
                                    size.width,
                                    5.dp.toPx(),
                                )
                            }
                            Text(
                                temperature(d.high, f),
                                Modifier.weight(.64f),
                                fontSize = 15.sp,
                                textAlign = TextAlign.End,
                            )
                        }
                        ForecastMode.Rain -> {
                            Canvas(Modifier.weight(1.55f).height(21.dp)) {
                                val step = size.width / 12
                                hours.chunked(2).take(12).forEachIndexed { j, pair ->
                                    val x = step * j
                                    val width = step * .68f
                                    val r = CornerRadius(1.5.dp.toPx())
                                    val amount = dayAmount(pair) ?: return@forEachIndexed
                                    drawRoundRect(
                                        Color.Black.copy(if (pair.first().day) .09f else .19f),
                                        Offset(x, 0f),
                                        Size(width, size.height),
                                        r,
                                    )
                                    if (amount > 0) {
                                        val height =
                                            size.height *
                                                sqrt(amount / 6).toFloat().coerceIn(.14f, 1f)
                                        drawRoundRect(
                                            if (pair.any { it.code in 71..77 }) Color.White
                                            else cyan,
                                            Offset(x, size.height - height),
                                            Size(width, height),
                                            r,
                                        )
                                    }
                                    if (
                                        i == 0 && pair.any { it.time.hour == data.displayTime.hour }
                                    )
                                        drawRoundRect(
                                            Color.White,
                                            Offset(x, 0f),
                                            Size(width, size.height),
                                            r,
                                            style = Stroke(1.dp.toPx()),
                                        )
                                }
                            }
                            Text(
                                dayAmount(hours)?.let { measure(Metric.Amount, it) } ?: "—",
                                Modifier.weight(1.34f),
                                textAlign = TextAlign.End,
                                fontSize = 13.sp,
                            )
                            Text(
                                if (d.rain >= 0) "${d.rain}%" else "—",
                                Modifier.weight(1f),
                                textAlign = TextAlign.End,
                                color = if (d.rain > 0) cyan else Color.White.copy(.4f),
                                fontSize = 14.sp,
                            )
                        }
                        ForecastMode.Wind -> {
                            WindPlot(hours, Modifier.weight(1.4f).height(23.dp))
                            val speeds = hours.mapNotNull { it.metrics[Metric.Wind] }
                            Text(
                                if (speeds.isEmpty()) "—"
                                else
                                    "${speed(speeds.min())} – ${measure(Metric.Wind,speeds.max())}",
                                Modifier.weight(1.85f),
                                fontSize = 13.sp,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HorizontalDividerLine() =
    androidx.compose.material3.HorizontalDivider(thickness = .5.dp, color = Color.White.copy(.13f))
