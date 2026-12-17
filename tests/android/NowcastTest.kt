package weather.sky

import org.junit.Assert.*
import org.junit.Test

class NowcastTest {
    @Test
    fun motionAndDryFallback() {
        val a = IntArray(512 * 512)
        val b = a.copyOf()
        assertNull(displacement(a, b))
        for (y in 208..287) for (x in 211..279) {
            a[y * 512 + x] = (x * y) % 41 + 15
            b[(y - 3) * 512 + x + 6] = a[y * 512 + x]
        }
        assertEquals(6 to -3, displacement(a, b))
        assertEquals(1.5f, Drift(6, -3, 600, 1000).scale(1300, 10), .01f)
    }

    @Test
    fun startEnd() {
        val start = Outlook(0, List(60) { if (it < 7) 0.0 else .2 }, true)
        val end = Outlook(0, start.rates.reversed(), true)
        assertEquals("约 7 分钟后开始降水", transition(false, start))
        assertEquals("降水已开始", transition(false, end))
        assertEquals("降水已结束", transition(true, start))
        assertNull(transition(true, end))
        assertEquals(
            "约 6 分钟后降水结束",
            transition(true, Outlook(0, List(60) { if (it < 6) .3 else 0.0 }, true)),
        )
        assertNull(transition(false, Outlook(0, List(60) { if (it == 4) .3 else 0.0 }, true)))
    }

    @Test
    fun modelBins() {
        val raw =
            """{"minutely_15":{"time":[0,900,1800,2700,3600,4500],"precipitation":[0,0,0.5,0.25,0,0]}}"""
        val o = modelOutlook(raw, 600)
        assertFalse(o.radar)
        assertEquals(5, o.change)
        assertEquals(2.0, o.rates[5], .001)
        assertEquals(1.0, o.rates[20], .001)
        assertEquals(60, o.rates.size)
    }

    @Test
    fun conversions() {
        units[Metric.Wind] = 1
        assertEquals("10 m/s", measure(Metric.Gust, 36))
        units[Metric.Amount] = 1
        assertEquals("1 in", measure(Metric.Amount, 25.4))
        units.clear()
    }

    @Test
    fun northCrossing() {
        assertEquals(
            listOf(350, 359, 366, 359, 352),
            unwrapDirections(listOf(350, 359, 6, 359, 352)),
        )
    }

    @Test
    fun polarDayNight() {
        val place = City("Longyearbyen", 78.22, 15.65)
        assertEquals(
            "极昼",
            solarLabel(
                place,
                java.time.ZonedDateTime.parse("2026-06-21T00:00:00+02:00[Europe/Oslo]"),
            ),
        )
        assertEquals(
            "极夜",
            solarLabel(
                place,
                java.time.ZonedDateTime.parse("2026-12-21T00:00:00+01:00[Europe/Oslo]"),
            ),
        )
    }

    @Test
    fun syncValidation() {
        assertEquals(listOf(shanghai), readPlaces("$shanghai\n$shanghai".reader()))
        assertTrue(runCatching { readPlaces(City("X", 91.0, 0.0).toString().reader()) }.isFailure)
        assertTrue(
            runCatching { readPlaces(City("我的位置", 31.0, 121.0).toString().reader()) }.isFailure
        )
    }

    @Test
    fun exactCoordinates() {
        assertEquals(-33.87, coordinates("-33.87，151.21")!!.lat, .001)
        assertNull(coordinates("0,1,2"))
        assertNull(coordinates("NaN,3"))
        assertNull(coordinates("Xiamen"))
    }
}
