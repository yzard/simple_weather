package weather.sky

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import java.time.ZonedDateTime
import kotlin.math.*
import org.shredzone.commons.suncalc.MoonIllumination
import org.shredzone.commons.suncalc.MoonPosition

// Angles are clockwise on screen, measured from the right edge of the disc.
internal data class MoonView(
    val moon: Moon,
    val lightAngle: Double,
    val rotation: Double,
    val altitude: Double,
)

internal fun moonView(time: ZonedDateTime, place: City): MoonView {
    val light = MoonIllumination.compute().on(time).execute()
    val position = MoonPosition.compute().on(time).at(place.lat, place.lon).execute()
    val rotation = position.parallacticAngle
    return MoonView(moonAt(time), rotation - light.angle - 90.0, rotation, position.altitude)
}

internal class LunarLight(view: MoonView) {
    private val depth = (2 * view.moon.lit - 1).toFloat()
    private val horizontal = sqrt(max(0f, 1f - depth * depth))
    private val angle = Math.toRadians(view.lightAngle - view.rotation)
    private val dx = horizontal * cos(angle).toFloat()
    private val dy = horizontal * sin(angle).toFloat()

    // Local surface normal dotted with the solar direction on a unit sphere.
    fun incidence(x: Float, y: Float, z: Float) = x * dx + y * dy + z * depth

    fun shade(x: Float, y: Float, z: Float, albedo: Float, detail: Float): Int {
        val sunlight = incidence(x, y, z) + detail * horizontal * 2.7f
        val blend = ((sunlight + .24f) / .59f).coerceIn(0f, 1f)
        val direct = blend * blend * (3f - 2f * blend)
        val tone = (albedo * 1.44f + detail * 1.8f).coerceIn(0f, 1f)
        val glow = sqrt(sunlight.coerceIn(0f, 1f))
        val bright = (85f + tone * 178f) * (.68f + .32f * glow)
        val value = (18f + 75f * tone) * (1f - direct) + bright * direct
        val opacity = (71 + 184 * direct) * (.85f + .15f * z)
        val red = value.toInt().coerceIn(0, 255)
        val green = (red + 4).coerceAtMost(255)
        val blue = (red + 14).coerceAtMost(255)
        return (opacity.toInt() shl 24) or (red shl 16) or (green shl 8) or blue
    }
}

private fun renderMoon(surface: Bitmap, view: MoonView, side: Int): ImageBitmap {
    val scaled = Bitmap.createScaledBitmap(surface, side, side, true)
    val pixels = IntArray(side * side)
    scaled.getPixels(pixels, 0, side, 0, 0, side, side)
    val gray = FloatArray(pixels.size) { ((pixels[it] shr 8) and 255) / 255f }
    val light = LunarLight(view)
    val radius = side * .493f
    for (row in 0 until side) {
        val y = (row + .5f - side * .5f) / radius
        for (column in 0 until side) {
            val x = (column + .5f - side * .5f) / radius
            val index = row * side + column
            val depth = 1f - x * x - y * y
            if (depth <= 0 || row == 0 || row == side - 1 || column == 0 || column == side - 1) {
                pixels[index] = 0
                continue
            }
            val local =
                (gray[index - 1] + gray[index + 1] + gray[index - side] + gray[index + side]) * .25f
            pixels[index] = light.shade(x, y, sqrt(depth), gray[index], gray[index] - local)
        }
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
internal fun LunarDisc(view: MoonView, width: Dp) {
    val surface = ImageBitmap.imageResource(R.drawable.lunar_surface)
    val side = if (width.value < 30) 80 else if (width.value < 70) 156 else 320
    val disc = remember(surface, view, side) { renderMoon(surface.asAndroidBitmap(), view, side) }
    Image(disc, null, Modifier.size(width).graphicsLayer { rotationZ = view.rotation.toFloat() })
}
