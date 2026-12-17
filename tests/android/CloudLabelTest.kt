package weather.sky

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudLabelTest {
    @Test
    fun cloudCoverOnlyRefinesPartlyCloudyWeather() {
        val weather = JSONObject(File("../../../tests/android/shanghai.json").readText())
        fun label(code: Int, cover: Int): String {
            weather.getJSONObject("current").put("weather_code", code).put("cloud_cover", cover)
            return Forecast(weather.toString()).currentCondition()
        }
        assertEquals("局部多云", label(2, 64))
        assertEquals("大部多云", label(2, 65))
        assertEquals("阴", label(3, 100))
        assertEquals("小雨", label(61, 100))
    }
}
