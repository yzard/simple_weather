package weather.sky

import java.io.File
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DaylightRefreshTest {
    private val cached = File("../../../tests/android/shanghai.json").readText()

    private fun at(time: String) = Forecast(cached, Instant.parse(time), shanghai)

    @Test
    fun lastNightsOfflineForecastRollsIntoTodayInTheCityTimeZone() {
        val morning = at("2026-12-17T02:02:00Z")
        assertTrue(morning.projected)
        assertTrue(morning.daylight)
        assertEquals(17, morning.days.first().rise.dayOfMonth)
        assertEquals(10, morning.upcoming.first().time.hour)
        assertEquals(11, widgetHours(morning).first().time.hour)
        assertEquals(morning.upcoming.first().temp, morning.temp)
        assertEquals(morning.upcoming.first().code, morning.code)
        assertEquals(16, morning.updated.dayOfMonth)
        assertEquals(19, morning.updated.hour)
    }

    @Test
    fun solarTransitionsDoNotWaitForANewObservation() {
        val before = Instant.parse("2026-12-16T22:45:59Z")
        assertFalse(at(before.toString()).daylight)
        val sunrise = at(before.toString()).nextSolarChange(before)!!
        assertEquals(Instant.parse("2026-12-16T22:46:00Z"), sunrise)
        val dawn = at(sunrise.toString())
        assertTrue(dawn.daylight)
        val sunset = dawn.nextSolarChange(sunrise)!!
        assertEquals(Instant.parse("2026-12-17T08:53:00Z"), sunset)
        assertFalse(at(sunset.toString()).daylight)
        assertTrue(at(sunset.minusSeconds(1).toString()).daylight)
    }

    @Test
    fun eveningOverridesStillFreshDaytimeFlag() {
        val raw = JSONObject(cached)
        raw.getJSONObject("current").put("time", "2026-12-16T16:45").put("is_day", 1)
        val evening = Forecast(raw.toString(), Instant.parse("2026-12-16T08:54:00Z"), shanghai)
        assertFalse(evening.daylight)
        assertFalse(evening.projected)
    }

    @Test
    fun expiredForecastStillComputesLightFromLocation() {
        assertTrue(at("2027-01-01T04:00:00Z").daylight)
        assertFalse(at("2027-01-01T16:00:00Z").daylight)
    }
}
