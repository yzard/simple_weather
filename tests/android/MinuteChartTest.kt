package weather.sky

import org.junit.Assert.*
import org.junit.Test

class MinuteChartTest {
    @Test
    fun singleMinuteShowersStayInTheirOriginalSlots() {
        val levels = minuteLevels(List(60) { if (it == 7 || it == 59) .1 else .099 })
        assertEquals(60, levels.size)
        assertEquals(listOf(7, 59), levels.indices.filter { levels[it] > 0f })
        assertEquals(.1f / 1.22f, levels[7], .00001f)
    }

    @Test
    fun intenseRainKeepsHeadroomAndLightRainHasAMinimumHeight() {
        val levels = minuteLevels(listOf(20.0, 10.0, .1) + List(57) { 0.0 })
        assertEquals(1f / 1.22f, levels[0], .00001f)
        assertEquals(levels[0] / 2, levels[1], .00001f)
        assertEquals(.065f, levels[2], .00001f)
        assertEquals(0f, levels[3], 0f)
    }

    @Test
    fun compactLabelsAreASubsetOfTheWideAxis() {
        val labels = (0 until 60 step 10).map(::minuteLabel)
        assertEquals(listOf("现在", "10分", "20分", "30分", "40分", "50分"), labels)
        assertEquals(
            labels.filterIndexed { index, _ -> index % 2 == 0 },
            (0 until 60 step 20).map(::minuteLabel),
        )
    }
}
