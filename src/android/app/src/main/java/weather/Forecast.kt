package weather.sky

import android.content.Context
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class City(val name: String, val lat: Double, val lon: Double) {
    val key
        get() = "$lat,$lon"

    override fun toString() = JSONArray(listOf(name, lat, lon)).toString()
}

fun city(json: String) = JSONArray(json).run { City(getString(0), getDouble(1), getDouble(2)) }

val shanghai = City("上海", 31.23, 121.47)

fun Context.store() = getSharedPreferences("weather", Context.MODE_PRIVATE)

fun Context.selected() = store().getString("selected", null)?.let(::city) ?: shanghai

fun Context.saved() =
    store().getString("cities", null)?.lines()?.map(::city)
        ?: listOf(shanghai, City("北京", 39.9, 116.4), City("深圳", 22.54, 114.06))

fun temperature(value: Int, fahrenheit: Boolean) =
    (if (fahrenheit) (value * 1.8 + 32).roundToInt() else value).toString() + "°"

internal fun Forecast.currentCondition() =
    if (code == 2 && current.optInt("cloud_cover", 0) >= MOSTLY_CLOUDY_COVER)
        localText("大部多云", "Mostly Cloudy")
    else condition(code)

internal const val MOSTLY_CLOUDY_COVER = 65

fun condition(code: Int) =
    when (code) {
        0 -> localText("晴", "Clear")
        1 -> localText("大部晴朗", "Mostly Clear")
        2 -> localText("局部多云", "Partly Cloudy")
        3 -> localText("阴", "Cloudy")
        45,
        48 -> localText("有雾", "Foggy")
        in 51..57 -> localText("毛毛雨", "Drizzle")
        61,
        80 -> localText("小雨", "Light Rain")
        63,
        81 -> localText("中雨", "Rain")
        65,
        82 -> localText("大雨", "Heavy Rain")
        66,
        67 -> localText("冻雨", "Freezing Rain")
        in 71..77,
        85,
        86 -> localText("降雪", "Snow")
        96, 99 -> localText("雷暴伴冰雹", "Thunderstorms with Hail")
        97 -> localText("强雷暴", "Strong Storms")
        95 -> localText("雷暴", "Thunderstorms")
        else -> localText("未知", "Unknown")
    }

enum class Metric(
    private val chinese: String,
    private val english: String,
    val key: String,
    private val symbol: String,
) {
    Temp("气温", "Temperature", "temperature_2m", "°"),
    Rain("降水概率", "Chance of Precipitation", "precipitation_probability", "%"),
    Wind("风速", "Wind Speed", "wind_speed_10m", "km/h"),
    Direction("风向", "Direction", "wind_direction_10m", "°"),
    Gust("阵风", "Gusts", "wind_gusts_10m", "km/h"),
    Amount("降水量", "Precipitation", "precipitation", "mm"),
    Humidity("湿度", "Humidity", "relative_humidity_2m", "%"),
    Dew("露点", "Dew Point", "dew_point_2m", "°"),
    Feels("体感温度", "Feels Like", "apparent_temperature", "°"),
    Uv("紫外线", "UV", "uv_index", ""),
    Pressure("气压", "Pressure", "pressure_msl", "hPa"),
    Visibility("能见度", "Visibility", "visibility", "km");

    val unit
        get() = if (this == Direction && usesChinese) "°方位" else symbol

    val title
        get() = localText(chinese, english)
}

data class Hour(
    val time: LocalDateTime,
    val temp: Int,
    val code: Int,
    val day: Boolean,
    val rain: Int,
    val metrics: Map<Metric, Int>,
    val mixed: Boolean,
) {
    val iconCode get() = if (mixed) 67 else code
}

data class Day(
    val low: Int,
    val high: Int,
    val code: Int,
    val rain: Int,
    val rise: LocalDateTime,
    val set: LocalDateTime,
    val uv: Int,
)

class Forecast(raw: String, instant: Instant?, place: City?, internal val airRaw: String?) {
    constructor(raw: String, instant: Instant?, place: City?) : this(raw, instant, place, null)
    constructor(raw: String) : this(raw, null, null)

    val root = JSONObject(raw)
    val norway = root.optString("source") == "met.no"
    val current = root.getJSONObject("current")

    fun value(field: String) = current.getDouble(field).roundToInt()

    val zone = ZoneId.of(root.getString("timezone"))
    internal val air = airReading(parseAir(airRaw), chinaAir())
    val updated = LocalDateTime.parse(current.getString("time"))
    // Keep the source timestamp intact for cache age and the "updated" label.
    val displayTime = instant?.atZone(zone)?.toLocalDateTime() ?: updated
    val hours =
        root.getJSONObject("hourly").run {
            List(getJSONArray("time").length()) { i ->
                fun number(key: String) = getJSONArray(key).optDouble(i, 0.0).roundToInt()
                Hour(
                    LocalDateTime.parse(getJSONArray("time").getString(i)),
                    number("temperature_2m"),
                    number("weather_code"),
                    number("is_day") == 1,
                    if (norway) -1 else number("precipitation_probability"),
                    Metric.entries
                        .mapNotNull { metric ->
                            val raw =
                                optJSONArray(metric.key)?.optDouble(i) ?: return@mapNotNull null
                            if (!raw.isFinite()) return@mapNotNull null
                            metric to
                                (if (metric == Metric.Visibility) raw / 1000
                                    else if (metric == Metric.Amount) raw * 100 else raw)
                                    .roundToInt()
                        }
                        .toMap(),
                    number("weather_code") < 95 &&
                        (optJSONArray("rain")?.optDouble(i) ?: 0.0) > 0 &&
                        (optJSONArray("snowfall")?.optDouble(i) ?: 0.0) > 0,
                )
            }
        }
    private val issuedDays =
        root.getJSONObject("daily").run {
            val first =
                if (
                    optJSONArray("time")?.optString(0)?.let {
                        it < updated.toLocalDate().toString()
                    } == true && getJSONArray("sunrise").length() > 10
                )
                    1
                else 0
            List(if (norway) getJSONArray("time").length() else 10) { index ->
                val i = first + index
                fun number(key: String) = getJSONArray(key).optDouble(i, 0.0).roundToInt()
                fun time(key: String) =
                    if (getJSONArray(key).isNull(i))
                        updated.toLocalDate().plusDays(index.toLong()).atStartOfDay()
                    else LocalDateTime.parse(getJSONArray(key).getString(i))
                Day(
                    number("temperature_2m_min"),
                    number("temperature_2m_max"),
                    number("weather_code"),
                    if (norway) -1 else number("precipitation_probability_max"),
                    time("sunrise"),
                    time("sunset"),
                    if (norway) -1 else number("uv_index_max"),
                )
            }
        }
    val days =
        issuedDays
            .dropWhile { it.rise.toLocalDate() < displayTime.toLocalDate() }
            .ifEmpty { issuedDays }
    val upcoming =
        hours.dropWhile { it.time < displayTime.withMinute(0).withSecond(0).withNano(0) }.take(24)
    private val hourIndex =
        hours.indexOfFirst { it.time == displayTime.withMinute(0).withSecond(0).withNano(0) }
    val projected = hourIndex >= 0 && displayTime >= updated.plusMinutes(30)

    init {
        if (projected) {
            val hourly = root.getJSONObject("hourly")
            for (key in current.keys().asSequence().toList()) {
                if (key == "time" || key == "is_day") continue
                val value = hourly.optJSONArray(key)?.optDouble(hourIndex) ?: continue
                if (value.isFinite()) current.put(key, value)
            }
        }
    }

    val temp = value("temperature_2m")
    val code = value("weather_code")
    val mixed = code < 95 && current.optDouble("rain") > 0 && current.optDouble("snowfall") > 0
    val iconCode = if (mixed) 67 else code
    val daylight =
        if (instant == null) value("is_day") == 1
        else {
            val today = days.first()
            when {
                today.rise.toLocalDate() == displayTime.toLocalDate() && today.rise < today.set ->
                    displayTime >= today.rise && displayTime < today.set
                hourIndex >= 0 -> hours[hourIndex].day
                place != null ->
                    org.shredzone.commons.suncalc.SunPosition.compute()
                        .on(instant.atZone(zone))
                        .at(place.lat, place.lon)
                        .execute()
                        .altitude >= 0
                else -> value("is_day") == 1
            }
        }

    fun nextSolarChange(after: Instant): Instant? =
        days
            .asSequence()
            .filter { it.rise < it.set }
            .flatMap { sequenceOf(it.rise, it.set) }
            .map { it.atZone(zone).toInstant() }
            .firstOrNull { it > after }

    fun tempSpan(low: Int, high: Int): Pair<Float, Float> {
        val min = days.minOf { it.low }
        val range = (days.maxOf { it.high } - min).coerceAtLeast(1)
        return (low - min).toFloat() / range to (high - min).toFloat() / range
    }
}

fun fetch(url: String): String = requestText(url, true)

private fun requestText(url: String, allowCache: Boolean): String =
    URL(url)
        .openConnection()
        .apply {
            if (!allowCache) {
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            connectTimeout = 5000
            readTimeout = 7000
        }
        .weatherStream()
        .bufferedReader()
        .use { it.readText() }

suspend fun Context.search(query: String) =
    withContext(Dispatchers.IO) {
        val name = URLEncoder.encode(query, "UTF-8")
        val list =
            JSONObject(
                    fetchDetail(
                        "https://geocoding-api.open-meteo.com/v1/search?name=$name&language=$weatherLanguage&count=12",
                        HOUR_MS,
                    )
                )
                .optJSONArray("results") ?: JSONArray()
        List(list.length()) { i ->
            list.getJSONObject(i).run {
                val city = City(getString("name"), getDouble("latitude"), getDouble("longitude"))
                val country = optString("country_code")
                rememberRegion(city, country, optString("admin1"), city.name)
                val zone = optString("timezone")
                if (zone in ZoneId.getAvailableZoneIds())
                    store().edit().putString("zone:" + city.key, zone).apply()
                city to
                    listOf(optString("admin1"), optString("country"))
                        .filter(String::isNotBlank)
                        .joinToString(" · ")
            }
        }
    }

internal fun ForecastSnapshot.parse(place: City): Forecast? {
    val now = Instant.now()
    val forecast = runCatching { Forecast(raw, now, place, airRaw) }.getOrNull() ?: return null
    if (forecast.air != null || legacyAir == null) return forecast
    val recovered = updatedAir(null, legacyAir, forecast.chinaAir()) ?: return forecast
    return Forecast(raw, now, place, recovered)
}

fun Context.cache(place: City) = snapshot(place)?.parse(place)

private val requests = ForecastRequests()

internal fun Context.demandForecast(place: City): ForecastResult {
    resolveFixedRegion(place)
    val snapshot = snapshot(place)
    val cached = snapshot?.parse(place) ?: return readForecast(place, ForecastTrigger.Open)
    if (cached.air == null) {
        val reason = when {
            cached.airRaw == null -> "missing"
            parseAir(cached.airRaw) == null -> "invalid JSON"
            else -> "incomplete measurements"
        }
        android.util.Log.i("WeatherRefresh", "Air cache: $reason")
    }
    val last = store().getLong("forecast.last:" + place.key, 0)
    if ((snapshot.point == place.key && cached.age() < 60) ||
        System.currentTimeMillis() - last < HOUR_MS
    )
        return ForecastResult(cached, false)
    return readForecast(place, ForecastTrigger.Scheduled)
}

internal fun Context.readForecast(place: City, trigger: ForecastTrigger): ForecastResult {
    val cached = cache(place)
    return forecastForTrigger(trigger, cached) {
        requests.load(place.key) {
            if (!reserveForecast(place, trigger, cached != null))
                throw java.io.IOException("Forecast deferred")
            android.util.Log.i("WeatherRefresh", "Requesting city forecast: $trigger")
            val national = runCatching { officialForecast(place) }.getOrNull()
            val source =
                if (store().getString("country:" + place.key, null) == "NO") {
                    try {
                        norwayForecast(place, cached)
                    } catch (failure: java.io.IOException) {
                        downloadForecast(place)
                    }
                } else
                    try {
                        downloadForecast(place)
                    } catch (failure: java.io.IOException) {
                        android.util.Log.w(
                            "WeatherRefresh",
                            "Open-Meteo unavailable: ${failure.javaClass.simpleName}",
                        )
                        norwayForecast(place, cached)
                    } catch (failure: org.json.JSONException) {
                        norwayForecast(place, cached)
                    }
            val now = Instant.now()
            val root = source.root
            if (national != null) {
                runCatching {
                        mergeOfficial(root, national, now.atZone(source.zone).toLocalDate())
                    }
                    .onFailure {
                        android.util.Log.w(
                            "WeatherRefresh",
                            "Invalid official fields: ${it.javaClass.simpleName}",
                        )
                    }
            }
            val raw = root.toString()
            // Let a new page render weather immediately while its first AQI is in flight.
            if (cached == null && !source.norway) saveForecast(place, raw, null)
            val freshAir = if (source.norway) null else downloadAir(place)
            val air = updatedAir(freshAir, cached?.airRaw, source.chinaAir())
            if (freshAir != null && airReading(freshAir, source.chinaAir()) == null)
                android.util.Log.w("WeatherRefresh", "Air response: incomplete measurements")
            val parsed = Forecast(raw, now, place, air)
            saveForecast(place, raw, air)
            android.util.Log.i(
                "WeatherRefresh",
                "Received forecast: official=${root.has("official")}, supplement=${if(source.norway) "MET Norway" else "Open-Meteo"}",
            )
            parsed
        }
    }
}

private fun Context.downloadForecast(place: City): Forecast {
    val raw =
        requestText(
            "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}&timezone=auto&forecast_days=10&past_days=1&minutely_15=precipitation&forecast_minutely_15=9&past_minutely_15=1" +
                "&current=temperature_2m,weather_code,is_day,cloud_cover,rain,snowfall,relative_humidity_2m,apparent_temperature,wind_speed_10m,wind_direction_10m,pressure_msl,precipitation,visibility,wind_gusts_10m,dew_point_2m" +
                "&hourly=weather_code,is_day,cloud_cover,rain,snowfall,${Metric.entries.joinToString(","){it.key}}" +
                "&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,sunrise,sunset,uv_index_max",
            allowCache = false,
        )
    return Forecast(raw, null, place)
}

private fun downloadAir(place: City): JSONObject? =
    try {
        val air = fetch(
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${place.lat}&longitude=${place.lon}&current=$AIR_FIELDS"
        )
        JSONObject(air).getJSONObject("current")
    } catch (failure: java.io.IOException) {
        android.util.Log.w("WeatherRefresh", "Air unavailable: ${failure.javaClass.simpleName}")
        null
    } catch (failure: org.json.JSONException) {
        android.util.Log.w("WeatherRefresh", "Invalid air response")
        null
    }
