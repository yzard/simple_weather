package weather.sky

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDate
import kotlin.math.*
import kotlinx.coroutines.*
import org.json.JSONObject

private const val WWIS = "https://worldweather.wmo.int/en"

internal data class NationalCity(
    val id: Int,
    val city: String,
    val agency: String,
    val distance: Int,
    val country: String?,
)

internal fun nearestStations(directory: JSONObject, place: City): List<NationalCity> {
    val members = directory.getJSONObject("member")
    val stations = mutableListOf<NationalCity>()
    for (key in members.keys()) {
        val member = members.optJSONObject(key) ?: continue
        val cities = member.optJSONArray("city") ?: continue
        for (i in 0 until cities.length()) {
            val city = cities.getJSONObject(i)
            if (city.optString("forecast") != "Y") continue
            val lat = city.optDouble("cityLatitude")
            val lon = city.optDouble("cityLongitude")
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val a =
                sin(Math.toRadians(lat - place.lat) / 2).pow(2) +
                    cos(Math.toRadians(place.lat)) *
                        cos(Math.toRadians(lat)) *
                        sin(Math.toRadians(lon - place.lon) / 2).pow(2)
            val distance = 12742 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            if (distance <= 150)
                stations.add(
                    NationalCity(
                        city.getInt("cityId"),
                        city.getString("cityName"),
                        member.getString("orgName"),
                        distance.roundToInt(),
                        memberCode(member.optString("memName")),
                    )
                )
        }
    }
    return stations.sortedBy { it.distance }.take(3)
}

@Synchronized
private fun Context.stationList(place: City): List<NationalCity> {
    val file = File(cacheDir, "wwis-cities.json")
    val directory =
        if (file.isFile && System.currentTimeMillis() - file.lastModified() in 0..168 * HOUR_MS)
            runCatching { JSONObject(file.readText()) }.getOrNull()
        else null
    val index =
        directory
            ?: JSONObject(fetch("$WWIS/json/Country_en.json")).also {
                it.getJSONObject("member")
                runCatching { file.writeText(it.toString()) }
            }
    return nearestStations(index, place)
}

internal fun nationalDays(city: JSONObject, today: LocalDate, f: Boolean): List<String> {
    val days = city.getJSONObject("forecast").getJSONArray("forecastDay")
    return (0 until days.length()).mapNotNull { i ->
        val row = days.getJSONObject(i)
        val date = LocalDate.parse(row.getString("forecastDate"))
        if (date < today) return@mapNotNull null
        fun reading(key: String) =
            row.optDouble(key).takeIf { it.isFinite() }?.let { temperature(it.roundToInt(), f) }
                ?: "—"
        "${date.monthValue}/${date.dayOfMonth}   ${row.optString("weather")}   ${reading("minTemp")} – ${reading("maxTemp")}"
    }
}

@Composable
internal fun NationalWeather(place: City, data: Forecast, f: Boolean) {
    val context = LocalContext.current
    data.root.optJSONObject("official")?.let { source ->
        var details by remember(source) { mutableStateOf(false) }
        TextButton({ details = !details }) {
            Text(
                localText("每日预报 · ", "Daily Forecast · ") +
                    source.getString("city") +
                    " · " +
                    source.getString("name") +
                    " · WMO"
            )
        }
        if (details) {
            val fields = source.getJSONObject("fields")
            Text(source.getString("issue") + localText(" 发布", " issued"), fontSize = 13.sp)
            fields.keys().asSequence().sorted().forEach { date ->
                Text(date + "  " + fields.getString(date), fontSize = 13.sp)
            }
            Text(
                localText("其余数据由 ", "Other fields from ") +
                    (if (data.norway) "MET Norway" else "Open-Meteo") +
                    localText(" 补充", ""),
                fontSize = 13.sp,
            )
        }
    }
    var expanded by remember(place) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) {
        Text(
            if (expanded) localText("收起气象部门预报", "Hide national forecasts")
            else localText("查看附近气象部门预报 · WMO", "Nearby national forecasts · WMO")
        )
    }
    if (!expanded) return
    var stations by remember(place) { mutableStateOf<List<NationalCity>?>(null) }
    var selected by remember(place) { mutableStateOf<NationalCity?>(null) }
    var result by remember(place, selected) { mutableStateOf<JSONObject?>(null) }
    var failed by remember(place, selected) { mutableStateOf(false) }
    LaunchedEffect(place) {
        stations =
            withContext(Dispatchers.IO) { runCatching { context.stationList(place) }.getOrNull() }
        failed = stations == null
    }
    LaunchedEffect(selected) {
        val station = selected ?: return@LaunchedEffect
        result =
            withContext(Dispatchers.IO) {
                runCatching {
                        val item =
                            context.stationWeather(station)
                        require(item.getInt("cityId") == station.id)
                        nationalDays(item, data.displayTime.toLocalDate(), f)
                        item
                    }
                    .getOrNull()
            }
        failed = result == null
    }
    GlassCard {
        Text(localText("世界天气信息服务 · 附近发布城市", "WMO · Nearby reporting cities"), fontSize = 13.sp)
        if (stations?.isEmpty() == true)
            Text(localText("150 公里内未找到发布城市", "No reporting city within 150 km"))
        stations?.forEach { station ->
            TextButton({ selected = station }) {
                Text(
                    (if (usesChinese)
                        "${station.city} · 约 ${station.distance} km · ${station.agency}"
                    else "${station.city} · ~${station.distance} km · ${station.agency}")
                )
            }
        }
        if (failed) Text(localText("气象部门预报暂不可用", "National forecast unavailable"))
        result?.let { item ->
            val rows = nationalDays(item, data.displayTime.toLocalDate(), f)
            Text(
                "${item.getString("cityName")} · ${item.getJSONObject("forecast").optString("issueDate")}"
            )
            if (rows.isEmpty()) Text(localText("暂无有效预报", "No valid forecast"))
            rows.forEach { Text(it) }
        }
        TextButton({
            context.openWeb(
                selected?.let { "$WWIS/city.html?cityId=${it.id}" } ?: "$WWIS/home.html"
            )
        }) {
            Text(localText("查看 WMO 原文", "View on WMO"))
        }
    }
}

// A nearby forecast from the other side of a border must not silently become
// the selected city's forecast. WMO member names sometimes differ from ISO.
internal fun memberCode(name: String): String? =
    when (name) {
        "United States of America" -> "US"
        "United Kingdom of Great Britain and Northern Ireland" -> "GB"
        "Republic of Korea" -> "KR"
        "Hong Kong, China" -> "HK"
        "Macao, China" -> "MO"
        "Viet Nam" -> "VN"
        "Türkiye" -> "TR"
        "Russian Federation" -> "RU"
        "Lao People's Democratic Republic" -> "LA"
        "Brunei Darussalam" -> "BN"
        else -> countryCodes[name]
    }

private val countryCodes by lazy {
    java.util.Locale.getISOCountries().associateBy {
        java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH)
    }
}

internal fun Context.countryFor(city: City): String? {
    val key = "country:" + city.key
    store().getString(key, null)?.let {
        return it
    }
    val country =
        when {
            city == shanghai ||
                city == City("北京", 39.9, 116.4) ||
                city == City("深圳", 22.54, 114.06) -> "CN"
            else ->
                runCatching {
                        reserveRequest(Provider.Geocoder, 1, false)
                        android.location
                            .Geocoder(this)
                            .getFromLocation(city.lat, city.lon, 1)
                            ?.firstOrNull()
                            ?.countryCode
                    }
                    .getOrNull()
        }
    if (country != null) store().edit().putString(key, country).apply()
    return country
}

internal fun Context.officialForecast(city: City): JSONObject? {
    val country = countryFor(city) ?: return null
    val station =
        stationList(city).firstOrNull { it.distance <= 25 && it.country == country } ?: return null
    return stationWeather(station).put("distance", station.distance)
}

@Synchronized
private fun Context.stationWeather(station: NationalCity): JSONObject {
    val file = File(cacheDir, "wwis-${station.id}.json")
    val body =
        if (file.isFile && System.currentTimeMillis() - file.lastModified() in 0 until HOUR_MS)
            file.readText()
        else
            fetch("$WWIS/json/${station.id}_en.json").also {
                require(JSONObject(it).getJSONObject("city").getInt("cityId") == station.id)
                runCatching { file.writeText(it) }
            }
    return JSONObject(body).getJSONObject("city")
}

private fun officialCode(condition: String): Int? =
    when (condition.lowercase(java.util.Locale.ROOT)) {
        "sunny",
        "clear",
        "fine" -> 0
        "fair",
        "sunny intervals",
        "sunny periods" -> 1
        "partly cloudy",
        "mostly cloudy" -> 2
        "cloudy",
        "overcast" -> 3
        "fog",
        "foggy" -> 45
        "light rain" -> 61
        "rain" -> 63
        "heavy rain" -> 65
        "light snow",
        "flurries" -> 71
        "snow" -> 73
        "heavy snow" -> 75
        "showers",
        "light showers",
        "isolated showers" -> 80
        "thunderstorms",
        "thunderstorm" -> 95
        else -> null
    }

// Only override fields published for this exact local calendar date.
internal fun mergeOfficial(root: JSONObject, city: JSONObject, today: LocalDate) {
    val issued = city.getJSONObject("forecast")
    val issueDate = LocalDate.parse(issued.getString("issueDate").take(10))
    if (issueDate < today.minusDays(1) || issueDate > today) return
    val local = issued.getJSONArray("forecastDay")
    val daily = root.getJSONObject("daily")
    val dates = daily.getJSONArray("time")
    val applied = JSONObject()
    for (i in 0 until local.length()) {
        val row = local.getJSONObject(i)
        val date = row.getString("forecastDate")
        if (date < today.toString()) continue
        val j = (0 until dates.length()).firstOrNull { dates.getString(it) == date } ?: continue
        val fields = mutableListOf<String>()
        val lows = daily.getJSONArray("temperature_2m_min")
        val highs = daily.getJSONArray("temperature_2m_max")
        val low = row.optDouble("minTemp").takeIf { it.isFinite() }
        val high = row.optDouble("maxTemp").takeIf { it.isFinite() }
        if ((low ?: lows.optDouble(j)) <= (high ?: highs.optDouble(j))) {
            if (low != null) {
                lows.put(j, low)
                fields.add(localText("最低", "Low"))
            }
            if (high != null) {
                highs.put(j, high)
                fields.add(localText("最高", "High"))
            }
        }
        officialCode(row.optString("weather"))?.let {
            daily.getJSONArray("weather_code").put(j, it)
            fields.add(localText("天气", "Weather"))
        }
        if (fields.isNotEmpty()) applied.put(date, fields.joinToString("、"))
    }
    if (applied.length() > 0)
        root.put(
            "official",
            JSONObject()
                .put("name", city.getJSONObject("member").getString("orgName"))
                .put("city", city.getString("cityName"))
                .put("fields", applied)
                .put("issue", issued.getString("issueDate")),
        )
}
