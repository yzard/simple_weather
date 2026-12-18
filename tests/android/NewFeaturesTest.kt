package weather.sky

import java.time.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class NewFeaturesTest {
    private val now = Instant.parse("2026-12-16T00:00:00Z")
    private val xml =
        """<alert xmlns="urn:oasis:names:tc:emergency:cap:1.2">
        <status>Actual</status><scope>Public</scope><msgType>Alert</msgType><identifier>123</identifier><sender>Test</sender>
        <sent>2026-12-15T23:00:00Z</sent>
        <info><language>en-US</language><category>Met</category><event>Wind</event></info>
        <info><language>zh-CN</language><category>Met</category><event>大风</event><severity>Extreme</severity>
        <expires>2026-12-16T10:00:00+08:00</expires><headline>大风测试</headline><area><areaDesc>测试地区</areaDesc></area></info>
        </alert>"""

    @Test
    fun publicCap() {
        val signal = parseCap(xml, "https://example.org", JSONObject(), now)!!
        assertEquals("大风测试", signal.title)
        assertEquals("测试地区", signal.area)
        assertEquals(4, signal.level)
        assertEquals(Instant.parse("2026-12-16T02:00:00Z"), signal.expires)
    }

    @Test
    fun onlyObservedHazardsAffectTheSkyAndExpireInCache() {
        fun sample(event: String, certainty: String, onset: Instant): Signal {
            val report = xml.replace(
                "<event>大风</event>",
                "<event>$event</event><certainty>$certainty</certainty><onset>$onset</onset>",
            )
            return parseCap(report, "", JSONObject(), now)!!
        }
        val dust = sample("沙尘暴黄色预警信号", "Observed", now)
        val saved = Bulletin(listOf(dust), false).snapshot(now)
        val restored = cachedBulletin(saved, now)!!.signals.single()
        assertEquals(SkyScene.BlowingDust, restored.observedScene(now))
        assertNull(restored.observedScene(now.plusSeconds(3600)))
        assertNull(sample("台风", "Likely", now).observedScene(now))
        assertNull(sample("台风", "Observed", now.plusSeconds(1)).observedScene(now))
        assertNull(sample("大风", "Observed", now).observedScene(now))
        assertEquals(SkyScene.Hail, sample("冰雹红色预警", "Observed", now).observedScene(now))
        assertEquals(SkyScene.Hurricane, sample("台风", "Observed", now).observedScene(now))
    }

    @Test
    fun rejectInactiveCap() {
        for (text in
            listOf(
                xml.replace("Actual", "Exercise"),
                xml.replace("Public", "Private"),
                xml.replace(">Alert<", ">Cancel<"),
            )) {
            assertNull(parseCap(text, "", JSONObject(), now))
        }
        assertNull(parseCap(xml, "", JSONObject(), now.plusSeconds(7200)))
    }

    @Test
    fun safeXml() {
        assertThrows(IllegalArgumentException::class.java) {
            parseCap("<!DOCTYPE alert>" + xml, "", JSONObject(), now)
        }
    }

    @Test
    fun mapLocation() {
        assertTrue(warningQuery(shanghai).contains("121.47+31.23"))
        assertEquals(
            "https://www.ventusky.com/?p=31.2300;121.4700;8&l=wind-10m",
            ventusky(31.23, 121.47, Layer.Wind),
        )
    }

    @Test
    fun eclipsePhases() {
        assertTrue(moonAt(ZonedDateTime.parse("2024-04-08T18:20:00Z")).lit < .01)
        assertTrue(moonAt(ZonedDateTime.parse("2025-03-14T06:50:00Z")).lit > .99)
    }

    @Test
    fun averagesAndLeapDays() {
        val daily = JSONObject()
        val days =
            generateSequence(LocalDate.of(1991, 1, 1)) { it.plusDays(1) }
                .takeWhile { it.year <= 2020 }
                .toList()
        daily.put("time", JSONArray(days.map { it.toString() }))
        daily.put("temperature_2m_max", JSONArray(days.map { it.monthValue + 10 }))
        daily.put("temperature_2m_min", JSONArray(days.map { it.monthValue }))
        daily.put("precipitation_sum", JSONArray(days.map { 1.0 }))
        val climate = Climate(JSONObject().put("daily", daily).toString())
        assertEquals(31.0, climate.monthly.first().rain, .0001)
        assertEquals(28.0 + 8.0 / 30, climate.monthly[1].rain, .0001)
        assertEquals(12.0, climate.on(LocalDate.of(2024, 2, 29)).high, .001)
    }
}
