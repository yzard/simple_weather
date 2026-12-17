package weather.sky

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RegionalForecastTest {
    private val source = File("../../../tests/android/shanghai.json").readText()

    @Test
    fun minuteWindowMatchesSnowRecording() {
        val o = Outlook(0, List(60) { if (it in 8..48) .18 else 0.0 }, false)
        assertEquals("预计约 8 分钟后开始降雪，持续约 41 分钟", o.periodText("降雪"))
        assertEquals("未来一小时持续降雨", Outlook(0, List(60) { 1.0 }, true).periodText("降雨"))
    }

    @Test
    fun layerPriorityDependsOnWeatherAndRegion() {
        val json = JSONObject(source)
        json
            .getJSONObject("current")
            .put("weather_code", 0)
            .put("apparent_temperature", -5)
            .put("wind_speed_10m", 21)
        val rain = json.getJSONObject("hourly").getJSONArray("precipitation_probability")
        for (i in 0 until rain.length()) rain.put(i, 0)
        val windy = Forecast(json.toString())
        assertTrue(windy.feelsDifferent())
        assertEquals(Layer.Wind, windy.mapLayer(64, false))
        assertEquals(Layer.Rain, windy.mapLayer(64, true))
        json.getJSONObject("current").put("wind_speed_10m", 9)
        assertEquals(Layer.Air, Forecast(json.toString()).mapLayer(64, false))
        json.put("timezone", "America/New_York")
        assertEquals(Layer.Heat, Forecast(json.toString()).mapLayer(64, false))
    }

    @Test
    fun breezeDoesNotHideTheMoonAtNight() {
        val json = JSONObject(source)
        json
            .getJSONObject("current")
            .put("is_day", 0)
            .put("time", "2026-12-16T23:00")
            .put("weather_code", 1)
            .put("wind_speed_10m", 21)
        assertEquals(SkyScene.MostlyClear, Forecast(json.toString()).scene())
    }

    @Test
    fun yesterdayDoesNotDisplaceTodaysHours() {
        val json = JSONObject(source)
        val hourly = json.getJSONObject("hourly")
        hourly.put("precipitation", org.json.JSONArray(List(240) { 1.0 }))
        json.getJSONObject("current").put("time", "2026-12-17T02:15")
        val f = Forecast(json.toString())
        assertEquals(17, f.upcoming.first().time.dayOfMonth)
        assertEquals(2, f.upcoming.first().time.hour)
        assertEquals(24.0, f.accumulation()!!.amount, .001)
    }
}
