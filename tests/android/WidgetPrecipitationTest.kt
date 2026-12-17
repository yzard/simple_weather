package weather.sky

import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WidgetPrecipitationTest {
    private val start = Instant.parse("2026-12-16T15:55:00Z").epochSecond
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun rainStartsAcrossMidnightAndTotalsOnlyTheNextHour() {
        val forecast = Outlook(start, List(60) { if (it < 10) 0.0 else 1.2 }, true)
        val card = requireNotNull(widgetPrecipitation(forecast, zone, false, 0))
        assertEquals("00:05 起有降水", card.summary)
        assertEquals("1.0 mm", card.amount)
        assertEquals("0.039 in", widgetPrecipitation(forecast, zone, true, 0)?.amount)
    }

    @Test
    fun snowEndingAndReturnToDryLayout() {
        val snow = Outlook(start, List(60) { if (it < 15) 2.0 else 0.0 }, false)
        assertEquals("00:10 左右停", widgetPrecipitation(snow, zone, false, 71)?.summary)
        val dry = Outlook(start, List(60) { 0.0 }, false)
        assertNull(widgetPrecipitation(dry, zone, false, 3))
        assertEquals("预计降水减弱", widgetPrecipitation(dry, zone, false, 61)?.summary)
        assertNull(widgetPrecipitation(snow.copy(rates = listOf(Double.NaN)), zone, false, 0))
    }

    @Test
    fun modelUsesLocalBinEndsAndRejectsExpiredOrMissingValues() {
        val block =
            JSONObject(
                """{"time":["2026-12-17T00:00","2026-12-17T00:15","2026-12-17T00:30","2026-12-17T00:45","2026-12-17T01:00"],"precipitation":[0,0.5,0,0,0]}"""
            )
        val forecast = requireNotNull(widgetModel(block, zone, start))
        assertEquals(5, forecast.change)
        assertEquals("0.5 mm", widgetPrecipitation(forecast, zone, false, 0)?.amount)
        assertNull(widgetModel(block, zone, start + 3600))
        block.getJSONArray("precipitation").put(1, JSONObject.NULL)
        assertNull(widgetModel(block, zone, start))
    }

    @Test
    fun thundercloudsDifferFromRainDayAndNight() {
        for (day in listOf(false, true)) assertFalse(
            palette(95, day).contentEquals(palette(65, day))
        )
        assertFalse(palette(95, true).contentEquals(palette(95, false)))
    }
}
