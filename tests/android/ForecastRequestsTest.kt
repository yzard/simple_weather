package weather.sky

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ForecastRequestsTest {
    private val forecast = Forecast(File("../../../tests/android/shanghai.json").readText())

    @Test
    fun openingCachedWeatherNeverFetchesEvenWhenStale() {
        for (last in listOf(null, 0L, 1L)) {
            assertFalse(allowedForecast(ForecastTrigger.Open, true, 48 * HOUR_MS, last, 0))
        }
        assertTrue(allowedForecast(ForecastTrigger.Open, false, 0, null, 0))
        assertFalse(allowedForecast(ForecastTrigger.Open, false, HOUR_MS - 1, 0, 1))
    }

    @Test
    fun firstOpenLoadsImmediatelyAndSubsequentOpensOnlyReadCache() {
        var requests = 0
        val first = forecastForTrigger(ForecastTrigger.Open, null) {
            requests++
            forecast
        }
        assertSame(forecast, first.forecast)
        assertFalse(first.offline)
        val reopened = forecastForTrigger(ForecastTrigger.Open, first.forecast) {
            requests++
            throw IOException("unreachable")
        }
        assertEquals(first, reopened)
        assertEquals(1, requests)
        val offline = forecastForTrigger(ForecastTrigger.Open, null) { throw IOException("offline") }
        assertNull(offline.forecast)
        assertTrue(offline.offline)
    }

    @Test
    fun persistedAttemptsExpireIndividuallyAndIncludeFailures() {
        val now = 25 * HOUR_MS
        val restored = recentAttempts("${HOUR_MS},${HOUR_MS+1},${now-1}", now)
        assertEquals(listOf(HOUR_MS + 1, now - 1), restored)
        assertFalse(allowedForecast(ForecastTrigger.Scheduled, true, now, now - HOUR_MS + 1, 2))
        assertTrue(allowedForecast(ForecastTrigger.Scheduled, true, now, now - HOUR_MS, 95))
        assertFalse(allowedForecast(ForecastTrigger.Scheduled, true, now, now - 60_000, 2))
        for (trigger in ForecastTrigger.entries) assertFalse(
            allowedForecast(trigger, false, now, null, 96)
        )
    }

    @Test
    fun wakeRechecksExpiredWidgetsWithoutBypassingFailedAttempts() {
        assertTrue(widgetNeedsForecast(true, 60, HOUR_MS))
        assertFalse(widgetNeedsForecast(false, 60, HOUR_MS))
        assertFalse(widgetNeedsForecast(true, 59, HOUR_MS))
        assertFalse(widgetNeedsForecast(true, 90, HOUR_MS - 1))
        assertFalse(widgetNeedsForecast(true, null, 1))
        assertTrue(widgetNeedsForecast(false, null, HOUR_MS))
    }

    @Test
    fun everyProviderHasABurstLimit() {
        for (provider in Provider.entries) {
            val window = provider.windows.first()
            assertTrue(delayForUsage(listOf(Usage(0, window.maximum)), provider.windows, 1, 1) > 0)
        }
    }

    @Test
    fun failedRequestFallsBackWithoutPoisoningLaterWork() {
        val requests = ForecastRequests()
        val failed =
            forecastForTrigger(ForecastTrigger.Scheduled, forecast) {
                requests.load(shanghai.key) { throw IOException("offline") }
            }
        assertTrue(failed.offline)
        assertSame(forecast, failed.forecast)
        assertSame(forecast, requests.load(shanghai.key) { forecast })
    }
}
