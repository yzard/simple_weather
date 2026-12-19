package weather.sky

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Bundle
import android.widget.RemoteViews
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.concurrent.thread
import kotlin.math.*

class Small : WeatherWidget()

class Medium : WeatherWidget()

class Large : WeatherWidget()

fun Context.widgetTitle(place: City): String =
    widgetHeader(
        place,
        store().getString("district.key", null)?.takeIf {
            store().getString("district.locale", "zh") == weatherLanguage
        },
        store().getString("district.name", null),
    )

fun Context.redrawWidgets() = redrawWidgets(false)

internal fun widgetNeedsForecast(wake: Boolean, ageMinutes: Long?, elapsed: Long): Boolean =
    elapsed >= HOUR_MS && (ageMinutes == null || (wake && ageMinutes >= 60))

@Synchronized
internal fun Context.redrawWidgets(wake: Boolean) {
    // Update installed widgets before generating picker previews.
    val manager = AppWidgetManager.getInstance(this)

    val ids = weatherWidgetIds()
    val now = java.time.Instant.now()
    val snapshots = ids.associateWith { widgetPlace(it) }
    val forecasts = snapshots.values.distinctBy { it.key }.associate { it.key to cache(it) }
    for ((id, place) in snapshots) displayWidget(manager, id, place, forecasts[place.key])
    if (snapshots.values.any {
            widgetNeedsForecast(
                wake,
                forecasts[it.key]?.age(),
                System.currentTimeMillis() - store().getLong("forecast.last:" + it.key, 0),
            )
        }) requestWidgetForecasts()
    val next = forecasts.values.mapNotNull { it?.nextSolarChange(now) }.minOrNull()
    WidgetClock.schedule(this, ids.isNotEmpty(), next)
    registerPreviews()
}

open class WeatherWidget : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, b: Bundle) {
        val place = c.widgetPlace(id)
        c.displayWidget(m, id, place, c.cache(place))
    }

    override fun onDisabled(context: Context) {
        if (context.weatherWidgetIds().isEmpty()) WidgetClock.schedule(context, false, null)
    }

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        thread {
            try {
                ids.forEach { id ->
                    val prefs = c.store()
                    if (!prefs.contains("style:$id"))
                        prefs
                            .edit()
                            .putInt("style:$id", prefs.getInt("style:0", 0))
                            .putString("widget:$id", prefs.getString("widget:0", null))
                            .apply()
                }
                c.scheduleForecasts()
                c.redrawWidgets()
            } finally {
                pending.finish()
            }
        }
    }
}

fun Forecast.age() = ChronoUnit.MINUTES.between(updated, LocalDateTime.now(zone))

fun Day.label() =
    rise.dayOfWeek.getDisplayName(
        java.time.format.TextStyle.SHORT,
        if (usesChinese) java.util.Locale.CHINA else java.util.Locale.ENGLISH,
    )

fun Canvas.rangeBar(data: Forecast, d: Day, x: Float, y: Float, width: Float, stroke: Float) {
    val (a, b) = data.tempSpan(d.low, d.high)
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33001937
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }
    drawLine(x, y, x + width, y, paint)
    paint.alpha = 255
    paint.shader =
        LinearGradient(
            x,
            y,
            x + width,
            y,
            intArrayOf(
                0xff59d6ff.toInt(),
                0xff88eba5.toInt(),
                0xffffda49.toInt(),
                0xffff9445.toInt(),
            ),
            null,
            Shader.TileMode.CLAMP,
        )
    drawLine(x + a * width, y, x + b * width, y, paint)
    if (d === data.days.first()) {
        paint.shader = null
        val point = x + width * data.tempSpan(data.temp, data.temp).first.coerceIn(a, b)
        paint.color = 0xff476582.toInt()
        drawCircle(point, y, stroke * .92f, paint)
        paint.color = Color.WHITE
        drawCircle(point, y, stroke * .58f, paint)
    }
}

fun widgetDimensions(provider: String?, width: Int, height: Int): Pair<Float, Float> =
    when (provider) {
        ".Small" -> 158f to (158f * height / width).coerceIn(122f, 203f)
        ".Medium" -> {
            val ratio = width.toFloat() / height
            if (ratio < 1f) 158f to (158f / ratio).coerceAtLeast(236f)
            else {
                val w = (158f * ratio).coerceIn(240f, 395f)
                w to (w / ratio).coerceAtMost(228f)
            }
        }
        ".Large" -> 338f to (338f * height / width).coerceIn(255f, 445f)
        else -> 338f to 338f
    }

private fun Context.displayWidget(m: AppWidgetManager, id: Int, place: City, data: Forecast?) {
    val options = m.getAppWidgetOptions(id)
    val provider = m.getAppWidgetInfo(id)?.provider?.shortClassName
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        @Suppress("DEPRECATION")
        val sizes =
            options
                .getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                ?.filter { it.width > 0 && it.height > 0 }
                ?.distinct()
                ?.take(8)
                .orEmpty()
        if (sizes.isNotEmpty()) {
            val budget = (560000f / sizes.size)
            val variants =
                sizes.associateWith { size ->
                    widgetView(
                        id,
                        place,
                        data,
                        provider,
                        size.width.roundToInt().coerceAtLeast(1),
                        size.height.roundToInt().coerceAtLeast(1),
                        budget,
                    )
                }
            m.updateAppWidget(id, RemoteViews(variants))
            return
        }
    }
    val landscape = resources.configuration.orientation == 2
    val width =
        options
            .getInt(
                if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
                else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                160,
            )
            .coerceAtLeast(90)
    val height =
        options
            .getInt(
                if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
                else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                160,
            )
            .coerceAtLeast(70)
    m.updateAppWidget(id, widgetView(id, place, data, provider, width, height, 420000f))
}

private fun Context.widgetView(
    id: Int,
    place: City,
    data: Forecast?,
    provider: String?,
    width: Int,
    height: Int,
    budget: Float,
): RemoteViews {
    val scale = min(resources.displayMetrics.density, sqrt(budget / width / height))
    val bitmap =
        Bitmap.createBitmap(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
    val canvas = Canvas(bitmap)
    val (w, h) = widgetDimensions(provider, width, height)
    if (provider != null) {
        val zoom = min(bitmap.width / w, bitmap.height / h)
        canvas.translate((bitmap.width - w * zoom) / 2, (bitmap.height - h * zoom) / 2)
        canvas.scale(zoom, zoom)
    } else canvas.scale(bitmap.width / w, bitmap.height / h)
    val title = widgetTitle(place)
    val rain = if (store().getInt("style:$id", 0) == 0) widgetRain(place, data) else null
    canvas.widget(
        w,
        h,
        place,
        title,
        data,
        store().getBoolean("f", false),
        store().getInt("style:$id", 0),
        rain,
    )
    val views = RemoteViews(packageName, R.layout.widget_medium)
    views.setImageViewBitmap(R.id.weather, bitmap)
    views.setContentDescription(
        R.id.weather,
        title +
            " " +
            (data?.let {
                it.currentCondition() + temperature(it.temp, store().getBoolean("f", false))
            } ?: localText("打开天气", "Open Weather")) +
            (rain?.let {
                localText("，", ", ") + it.summary + localText("，一小时约", ", about ") + it.amount
            } ?: ""),
    )
    views.setOnClickPendingIntent(
        R.id.weather,
        PendingIntent.getActivity(
            this,
            -id,
            Intent(this, MainActivity::class.java)
                .putExtra("alert", place.toString())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )
    return views
}

fun Canvas.widget(
    w: Float,
    h: Float,
    place: City,
    title: String,
    data: Forecast?,
    f: Boolean,
    style: Int,
    rain: WidgetPrecipitation?,
) {
    clipPath(Path().apply { addRoundRect(0f, 0f, w, h, 24f, 24f, Path.Direction.CW) })
    if (style != 3) widgetBackground(data, w, h)
    if (style == 0 && (h < 230 || w >= 225)) {
        val large = h >= 230
        compactWidget(w, if (large) h * .46f else h, place, title, data, f, rain)
        if (large && data != null) dailyWidget(w, h, data, f)
        return
    }
    drawColor(0x17002350)
    val wide = w >= 225
    val tall = h >= 230
    val p =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(2f, 0f, 1f, 0x33000000)
        }
    val medium = wide && !tall
    fun label(s: String, x: Float, y: Float, size: Float, align: Paint.Align) {
        p.textSize = size
        if (medium && p.measureText(s) > w * .86f) p.textSize *= w * .86f / p.measureText(s)
        p.textAlign = align
        drawText(s, x, y, p)
    }
    val left = Paint.Align.LEFT
    val right = Paint.Align.RIGHT
    val center = Paint.Align.CENTER
    val pad = min(w, h).coerceAtMost(180f) * .09f
    val top = if (tall) 145f else h
    val unit =
        if (medium) min(h / 150f, w / 248f) else min(top / 150f, 1.18f).coerceAtMost(w / 132f)
    CardText(this)
        .title(title, place.local, pad, 20 * unit, 16 * unit, if (wide) w * .65f else w - 2 * pad)
    if (data == null) {
        label(localText("等待天气更新", "Awaiting weather"), pad, top * .75f, 14 * unit, left)
        return
    }
    fun t(n: Int) = temperature(n, f)
    val today = data.days.first()
    if (style > 0) {
        val rows =
            when (style) {
                1 -> {
                    val moon = moonAt(java.time.ZonedDateTime.now(data.zone))
                    listOf(
                        (if (usesChinese) "月照 ${(moon.lit*100).roundToInt()}%"
                        else "Moon ${(moon.lit*100).roundToInt()}%"),
                        solarLabel(place, today.rise.toLocalDate().atStartOfDay(data.zone))
                            ?: (localText("日出 ", "Rise ") + clock(today.rise)),
                        if (
                            solarLabel(place, today.rise.toLocalDate().atStartOfDay(data.zone)) ==
                                null
                        )
                            localText("日落 ", "Set ") + clock(today.set)
                        else "",
                    )
                }
                2 ->
                    listOf(
                        (if (usesChinese) "湿度 ${data.value("relative_humidity_2m")}%"
                        else "Humidity ${data.value("relative_humidity_2m")}%"),
                        localText("风 ", "Wind ") +
                            measure(Metric.Wind, data.value("wind_speed_10m")),
                        if (data.norway) "MET Norway" else "UV ${today.uv}",
                    )
                else ->
                    listOf(
                        t(data.temp),
                        data.currentCondition(),
                        t(today.high) + " / " + t(today.low),
                    )
            }
        rows.forEachIndexed { i, text ->
            label(text, w / 2, h * (.42f + .22f * i), if (i == 0) 22 * unit else 16 * unit, center)
        }
        return
    }
    val hilo = localText("最高", "H:") + t(today.high) + localText(" 最低", " L:") + t(today.low)
    label(t(data.temp), pad - 2, 70 * unit, 46 * unit, left)
    symbol(data.iconCode, data.daylight, pad + 12 * unit, top - 53 * unit, 26 * unit)
    label(data.currentCondition(), pad, top - 30 * unit, 14 * unit, left)
    label(hilo, pad, top - 12 * unit, 12 * unit, left)
    if (data.projected || data.age() > 90)
        label(localText("缓存", "Saved"), w - pad, top - 53 * unit, 10 * unit, right)
    val start = top + 6
    val end = start + 62
    widgetHours(data).take(3).forEachIndexed { i, a ->
        val x = pad + (w - pad * 2) * (i + .5f) / 3
        label(
            (if (usesChinese) "${a.time.hour}时" else "${a.time.hour}:00"),
            x,
            start + 11 * unit,
            11 * unit,
            center,
        )
        symbol(a.iconCode, a.day, x, (start + end) / 2, 21 * unit)
        label(t(a.temp), x, end - 3, 14 * unit, center)
    }
    val count = ((h - end - 10) / 24).toInt().coerceIn(0, 5)
    data.days.take(count).forEachIndexed { i, d ->
        val row = (h - end - 10) / count
        val y = end + (i + .5f) * row
        drawLine(pad, y - row / 2, w - pad, y - row / 2, Paint().apply { color = 0x36ffffff })
        label(if (i == 0) localText("今天", "Today") else d.label(), pad, y + 5, 13f, left)
        symbol(d.code, true, w * .4f, y, 19f)
        label(t(d.low), w * .67f, y + 5, 13f, right)
        label(t(d.high), w - pad, y + 5, 13f, right)
    }
}

@Synchronized
private fun Context.registerPreviews() {
    if (android.os.Build.VERSION.SDK_INT < 35) return
    val prefs = store()
    val place = widgetPlace(0)
    val title = widgetTitle(place)
    if (place.local && title == localText("定位中…", "Locating…")) return
    val forecast = cache(place) ?: return
    val f = prefs.getBoolean("f", false)
    val rain = widgetRain(place, forecast)
    val key =
        listOf(
                "v20",
                weatherLanguage,
                rain?.summary,
                rain?.amount,
                title,
                place.local,
                forecast.displayTime.toLocalDate(),
                forecast.displayTime.hour,
                forecast.daylight,
                forecast.code,
                forecast.temp,
                f,
            )
            .joinToString("|")
            .sha256()
    val manager = AppWidgetManager.getInstance(this)
    val presets =
        listOf(
            Triple(Small::class.java, 158, 158),
            Triple(Medium::class.java, 338, 158),
            Triple(Large::class.java, 338, 338),
        )
    for ((type, w, h) in presets) {
        val slot = "widget.preview." + type.simpleName
        if (prefs.getString(slot, null) == key) continue
        val scale = if (h > 200) 2 else 3
        val image = Bitmap.createBitmap(w * scale, h * scale, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(scale.toFloat(), scale.toFloat())
        canvas.widget(w.toFloat(), h.toFloat(), place, title, forecast, f, 0, rain)
        val views = RemoteViews(packageName, R.layout.widget_medium)
        views.setImageViewBitmap(R.id.weather, image)
        views.setContentDescription(R.id.weather, title)
        if (
            manager.setWidgetPreview(
                ComponentName(this, type),
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                views,
            )
        )
            prefs.edit().putString(slot, key).apply()
    }
}
