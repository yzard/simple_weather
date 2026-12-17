package weather.sky

import org.junit.Assert.*
import org.junit.Test

class WeatherVideoTest {
    @Test
    fun weatherSelectsDistinctLocalClips() {
        assertEquals(37, SkyScene.entries.size)
        val clips = SkyScene.entries.flatMap { listOf(it.resource(true), it.resource(false)) }
        assertEquals(25, clips.toSet().size)
        assertEquals(R.raw.sky_overcast, SkyScene.Cloudy.resource(true))
        assertEquals(R.raw.sky_nightcloud, SkyScene.MostlyCloudy.resource(false))
        assertNotEquals(SkyScene.Clear.resource(true), SkyScene.Clear.resource(false))
        assertNotEquals(SkyScene.LightRain.clip, SkyScene.Thunderstorms.clip)
        assertNotNull(SkyScene.HeavyRain.splash)
        assertNull(SkyScene.Snow.splash)
    }

    @Test
    fun forecastSelectsRainMixedSnowAndStorms() {
        val raw =
            org.json.JSONObject(java.io.File("../../../tests/android/shanghai.json").readText())
        val current = raw.getJSONObject("current")
        fun select(code: Int): SkyScene {
            current.put("weather_code", code)
            return Forecast(raw.toString()).scene()
        }
        assertEquals(SkyScene.LightRain, select(61))
        assertEquals(SkyScene.StrongStorms, select(99))
        current.put("wind_speed_10m", 55)
        assertEquals(SkyScene.Blizzard, select(75))
        current.put("rain", .2).put("snowfall", .1)
        assertEquals(SkyScene.WintryMix, select(73))
    }

    @Test
    fun cropFillsOuterAndInnerScreensWithoutStretching() {
        for ((w, h) in
            listOf(1248 to 1972, 2448 to 1848, 1848 to 2448, 1080 to 2400, 1972 to 1248)) {
            val (x, y) = skyScale(w, h, 2160, 3840)
            assertTrue(x >= 1f && y >= 1f)
            assertEquals(.5625f, w * x / (h * y), .001f)
        }
    }
}
