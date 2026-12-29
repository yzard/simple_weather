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
    fun nearbyFixUsesLastDownloadedLocalWeatherUntilRefreshSucceeds() {
        val home = shanghai.copy(name = LOCAL)
        val nearby = home.copy(lat = home.lat + 0.002)
        val raw = forecast.root.toString()
        val area = checkNotNull(areaKey("CN", "湖南省", "长沙市", "雨花区"))
        val saved = mapOf(
            "district.key" to nearby.key,
            "district.area" to area,
            "origin:$LOCAL_FORECAST$area" to home.key,
            LOCAL_FORECAST + area to raw,
        )
        assertTrue(moved(home, nearby, true))
        assertNull(saved[nearby.key])
        val display = DisplayForecasts(listOf(nearby), emptyMap()) { city ->
            city.forecastSnapshot(saved::get)?.let { Forecast(it.raw) }
        }
        val first = checkNotNull(display[nearby.key])
        assertEquals(forecast.updated, first.updated)
        val offline = forecastForTrigger(ForecastTrigger.Scheduled, first) {
            throw java.io.IOException("offline")
        }
        assertTrue(offline.offline)
        assertSame(first, offline.forecast)
        assertNull(shanghai.forecastSnapshot(saved::get))
        assertNull(second.copy(name = LOCAL).forecastSnapshot(saved::get))
    }

    @Test
    fun allFourAddressFieldsIdentifyTheCacheEvenForDistantFixes() {
        val home = shanghai.copy(name = LOCAL)
        val next = home.copy(lat = home.lat + 0.12)
        val area = checkNotNull(areaKey("CN", "湖南省", "长沙市", "雨花区"))
        val saved = mutableMapOf(
            "district.key" to next.key,
            "origin:$LOCAL_FORECAST$area" to home.key,
            LOCAL_FORECAST + area to "local",
        )
        assertNull(next.forecastSnapshot(saved::get))
        for (different in listOf(
            areaKey("US", "湖南省", "长沙市", "雨花区"),
            areaKey("CN", "江苏省", "长沙市", "雨花区"),
            areaKey("CN", "湖南省", "其他市", "雨花区"),
            areaKey("CN", "湖南省", "长沙市", "芙蓉区"),
        )) {
            saved["district.area"] = checkNotNull(different)
            assertNull(next.forecastSnapshot(saved::get))
        }
        assertNull(areaKey("CN", "湖南省", null, "雨花区"))
        assertNull(areaKey("", "湖南省", "长沙市", "雨花区"))
        saved["district.area"] = checkNotNull(areaKey("cn", "湖南省", "长沙市", " 雨花区 "))
        assertEquals("local", next.forecastSnapshot(saved::get)?.raw)
        assertEquals(home.key, next.forecastSnapshot(saved::get)?.point)
    }

    @Test
    fun municipalityCanSupplyTheMissingLocalityButOrdinaryProvincesCannot() {
        assertEquals(
            areaKey("CN", "Shang Hai Shi", "Shang Hai Shi", "Huang Pu Qu"),
            districtKey("CN", "Shang Hai Shi", null, "Huang Pu Qu"),
        )
        assertNull(districtKey("CN", "湖南省", null, "雨花区"))
    }

    @Test
    fun fixedCityUsesCityStateAndCountryAcrossDifferentPoints() {
        val city = City("Springfield", 39.8, -89.6)
        val other = city.copy(lat = 39.81)
        val saved = mutableMapOf<String, String>()
        for (place in listOf(city, other)) {
            saved["country:" + place.key] = "US"
            saved["province:" + place.key] = "Illinois"
        }
        saved[checkNotNull(city.fixedSlot(saved::get))] = "forecast"
        assertEquals("forecast", other.forecastSnapshot(saved::get)?.raw)
        assertNull(other.copy(name = "Chicago").forecastSnapshot(saved::get))
        saved["province:" + other.key] = "Missouri"
        assertNull(other.forecastSnapshot(saved::get))
        saved["province:" + other.key] = "Illinois"
        saved["country:" + other.key] = "CA"
        assertNull(other.forecastSnapshot(saved::get))
    }

    @Test
    fun unnamedAndLegacyObservationsOnlyMatchTheirOwnFix() {
        val home = shanghai.copy(name = LOCAL)
        val other = home.copy(lat = home.lat + 0.002)
        val pending = mapOf(
            "origin:forecast.local:unresolved" to home.key,
            "forecast.local:unresolved" to "pending",
        )
        assertEquals("pending", home.forecastSnapshot(pending::get)?.raw)
        assertNull(other.forecastSnapshot(pending::get))
        val legacy = mapOf(home.key to "legacy")
        assertEquals("legacy", home.forecastSnapshot(legacy::get)?.raw)
        assertEquals("legacy", shanghai.forecastSnapshot(legacy::get)?.raw)
        assertNull(other.forecastSnapshot(legacy::get))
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
