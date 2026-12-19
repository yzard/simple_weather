package weather.sky

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.*
import org.junit.Test

class WeatherVideoTest {
    @Test
    fun winterIconsDistinguishHeavyAndMixedPrecipitation() {
        for (code in listOf(71, 73, 85)) assertEquals(WinterIcon.Flake, winterIcon(code))
        for (code in listOf(75, 86)) assertEquals(WinterIcon.HeavySnow, winterIcon(code))
        for (code in listOf(66, 67, 77)) assertEquals(WinterIcon.Mixed, winterIcon(code))
        assertNull(winterIcon(61))
        val raw = org.json.JSONObject(java.io.File("../../../tests/android/shanghai.json").readText())
        raw.getJSONObject("current").put("rain", .1).put("snowfall", .01).put("weather_code", 73)
        val hourly = raw.getJSONObject("hourly")
        hourly.put("rain", org.json.JSONArray("[0.1,0.1]")).put("snowfall", org.json.JSONArray("[0.01,0.01]"))
        hourly.getJSONArray("weather_code").put(0, 73).put(1, 95)
        val weather = Forecast(raw.toString())
        assertEquals(73, weather.code)
        assertEquals(WinterIcon.Mixed, winterIcon(weather.iconCode))
        assertEquals(WinterIcon.Mixed, winterIcon(weather.hours.first().iconCode))
        assertEquals(95, weather.hours[1].iconCode)
    }

    @Test
    fun snowSwitchFollowsTheForecast() {
        val raw = org.json.JSONObject(java.io.File("../../../tests/android/shanghai.json").readText())
        val current = raw.getJSONObject("current")
        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            current.put("weather_code", code)
            assertTrue(snowSymbol(code))
            assertTrue(Forecast(raw.toString()).snowSoon())
        }
        for (code in listOf(0, 3, 61, 67, 80, 82, 95)) assertFalse(snowSymbol(code))
    }

    @Test
    fun daylightSnowLiftsTheHeaderAndPreservesTheNightPalette() {
        for (scene in listOf(SkyScene.Flurries, SkyScene.Snow, SkyScene.HeavySnow, SkyScene.Blizzard)) {
            assertTrue(daylightSnow(scene, true))
            assertFalse(daylightSnow(scene, false))
        }
        assertFalse(daylightSnow(SkyScene.Cloudy, true))
        assertFalse(daylightSnow(SkyScene.Rain, true))
        val sky = Color(0xff33465c)
        val top = snowSkyTint.first().compositeOver(sky)
        assertTrue(top.blue > top.red && top.green > .6f)
        assertTrue(top.green > snowSkyTint.last().compositeOver(sky).green)
    }

    @Test
    fun combinedSkyTintPreservesNightAndDayCompositing() {
        val shade = Color(0x590e1125)
        for (tint in listOf(Color.Transparent, Color(0xce0b0f1d), Color(0x33ffa43e))) {
            val sky = Color(0xff639dcc)
            skyTint(shade, tint).forEachIndexed { index, color ->
                val actual = color.compositeOver(sky)
                val expected = shade.copy(alpha = shade.alpha + .06f * index)
                    .compositeOver(tint.compositeOver(sky))
                assertEquals(expected.red, actual.red, .008f)
                assertEquals(expected.green, actual.green, .008f)
                assertEquals(expected.blue, actual.blue, .008f)
            }
        }
    }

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
    fun locationCardTracksNightCloudsAndPrecipitation() {
        assertEquals(R.drawable.city_nightcloud, cityTexture(SkyScene.MostlyCloudy, false))
        assertEquals(R.drawable.city_cumulus, cityTexture(SkyScene.MostlyCloudy, true))
        assertEquals(R.drawable.city_stars, cityTexture(SkyScene.Clear, false))
        assertEquals(R.drawable.city_rain, cityTexture(SkyScene.Drizzle, true))
        assertEquals(R.drawable.city_snow, cityTexture(SkyScene.WintryMix, false))
        assertEquals(R.drawable.city_thunder, cityTexture(SkyScene.StrongStorms, false))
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
        assertEquals(SkyScene.StrongStorms, select(97))
        for (code in listOf(96, 99)) {
            assertEquals(SkyScene.Hail, select(code))
            assertEquals(R.raw.sky_hail, select(code).resource(false))
        }
        current.put("wind_speed_10m", 55)
        assertEquals(SkyScene.Blizzard, select(75))
        current.put("cloud_cover", 86)
        assertEquals(SkyScene.Cloudy, select(3))
        current.put("wind_speed_10m", 4).put("time", "2026-12-18T12:00")
        assertEquals(SkyScene.MostlyCloudy, select(2))
        assertNotEquals(select(2).resource(true), select(3).resource(true))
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

    @Test
    fun separateSurfaceCoversWindowAndKeepsTheOriginalAnchor() {
        for ((w, h) in listOf(1248 to 1972, 2448 to 1848, 1080 to 2400, 1972 to 1248)) {
            for (clip in listOf(R.raw.sky_dusk, R.raw.sky_blue, R.raw.sky_overcast)) {
                val sunny = clip == R.raw.sky_blue
                val bounds = skyBounds(w, h, clip, sunny)
                assertTrue(bounds.left <= 0 && bounds.top <= 0)
                assertTrue(bounds.width + bounds.left >= w && bounds.height + bounds.top >= h)
                assertEquals(.5625f, bounds.width.toFloat() / bounds.height, .001f)
                val anchor = if (clip == R.raw.sky_dusk) .54f else .2f
                val zoom = if (sunny) 1.09f else 1f
                assertEquals(
                    h * (anchor * zoom + 1f - zoom),
                    bounds.top + bounds.height * anchor,
                    1f,
                )
            }
        }
        assertEquals(SkyBounds(0, 1200, 0, 0), skyBounds(0, 1200, R.raw.sky_blue, true))
    }
}
