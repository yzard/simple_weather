package weather.sky

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

internal fun headerDrift(distance: Float) = (-distance * .18f).coerceAtLeast(-25f)

internal fun headerCollapse(distance: Float, compact: Boolean, local: Boolean): Float {
    val start =
        when {
            compact -> 12f
            local -> 36f
            else -> 48f
        }
    return ((distance - start) / (if (compact) 34f else 44f)).coerceIn(0f, 1f)
}

internal fun detailOpacity(distance: Float) = ((30f - distance) / 24f).coerceIn(0f, 1f)

internal fun firstCardSpace(headerBottom: Dp, viewportTop: Dp, minimum: Dp): Dp =
    maxOf(minimum, headerBottom + 30.dp - viewportTop)

@Composable
internal fun ForecastFeed(
    scroll: ScrollState,
    place: City,
    data: Forecast?,
    f: Boolean,
    top: Dp,
    bottom: Dp,
    compact: Boolean,
    content: @Composable () -> Unit,
) {
    val screenDensity = LocalDensity.current
    val cap = with(screenDensity) { 130.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val connection =
        remember(scroll, cap) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (pull <= 0 || available.y >= 0) return Offset.Zero
                    val used = max(-pull, available.y)
                    pull += used
                    return Offset(0f, used)
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (
                        source != NestedScrollSource.UserInput ||
                            available.y <= 0 ||
                            scroll.value > 0
                    )
                        return Offset.Zero
                    pull = (pull + available.y * .52f * (1f - pull / cap)).coerceAtMost(cap)
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (pull <= 0f) return Velocity.Zero
                    try {
                        animate(
                            pull,
                            0f,
                            animationSpec = spring(dampingRatio = .86f, stiffness = 245f),
                        ) { v, _ ->
                            pull = v.coerceAtLeast(0f)
                        }
                    } finally {
                        pull = 0f
                    }
                    return Velocity(0f, available.y)
                }
            }
        }
    val title = district(place)
    val day = data?.days?.first()
    val temp = data?.let { temperature(it.temp, f) } ?: "–°"
    val sky =
        if (data == null) "　"
        else if (data.feelsDifferent())
            localText("体感 ", "Feels Like ") + temperature(data.value("apparent_temperature"), f)
        else data.currentCondition()
    val distance by
        remember(scroll, screenDensity) {
            derivedStateOf(structuralEqualityPolicy()) {
                ((scroll.value - pull) / screenDensity.density).coerceAtMost(25f / .18f)
            }
        }
    val inset = if (compact) top + 89.dp else (top + 94.dp).coerceAtLeast(150.dp)
    val extra = with(screenDensity) { (145.sp.toDp() - 145.dp).coerceAtLeast(0.dp) }
    val viewportTop =
        inset + 10.dp + with(screenDensity) { (71.sp.toDp() - 71.dp).coerceAtLeast(0.dp) }
    var headerBottom by remember(screenDensity, compact, inset) { mutableStateOf(0.dp) }
    val minimum = (if (compact) 117.dp else if (place.local) 144.dp else 185.dp) + extra
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        CardStack(
            scroll,
            Modifier.fillMaxSize().padding(top = viewportTop).clipToBounds().graphicsLayer {
                translationY = pull
            },
            PaddingValues(start = 18.dp, end = 18.dp, bottom = bottom),
        ) {
            Spacer(Modifier.height(firstCardSpace(headerBottom, viewportTop, minimum)))
            content()
        }
        Column(
            Modifier.fillMaxWidth()
                .onSizeChanged { size -> headerBottom = with(screenDensity) { size.height.toDp() } }
                .padding(top = inset - 61.dp)
                .graphicsLayer { translationY = headerDrift(distance) * screenDensity.density },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (place.local && title != LOCAL)
                Text(
                    myLocationLabel,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            else Spacer(Modifier.height(14.dp))
            Text(
                title,
                fontSize = if (compact) 26.sp else 29.sp,
                lineHeight = 35.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
            )
            Box(contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val progress = headerCollapse(distance, compact, place.local)
                        alpha = 1f - progress
                        translationY = -progress * 12.dp.toPx()
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        temp,
                        Modifier.offset(x = if (compact) 7.dp else 10.dp, y = (-4).dp),
                        fontSize = if (compact) 65.sp else 84.sp,
                        lineHeight = if (compact) 63.sp else 78.sp,
                        fontWeight = FontWeight.Thin,
                        letterSpacing = (-3).sp,
                    )
                    Column(
                        Modifier.graphicsLayer {
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = detailOpacity(distance)
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            sky,
                            fontSize = 17.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            if (day == null) localText("最高 –°  最低 –°", "H:–°  L:–°")
                            else
                                (if (usesChinese)
                                    "最高 ${temperature(day.high,f)}  最低 ${temperature(day.low,f)}"
                                else "H:${temperature(day.high,f)}  L:${temperature(day.low,f)}"),
                            fontSize = 16.sp,
                            lineHeight = 21.sp,
                        )
                    }
                }
                Text(
                    "$temp  |  $sky",
                    Modifier.graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val progress = headerCollapse(distance, compact, place.local)
                        alpha = progress
                        translationY = (1f - progress) * 10.dp.toPx()
                    },
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
internal fun ForecastSurface(
    horizontal: Dp,
    vertical: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    FoldingSurface(horizontal, vertical, true, null, null, content = content)
}

@Composable
internal fun MeasurementLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 33.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp)
        Text(value, fontSize = 13.sp, color = Color.White.copy(.68f))
    }
}

@Composable
internal fun WindSummary(data: Forecast, compact: Boolean) {
    val speed = data.value("wind_speed_10m")
    val angle = data.value("wind_direction_10m")
    val direction =
        listOf(
            localText("北", "N"),
            localText("东北", "NE"),
            localText("东", "E"),
            localText("东南", "SE"),
            localText("南", "S"),
            localText("西南", "SW"),
            localText("西", "W"),
            localText("西北", "NW"),
        )[((angle + 22) / 45) % 8]
    GlassCard {
        Text(
            localText("风", "Wind"),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = Color.White.copy(.7f),
        )
        val compass: @Composable () -> Unit = {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val radius = size.width / 2
                    for (i in 0 until 120) {
                        val a = i * PI / 60
                        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                        drawLine(
                            Color.White.copy(if (i % 15 == 0) .68f else .22f),
                            center + dir * radius * .88f,
                            center + dir * radius,
                            1.dp.toPx(),
                        )
                    }
                    val rad = angle * PI / 180
                    val dir = Offset(sin(rad).toFloat(), -cos(rad).toFloat())
                    val normal = Offset(-dir.y, dir.x)
                    drawCircle(Color.White, 4.dp.toPx(), center + dir * radius * .91f)
                    for (sign in listOf(-1f, 1f)) drawLine(
                        Color.White,
                        center + dir * radius * .52f * sign,
                        center + dir * radius * .91f * sign,
                        2.dp.toPx(),
                    )
                    for (sign in listOf(-1f, 1f)) drawLine(
                        Color.White,
                        center - dir * radius * .93f,
                        center - dir * radius * .75f + normal * sign * 4.dp.toPx(),
                        2.dp.toPx(),
                    )
                }
                Text(
                    measure(Metric.Wind, speed).replace(' ', '\n'),
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        if (compact) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 132.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                compass()
                if (!data.norway)
                    Text(
                        localText("阵风 ", "Gusts ") +
                            measure(Metric.Gust, data.value("wind_gusts_10m")),
                        fontSize = 12.sp,
                    )
            }
        } else
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MeasurementLine(localText("风速", "Wind Speed"), measure(Metric.Wind, speed))
                    HorizontalDividerLine()
                    if (!data.norway)
                        MeasurementLine(
                            localText("阵风", "Gusts"),
                            measure(Metric.Gust, data.value("wind_gusts_10m")),
                        )
                    HorizontalDividerLine()
                    MeasurementLine(localText("风向", "Direction"), "$angle° $direction")
                }
                Spacer(Modifier.width(14.dp))
                compass()
            }
    }
}

@Composable
internal fun PressureDial(pressure: Int) {
    Canvas(Modifier.fillMaxWidth().height(57.dp)) {
        val r = min(size.width * .43f, size.height * .94f)
        val origin = Offset(center.x, size.height)
        for (i in 0..50) {
            val a = PI * i / 50
            val dir = Offset(-cos(a).toFloat(), -sin(a).toFloat())
            val mark = i == ((pressure - 960) / 2.1).roundToInt().coerceIn(0, 50)
            drawLine(
                if (mark) Color.White else Color.White.copy(.33f),
                origin + dir * r * .78f,
                origin + dir * r,
                if (mark) 3.dp.toPx() else 1.dp.toPx(),
            )
        }
    }
}

@Composable
internal fun SolarCurve(data: Forecast) {
    val day = data.days.first()
    val start = day.rise.toLocalTime().toSecondOfDay()
    val duration = day.set.toLocalTime().toSecondOfDay() - start
    if (duration <= 0) return
    Canvas(Modifier.fillMaxWidth().height(50.dp)) {
        val horizon = size.height * .72f
        fun point(time: Int) =
            Offset(
                size.width * time / 86400f,
                horizon -
                    size.height *
                        .62f *
                        sin(PI * ((time - start).toFloat() / duration).coerceIn(-.14f, 1.14f))
                            .toFloat(),
            )
        drawLine(
            Color.White.copy(.55f),
            Offset(0f, horizon),
            Offset(size.width, horizon),
            1.dp.toPx(),
        )
        for (i in 1..96) drawLine(
            if (i * 900 in start..start + duration) Color.White.copy(.65f)
            else Color.Black.copy(.3f),
            point((i - 1) * 900),
            point(i * 900),
            2.dp.toPx(),
        )
        val pos = point(data.displayTime.toLocalTime().toSecondOfDay())
        drawCircle(
            Brush.radialGradient(listOf(Color.White, Color.Transparent), pos, 11.dp.toPx()),
            11.dp.toPx(),
            pos,
        )
        drawCircle(Color.White, 3.dp.toPx(), pos)
    }
}
