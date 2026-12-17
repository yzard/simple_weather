package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import java.time.Instant
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun AirTrend(place: City, aqi: Int, cn: Boolean) {
    val fields =
        linkedMapOf(
            "pm2_5" to "PM2.5",
            "pm10" to "PM10",
            "ozone" to "O₃",
            "nitrogen_dioxide" to "NO₂",
            "sulphur_dioxide" to "SO₂",
            "carbon_monoxide" to "CO",
        )
    var report by remember(place) { mutableStateOf<JSONObject?>(null) }
    var key by remember { mutableStateOf("pm2_5") }
    val hour = Instant.now().epochSecond / 3600
    LaunchedEffect(place, hour) {
        report =
            withContext(Dispatchers.IO) {
                runCatching {
                        val api =
                            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${place.lat}&longitude=${place.lon}&past_hours=24&forecast_hours=24&hourly=us_aqi,${fields.keys.joinToString(",")}&timeformat=unixtime"
                        JSONObject(fetchDetail(api, HOUR_MS)).getJSONObject("hourly")
                    }
                    .getOrNull()
            }
    }
    val air = report
    if (air != null) {
        val times = air.getJSONArray("time")
        val i = (0 until times.length()).indexOfFirst { times.getLong(it) / 3600 == hour }
        if (i >= 24) {
            val previous =
                if (cn) chinaIndex(air, i - 24) ?: -1
                else air.optJSONArray("us_aqi")?.optInt(i - 24, -1) ?: -1
            if (previous >= 0)
                Text(
                    (if (usesChinese) "昨天同时段 AQI $previous  ·  "
                    else "Yesterday at this time · AQI $previous · ") +
                        when {
                            aqi > previous ->
                                (if (usesChinese) "升高 ${aqi-previous}" else "Up ${aqi-previous}")
                            aqi < previous ->
                                (if (usesChinese) "降低 ${previous-aqi}" else "Down ${previous-aqi}")
                            else -> localText("持平", "Unchanged")
                        }
                )
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                fields.forEach { (k, v) ->
                    FilterChip(key == k, { key = k }, { Text(v) }, Modifier.padding(end = 5.dp))
                }
            }
            air.optJSONArray(key)?.let { values ->
                val numbers = (i until values.length()).map { values.optDouble(it) }
                val high = numbers.filter { it.isFinite() }.maxOrNull()?.coerceAtLeast(1.0)
                if (high != null && numbers.first().isFinite()) {
                    Text(
                        (if (usesChinese)
                            "${fields[key]}   ${numbers.first()} µg/m³   ·   未来 ${numbers.size} 小时"
                        else
                            "${fields[key]}   ${numbers.first()} µg/m³   ·   Next ${numbers.size} h"),
                        fontSize = 13.sp,
                    )
                    Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                        val w = size.width / numbers.size
                        numbers.forEachIndexed { j, n ->
                            if (n.isFinite())
                                drawLine(
                                    Color(0xff8edafe),
                                    Offset(w * (j + .5f), size.height),
                                    Offset(w * (j + .5f), size.height * (1 - n / high).toFloat()),
                                    w * .67f,
                                )
                        }
                    }
                } else Text(localText("此污染物数据暂缺", "No readings for this pollutant"))
            }
        }
    }
    Text(
        when {
            aqi > 300 ->
                localText(
                    "避免户外体力活动，留意当地健康警报。",
                    "Avoid physical activity outdoors. Check local health alerts.",
                )
            aqi > 200 ->
                localText(
                    "尽量改为室内活动，敏感人群避免户外体力活动。",
                    "Move activities indoors. Sensitive groups should avoid outdoor exertion.",
                )
            aqi > 150 ->
                localText(
                    "减少长时间或剧烈户外活动，敏感人群尽量避免。",
                    "Limit prolonged or strenuous outdoor activity. Sensitive groups should avoid it.",
                )
            aqi > 100 ->
                localText(
                    "敏感人群宜减少长时间或剧烈户外活动。",
                    "Sensitive groups should limit prolonged or strenuous outdoor activity.",
                )
            aqi > 50 ->
                localText(
                    "异常敏感者可适当缩短户外活动时间。",
                    "Unusually sensitive people may want to spend less time outdoors.",
                )
            else -> localText("空气质量良好。", "Air quality is good.")
        },
        Modifier.padding(top = 8.dp),
        fontSize = 14.sp,
    )
}
