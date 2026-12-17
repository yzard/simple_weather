package weather.sky

import android.content.Context
import java.time.*
import java.util.Locale
import org.json.JSONObject

data class WidgetPrecipitation(val outlook: Outlook, val summary: String, val amount: String)

fun widgetPrecipitation(
    outlook: Outlook,
    zone: ZoneId,
    inches: Boolean,
    currentCode: Int,
): WidgetPrecipitation? {
    val rates = outlook.rates
    if (rates.size != 60 || rates.any { !it.isFinite() || it < 0 }) return null
    if (!showRainForecast(currentCode, outlook)) return null
    val first = rates.indexOfFirst { it >= .1 }
    val change = if (outlook.wet) outlook.change else first.takeIf { it >= 0 }
    val summary =
        when {
            first < 0 -> localText("预计降水减弱", "Precip. easing")
            change == null -> localText("降水持续一小时", "Precip. for 1 hr")
            else -> {
                val time = Instant.ofEpochSecond(outlook.start + 60L * change).atZone(zone)
                val at = clock(time.toLocalDateTime())
                if (outlook.wet) localText("$at 左右停", "Ends ~$at")
                else localText("$at 起有降水", "Starts ~$at")
            }
        }
    val total = rates.sum() / 60
    val amount =
        when {
            inches && total > 0 && total < .0254 -> "<0.001 in"
            inches -> String.format(Locale.US, "%.3f in", total / 25.4)
            total > 0 && total < .1 -> "<0.1 mm"
            else -> String.format(Locale.US, "%.1f mm", total)
        }
    return WidgetPrecipitation(outlook, summary, amount)
}

internal fun widgetModel(block: JSONObject, zone: ZoneId, now: Long): Outlook? {
    val times = block.optJSONArray("time") ?: return null
    val amounts = block.optJSONArray("precipitation") ?: return null
    val ends =
        List(times.length()) { index ->
            val time =
                try {
                    LocalDateTime.parse(times.optString(index))
                } catch (_: java.time.format.DateTimeParseException) {
                    return null
                }
            time.atZone(zone).toEpochSecond()
        }
    val rates =
        List(60) { minute ->
            val target = now + minute * 60
            val index = ends.indexOfFirst { it > target }
            if (index < 0 || ends[index] - target > 900) return null
            val amount = amounts.optDouble(index)
            if (!amount.isFinite() || amount < 0) return null
            amount * 4
        }
    return Outlook(now, rates, false)
}

internal fun Context.recentOutlook(place: City, now: Long): Outlook? {
    val prefs = store()
    val key = "widget.precipitation:" + place.key
    val start = prefs.getLong(key, 0)
    return if (now - start in 0 until 300L) {
            val rates =
                prefs.getString(key + ".rates", null)?.split(',')?.mapNotNull {
                    it.toDoubleOrNull()
                }
            if (rates?.size == 60) Outlook(start, rates, prefs.getBoolean(key + ".radar", false))
            else null
        } else null
}

internal fun Context.cachedOutlook(place: City, forecast: Forecast): Outlook? {
    val now = Instant.now().epochSecond
    return recentOutlook(place, now)
        ?: forecast.root.optJSONObject("minutely_15")?.let { widgetModel(it, forecast.zone, now) }
}

internal fun Context.widgetRain(place: City, forecast: Forecast?): WidgetPrecipitation? {
    if (forecast == null) return null
    val outlook = cachedOutlook(place, forecast) ?: return null
    val prefs = store()
    return widgetPrecipitation(
        outlook,
        forecast.zone,
        prefs.getInt("units:Amount", 0) == 1,
        if (forecast.age() in 0..29) forecast.code else 0,
    )
}

internal fun Context.updateWidgetOutlook(place: City, outlook: Outlook) {
    val key = "widget.precipitation:" + place.key
    val prefs = store()
    val previous = prefs.getLong(key, 0)
    if (outlook.start <= previous) return
    prefs
        .edit()
        .putLong(key, outlook.start)
        .putBoolean(key + ".radar", outlook.radar)
        .putString(key + ".rates", outlook.rates.joinToString(","))
        .apply()
    redrawWidgets()
}
