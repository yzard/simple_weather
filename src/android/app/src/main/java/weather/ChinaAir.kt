package weather.sky

import kotlin.math.*
import org.json.JSONObject

const val AIR_FIELDS = "us_aqi,pm2_5,pm10,ozone,sulphur_dioxide,nitrogen_dioxide,carbon_monoxide"
private val thresholds =
    linkedMapOf(
        "pm2_5" to listOf(0, 35, 60, 115, 150, 250, 350, 500),
        "pm10" to listOf(0, 50, 120, 250, 350, 420, 500, 600),
        "ozone" to listOf(0, 160, 200, 300, 400, 800, 1000, 1200),
        "nitrogen_dioxide" to listOf(0, 100, 200, 700, 1200, 2340, 3090, 3840),
        "sulphur_dioxide" to listOf(0, 150, 500, 650, 800),
        "carbon_monoxide" to listOf(0, 5, 10, 35, 60, 90, 120, 150),
    )
val chinaLevels
    get() =
        listOf(
            localText("优", "Excellent"),
            localText("良", "Good"),
            localText("轻度污染", "Light pollution"),
            localText("中度污染", "Moderate pollution"),
            localText("重度污染", "Heavy pollution"),
            localText("严重污染", "Severe pollution"),
        )

internal fun usesChinaAir(zone: String?, country: String?): Boolean =
    if (zone.isNullOrBlank()) country == "CN"
    else zone in setOf("Asia/Shanghai", "Asia/Urumqi", "Asia/Chongqing", "PRC")

fun Forecast.chinaAir() = usesChinaAir(zone.id, null)

fun chinaIndex(raw: JSONObject, hour: Int): Int? {
    val scores = listOf(0, 50, 100, 150, 200, 300, 400, 500)
    return thresholds
        .map { (key, limits) ->
            val v =
                if (hour < 0) raw.optDouble(key)
                else raw.optJSONArray(key)?.optDouble(hour) ?: return null
            if (!v.isFinite() || v < 0) return null
            val standard = if (key == "carbon_monoxide") Math.rint(v / 100) / 10 else Math.rint(v)
            val i = (1..limits.lastIndex).firstOrNull { limits[it] >= standard }
            if (i == null) scores[limits.lastIndex]
            else
                ceil(
                        scores[i - 1] +
                            (standard - limits[i - 1]) * (scores[i] - scores[i - 1]) /
                                (limits[i] - limits[i - 1])
                    )
                    .toInt()
        }
        .max()
}

fun airLevel(aqi: Int) = listOf(50, 100, 150, 200, 300).count { aqi > it }

internal fun airTitle(index: Int?, china: Boolean): String {
    if (index == null)
        return if (china) localText("空气质量", "Air Quality") else localText("美国空气质量指数", "US AQI")
    val levels = if (china) chinaLevels else listOf(
        localText("优", "Excellent"),
        localText("良", "Good"),
        localText("敏感人群不健康", "Unhealthy for sensitive groups"),
        localText("不健康", "Unhealthy"),
        localText("非常不健康", "Very unhealthy"),
        localText("危险", "Hazardous"),
    )
    return "$index - ${levels[airLevel(index)]}"
}

internal data class AirReading(val index: Int, val particles: Double, val cached: Boolean)

internal fun airReading(raw: JSONObject?, china: Boolean): AirReading? {
    if (raw == null) return null
    val particles = raw.optDouble("pm2_5")
    if (!particles.isFinite() || particles < 0) return null
    val index = if (china) chinaIndex(raw, -1) ?: return null else raw.optInt("us_aqi", -1)
    if (index < 0) return null
    return AirReading(index, particles, raw.optBoolean("cached"))
}

// Keep the previous observation when the air provider fails or returns partial fields.
internal fun updatedAir(fresh: JSONObject?, previous: String?, china: Boolean): String? {
    if (airReading(fresh, china) != null) return fresh.toString()
    val saved = parseAir(previous) ?: return null
    if (airReading(saved, china) == null) return null
    return saved.put("cached", true).toString()
}

internal fun parseAir(raw: String?): JSONObject? =
    try {
        raw?.let { JSONObject(it) }
    } catch (_: org.json.JSONException) {
        null
    }
