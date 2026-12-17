package weather.sky

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Weather13Test {
    @Test
    fun chinaBreakpoints() {
        val sample = JSONObject()
        AIR_FIELDS.split(",").forEach { sample.put(it, 0) }
        assertEquals(50, chinaIndex(sample.put("pm2_5", 35), -1))
        assertEquals(88, chinaIndex(sample.put("pm2_5", 54), -1))
        assertEquals("良", chinaLevels[airLevel(88)])
        assertEquals(100, chinaIndex(sample.put("pm2_5", 60), -1))
        assertEquals(101, chinaIndex(sample.put("pm2_5", 61), -1))
        assertEquals(150, chinaIndex(sample.put("ozone", 300), -1))
        assertEquals(200, chinaIndex(sample.put("carbon_monoxide", 60000), -1))
        sample.remove("pm10")
        assertNull(chinaIndex(sample, -1))
    }

    @Test
    fun windForce() {
        assertEquals(0, beaufort(0.0))
        assertEquals(4, beaufort(20.0))
        assertEquals(12, beaufort(150.0))
    }

    @Test
    fun pairedHash() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".sha256(),
        )
    }
}
