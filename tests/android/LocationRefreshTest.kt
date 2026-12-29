package weather.sky

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LocationRefreshTest {
    private val forecast = Forecast(File("../../../tests/android/shanghai.json").readText())
    private val second = City("杭州", 30.27, 120.15)

    @Test
    fun fastLocationPublishesWhileFirstIsBlockedAndDuplicateCoordinatesOnlyLoadOnce() =
        runBlocking {
            val started = CountDownLatch(2)
            val release = CountDownLatch(1)
            val calls = AtomicInteger()
            val published = mutableListOf<String>()
            val caller = Thread.currentThread()
            loadLocations(
                listOf(shanghai, second, second.copy(name = "我的位置")),
                { city ->
                    calls.incrementAndGet()
                    started.countDown()
                    assertTrue(started.await(5, TimeUnit.SECONDS))
                    if (city == shanghai) assertTrue(release.await(5, TimeUnit.SECONDS))
                    forecast
                },
            ) { key, _ ->
                assertSame(caller, Thread.currentThread())
                published.add(key)
                release.countDown()
            }
            assertEquals(2, calls.get())
            assertEquals(listOf(second.key, shanghai.key), published)
        }

    @Test
    fun missingCacheEntryDoesNotBlockOtherRows() = runBlocking {
        val published = mutableSetOf<String>()
        loadLocations(
            listOf(shanghai, second, City("北京", 39.9, 116.4)),
            { city -> if (city == shanghai) null else forecast },
        ) { key, result ->
            if (result != null) published.add(key)
        }
        assertEquals(setOf(second.key, "39.9,116.4"), published)
    }

    @Test
    fun firstFrameAndUnsettledPagesUseOnlyTheirOwnCacheUntilRefreshFinishes() {
        val updates = mutableMapOf<String, Forecast>()
        val missing = City("北京", 39.9, 116.4)
        val cached = Forecast(File("../../../tests/android/shanghai.json").readText())
        val reads = mutableListOf<String>()
        val display = DisplayForecasts(listOf(shanghai, second, missing), updates) {
            reads.add(it.key)
            if (it == second) cached else null
        }
        assertTrue(reads.isEmpty())
        assertSame(cached, display[second.key])
        assertSame(cached, display[second.key])
        assertEquals(listOf(second.key), reads)
        assertNull(display[missing.key])
        updates.showCached(second.key, null)
        assertSame(cached, display[second.key])
        updates[second.key] = forecast
        updates.showCached(second.key, cached)
        assertSame(forecast, display[second.key])
        updates[missing.key] = forecast
        assertSame(forecast, display[missing.key])
    }

    @Test
    fun movingToNewCoordinatesDoesNotReuseAnUnrelatedLocalForecast() {
        val previous = shanghai.copy(name = LOCAL)
        val next = second.copy(name = LOCAL)
        val updates = mapOf(previous.key to forecast)
        val display = DisplayForecasts(listOf(previous, next), updates) { null }
        assertSame(forecast, display[previous.key])
        assertNull(display[next.key])
    }

    @Test
    fun newerPersistedWeatherCanReplaceAnOlderVisibleObservation() {
        val raw = org.json.JSONObject(File("../../../tests/android/shanghai.json").readText())
        raw.getJSONObject("current").put("time", "2026-12-16T20:15")
        val newer = Forecast(raw.toString())
        val updates = mutableMapOf(shanghai.key to forecast)
        updates.showCached(shanghai.key, newer)
        updates.showCached(shanghai.key, forecast)
        assertSame(newer, updates[shanghai.key])
    }

    @Test
    fun lateCacheReadCannotOverwriteFreshWeather() {
        val updates = mutableMapOf(shanghai.key to forecast)
        val previous = Forecast(File("../../../tests/android/shanghai.json").readText())
        updates.showCached(shanghai.key, previous)
        updates.showCached(second.key, previous)
        assertSame(forecast, updates[shanghai.key])
        assertSame(previous, updates[second.key])
    }
}
