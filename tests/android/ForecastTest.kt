package weather.sky

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ForecastTest {
    private val data = Forecast(File("../../../tests/android/shanghai.json").readText())

    @Test
    fun shanghaiEvening() {
        assertEquals(10, data.days.size)
        assertEquals(24, data.upcoming.size)
        assertEquals(19, data.upcoming.first().time.hour)
        assertEquals(18, data.upcoming.last().time.hour)
        assertFalse(data.daylight)
        assertEquals("阴", condition(data.code))
    }

    @Test
    fun normalizedBars() {
        data.days.forEach {
            val (a, b) = data.tempSpan(it.low, it.high)
            assertTrue(a in 0f..b && b <= 1)
        }
        assertEquals(
            0f to 1f,
            data.tempSpan(data.days.minOf { it.low }, data.days.maxOf { it.high }),
        )
    }

    @Test
    fun units() {
        assertEquals("32°", temperature(0, true))
        assertEquals("-40°", temperature(-40, true))
        assertEquals("18°", temperature(18, false))
    }

    @Test
    fun locationRoundTrip() {
        val place = City("St. John's, NL", 47.56, -52.71)
        assertEquals(place, city(place.toString()))
    }

    @Test
    fun defaultMapPriority() {
        assertEquals(Layer.Rain, preferredLayer(true, 48, 180))
        assertEquals(Layer.Wind, preferredLayer(false, 30, 180))
        assertEquals(Layer.Air, preferredLayer(false, 8, 101))
        assertEquals(Layer.Heat, preferredLayer(false, 8, 95))
    }

    @Test
    fun widgetFamiliesStayDistinctOnFoldables() {
        assertEquals(
            245f / 290,
            widgetDimensions(".Small", 245, 290).let { it.first / it.second },
            .001f,
        )
        assertEquals(
            490f / 290,
            widgetDimensions(".Medium", 490, 290).let { it.first / it.second },
            0.001f,
        )
        assertEquals(
            160f / 370,
            widgetDimensions(".Medium", 160, 370).let { it.first / it.second },
            0.001f,
        )
        assertEquals(
            490f / 544,
            widgetDimensions(".Large", 490, 544).let { it.first / it.second },
            .001f,
        )
    }

    @Test
    fun cachedHourlyFields() {
        assertEquals(240, data.hours.size)
        data.hours.forEach {
            assertEquals(it.temp, it.metrics[Metric.Temp])
            assertEquals(it.rain, it.metrics[Metric.Rain])
        }
    }
}
