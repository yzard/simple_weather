package weather.sky

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test
    fun switchesForecastWidgetsAndNotificationsWithoutChangingSavedPlaces() {
        val previous = Locale.getDefault()
        val local = City(LOCAL, 1.0, 2.0)
        val serialized = local.toString()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("Cloudy", condition(3))
            assertEquals("Shanghai", widgetHeader(shanghai, null, null))
            assertEquals("My Location", local.displayName)
            assertEquals("Wind", Layer.Wind.title)
            assertEquals("Now", minuteLabel(0))
            assertEquals(
                "Precipitation has started",
                transition(false, Outlook(0, List(60) { 1.0 }, true)),
            )
            assertEquals(serialized, local.toString())
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals("风", Layer.Wind.title)
            assertEquals("阴", condition(3))
            assertEquals(LOCAL, city(serialized).displayName)
            assertEquals("上海", shanghai.displayName)
        } finally {
            Locale.setDefault(previous)
        }
    }
}
