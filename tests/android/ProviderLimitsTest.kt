package weather.sky

import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderLimitsTest {
    @Test
    fun chargesLocationsFieldsAndLongDateRanges() {
        assertEquals(
            81,
            weatherUnits("latitude=" + List(81) { "0" }.joinToString(",") + "&current=temperature"),
        )
        assertEquals(2, weatherUnits("hourly=" + List(15) { "value" }.joinToString(",")))
        assertEquals(261, weatherUnits("start_date=1991-01-01&end_date=2000-12-31"))
        assertEquals(Provider.OpenMeteo, providerFor("air-quality-api.open-meteo.com"))
        assertEquals(Provider.Radar, providerFor("tilecache.rainviewer.com"))
        assertEquals(Provider.VectorTiles, providerFor("tiles.openfreemap.org"))
        assertEquals(Provider.RasterTiles, providerFor("tile.openstreetmap.org"))
    }

    @Test
    fun enforcesEveryRollingWindowAndAllowsExactBoundary() {
        val now = 25 * HOUR_MS
        for (provider in Provider.entries) {
            for (rule in provider.windows) {
                val full = listOf(Usage(now - rule.millis + 1, rule.maximum - 1))
                assertEquals(0L, delayForUsage(full, listOf(rule), now, 1))
                assertEquals(1L, delayForUsage(full, listOf(rule), now, 2))
                assertEquals(0L, delayForUsage(full, listOf(rule), now + 1, 2))
            }
        }
        val aggregate = listOf(Usage(now - HOUR_MS + 1234, 4500), Usage(now - 1, 500))
        assertEquals(1234L, delayForUsage(aggregate, Provider.OpenMeteo.windows, now, 1))
    }

    @Test
    fun mergesOnlyPublishedFieldsForMatchingDates() {
        val raw =
            JSONObject(
                """{"daily":{"time":["2026-12-17","2026-12-18"],"temperature_2m_min":[1,2],"temperature_2m_max":[9,10],"weather_code":[2,3]}}"""
            )
        val city =
            JSONObject(
                """{"member":{"orgName":"Agency"},"cityName":"Station","forecast":{"issueDate":"2026-12-17 09:00:00","forecastDay":[{"forecastDate":"2026-12-17","minTemp":"","maxTemp":"12","weather":"Clear"}]}}"""
            )
        mergeOfficial(raw, city, LocalDate.parse("2026-12-17"))
        val daily = raw.getJSONObject("daily")
        assertEquals(1, daily.getJSONArray("temperature_2m_min").getInt(0))
        assertEquals(12, daily.getJSONArray("temperature_2m_max").getInt(0))
        assertEquals(10, daily.getJSONArray("temperature_2m_max").getInt(1))
        assertEquals(0, daily.getJSONArray("weather_code").getInt(0))
        assertEquals(
            "最高、天气",
            raw.getJSONObject("official").getJSONObject("fields").getString("2026-12-17"),
        )
        assertEquals("KR", memberCode("Republic of Korea"))
        assertEquals("JP", memberCode("Japan"))
    }

    @Test
    fun cachedAlertsDoNotSurviveExpiry() {
        val now = Instant.parse("2026-12-17T07:00:00Z")
        val sample =
            Signal(
                "id",
                "Storm",
                "Storm",
                "body",
                "area",
                "agency",
                3,
                now,
                now.plusSeconds(30),
                "https://example.org",
                JSONObject(),
                null,
            )
        val stored = Bulletin(listOf(sample), false).snapshot(now)
        assertEquals(1, cachedBulletin(stored, now)!!.signals.size)
        assertTrue(cachedBulletin(stored, now.plusSeconds(30))!!.signals.isEmpty())
        assertTrue(cachedBulletin(stored, now.plusSeconds(901))!!.incomplete)
        assertNull(cachedBulletin(stored, now.plusSeconds(3601)))
    }
}
