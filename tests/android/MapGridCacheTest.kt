package weather.sky

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MapGridCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 10_000 * HOUR_MS
    private val air = List(81) { """{"current":{"us_aqi":22}}""" }.joinToString(",", "[", "]")

    @Test
    fun previewDoesNotRequestAndConcurrentViewsShareOnlyIdenticalQueries() = runBlocking {
        val cache = folder.root
        val requests = AtomicInteger()
        val download: (String) -> String = { requests.incrementAndGet(); air }
        assertNull(mapGrid(cache, "air-a", true, false, now, download))
        List(6) {
            async(Dispatchers.IO) { mapGrid(cache, "air-a", true, true, now, download) }
        }.awaitAll().forEach { assertEquals(81, it!!.rows.length()) }
        assertEquals(1, requests.get())
        assertNotNull(mapGrid(cache, "air-a", true, false, now, download))
        mapGrid(cache, "air-zoom", true, true, now, download)
        mapGrid(cache, "air-pan", true, true, now, download)
        assertEquals(3, requests.get())
    }

    @Test
    fun staleFallbackExpiresAndNeverReplacesGoodGridWithAnError() {
        val cache = folder.root
        mapGrid(cache, "air", true, true, now) { air }
        val stale = mapGrid(cache, "air", true, true, now + HOUR_MS) { throw ForecastLimited(60000) }
        assertEquals(1, stale!!.ageHours)
        assertEquals(2, mapGrid(cache, "air", true, true, now + 2 * HOUR_MS) { "[]" }!!.ageHours)
        assertThrows(ForecastLimited::class.java) {
            mapGrid(cache, "air", true, true, now + 3 * HOUR_MS) { throw ForecastLimited(60000) }
        }
        assertThrows(JSONException::class.java) { mapGrid(cache, "weather", false, true, now) { air } }
    }

    @Test
    fun forecastGridTracksUtcHourAndKeepsEnoughHoursForWindPlayback() {
        val hours = (0..27).joinToString(",", "[", "]")
        val fields = listOf("temperature_2m", "wind_speed_10m", "wind_direction_10m", "precipitation")
        val hourly = fields.joinToString(",") { "\"$it\":$hours" }
        val json = List(81) { """{"hourly":{$hourly}}""" }.joinToString(",", "[", "]")
        mapGrid(folder.root, "forecast", false, true, now - 1000) { json }
        val grid = mapGrid(folder.root, "forecast", false, false, now) { error("preview") }!!
        assertEquals(1, grid.ageHours)
        assertEquals(25, grid.rows.getJSONObject(0).getJSONObject("hourly")
            .getJSONArray("wind_speed_10m").getInt(grid.ageHours + 24))
    }
}
