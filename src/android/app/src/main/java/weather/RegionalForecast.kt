package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlin.math.*

internal val LocalPanelColor = staticCompositionLocalOf { Color(0x51334760) }

internal fun Forecast.panelColor() =
    when {
        !daylight && code <= 1 -> Color(0x9a272947)
        !daylight -> Color(0x942b313d)
        code <= 1 -> Color(0x52274e87)
        code == 2 -> Color(0x5a355d74)
        else -> Color(0x6633455a)
    }

internal fun Forecast.feelsDifferent() = abs(value("apparent_temperature") - temp) >= 5

internal fun Forecast.focusWind() = value("wind_speed_10m") >= 20

internal fun Forecast.snowSoon() =
    code in 71..77 ||
        code in 85..86 ||
        upcoming.take(2).any {
            (it.code in 71..77 || it.code in 85..86) &&
                (it.rain >= 20 || (it.metrics[Metric.Amount] ?: 0) > 0)
        }

internal fun Forecast.mapLayer(aqi: Int, precipitation: Boolean): Layer {
    if (
        precipitation ||
            upcoming.take(6).any { it.rain >= 50 } ||
            current.optDouble("precipitation") > 0
    )
        return Layer.Rain
    if (focusWind()) return Layer.Wind
    if (chinaAir() && aqi > 0) return Layer.Air
    return preferredLayer(false, value("wind_speed_10m"), aqi)
}

internal fun Outlook.periodText(kind: String): String {
    val first = rates.indexOfFirst { it >= .1 }
    if (first < 0) return "当前有$kind，预计未来一小时减弱"
    val end = (first + 1..rates.size - 3).firstOrNull { i -> (i..i + 2).all { rates[it] < .1 } }
    if (first == 0) return if (end == null) "未来一小时持续$kind" else "预计约 $end 分钟后${kind}结束"
    return "预计约 $first 分钟后开始$kind" + if (end == null) "，持续到本小时预报末段" else "，持续约 ${end-first} 分钟"
}

internal data class Accumulation(val amount: Double, val label: String, val next: Double?)

internal fun Forecast.accumulation(): Accumulation? {
    val split = displayTime.withMinute(0).withSecond(0)
    val past = hours.filter { it.time > split.minusHours(24) && it.time <= split }
    val upcomingHours = hours.filter { it.time > split && it.time <= split.plusHours(24) }
    val next = if (upcomingHours.size == 24) dayAmount(upcomingHours) else null
    for (span in listOf(24, 6)) {
        val window = past.takeLast(span)
        if (window.size == span) {
            val amount = dayAmount(window) ?: continue
            if (amount > 0) return Accumulation(amount, "过去 $span 小时", next)
        }
    }
    return dayAmount(hours.filter { it.time.toLocalDate() == displayTime.toLocalDate() })?.let {
        Accumulation(it, "今日预报", next)
    }
}

@Composable
internal fun FeelsScale(data: Forecast, f: Boolean) {
    val actual = data.temp
    val feels = data.value("apparent_temperature")
    val color = if (feels < actual) Color(0xff54bdff) else Color(0xffff965f)
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val start = Offset(4.dp.toPx(), center.y)
        val end = Offset(size.width - 4.dp.toPx(), center.y)
        drawLine(color, start, end, 3.dp.toPx(), StrokeCap.Round)
        val marker = if (feels < actual) start else end
        drawCircle(color, 6.dp.toPx(), marker)
        val base = if (feels < actual) end else start
        drawLine(
            Color.White,
            base - Offset(0f, 5.dp.toPx()),
            base + Offset(0f, 5.dp.toPx()),
            2.dp.toPx(),
            StrokeCap.Round,
        )
    }
    val change = ((feels - actual) * (if (f) 1.8 else 1.0)).roundToInt()
    Text("比实际气温${if(change<0)"低" else "高"} ${abs(change)}°", fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
internal fun MapFooter(place: City) {
    val context = LocalContext.current
    val title = district(place)
    HorizontalDividerLine()
    Row(
        Modifier.fillMaxWidth()
            .clickable {
                context.openWeb(
                    "https://www.google.com/maps/search/?api=1&query=${place.lat},${place.lon}"
                )
            }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("在地图中打开", Modifier.weight(1f), fontSize = 14.sp)
        Text("↗", fontSize = 16.sp)
    }
    HorizontalDividerLine()
    Text(
        "$title 的天气",
        Modifier.fillMaxWidth().padding(top = 12.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        fontSize = 13.sp,
    )
}
