package weather.sky

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ForecastRequestsTest {
    private val forecast = Forecast(File("../../../tests/android/shanghai.json").readText())

    @Test
    fun consecutiveWakesAndResumeEachFetchEvenWhenObservationTimeIsIdentical() {
        val requests = ForecastRequests()
        var calls = 0
        repeat(3) {
            val result =
                networkFirst(
                    {
                        requests.load(shanghai.key) {
                            calls++
                            forecast
                        }
                    },
                    { error("Unexpected cache read") },
                )
            assertSame(forecast, result.forecast)
            assertFalse(result.offline)
        }
        assertEquals(3, calls)
    }

    @Test
    fun failedRequestFallsBackAndNextWakeRetries() {
        val requests = ForecastRequests()
        val failed =
            networkFirst(
                { requests.load(shanghai.key) { throw IOException("offline") } },
                { forecast },
            )
        assertTrue(failed.offline)
        assertSame(forecast, failed.forecast)
        assertSame(forecast, requests.load(shanghai.key) { forecast })
    }
}
