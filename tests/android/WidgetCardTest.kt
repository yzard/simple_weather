package weather.sky

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WidgetCardTest {
    @Test
    fun usesNamesOnlyAtMatchingLocation() {
        val local = City(LOCAL, 28.1, 113.2)
        assertEquals("雨花区", widgetHeader(local, local.key, "雨花区"))
        assertEquals("上海", widgetHeader(shanghai, local.key, "雨花区"))
        assertEquals("定位中…", widgetHeader(local, shanghai.key, "黄浦区"))
        assertEquals("定位中…", widgetHeader(local, local.key, LOCAL))
    }

    @Test
    fun sixFutureHoursCrossMidnight() {
        val data = Forecast(File("../../../tests/android/shanghai.json").readText())
        assertEquals(listOf(20, 21, 22, 23, 0, 1), widgetHours(data).map { it.time.hour })
    }

    @Test
    fun largeRowsKeepEvenGaps() {
        for (height in listOf(255f, 338f, 445f)) {
            val centers = dayCenters(height)
            assertEquals(5, centers.size)
            assertTrue(centers.first() > height * .46f)
            assertTrue(centers.last() < height * .95f)
            centers.zipWithNext().forEach { (a, b) -> assertEquals(height * .102f, b - a, .001f) }
        }
    }
}
