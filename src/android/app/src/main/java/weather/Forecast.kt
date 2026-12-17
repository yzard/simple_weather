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
    if (code == 2 && current.optInt("cloud_cover", 0) >= MOSTLY_CLOUDY_COVER) "大部多云"
    else condition(code)

internal const val MOSTLY_CLOUDY_COVER = 65

fun condition(code: Int) =
    when (code) {
        0 -> "晴"
        1 -> "大部晴朗"
        2 -> "局部多云"
        3 -> "阴"
        45,
        48 -> "有雾"
        in 51..57 -> "毛毛雨"
        61,
        80 -> "小雨"
        63,
        81 -> "中雨"
        65,
        82 -> "大雨"
        66,
        67 -> "冻雨"
        in 71..77,
        85,
        86 -> "降雪"
        in 95..99 -> "雷暴"
        else -> "未知"
    }

enum class Metric(val title: String, val key: String, val unit: String) {
    Temp("气温", "temperature_2m", "°"),
    Rain("降水概率", "precipitation_probability", "%"),
    Wind("风速", "wind_speed_10m", "km/h"),
    Direction("风向", "wind_direction_10m", "°方位"),
    Gust("阵风", "wind_gusts_10m", "km/h"),
    Amount("降水量", "precipitation", "mm"),
    Humidity("湿度", "relative_humidity_2m", "%"),
    Dew("露点", "dew_point_2m", "°"),
    Feels("体感温度", "apparent_temperature", "°"),
    Uv("紫外线", "uv_index", ""),
    Pressure("气压", "pressure_msl", "hPa"),
    Visibility("能见度", "visibility", "km"),
}

data class Hour(
    val time: LocalDateTime,
    val temp: Int,
    val code: Int,
    val day: Boolean,
    val rain: Int,
    val metrics: Map<Metric, Int>,
)

data class Day(
    val low: Int,
    val high: Int,
    val code: Int,
    val rain: Int,
    val rise: LocalDateTime,
    val set: LocalDateTime,
    val uv: Int,
)

class Forecast(raw: String, instant: Instant?, place: City?) {
    constructor(raw: String) : this(raw, null, null)

    val root = JSONObject(raw)
    val current = root.getJSONObject("current")

    fun value(field: String) = current.getDouble(field).roundToInt()

    val zone = ZoneId.of(root.getString("timezone"))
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
                    number("precipitation_probability"),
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
            List(10) { index ->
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
                    number("precipitation_probability_max"),
                    time("sunrise"),
                    time("sunset"),
                    number("uv_index_max"),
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
        .getInputStream()
        .bufferedReader()
        .use { it.readText() }

suspend fun search(query: String) =
    withContext(Dispatchers.IO) {
        val name = URLEncoder.encode(query, "UTF-8")
        val list =
            JSONObject(
                    fetch(
                        "https://geocoding-api.open-meteo.com/v1/search?name=$name&language=zh&count=12"
                    )
                )
                .optJSONArray("results") ?: JSONArray()
        List(list.length()) { i ->
            list.getJSONObject(i).run {
                City(getString("name"), getDouble("latitude"), getDouble("longitude")) to
                    listOf(optString("admin1"), optString("country"))
                        .filter(String::isNotBlank)
                        .joinToString(" · ")
            }
        }
    }

fun Context.cache(place: City) =
    store().getString(place.key, null)?.let {
        runCatching { Forecast(it, Instant.now(), place) }.getOrNull()
    }

private val requests = ForecastRequests()

fun Context.refresh(place: City): Forecast =
    requests.load(place.key) {
        android.util.Log.i("WeatherRefresh", "Requesting current forecast")
        downloadForecast(place).also {
            android.util.Log.i("WeatherRefresh", "Received current forecast")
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
    return Forecast(raw, Instant.now(), place).also {
        store().edit().putString(place.key, raw).apply()
    }
}
