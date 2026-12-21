package weather.sky

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class MoonlightTest {
    @Test
    fun sameInstantHasDifferentLocalOrientations() {
        val time = ZonedDateTime.parse("2026-12-17T01:45Z")
        val tokyo = moonView(time, City("东京", 35.68, 139.7))
        val boston = moonView(time, City("波士顿", 42.36, -71.06))
        assertEquals(tokyo.moon.lit, boston.moon.lit, .00001)
        assertEquals(.48, tokyo.moon.lit, .005)
        assertEquals(-30.5, tokyo.lightAngle, 1.0)
        assertEquals(62.5, boston.lightAngle, 1.0)
    }

    @Test
    fun quarterNameFollowsTheLocalCalendarDay() {
        val now = ZonedDateTime.parse("2026-12-17T01:45Z")
        val tokyo = moonAt(now.withZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo")))
        val newYork = moonAt(now.withZoneSameInstant(java.time.ZoneId.of("America/New_York")))
        assertEquals(2, tokyo.phase)
        assertEquals(1, newYork.phase)
        assertEquals(tokyo.lit, newYork.lit, .000001)
        assertEquals(3, moonAt(now.plusDays(2)).phase)
    }

    @Test
    fun softShadowPreservesTextureAndPhase() {
        fun light(lit: Double) = LunarLight(MoonView(Moon(2, lit, true), 0.0, 0.0, 45.0))
        fun alpha(x: Float) = light(.5).shade(x, 0f, .99f, .45f, 0f) ushr 24
        assertTrue(alpha(-.2f) < alpha(0f))
        assertTrue(alpha(0f) < alpha(.2f))
        assertEquals(1f, light(1.0).incidence(0f, 0f, 1f), .001f)
        assertEquals(-1f, light(0.0).incidence(0f, 0f, 1f), .001f)
    }
}
