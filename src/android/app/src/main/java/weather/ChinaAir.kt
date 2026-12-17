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

fun Forecast.chinaAir() = zone.id in setOf("Asia/Shanghai", "Asia/Urumqi", "Asia/Chongqing", "PRC")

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
