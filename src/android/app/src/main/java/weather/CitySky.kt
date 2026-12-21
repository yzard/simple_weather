package weather.sky

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.sin
import kotlin.random.Random

internal fun cityTexture(scene: SkyScene, day: Boolean): Int =
    when (scene.resource(day)) {
        R.raw.sky_stars -> R.drawable.city_stars
        R.raw.sky_nightcloud -> R.drawable.city_nightcloud
        R.raw.sky_blue, R.raw.sky_dawn, R.raw.sky_dusk -> R.drawable.city_blue
        R.raw.sky_cumulus, R.raw.sky_wind ->
            if (day) R.drawable.city_cumulus else R.drawable.city_nightcloud
        R.raw.sky_snow, R.raw.sky_blizzard, R.raw.sky_sunsnow, R.raw.sky_flurry,
        R.raw.sky_mix -> R.drawable.city_snow
        R.raw.sky_hail, R.raw.sky_hurricane, R.raw.sky_thunder, R.raw.sky_strong, R.raw.sky_isolated -> R.drawable.city_thunder
        R.raw.sky_drizzle, R.raw.sky_rain, R.raw.sky_shower, R.raw.sky_sunrain,
        R.raw.sky_sleet -> R.drawable.city_rain
        else -> R.drawable.city_overcast
    }

@Composable
internal fun CitySky(city: City, forecast: Forecast, modifier: Modifier) {
    val seed = city.key.hashCode()
    val scene = weatherScene(city, forecast)
    val day = forecast.daylight
    if (scene == SkyScene.Dusk && day) {
        Canvas(modifier) { drawRect(sunsetSky) }
        return
    }
    val texture = cityTexture(scene, day)
    val sky = ImageBitmap.imageResource(texture)
    var visible by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        active = ValueAnimator.areAnimatorsEnabled()
        onPauseOrDispose { active = false }
    }
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, visible) {
        if (active && visible) {
            val start = withFrameNanos { it } - (seconds.floatValue * 1e9).toLong()
            while (true) withFrameNanos { seconds.floatValue = (it - start) / 1e9f }
        }
    }
    val points = remember(seed) { Random(seed).run { FloatArray(192) { nextFloat() } } }
    Canvas(modifier.onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }) {
        val time = seconds.floatValue + points[0] * 20f
        val stars = texture == R.drawable.city_stars
        val clear = texture == R.drawable.city_blue
        val speed = when (scene) {
            SkyScene.BlowingDust, SkyScene.Windy -> .23f
            SkyScene.Hurricane, SkyScene.TropicalStorm -> .44f
            else -> .085f
        }
        val drift = if (stars || clear) 0f else sin(time * speed)
        val scale = maxOf(size.width * 1.32f / sky.width, size.height / sky.height)
        val width = (sky.width * scale).toInt()
        val height = (sky.height * scale).toInt()
        drawImage(
            sky,
            dstOffset = IntOffset(((size.width - width) * (.5f + .48f * drift)).toInt(), ((size.height - height) / 2).toInt()),
            dstSize = IntSize(width, height),
        )
        if (clear) {
            val tint = if (scene == SkyScene.Dusk || scene == SkyScene.Dawn) Color(0xffffac65) else Color.White
            val center = Offset(size.width * (.3f + .12f * sin(time * .1f)), 0f)
            drawRect(Brush.radialGradient(listOf(tint.copy(.42f), Color.Transparent), center, size.width * .48f))
        }
        val shade = when {
            !day && !stars && texture != R.drawable.city_nightcloud -> Color(0xb00e1421)
            daylightSnow(scene, day) -> Color(0x42bdd8f5)
            scene == SkyScene.BlowingDust -> Color(0x99b6844f)
            scene == SkyScene.Cloudy -> Color(0x48202b38)
            scene == SkyScene.MostlyCloudy -> Color(0x5033445e)
            else -> Color(0x35051526)
        }
        drawRect(shade)
        if (stars || texture == R.drawable.city_rain || texture == R.drawable.city_snow ||
            texture == R.drawable.city_thunder) {
            drawWeather(points, time, scene, stars, texture == R.drawable.city_snow)
        }
    }
}

private fun DrawScope.drawWeather(points: FloatArray, time: Float, scene: SkyScene, stars: Boolean, snow: Boolean) {
    val cyclone = scene == SkyScene.Hurricane || scene == SkyScene.TropicalStorm
    val storm = scene.code >= 95 && !cyclone
    if (storm) {
        val flash = time % 9f
        if (flash < .32f) drawRect(Color(0xffc4daff).copy(alpha = .25f * (1f - flash / .32f)))
    }
    val count = when {
        stars -> 14
        storm || cyclone || scene.code == 65 || scene.code == 75 -> 64
        else -> 32
    }
    repeat(count) { index ->
        val x = points[index * 3]
        val y = points[index * 3 + 1]
        val depth = points[index * 3 + 2]
        if (stars) {
            drawCircle(Color.White.copy(.38f + .3f * sin(time * (1f + depth) + x * 10)),
                .7.dp.toPx(), Offset(size.width * x, size.height * y))
        } else {
            val flake = snow && (scene != SkyScene.WintryMix || index % 2 == 0)
            val progress = (y + time * (.55f + depth) * (if (flake) .34f else 1.7f)) % 1f
            val wind = when {
                flake -> .06f * sin(time + x * 12)
                cyclone -> .2f * (.5f - progress)
                else -> 0f
            }
            val position = Offset(size.width * (x + wind - progress * .04f), size.height * progress)
            if (scene == SkyScene.Hail)
                drawCircle(Color.White.copy(.83f), (1f + depth).dp.toPx(), position)
            else if (flake) drawCircle(Color.White.copy(.65f), (.6f + depth).dp.toPx(), position)
            else drawLine(Color.White.copy(.23f + .16f * depth), position,
                position + Offset(if (cyclone) -7.dp.toPx() else -1.dp.toPx(), (4 + 6 * depth).dp.toPx()), .6.dp.toPx())
        }
    }
}
