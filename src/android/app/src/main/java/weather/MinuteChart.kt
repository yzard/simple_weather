package weather.sky

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.*

internal const val MINUTES_IN_CHART = 60

internal fun minuteLevels(rates: List<Double>): FloatArray {
    require(rates.size == MINUTES_IN_CHART)
    val peak = rates.max().coerceAtLeast(1.0) * 1.22
    return FloatArray(MINUTES_IN_CHART) { index ->
        val rate = rates[index]
        if (rate < .1) 0f else (rate / peak).toFloat().coerceIn(.065f, 1f)
    }
}

internal fun minuteLabel(minute: Int) =
    if (minute == 0) localText("现在", "Now") else (if (usesChinese) "${minute}分" else "${minute}m")

// Both RemoteViews bitmaps and the Compose card use the same minute centers,
// intensity scale, and round caps. Clear minutes remain visible as baseline dots.
internal fun Canvas.minuteChart(
    rates: List<Double>,
    snow: Boolean,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    unit: Float,
) {
    val levels = minuteLevels(rates)
    val step = width / MINUTES_IN_CHART
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0x1affffff
    paint.strokeWidth = .5f * unit
    for (line in 1..3) {
        val y = top + height * line / 3
        drawLine(left, y, left + width, y, paint)
    }
    val color = if (snow) 0xff9bdeff.toInt() else 0xff58baff.toInt()
    paint.strokeWidth = step * .65f
    paint.strokeCap = Paint.Cap.ROUND
    val base = top + height
    levels.forEachIndexed { index, level ->
        val x = left + (index + .5f) * step
        if (level == 0f) {
            paint.color = 0x38ffffff
            drawCircle(x, base, paint.strokeWidth / 2f, paint)
        } else {
            paint.color = color
            drawLine(x, base, x, base - height * level, paint)
        }
    }
}

@Composable
internal fun MinuteChart(outlook: Outlook, snow: Boolean, compact: Boolean) {
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(if (compact) 42.dp else 65.dp)
    ) {
        drawContext.canvas.nativeCanvas.minuteChart(
            outlook.rates,
            snow,
            0f,
            0f,
            size.width,
            size.height,
            density,
        )
    }
    Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
        repeat(6) {
            Text(
                minuteLabel(it * 10),
                Modifier.weight(1f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = Color.White.copy(.65f),
            )
        }
    }
}
