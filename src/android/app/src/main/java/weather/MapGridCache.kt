package weather.sky

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException

internal data class MapGrid(val rows: JSONArray, val ageHours: Int)

private val gridLocks = Array(16) { Any() }

// The query identifies all sample coordinates, zoom and fields. Use the same key for
// wind, precipitation and temperature, and a second key for the two pollution layers.
internal fun mapGrid(
    cache: File,
    query: String,
    air: Boolean,
    online: Boolean,
    now: Long,
    download: (String) -> String,
): MapGrid? {
    val digest = MessageDigest.getInstance("SHA-256").digest(query.toByteArray())
    val key = digest.joinToString("") { "%02x".format(it) }
    val directory = File(cache, "weather-grids")
    val file = File(directory, key)
    return synchronized(gridLocks[digest.first().toInt() and 15]) {
        // A parallel request can finish after the caller captured its timestamp.
        val saved = file.lastModified()
        val elapsed = (now - saved).coerceAtLeast(0)
        val age = if (air) elapsed / HOUR_MS else now / HOUR_MS - saved / HOUR_MS
        val cached =
            if (file.isFile && elapsed < 3 * HOUR_MS && saved <= now + 60_000) {
                try {
                    MapGrid(parseGrid(file.readText(), air), age.coerceAtLeast(0).toInt())
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    file.delete()
                    null
                }
            } else null
        if (cached?.ageHours == 0 || !online) return@synchronized cached
        val text: String
        val rows: JSONArray
        try {
            text = download(query)
            rows = parseGrid(text, air)
        } catch (failure: IOException) {
            return@synchronized cached ?: throw failure
        } catch (failure: JSONException) {
            return@synchronized cached ?: throw failure
        }
        try {
            directory.mkdirs()
            val pending = File.createTempFile("grid", ".tmp", directory)
            try {
                pending.writeText(text)
                pending.setLastModified(now)
                Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                pending.delete()
            }
            directory.listFiles()?.filter { it.name.length == 64 }
                ?.sortedByDescending { it.lastModified() }?.drop(32)?.forEach { it.delete() }
        } catch (error: IOException) {
            android.util.Log.w("WeatherMap", "Grid cache unavailable: ${error.javaClass.simpleName}")
        }
        MapGrid(rows, 0)
    }
}

private fun parseGrid(text: String, air: Boolean): JSONArray {
    val rows = JSONArray(text)
    if (rows.length() != side * side) throw JSONException("Incomplete map grid")
    for (index in 0 until rows.length()) {
        val point = rows.getJSONObject(index)
        if (air) point.getJSONObject("current")
        else {
            val hourly = point.getJSONObject("hourly")
            for (name in listOf("temperature_2m", "wind_speed_10m", "wind_direction_10m", "precipitation")) {
                if (hourly.getJSONArray(name).length() < 28) throw JSONException("Incomplete hourly grid")
            }
        }
    }
    return rows
}
