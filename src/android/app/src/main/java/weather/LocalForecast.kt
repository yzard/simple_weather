package weather.sky

import android.content.Context
import android.content.SharedPreferences
import android.location.Geocoder
import java.io.IOException
import org.json.JSONArray

internal const val LOCAL_FORECAST = "forecast.local:"
private const val PENDING = LOCAL_FORECAST + "unresolved"
private const val RECENT = "forecast.areas"
internal const val CITY_FORECAST = "forecast.city:"
internal const val DISTRICT_AREA = "district.area"

internal data class District(val name: String, val area: String?)

internal fun areaKey(vararg parts: String?): String? {
    if (parts.any { it.isNullOrBlank() }) return null
    return JSONArray(parts.map { it.orEmpty().trim().lowercase() }).toString()
}

// Android sometimes returns a municipality in adminArea with no locality.
internal fun districtKey(country: String?, province: String?, city: String?, district: String?): String? {
    val locality = city?.takeIf { it.isNotBlank() } ?: province?.takeIf {
        country.equals("CN", ignoreCase = true) &&
            it.lowercase().replace(" ", "").removeSuffix("shi").removeSuffix("市") in
                setOf("北京", "上海", "天津", "重庆", "beijing", "shanghai", "tianjin", "chongqing")
    }
    return areaKey(country, province, locality, district)
}

internal fun City.fixedSlot(read: (String) -> String?): String? {
    val area = when (this) {
        shanghai -> areaKey("CN", "上海", name)
        City("北京", 39.9, 116.4) -> areaKey("CN", "北京", name)
        City("深圳", 22.54, 114.06) -> areaKey("CN", "广东", name)
        else -> areaKey(read("country:$key"), read("province:$key"), read("locality:$key") ?: name)
    }
    return area?.let { CITY_FORECAST + it }
}

internal fun Context.rememberRegion(
    place: City,
    country: String?,
    province: String?,
    locality: String?,
) {
    val edit = store().edit()
    if (country?.length == 2) edit.putString("country:" + place.key, country)
    if (!province.isNullOrBlank()) edit.putString("province:" + place.key, province)
    if (!locality.isNullOrBlank()) edit.putString("locality:" + place.key, locality)
    edit.apply()
}

// Old exports contain only a name and a point. Resolve them off the UI thread
// once, retaining their exact observation while address lookup is unavailable.
internal fun Context.resolveFixedRegion(place: City) {
    if (place.local) return
    val prefs = store()
    val attempt = "region.attempt:" + place.key
    val now = System.currentTimeMillis()
    synchronized(prefs) {
        if (place.fixedSlot { prefs.getString(it, null) } != null ||
            now - prefs.getLong(attempt, 0) < 24 * HOUR_MS ||
            !Geocoder.isPresent()
        ) return
        prefs.edit().putLong(attempt, now).apply()
    }
    try {
        reserveRequest(Provider.Geocoder, 1, false)
        val address = Geocoder(this).getFromLocation(place.lat, place.lon, 1)?.firstOrNull() ?: return
        rememberRegion(place, address.countryCode, address.adminArea, address.locality)
    } catch (_: IOException) {
        android.util.Log.i("WeatherRefresh", "Saved city address unavailable")
    } catch (_: IllegalArgumentException) {
        android.util.Log.w("WeatherRefresh", "Invalid saved city coordinates")
    }
}

internal data class ForecastSnapshot(
    val point: String,
    val raw: String,
    val airRaw: String?,
    val legacyAir: String?,
)

// Coordinates describe where a forecast came from. Only a complete address can share
// a forecast between fixes. An unresolved fix never borrows another area's weather.
internal fun City.forecastSnapshot(read: (String) -> String?): ForecastSnapshot? {
    fun regional(point: String, slot: String, weather: String): ForecastSnapshot {
        val air = read("air:$slot")
        val legacy = read("air:$point")
        return ForecastSnapshot(point, weather, air ?: legacy, if (air != null) legacy else null)
    }
    if (local) {
        val area = if (read("district.key") == key) read(DISTRICT_AREA) else null
        val slot = if (area == null) PENDING else LOCAL_FORECAST + area
        val point = read("origin:$slot")
        if (point != null && (area != null || point == key)) {
            read(slot)?.let { return regional(point, slot, it) }
        }
    } else {
        fixedSlot(read)?.let { slot ->
            read(slot)?.let { return regional(key, slot, it) }
        }
    }
    // Unresolved places and forecasts saved by releases before 1.12.7.
    return read(key)?.let { ForecastSnapshot(key, it, read("air:$key"), null) }
}

internal fun Context.snapshot(place: City): ForecastSnapshot? {
    val prefs = store()
    return synchronized(prefs) { place.forecastSnapshot { prefs.getString(it, null) } }
}

private fun SharedPreferences.Editor.putLocalForecast(
    prefs: SharedPreferences,
    area: String?,
    point: String,
    raw: String,
    air: String?,
) {
    val slot = if (area == null) PENDING else LOCAL_FORECAST + area
    putString(slot, raw).putString("origin:$slot", point).putString("air:$slot", air)
    if (area == null) return
    val recent = prefs.getString(RECENT, "").orEmpty().lines().filter { it.isNotEmpty() && it != slot }
    for (expired in recent.drop(5)) remove(expired).remove("origin:$expired").remove("air:$expired")
    putString(RECENT, (listOf(slot) + recent.take(5)).joinToString("\n"))
}

internal fun SharedPreferences.Editor.putDistrict(
    prefs: SharedPreferences,
    place: City,
    district: District,
    shared: Boolean,
) {
    putString("district.key", place.key)
        .putString("district.name", district.name)
        .putString("district.locale", weatherLanguage)
        .putString(DISTRICT_AREA, district.area)
    if (district.area == null) return
    if (prefs.getString(DISTRICT_AREA, null) == district.area &&
        prefs.getString("district.key", null) == place.key
    ) return
    // Promote a pending or legacy observation only after geocoding its own fix.
    val pending = prefs.getString("origin:$PENDING", null) == place.key
    val old = if (pending) PENDING else place.key
    val raw = prefs.getString(old, null) ?: return
    if (!prefs.contains(LOCAL_FORECAST + district.area) || pending)
        putLocalForecast(prefs, district.area, place.key, raw, prefs.getString("air:$old", null))
    if (pending) remove(PENDING).remove("origin:$PENDING").remove("air:$PENDING")
    if (!shared) remove(place.key)
}

internal fun Context.saveForecast(place: City, raw: String, air: String?) {
    val prefs = store()
    synchronized(prefs) {
        val pages = saved()
        val edit = prefs.edit()
        // A widget or a fixed city may have started the shared request before a move.
        if (pages.any { it.local && it.key == place.key }) {
            val area = prefs.getString(DISTRICT_AREA, null).takeIf {
                prefs.getString("district.key", null) == place.key
            }
            edit.putLocalForecast(prefs, area, place.key, raw, air)
        }
        val fixed = (pages + place).filter { !it.local && it.key == place.key }.distinct()
        edit.remove(place.key).remove("air:" + place.key)
        for (city in fixed) {
            val slot = city.fixedSlot { prefs.getString(it, null) } ?: city.key
            edit.putString(slot, raw).putString("air:$slot", air)
        }
        edit.apply()
    }
}
