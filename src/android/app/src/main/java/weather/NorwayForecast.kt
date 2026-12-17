package weather.sky

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.time.*
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// MET Norway Locationforecast compact, CC BY 4.0. Coordinates are deliberately
// rounded. A device-wide budget and the provider's Expires header limit retries.
internal fun Context.norwayForecast(city: City, previous: Forecast?): Forecast {
    val prefs = store()
    val key = "met.expires:" + city.key
    if (previous?.norway == true && prefs.getLong(key, 0) > System.currentTimeMillis())
        return prefs.getString(city.key, null)?.let { Forecast(it) } ?: previous
    val point = String.format(Locale.US, "lat=%.3f&lon=%.3f", city.lat, city.lon)
    val connection =
        URL("https://api.met.no/weatherapi/locationforecast/2.0/compact?$point").openConnection()
            as HttpURLConnection
    try {
        connection.setRequestProperty(
            "User-Agent",
            "SimpleWeather/1.9.2 https://github.com/yzard/simple_weather",
        )
        connection.connectTimeout = 5000
        connection.readTimeout = 8000
        val body = connection.weatherStream().bufferedReader().use { it.readText() }
        val zone =
            previous?.zone
                ?: when {
                    city.local -> ZoneId.systemDefault()
                    city == shanghai ||
                        city == City("北京", 39.9, 116.4) ||
                        city == City("深圳", 22.54, 114.06) -> ZoneId.of("Asia/Shanghai")
                    else -> ZoneId.of(prefs.getString("zone:" + city.key, "UTC") ?: "UTC")
                }
        val now = Instant.now()
        val raw = normalizeNorway(JSONObject(body), city, zone, now).toString()
        val result = Forecast(raw, now, city)
        prefs.edit().putLong(key, connection.expiration).apply()
        return result
    } finally {
        connection.disconnect()
    }
}

internal fun norwayCode(symbol: String): Int =
    when {
        "thunder" in symbol -> 95
        "snow" in symbol -> if ("heavy" in symbol) 75 else if ("light" in symbol) 71 else 73
        "sleet" in symbol -> 67
        "rain" in symbol -> if ("heavy" in symbol) 65 else if ("light" in symbol) 61 else 63
        "fog" in symbol -> 45
        "partlycloudy" in symbol -> 2
        "cloudy" in symbol -> 3
        "fair" in symbol -> 1
        "clearsky" in symbol -> 0
        else -> throw IllegalArgumentException("Unknown MET symbol $symbol")
    }

private fun JSONObject.addSample(key: String, value: Any) {
    val array = optJSONArray(key) ?: JSONArray().also { put(key, it) }
    array.put(value)
}

internal fun normalizeNorway(
    source: JSONObject,
    city: City,
    zone: ZoneId,
    now: Instant,
): JSONObject {
    val series = source.getJSONObject("properties").getJSONArray("timeseries")
    val hourly = JSONObject()
    val daily = JSONObject()
    val byDate = linkedMapOf<LocalDate, MutableList<JSONObject>>()
    var current: JSONObject? = null
    val today = now.atZone(zone).toLocalDate()
    for (i in 0 until series.length()) {
        val entry = series.getJSONObject(i)
        val time = Instant.parse(entry.getString("time"))
        val local = time.atZone(zone).toLocalDateTime()
        val values = entry.getJSONObject("data")
        val hour = values.optJSONObject("next_1_hours")
        val period = hour ?: values.optJSONObject("next_6_hours") ?: continue
        val details = values.getJSONObject("instant").getJSONObject("details")
        val symbol = period.getJSONObject("summary").getString("symbol_code")
        val row =
            JSONObject()
                .put("time", local.toString())
                .put("temperature_2m", details.getDouble("air_temperature"))
                .put("weather_code", norwayCode(symbol))
                .put(
                    "is_day",
                    if (symbol.endsWith("_night") || symbol.endsWith("_polartwilight")) 0 else 1,
                )
                .put("relative_humidity_2m", details.getDouble("relative_humidity"))
                .put("cloud_cover", details.getDouble("cloud_area_fraction"))
                .put("wind_speed_10m", details.getDouble("wind_speed") * 3.6)
                .put("wind_direction_10m", details.getDouble("wind_from_direction"))
                .put("pressure_msl", details.getDouble("air_pressure_at_sea_level"))
        if (hour != null) {
            row.put(
                "precipitation",
                hour.getJSONObject("details").getDouble("precipitation_amount"),
            )
            if (time <= now && now < time.plusSeconds(3600)) current = row
            for (key in row.keys()) hourly.addSample(key, row.get(key))
        }
        if (local.toLocalDate() >= today)
            byDate.getOrPut(local.toLocalDate()) { mutableListOf() }.add(row)
    }
    require(byDate.keys.firstOrNull() == today)
    for ((date, rows) in byDate.entries.take(10)) {
        val sun = solarDay(city, date.atStartOfDay(zone))
        val noon =
            rows.minBy { kotlin.math.abs(LocalDateTime.parse(it.getString("time")).hour - 12) }
        daily.addSample("time", date.toString())
        daily.addSample("sunrise", sun.rise?.toLocalDateTime()?.toString() ?: JSONObject.NULL)
        daily.addSample("sunset", sun.set?.toLocalDateTime()?.toString() ?: JSONObject.NULL)
        daily.addSample("temperature_2m_min", rows.minOf { it.getDouble("temperature_2m") })
        daily.addSample("temperature_2m_max", rows.maxOf { it.getDouble("temperature_2m") })
        daily.addSample("weather_code", noon.getInt("weather_code"))
    }
    return JSONObject()
        .put("source", "met.no")
        .put("timezone", zone.id)
        .put("current", requireNotNull(current))
        .put("hourly", hourly)
        .put("daily", daily)
}
