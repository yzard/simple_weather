package weather.sky

import java.time.Duration
import kotlin.math.abs

internal enum class SkyScene(
    private val chinese: String,
    private val english: String,
    val clip: Int,
    val code: Int,
) {
    Clear("晴", "Clear", R.raw.sky_blue, 0),
    MostlyClear("大部晴朗", "Mostly Clear", R.raw.sky_blue, 1),
    PartlyCloudy("局部多云", "Partly Cloudy", R.raw.sky_cumulus, 2),
    MostlyCloudy("大部多云", "Mostly Cloudy", R.raw.sky_cumulus, 2),
    Cloudy("阴", "Cloudy", R.raw.sky_overcast, 3),
    Dawn("日出", "Sunrise", R.raw.sky_dawn, 1),
    Dusk("日落", "Sunset", R.raw.sky_dusk, 1),
    Breezy("微风", "Breezy", R.raw.sky_wind, 1),
    Windy("大风", "Windy", R.raw.sky_wind, 3),
    Foggy("雾", "Fog", R.raw.sky_mist, 45),
    Haze("霾", "Haze", R.raw.sky_mist, 45),
    Smoky("烟雾", "Smoke", R.raw.sky_overcast, 45),
    BlowingDust("扬沙", "Blowing Dust", R.raw.sky_dust, 45),
    Hot("酷热", "Hot", R.raw.sky_blue, 0),
    Frigid("严寒", "Frigid", R.raw.sky_mist, 48),
    Drizzle("毛毛雨", "Drizzle", R.raw.sky_drizzle, 51),
    LightRain("小雨", "Light Rain", R.raw.sky_rain, 61),
    Rain("中雨", "Rain", R.raw.sky_rain, 63),
    HeavyRain("暴雨", "Heavy Rain", R.raw.sky_shower, 65),
    SunShowers("太阳雨", "Sun Showers", R.raw.sky_sunrain, 80),
    FreezingDrizzle("冻细雨", "Freezing Drizzle", R.raw.sky_drizzle, 56),
    FreezingRain("冻雨", "Freezing Rain", R.raw.sky_sleet, 66),
    Hail("冰雹", "Hail", R.raw.sky_hail, 96),
    Sleet("冰粒", "Sleet", R.raw.sky_sleet, 77),
    WintryMix("雨夹雪", "Wintry Mix", R.raw.sky_mix, 73),
    Flurries("小雪", "Light Snow", R.raw.sky_flurry, 71),
    Snow("中雪", "Snow", R.raw.sky_snow, 73),
    HeavySnow("大雪", "Heavy Snow", R.raw.sky_snow, 75),
    SunFlurries("太阳雪", "Sun Flurries", R.raw.sky_sunsnow, 85),
    BlowingSnow("吹雪", "Blowing Snow", R.raw.sky_blizzard, 85),
    Blizzard("暴风雪", "Blizzard", R.raw.sky_blizzard, 86),
    Isolated("局地雷雨", "Isolated Storms", R.raw.sky_isolated, 95),
    Scattered("分散雷雨", "Scattered Storms", R.raw.sky_isolated, 95),
    Thunderstorms("雷雨", "Thunderstorms", R.raw.sky_thunder, 95),
    StrongStorms("强雷暴", "Strong Storms", R.raw.sky_strong, 97),
    TropicalStorm("热带风暴", "Tropical Storm", R.raw.sky_hurricane, 95),
    Hurricane("飓风", "Hurricane", R.raw.sky_hurricane, 95);

    val label
        get() = localText(chinese, english)

    fun resource(day: Boolean): Int =
        when {
            !day && this in listOf(Clear, MostlyClear, Hot) -> R.raw.sky_stars
            !day && this in listOf(PartlyCloudy, MostlyCloudy) -> R.raw.sky_nightcloud
            else -> clip
        }

    val splash
        get() =
            when (this) {
                Drizzle,
                LightRain,
                SunShowers,
                FreezingDrizzle,
                Isolated,
                Scattered -> R.raw.splash_light
                Rain,
                HeavyRain,
                FreezingRain,
                Thunderstorms,
                StrongStorms,
                Hurricane,
                TropicalStorm -> R.raw.splash_heavy
                else -> null
            }
}

internal fun Forecast.scene(): SkyScene {
    val cover = current.optInt("cloud_cover", if (code == 2) 0 else 100)
    val wind = current.optDouble("wind_speed_10m", 0.0)
    val sun = daylight && cover < 55
    val today = days.first()
    if (current.optDouble("snowfall") > 0 && current.optDouble("rain") > 0 && code < 95)
        return SkyScene.WintryMix
    return when (code) {
        95 ->
            if (cover < 45) SkyScene.Isolated
            else if (cover < 75) SkyScene.Scattered else SkyScene.Thunderstorms
        96, 99 -> SkyScene.Hail
        97 -> SkyScene.StrongStorms
        77 -> SkyScene.Sleet
        71,
        73,
        75,
        85,
        86 ->
            when {
                wind >= 50 && code in listOf(75, 86) -> SkyScene.Blizzard
                wind >= 32 -> SkyScene.BlowingSnow
                sun && code == 85 -> SkyScene.SunFlurries
                code == 75 || code == 86 -> SkyScene.HeavySnow
                code == 73 -> SkyScene.Snow
                else -> SkyScene.Flurries
            }
        56,
        57 -> SkyScene.FreezingDrizzle
        66,
        67 -> SkyScene.FreezingRain
        51,
        53,
        55 -> SkyScene.Drizzle
        61,
        80 -> if (sun && code == 80) SkyScene.SunShowers else SkyScene.LightRain
        63,
        81 -> SkyScene.Rain
        65,
        82 -> SkyScene.HeavyRain
        45,
        48 -> SkyScene.Foggy
        else ->
            when {
                code == 3 -> SkyScene.Cloudy
                wind >= 38 -> SkyScene.Windy
                abs(Duration.between(today.rise, displayTime).toMinutes()) <= 25 &&
                    today.rise != today.set -> SkyScene.Dawn
                abs(Duration.between(today.set, displayTime).toMinutes()) <= 25 &&
                    today.rise != today.set -> SkyScene.Dusk
                wind >= 21 && daylight -> SkyScene.Breezy
                temp >= 38 -> SkyScene.Hot
                temp <= -20 -> SkyScene.Frigid
                code == 2 && cover >= MOSTLY_CLOUDY_COVER -> SkyScene.MostlyCloudy
                code == 2 -> SkyScene.PartlyCloudy
                code == 1 -> SkyScene.MostlyClear
                else -> SkyScene.Clear
            }
    }
}
