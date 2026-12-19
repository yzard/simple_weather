package weather.sky

import android.graphics.*
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.*

internal fun locationArrowPath(): Path =
    Path().apply {
        moveTo(.04f, .43f)
        lineTo(.94f, .025f)
        quadTo(1f, 0f, .98f, .07f)
        lineTo(.57f, .965f)
        quadTo(.52f, 1.04f, .50f, .94f)
        lineTo(.425f, .575f)
        lineTo(.055f, .505f)
        quadTo(-.05f, .48f, .04f, .43f)
        close()
    }

fun widgetHours(forecast: Forecast) =
    forecast.upcoming.filter { it.time.isAfter(forecast.displayTime) }.take(6)

fun widgetHeader(place: City, resolvedKey: String?, district: String?): String =
    if (!place.local) place.displayName
    else
        district?.trim()?.takeIf { resolvedKey == place.key && it.isNotEmpty() && it != LOCAL }
            ?: localText("定位中…", "Locating…")

private fun face(weight: Int): Typeface =
    if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, false)
    else Typeface.create(if (weight >= 500) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)

private val regular by lazy { face(400) }
private val mediumWeight by lazy { face(520) }
private val semibold by lazy { face(625) }

internal class CardText(val canvas: Canvas) {
    val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
            isLinearText = true
            fontFeatureSettings = "tnum"
        }

    fun line(
        text: String,
        x: Float,
        cy: Float,
        size: Float,
        limit: Float,
        align: Paint.Align,
        font: Typeface,
    ): Float {
        paint.typeface = font
        paint.textSize = size
        val width = paint.measureText(text)
        if (width > limit) paint.textSize *= max(.80f, limit / width)
        val visible = TextUtils.ellipsize(text, paint, limit, TextUtils.TruncateAt.END).toString()
        val bounds = Rect()
        paint.getTextBounds(visible, 0, visible.length, bounds)
        val edge =
            when (align) {
                Paint.Align.LEFT -> bounds.left.toFloat()
                Paint.Align.RIGHT -> bounds.right.toFloat()
                Paint.Align.CENTER -> bounds.exactCenterX()
            }
        canvas.drawText(visible, x - edge, cy - bounds.exactCenterY(), paint)
        return bounds.width().toFloat()
    }

    fun title(text: String, local: Boolean, x: Float, cy: Float, size: Float, width: Float) {
        val side = size * .65f
        val length =
            line(
                text,
                x,
                cy,
                size,
                width - (if (local) side * 1.34f else 0f),
                Paint.Align.LEFT,
                semibold,
            )
        if (!local) return
        canvas.save()
        canvas.translate(x + length + side * .32f, cy - side * .49f)
        canvas.scale(side, side)
        canvas.drawPath(locationArrowPath(), paint)
        canvas.restore()
    }
}

fun Canvas.widgetBackground(data: Forecast?, w: Float, h: Float) {
    val palette =
        when {
            data?.daylight == false && data.code != 0 ->
                intArrayOf(0xff222237.toInt(), 0xff30334d.toInt(), 0xff394864.toInt())
            data?.daylight == false ->
                intArrayOf(0xff0d1633.toInt(), 0xff1c345b.toInt(), 0xff354c70.toInt())
            data != null && data.code >= 3 ->
                intArrayOf(0xff42576e.toInt(), 0xff6d8198.toInt(), 0xff869db0.toInt())
            else -> intArrayOf(0xff1863b2.toInt(), 0xff3685cc.toInt(), 0xff70b1e8.toInt())
        }
    drawRect(
        0f,
        0f,
        w,
        h,
        Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, palette, null, Shader.TileMode.CLAMP)
        },
    )
}

fun Canvas.compactWidget(
    w: Float,
    h: Float,
    place: City,
    title: String,
    data: Forecast?,
    f: Boolean,
    rain: WidgetPrecipitation?,
) {
    val wide = w >= 225f
    val text = CardText(this)
    val pad = if (wide) w * .052f else w * .095f
    val left = Paint.Align.LEFT
    val right = Paint.Align.RIGHT
    val center = Paint.Align.CENTER
    val unit = if (wide) min(w / 290f, h / 158f) else min(w, h) / 158f
    val titleSize = if (wide) 15.5f * unit else 17f * unit
    val top = h * (if (wide) .15f else .143f)
    text.title(title, place.local, pad, top, titleSize, if (wide) w * .68f else w - 2 * pad)
    if (data == null) {
        text.line(
            localText("等待天气更新", "Awaiting weather"),
            pad,
            .72f * h,
            14f * unit,
            w - 2 * pad,
            left,
            mediumWeight,
        )
        return
    }
    val today = data.days.first()
    fun t(value: Int) = temperature(value, f)
    val highLow = localText("最高", "H:") + t(today.high) + localText("  最低", "  L:") + t(today.low)
    val tempY = h * (if (wide) .332f else .365f)
    text.line(
        t(data.temp),
        pad,
        tempY,
        (if (wide) 40f else 44f) * unit,
        if (wide) w * .41f else w - 2 * pad,
        left,
        regular,
    )
    if (rain != null) {
        if (wide) {
            symbol(data.iconCode, data.daylight, w - pad - 9f * unit, top, 20f * unit)
            text.line(rain.summary, w - pad, h * .31f, 15f * unit, w * .53f, right, semibold)
        } else {
            text.line(rain.summary, pad, h * .565f, 13.5f * unit, w - pad * 2, left, semibold)
        }
        drawPrecipitation(w, h, pad, unit, wide, text, rain, data.snowSoon())
        return
    }
    if (!wide) {
        val icon = 22f * unit
        symbol(data.iconCode, data.daylight, pad + icon * .44f, h * .638f, icon)
        text.line(
            data.currentCondition(),
            pad,
            h * .774f,
            14.5f * unit,
            w - 2 * pad,
            left,
            semibold,
        )
        text.line(highLow, pad, h * .902f, 12.5f * unit, w - 2 * pad, left, mediumWeight)
        if (data.projected || data.age() > 90)
            text.line(
                localText("缓存", "Saved"),
                w - pad,
                h * .64f,
                10f * unit,
                w * .27f,
                right,
                mediumWeight,
            )
        return
    }
    val edge = w - pad
    val icon = 20f * unit
    symbol(data.iconCode, data.daylight, edge - icon * .44f, top, icon)
    if (data.projected || data.age() > 90)
        text.line(
            localText("缓存", "Saved"),
            edge - icon * 1.2f,
            top,
            10f * unit,
            w * .12f,
            right,
            mediumWeight,
        )
    text.line(data.currentCondition(), edge, h * .292f, 14f * unit, w * .46f, right, mediumWeight)
    text.line(highLow, edge, h * .399f, 13f * unit, w * .46f, right, mediumWeight)
    val column = w * .161f
    val font = min(w / 320f, h / 151f).let { min(w / 306f, it * (w / h / 2.14f).pow(.36f)) }
    widgetHours(data).forEachIndexed { i, a ->
        val x = w * .5f + (i - 2.5f) * column
        text.paint.alpha = 218
        text.line(
            (if (usesChinese) "${a.time.hour}时" else "${a.time.hour}:00"),
            x,
            h * .568f,
            12f * font,
            column * .94f,
            center,
            semibold,
        )
        text.paint.alpha = 255
        symbol(a.iconCode, a.day, x, h * .712f, 22f * font)
        text.line(t(a.temp), x, h * .874f, 14f * font, column * .94f, center, semibold)
    }
}

fun dayCenters(height: Float): List<Float> {
    val start = height * .46f
    val row = height * .102f
    return List(5) { start + row * (it + .5f) }
}

fun Canvas.dailyWidget(w: Float, h: Float, data: Forecast, f: Boolean) {
    val text = CardText(this)
    val line =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x34ffffff
            strokeWidth = .55f
        }
    val pad = w * .052f
    val row = h * .102f
    val size = min(w / 338f, h / 320f)
    dayCenters(h).forEachIndexed { index, y ->
        val d = data.days.getOrNull(index) ?: return@forEachIndexed
        val top = y - row * .5f
        drawLine(pad, top, w - pad, top, line)
        text.line(
            if (index == 0) localText("今天", "Today") else d.label(),
            pad,
            y,
            size * 14f,
            w * .18f,
            Paint.Align.LEFT,
            semibold,
        )
        symbol(d.code, true, w * .295f, y, size * 20f)
        text.paint.alpha = 197
        text.line(
            temperature(d.low, f),
            w * .475f,
            y,
            size * 14f,
            w * .135f,
            Paint.Align.RIGHT,
            mediumWeight,
        )
        text.paint.alpha = 255
        rangeBar(data, d, w * .518f, y, w * .255f, size * 4.5f)
        text.line(
            temperature(d.high, f),
            w - pad,
            y,
            size * 14f,
            w * .144f,
            Paint.Align.RIGHT,
            semibold,
        )
    }
}

private fun Canvas.drawPrecipitation(
    w: Float,
    h: Float,
    pad: Float,
    unit: Float,
    wide: Boolean,
    text: CardText,
    rain: WidgetPrecipitation,
    snow: Boolean,
) {
    val width = w - 2 * pad
    val header = if (wide) .51f else .681f
    val start = if (wide) .60f else .746f
    val base = if (wide) .822f else .86f
    val size = if (wide) 12.5f * unit else 11f * unit
    text.line(
        if (wide) localText("下一小时降水", "Next Hour") else localText("一小时", "1 hr"),
        pad,
        h * header,
        size,
        width * .49f,
        Paint.Align.LEFT,
        mediumWeight,
    )
    text.line(
        localText("约 ", "~") + rain.amount,
        w - pad,
        h * header,
        size,
        width * .55f,
        Paint.Align.RIGHT,
        semibold,
    )
    minuteChart(rain.outlook.rates, snow, pad, h * start, width, h * (base - start), unit)
    text.paint.alpha = 166
    val ticks = if (wide) 6 else 3
    for (i in 0 until ticks) {
        text.line(
            minuteLabel(i * MINUTES_IN_CHART / ticks),
            pad + width * i / ticks,
            h * (if (wide) .903f else .926f),
            10f * unit,
            width / ticks,
            Paint.Align.LEFT,
            mediumWeight,
        )
    }
}
