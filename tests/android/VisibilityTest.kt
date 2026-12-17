package weather.sky

import org.junit.Assert.*
import org.junit.Test

class VisibilityTest {
    @Test
    fun dryAndUnavailable() {
        for (code in listOf(0, 1, 2, 3, 45, 48)) {
            assertFalse(showRainForecast(code, null))
            assertFalse(showRainForecast(code, Outlook(0, List(60) { 0.09 }, false)))
        }
    }

    @Test
    fun wetNowOrLater() {
        for (code in listOf(51, 61, 71, 80, 95, 99)) {
            assertTrue(showRainForecast(code, null))
            assertTrue(showRainForecast(code, Outlook(0, List(60) { 0.0 }, false)))
        }
        for (minute in listOf(0, 30, 59)) assertTrue(
            showRainForecast(0, Outlook(0, List(60) { if (it == minute) .1 else 0.0 }, true))
        )
    }

    @Test
    fun snowAndSnowShowersUseTheSameCardAsRain() {
        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            assertTrue(showRainForecast(code, null))
            assertTrue(showRainForecast(code, Outlook(0, List(60) { 0.0 }, false)))
        }
        // The precipitation field includes the water equivalent of snow.
        val forecast =
            modelOutlook(
                """{"minutely_15":{"time":[0,900,1800,2700,3600,4500],"precipitation":[0,0,0.1,0,0,0],"snowfall":[0,0,0.07,0,0,0]}}""",
                600,
            )
        assertTrue(showRainForecast(3, forecast))
        assertEquals("约 5 分钟后开始降水", transition(false, forecast))
        assertFalse(showRainForecast(3, Outlook(0, List(60) { 0.0 }, false)))
    }

    @Test
    fun pollutionThreshold() {
        assertFalse(showAirQuality(100))
        assertTrue(showAirQuality(101))
    }
}
