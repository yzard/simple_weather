package weather.sky

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.*
import java.time.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.shredzone.commons.suncalc.*

fun solarDay(city: City, start: ZonedDateTime) =
    SunTimes.compute().on(start).at(city.lat, city.lon).oneDay().execute()

fun solarLabel(city: City, start: ZonedDateTime): String? {
    if (abs(city.lat) < 64) return null
    val sun = solarDay(city, start)
    return when {
        sun.isAlwaysUp -> "极昼"
        sun.isAlwaysDown -> "极夜"
        else -> null
    }
}

fun terrainHours(city: City, start: ZonedDateTime): String {
    val flat = solarDay(city, start)
    val events = listOfNotNull(flat.rise, flat.set)
    require(events.size == 2 && abs(city.lat) < 85)
    val samples =
        listOf(
            150,
            300,
            500,
            750,
            1000,
            1500,
            2000,
            3000,
            4500,
            6000,
            8000,
            10000,
            15000,
            20000,
            30000,
            40000,
        )
    val locations =
        listOf(city.lat to city.lon) +
            events.flatMap { event ->
                val angle =
                    Math.toRadians(
                        SunPosition.compute().at(city.lat, city.lon).on(event).execute().azimuth
                    )
                samples.map { d ->
                    val lat = city.lat + cos(angle) * d / 111195
                    val lon = city.lon + sin(angle) * d / (111195 * cos(Math.toRadians(city.lat)))
                    lat to ((lon + 540) % 360 - 180)
                }
            }
    fun coords(first: Boolean) =
        locations.joinToString(",") {
            String.format(Locale.US, "%.5f", if (first) it.first else it.second)
        }
    val heights =
        JSONObject(
                fetch(
                    "https://api.open-meteo.com/v1/elevation?latitude=${coords(true)}&longitude=${coords(false)}"
                )
            )
            .getJSONArray("elevation")
    val origin = heights.getDouble(0)
    fun adjusted(side: Int): String {
        val elevation =
            samples
                .mapIndexed { i, d ->
                    val rise =
                        heights.getDouble(1 + side * samples.size + i) -
                            origin -
                            1.7 -
                            d.toDouble() * d / 12742000
                    Math.toDegrees(atan2(rise, d.toDouble()))
                }
                .max()
                .coerceAtLeast(0.0)
        val sun =
            SunTimes.compute()
                .on(start)
                .at(city.lat, city.lon)
                .twilight(elevation - .833)
                .oneDay()
                .execute()
        val event = if (side == 0) sun.rise else sun.set
        return event?.let { clock(it.withZoneSameInstant(start.zone).toLocalDateTime()) } ?: "—"
    }
    return "地形估算   日出 ${adjusted(0)}   日落 ${adjusted(1)}"
}

@Composable
fun Horizon(city: City, start: ZonedDateTime) {
    var request by remember(city, start) { mutableIntStateOf(0) }
    var result by remember(city, start) { mutableStateOf("") }
    LaunchedEffect(request, city, start) {
        if (request > 0) {
            result = "正在读取地形…"
            result =
                withContext(Dispatchers.IO) {
                    runCatching { terrainHours(city, start) }.getOrDefault("地形数据暂不可用")
                }
        }
    }
    TextButton({ request++ }) { Text("估算地形遮挡") }
    if (result.isNotEmpty()) {
        Text(result)
        Text("Open-Meteo · Copernicus DEM，沿日出日落方位取样至 40 公里。无法反映楼宇、树木和全部山脊。", fontSize = 12.sp)
    }
}
