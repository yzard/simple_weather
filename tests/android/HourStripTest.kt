package weather.sky

import org.junit.Assert.*
import org.junit.Test

class HourStripTest {
    @Test
    fun selectorTracksRoundedCellWidthsIncludingFoldDensity() {
        for (cellPixels in listOf(37, 74, 97, 111)) {
            for (mode in ForecastMode.entries) {
                assertEquals(mode.ordinal * cellPixels, modeOffset(mode.ordinal.toFloat(), cellPixels))
            }
        }
        assertEquals(146, modeOffset(1.5f, 97))
    }

    @Test
    fun pinnedSelectorReusesOnlyTheSameSymbolAtTheSameDensity() {
        val original = SymbolKey(2, true, 53)
        assertEquals(59, original.side)
        val icons = mapOf(original to "selector")
        assertEquals("selector", icons[SymbolKey(2, true, 53)])
        assertNull(icons[SymbolKey(3, true, 53)])
        assertNull(icons[SymbolKey(2, false, 53)])
        assertNull(icons[SymbolKey(2, true, 60)])
    }

    @Test
    fun narrowAndWideCardsShowOnlyWholeHours() {
        for ((width, expected) in listOf(300 to 5, 349 to 6, 405 to 7, 710 to 12)) {
            val layout = HourStripLayout(width, 59f, 24)
            assertEquals(expected, layout.count)
            assertEquals(0, layout.viewportPx % layout.columnPx)
            val left = (width - layout.viewportPx) / 2
            val right = width - left - expected * layout.columnPx
            assertTrue(left >= 0 && right in left..left + 1)
        }
    }

    @Test
    fun shortForecastsAndLargerFontsKeepFullColumns() {
        assertEquals(2, HourStripLayout(331, 59f, 2).count)
        assertEquals(4, HourStripLayout(331, 80f, 24).count)
        assertEquals(1, HourStripLayout(95, 118f, 24).count)
    }
}
