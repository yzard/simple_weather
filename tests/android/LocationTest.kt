package weather.sky

import org.junit.Assert.*
import org.junit.Test

class LocationTest {
    @Test
    fun localStaysFirst() {
        val home = City(LOCAL, 31.23, 121.47)
        val away = City(LOCAL, 39.9, 116.4)
        val fixed = City("北京", 39.9, 116.4)
        assertEquals(listOf(home, shanghai, fixed), orderedPages(listOf(shanghai, home, fixed)))
        assertEquals(
            listOf(away, fixed, shanghai),
            orderedPages(listOf(fixed, home, shanghai, away)),
        )
        assertEquals(listOf(shanghai, fixed), orderedPages(listOf(shanghai, fixed)))
        assertTrue(moved(home, away, false))
        assertFalse(moved(home, home.copy(lat = 31.231), false))
        assertTrue(moved(null, home, false))
    }

    @Test
    fun preciseFixesCanReplaceNearbyApproximatePositions() {
        val home = City(LOCAL, 31.23, 121.47)
        assertTrue(moved(home, home.copy(lat = 31.231), true))
        assertFalse(moved(home, home.copy(lat = 31.2301), true))
        assertEquals("fused", locationProviders(LocationAccess.Precise).first())
        assertTrue("gps" in locationProviders(LocationAccess.Precise))
        assertFalse("gps" in locationProviders(LocationAccess.Approximate))
        assertTrue(locationProviders(LocationAccess.None).isEmpty())
    }

    @Test
    fun onlyLocalPageUsesArrowEvenWhenCoordinatesMatch() {
        val local = City(LOCAL, shanghai.lat, shanghai.lon)
        assertEquals(listOf(true, false), orderedPages(listOf(shanghai, local)).map { it.local })
        assertFalse(orderedPages(listOf(shanghai)).first().local)
    }

    @Test
    fun wideWidgetKeepsProportions() {
        for ((w, h) in listOf(320 to 100, 490 to 140, 338 to 158, 300 to 180)) {
            val (x, y) = widgetDimensions(".Medium", w, h)
            assertEquals(w.toFloat() / h, x / y, .001f)
            assertTrue(x >= 225 && y < 230)
        }
    }
}
