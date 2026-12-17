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
        sun.isAlwaysUp -> localText("极昼", "Polar day")
        sun.isAlwaysDown -> localText("极夜", "Polar night")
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
    return (if (usesChinese) "地形估算   日出 ${adjusted(0)}   日落 ${adjusted(1)}"
    else "Terrain estimate   Rise ${adjusted(0)}   Set ${adjusted(1)}")
}

@Composable
fun Horizon(city: City, start: ZonedDateTime) {
    var request by remember(city, start) { mutableIntStateOf(0) }
    var result by remember(city, start) { mutableStateOf("") }
    LaunchedEffect(request, city, start) {
        if (request > 0) {
            result = localText("正在读取地形…", "Loading terrain…")
            result =
                withContext(Dispatchers.IO) {
                    runCatching { terrainHours(city, start) }
                        .getOrDefault(localText("地形数据暂不可用", "Terrain unavailable"))
                }
        }
    }
    TextButton({ request++ }) { Text(localText("估算地形遮挡", "Estimate terrain effects")) }
    if (result.isNotEmpty()) {
        Text(result)
        Text(
            localText(
                "Open-Meteo · Copernicus DEM，沿日出日落方位取样至 40 公里。无法反映楼宇、树木和全部山脊。",
                "Open-Meteo · Copernicus DEM samples up to 40 km toward sunrise and sunset. Buildings, trees and some ridges are excluded.",
            ),
            fontSize = 12.sp,
        )
    }
}
