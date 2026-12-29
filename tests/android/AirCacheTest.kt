package weather.sky

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AirCacheTest {
    private val weather = File("../../../tests/android/shanghai.json").readText()
    private val air = JSONObject().apply {
        AIR_FIELDS.split(",").forEach { put(it, 0) }
        put("pm2_5", 54)
        put("us_aqi", 135)
    }

    @Test
    fun firstFrameUsesDistrictAirAfterMovementIncludingLegacyCoordinates() {
        val old = shanghai.copy(name = LOCAL)
        val next = old.copy(lat = old.lat + 0.002)
        val area = checkNotNull(districtKey("CN", "上海市", "上海市", "黄浦区"))
        val slot = LOCAL_FORECAST + area
        val saved = mutableMapOf(
            "district.key" to next.key,
            DISTRICT_AREA to area,
            "origin:$slot" to old.key,
            slot to weather,
            "air:" + old.key to air.toString(),
        )
        fun firstFrame(): Forecast? {
            val display = DisplayForecasts(listOf(next), emptyMap()) { city ->
                city.forecastSnapshot(saved::get)?.let { Forecast(it.raw, null, city, it.airRaw) }
            }
            return display[next.key]
        }
        assertEquals(88, firstFrame()?.air?.index)
        saved["air:$slot"] = air.put("pm2_5", 61).toString()
        assertEquals(101, firstFrame()?.air?.index)
        saved[DISTRICT_AREA] = checkNotNull(districtKey("CN", "上海市", "上海市", "徐汇区"))
        assertNull(firstFrame())
    }

    @Test
    fun fixedCityUsesRegionalAirAndPartialResponsesKeepTheLastGoodReading() {
        val slot = checkNotNull(shanghai.fixedSlot { null })
        val saved = mapOf(slot to weather, "air:$slot" to air.toString())
        val snapshot = checkNotNull(shanghai.forecastSnapshot(saved::get))
        for (fresh in listOf(null, JSONObject(), JSONObject().put("pm2_5", -1))) {
            val fallback = updatedAir(fresh, snapshot.airRaw, true)
            assertEquals(AirReading(88, 54.0, true), Forecast(weather, null, shanghai, fallback).air)
        }
        val refreshed = updatedAir(air.put("pm2_5", 35), snapshot.airRaw, true)
        assertEquals(AirReading(50, 35.0, false), Forecast(weather, null, shanghai, refreshed).air)
        assertEquals(135, airReading(air, false)?.index)
        assertNull(Forecast(weather, null, shanghai, "broken").air)
        assertNull(updatedAir(null, null, false))
    }

    @Test
    fun firstLoadUsesTheKnownZoneBeforeFallingBackToCountry() {
        assertTrue(usesChinaAir("Asia/Shanghai", null))
        assertTrue(usesChinaAir(null, "CN"))
        assertFalse(usesChinaAir("Asia/Hong_Kong", "CN"))
        assertFalse(usesChinaAir(null, null))
    }

    @Test
    fun missingAndIncompleteShanghaiAirDoNotInventAReadingOrDiscardWeather() {
        val slot = checkNotNull(shanghai.fixedSlot { null })
        val saved = mutableMapOf(slot to weather)
        for (bad in listOf(null, "broken", """{"pm2_5":42}""")) {
            if (bad != null) saved["air:$slot"] = bad
            val forecast = checkNotNull(shanghai.forecastSnapshot(saved::get)?.parse(shanghai))
            assertNull(forecast.air)
            assertNull(updatedAir(null, bad, true))
            assertEquals("空气质量", airTitle(forecast.air?.index, true))
        }
        assertEquals("0 - 优", airTitle(0, true))
        assertEquals("160 - 中度污染", airTitle(160, true))
    }

    @Test
    fun incompleteCityRecordCannotMaskAValidLegacyReadingAtTheSamePoint() {
        val slot = checkNotNull(shanghai.fixedSlot { null })
        val saved = mapOf(
            slot to weather,
            "air:$slot" to """{"us_aqi":135,"pm2_5":54}""",
            "air:" + shanghai.key to air.toString(),
        )
        val forecast = checkNotNull(shanghai.forecastSnapshot(saved::get)?.parse(shanghai))
        assertEquals(AirReading(88, 54.0, true), forecast.air)
    }
}
