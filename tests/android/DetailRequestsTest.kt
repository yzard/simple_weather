package weather.sky

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class DetailRequestsTest {
    @Test
    fun warningsOnlyRefreshOnCacheMissOrIncompleteResultAfterCooldown() {
        val complete = Bulletin(emptyList(), false)
        assertFalse(needsBulletin(complete, 0, 100_000))
        assertTrue(needsBulletin(null, 0, 100_000))
        assertFalse(needsBulletin(null, 40_001, 100_000))
        assertTrue(needsBulletin(complete.copy(incomplete = true), 40_000, 100_000))
    }

    @Test
    fun minuteRequestNeedsRainOrSnowNowOrInTheNextHour() {
        fun hour(code: Int) = Hour(LocalDateTime.MIN, 1, code, false, 0, emptyMap(), false)
        assertTrue(needsMinuteForecast(82, emptyList()))
        assertTrue(needsMinuteForecast(3, listOf(hour(3), hour(75))))
        assertTrue(needsMinuteForecast(3, listOf(hour(2).copy(metrics = mapOf(Metric.Amount to 1)))))
        assertFalse(needsMinuteForecast(0, listOf(hour(0), hour(3), hour(95))))
    }

    @Test
    fun invalidOrExpiredResultsDoNotDisplaceFreshDetails() {
        val requests = DetailRequests()
        var count = 0
        val fetch: (String) -> String = { count++; "{}" }
        requests.read("one", 1, 100, fetch)
        requests.read("one", 100, 100, fetch)
        assertEquals(1, count)
        requests.read("one", 101, 100, fetch)
        requests.read("two", 102, 100) { """{"error":true}""" }
        requests.read("two", 103, 100, fetch)
        assertEquals(3, count)
    }
}
