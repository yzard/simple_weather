package weather.sky

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class RecordingLayoutTest {
    private val data = Forecast(File("../../../tests/android/shanghai.json").readText())

    @Test
    fun solarEventsAreInsertedWithoutRemovingForecasts() {
        val slots = forecastSlots(data)
        assertEquals(data.upcoming, slots.filter { it.solar == null }.map { it.hour })
        assertEquals(listOf(data.days[1].rise, data.days[1].set), slots.mapNotNull { it.solar })
        assertTrue(
            slots.map { it.solar ?: it.hour.time }.zipWithNext().all { it.first < it.second }
        )
    }

    @Test
    fun headerTracksPullAndStopsAtCompactPosition() {
        assertEquals(19f, headerDrift(-103f), 1f)
        assertEquals(-25f, headerDrift(190f), .01f)
        assertEquals(-25f, headerDrift(1230f), .01f)
        assertEquals(0f, headerCollapse(40f, false, false), .01f)
        assertEquals(1f, headerCollapse(92f, false, false), .01f)
    }

    @Test
    fun precipitationUsesHundredthsAndLeavesMissingAmountsUnknown() {
        val hour = data.upcoming.first()
        val wet = hour.copy(metrics = mapOf(Metric.Amount to 125))
        assertEquals(2.5, dayAmount(listOf(wet, wet))!!, .001)
        assertNull(dayAmount(listOf(wet, hour.copy(metrics = emptyMap()))))
    }

    @Test
    fun referenceWidthFitsSevenColumns() {
        val layout = HourStripLayout(351, 51f, 26)
        assertEquals(7, layout.count)
        assertEquals(350, layout.viewportPx)
    }

    @Test
    fun compactHeaderClearsTheFirstCardEvenOnShortFeeds() {
        assertEquals(0f, headerCollapse(-20f, true, false), .01f)
        assertEquals(1f, headerCollapse(46f, true, false), .01f)
        assertEquals(1f, headerCollapse(46f, true, true), .01f)
        assertEquals(1f, headerCollapse(80f, false, true), .01f)
    }

    @Test
    fun temperatureDetailsClearBeforeTheFirstCardArrives() {
        for (height in listOf(235, 295, 360)) {
            val space = firstCardSpace(height.dp, 165.dp, 117.dp)
            assertTrue(165.dp + space >= height.dp + 30.dp)
        }
        assertEquals(1f, detailOpacity(-30f), 0f)
        assertEquals(0f, detailOpacity(30f), 0f)
        assertEquals(0f, headerCollapse(30f, false, true), 0f)
    }
}
