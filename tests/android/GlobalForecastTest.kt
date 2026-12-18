package weather.sky

import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GlobalForecastTest {
    private val now = Instant.parse("2026-12-17T07:27:00Z")

    @Test
    fun norwayConvertsUnitsAndDoesNotInventRainProbabilities() {
        val response =
            JSONObject(
                """{"properties":{"timeseries":[
        {"time":"2026-12-17T07:00:00Z","data":{
        "instant":{"details":{"air_temperature":4,"relative_humidity":65,"cloud_area_fraction":75,
        "wind_speed":5,"wind_from_direction":180,"air_pressure_at_sea_level":1015}},
        "next_1_hours":{"summary":{"symbol_code":"rainshowers_day"},"details":{"precipitation_amount":1.2}}}}
        ]}}"""
            )
        val raw = normalizeNorway(response, shanghai, ZoneId.of("Asia/Shanghai"), now)
        val forecast = Forecast(raw.toString(), now, shanghai)
        assertTrue(forecast.norway)
        assertEquals(15, forecast.updated.hour)
        assertEquals(18, forecast.value("wind_speed_10m"))
        assertEquals(120, forecast.hours.single().metrics[Metric.Amount])
        assertEquals(-1, forecast.days.single().rain)
        assertFalse(forecast.feelsDifferent())
        assertEquals(95, norwayCode("heavyrainandthunder"))
        assertEquals(71, norwayCode("lightsnowshowers_night"))
        assertThrows(IllegalArgumentException::class.java) {
            normalizeNorway(response, shanghai, ZoneOffset.UTC, now.plusSeconds(7200))
        }
    }

    @Test
    fun nationalStationsAreSortedAndExpiredForecastsExcluded() {
        val directory =
            JSONObject(
                """{"member":{"lang":"en","1":{"orgName":"agency","city":[
        {"forecast":"Y","cityId":2,"cityName":"far","cityLatitude":40,"cityLongitude":116},
        {"forecast":"Y","cityId":1,"cityName":"near","cityLatitude":31.23,"cityLongitude":121.47}]}}}"""
            )
        assertEquals(1, nearestStations(directory, shanghai).single().id)
        val city =
            JSONObject(
                """{"forecast":{"forecastDay":[{"forecastDate":"2026-12-16"},
        {"forecastDate":"2026-12-17","weather":"Clear","maxTemp":"5","minTemp":""}]}}"""
            )
        assertTrue(
            nationalDays(city, LocalDate.parse("2026-12-17"), false).single().contains("— – 5°")
        )
    }

    @Test
    fun officialAlertFallbackPreservesPartialResultsAndDropsDuplicateExpiredAndTestWarnings() {
        val item =
            JSONObject(
                """{"properties":{"id":"example","sender":"w-nws","status":"Actual","messageType":"Alert",
        "sent":"2026-12-17T06:00:00Z","expires":"2026-12-17T08:00:00Z","event":"Storm","severity":"Severe"}}"""
            )
        val body = JSONObject().put("features", org.json.JSONArray().put(item))
        val parsed = nwsBulletin(body, now)
        assertEquals(3, parsed.signals.single().level)
        assertTrue(nwsCandidate(City("New York", 40.71, -74.01)))
        assertFalse(nwsCandidate(shanghai))
        assertTrue(mergeBulletins(listOf(parsed, null)).incomplete)
        assertEquals(1, mergeBulletins(listOf(parsed, parsed)).signals.size)
        assertTrue(nwsBulletin(body, now.plusSeconds(3600)).signals.isEmpty())
        val fields = item.getJSONObject("properties")
        fun observed(event: String): SkyScene? {
            fields.put("event", event).put("certainty", "Observed")
            return nwsBulletin(body, now).signals.single().observedScene(now)
        }
        assertEquals(SkyScene.Hurricane, observed("Hurricane Warning"))
        assertEquals(SkyScene.TropicalStorm, observed("Tropical Storm Warning"))
        assertEquals(SkyScene.BlowingDust, observed("Dust Storm Warning"))
        assertNull(observed("Hurricane Watch"))
        assertNull(observed("Hurricane Force Wind Warning"))
        fields.put("ends", now.toString())
        assertNull(observed("Hurricane Warning"))
        fields.put("status", "Test")
        assertTrue(nwsBulletin(body, now).signals.isEmpty())
    }
}
