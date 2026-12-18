package weather.sky

import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

// Only query the NWS point service near its areas of responsibility. The
// service itself determines which alerts intersect the exact point.
internal fun nwsCandidate(city: City): Boolean =
    with(city) {
        (lat in 24.0..49.5 && lon in -125.0..-66.0) ||
            (lat in 51.0..72.0 && (lon in -180.0..-130.0 || lon in 172.0..180.0)) ||
            (lat in 18.8..22.4 && lon in -160.5..-154.5) ||
            (lat in 17.5..18.6 && lon in -67.5..-64.4) ||
            (lat in 13.0..20.7 && lon in 144.5..146.2) ||
            (lat in -14.6..-14.0 && lon in -171.0..-169.3)
    }

internal fun nwsBulletin(body: JSONObject, now: Instant): Bulletin {
    val features = body.getJSONArray("features")
    val signals = mutableListOf<Signal>()
    var partial = body.optJSONObject("pagination")?.has("next") == true
    for (i in 0 until features.length()) {
        val feature = features.getJSONObject(i)
        val fields = feature.getJSONObject("properties")
        if (
            fields.optString("status") != "Actual" ||
                fields.optString("messageType") !in setOf("Alert", "Update")
        )
            continue
        val expires = OffsetDateTime.parse(fields.getString("expires")).toInstant()
        if (expires <= now) continue
        val id = fields.getString("id")
        val event = fields.getString("event")
        if (id.isBlank() || event.isBlank()) {
            partial = true
            continue
        }
        signals.add(
            Signal(
                fields.getString("sender") + ":" + id,
                fields.optString("headline", "").takeUnless { it.isBlank() || it == "null" }
                    ?: event,
                event,
                listOf("description", "instruction")
                    .filterNot { fields.isNull(it) }
                    .map { fields.getString(it) }
                    .joinToString("\n\n"),
                fields.optString("areaDesc"),
                fields.optString("senderName", "NWS"),
                listOf("Unknown", "Minor", "Moderate", "Severe", "Extreme")
                    .indexOf(fields.optString("severity"))
                    .coerceAtLeast(0),
                OffsetDateTime.parse(fields.getString("sent")).toInstant(),
                expires,
                "https://api.weather.gov/alerts/" + java.net.URLEncoder.encode(id, "UTF-8"),
                feature.optJSONObject("geometry") ?: JSONObject(),
                observationEnd(now, expires, fields.getString("sent")) {
                    if (fields.isNull(it)) "" else fields.getString(it)
                },
            )
        )
    }
    return Bulletin(signals, partial)
}

private fun nws(place: City): Bulletin {
    val point = String.format(Locale.US, "%.4f,%.4f", place.lat, place.lon)
    val connection =
        URL("https://api.weather.gov/alerts/active?point=$point").openConnection()
            as HttpURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.setRequestProperty(
            "User-Agent",
            "SimpleWeather/1.9.2 https://github.com/yzard/simple_weather",
        )
        return nwsBulletin(
            JSONObject(connection.weatherStream().bufferedReader().use { it.readText() }),
            Instant.now(),
        )
    } finally {
        connection.disconnect()
    }
}

internal fun mergeBulletins(reports: List<Bulletin?>): Bulletin {
    val signals =
        reports
            .filterNotNull()
            .flatMap { it.signals }
            .distinctBy { it.id }
            .sortedByDescending { it.level }
    return Bulletin(signals, reports.any { it == null || it.incomplete })
}

private suspend fun android.content.Context.bulletin(place: City): Bulletin =
    withContext(Dispatchers.IO) {
        val country = store().getString("country:" + place.key, null)
        if (
            !nwsCandidate(place) ||
                country != null && country !in setOf("US", "AS", "GU", "PR", "MP", "VI")
        )
            return@withContext worldBulletin(place)
        val global = async { runCatching { worldBulletin(place) }.getOrNull() }
        val local = runCatching { nws(place) }.getOrNull()
        ensureActive()
        mergeBulletins(listOf(global.await(), local))
    }

internal fun Bulletin.snapshot(now: Instant): String {
    val rows = org.json.JSONArray()
    for (signal in signals) {
        rows.put(
            JSONObject()
                .put("id", signal.id)
                .put("title", signal.title)
                .put("event", signal.event)
                .put("body", signal.body)
                .put("area", signal.area)
                .put("issuer", signal.issuer)
                .put("level", signal.level)
                .put("sent", signal.sent.toString())
                .put("expires", signal.expires?.toString())
                .put("link", signal.link)
                .put("geometry", signal.geometry)
                .put("observedUntil", signal.observedUntil?.toString())
        )
    }
    return JSONObject()
        .put("time", now.epochSecond)
        .put("incomplete", incomplete)
        .put("signals", rows)
        .toString()
}

internal fun cachedBulletin(raw: String, now: Instant): Bulletin? {
    val data = JSONObject(raw)
    val age = now.epochSecond - data.getLong("time")
    if (age !in 0..3600) return null
    val rows = data.getJSONArray("signals")
    val signals =
        (0 until rows.length()).mapNotNull { i ->
            val item = rows.getJSONObject(i)
            val expires =
                item.optString("expires").takeIf { it.isNotEmpty() }?.let { Instant.parse(it) }
            if (expires != null && expires <= now) return@mapNotNull null
            Signal(
                item.getString("id"),
                item.getString("title"),
                item.getString("event"),
                item.getString("body"),
                item.getString("area"),
                item.getString("issuer"),
                item.getInt("level"),
                Instant.parse(item.getString("sent")),
                expires,
                item.getString("link"),
                item.getJSONObject("geometry"),
                item.optString("observedUntil").takeIf { it.isNotEmpty() }?.let(Instant::parse),
            )
        }
    return Bulletin(signals, data.getBoolean("incomplete") || age > 900)
}

private fun android.content.Context.warningFile(place: City) =
    android.util.AtomicFile(java.io.File(cacheDir, "cap-${place.key}.json"))

internal suspend fun android.content.Context.updatedBulletin(place: City): Bulletin =
    withContext(Dispatchers.IO) {
        val result = bulletin(place)
        val bytes = result.snapshot(Instant.now()).toByteArray()
        synchronized(warningLock) {
            val file = warningFile(place)
            try {
                val output = file.startWrite()
                try {
                    output.write(bytes)
                    file.finishWrite(output)
                } catch (error: java.io.IOException) {
                    file.failWrite(output)
                    throw error
                }
                store().edit().putLong("bulletin:" + place.key, System.currentTimeMillis()).apply()
            } catch (error: java.io.IOException) {
                android.util.Log.w("WeatherRefresh", "Warning cache unavailable")
            }
        }
        result
    }

private val warningLock = Any()
private val demandLocks = Array(16) { Mutex() }

internal fun needsBulletin(cached: Bulletin?, lastAttempt: Long, now: Long): Boolean =
    cached?.incomplete != false && (lastAttempt == 0L || now - lastAttempt !in 0 until 60_000L)

// Direct subscription events still bypass the page cache, but always use the
// provider limiter. A failed page request must not erase a valid earlier signal.
internal suspend fun android.content.Context.demandBulletin(place: City): Bulletin? =
    withContext(Dispatchers.IO) {
        demandLocks[place.key.hashCode() and 15].withLock {
            val saved = storedBulletin(place)
            val now = System.currentTimeMillis()
            val attempt = "bulletin.attempt:" + place.key
            if (!needsBulletin(saved, store().getLong(attempt, 0), now)) return@withLock saved
            store().edit().putLong(attempt, now).apply()
            try {
                updatedBulletin(place)
            } catch (error: java.io.IOException) {
                android.util.Log.w("WeatherRefresh", "Bulletin deferred: ${error.javaClass.simpleName}")
                saved
            } catch (_: org.json.JSONException) {
                android.util.Log.w("WeatherRefresh", "Malformed bulletin")
                saved
            }
        }
    }

internal suspend fun android.content.Context.storedBulletin(place: City): Bulletin? =
    withContext(Dispatchers.IO) {
        runCatching {
                cachedBulletin(
                    String(synchronized(warningLock) { warningFile(place).readFully() }),
                    Instant.now(),
                )
            }
            .getOrNull()
    }
