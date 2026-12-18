package weather.sky

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.isActive

internal fun beadScale(sample: Float): Float = 1f + sample * sample * sample

internal class Runoff(
    val radius: Float,
    private val height: Float,
    width: Float,
    impact: Float,
    random: Random,
) {
    private val hold = .12f + .36f * random.nextFloat()
    private val run = 1.35f + .95f * random.nextFloat()
    private val pause = .08f + .39f * random.nextFloat()
    private val split = .25f + .36f * random.nextFloat()
    private val step = (height + 1.5f * radius) / 64
    private val path = FloatArray(65)

    init {
        val margin = min(width / 2, radius * 1.5f)
        path[0] = impact.coerceIn(margin, width - margin)
        val phase = random.nextFloat() * 6.28f
        var drift = random.nextFloat() * .8f - .4f
        for (i in 1..64) {
            val x = path[i - 1]
            if (x < margin + step) drift = .55f
            if (x > width - margin - step) drift = -.55f
            val slope = drift + .36f * sin(i * .15f + phase) + .19f * sin(i * .34f + phase)
            // Equal distance in x and y is 45 degrees, including on a wide inner display.
            path[i] = (x + step * slope.coerceIn(-1f, 1f)).coerceIn(margin, width - margin)
        }
    }

    fun x(y: Float): Float {
        val position = (y / step).coerceIn(0f, 64f)
        val index = position.toInt().coerceAtMost(63)
        return path[index] + (path[index + 1] - path[index]) * (position - index)
    }

    fun y(age: Float): Float {
        val elapsed = age - hold
        val first = split * run
        val start = (elapsed / first).coerceIn(0f, 1f).pow(1.45f)
        val finish = ((elapsed - first - pause) / (run - first)).coerceIn(0f, 1f).pow(1.4f)
        return step * 64 * (split * start + (1f - split) * finish)
    }
}

// Impact frame and horizontal pixel in the five-second rim animation.
private val lightHits = intArrayOf(84,1076, 58,260, 168,1700, 18,1108, 57,132, 36,580,
    39,1380, 16,2108, 290,1252, 149,1212)
private val heavyHits = intArrayOf(108,380, 214,436, 128,1660, 288,540, 286,1796,
    32,740, 274,1924, 268,1276, 268,844, 158,124, 241,1036, 63,1996, 48,1444,
    50,964, 74,1300, 167,1028, 164,2108, 146,1236, 15,292, 211,676, 256,1660)

private class Bead {
    val x = Random.nextFloat()
    val y = Random.nextFloat()
    val radius = Random.nextInt(5, 12) * beadScale(Random.nextFloat())
}

private class GlassRain(val heavy: Boolean) {
    val hits = if (heavy) heavyHits else lightHits
    val beads = Array(if (heavy) 174 else 126) { Bead() }
    val drops = arrayOfNulls<Runoff>(hits.size / 2)
    val cycles = IntArray(drops.size) { Int.MIN_VALUE }
    var bounds = IntSize.Zero
}

@Composable
internal fun GlassDrops(heavy: Boolean, modifier: Modifier) {
    val lens = ImageBitmap.imageResource(R.drawable.glass_bead)
    val rain = remember(heavy) { GlassRain(heavy) }
    var elapsed by remember(rain) { mutableFloatStateOf(0f) }
    LaunchedEffect(rain) {
        val start = withFrameNanos { it }
        while (isActive) withFrameNanos { elapsed = (it - start) / 1_000_000_000f }
    }
    Canvas(modifier.clip(RoundedCornerShape(16.dp)).graphicsLayer()) {
        if (size.isEmpty()) return@Canvas
        val bounds = IntSize(size.width.roundToInt(), size.height.roundToInt())
        if (rain.bounds != bounds) {
            rain.bounds = bounds
            rain.cycles.fill(Int.MIN_VALUE)
        }
        val scale = .18.dp.toPx()
        val time = elapsed
        rain.beads.forEachIndexed { i, bead ->
            val age = (time + i * 3.713f) % 7f
            val fade = min(age, 7f - age).coerceIn(0f, 1f)
            drawBead(lens, bead.x * size.width, bead.y * size.height + age * scale, bead.radius * scale, fade * .49f)
        }
        for (i in rain.drops.indices) {
            val sinceHit = time - rain.hits[i * 2] / 60f
            val cycle = floor(sinceHit / 5f).toInt()
            val age = sinceHit - cycle * 5f
            if (age > 4f) continue
            if (rain.cycles[i] != cycle) {
                rain.cycles[i] = cycle
                val base = (if (heavy) 14 else 12) + (i + 1) * 7 % 9
                val inset = 18.dp.toPx()
                val x = inset + (size.width - 2 * inset) * rain.hits[i * 2 + 1] / 2160f
                rain.drops[i] = Runoff(base * scale * beadScale(Random.nextFloat()), size.height, size.width, x, Random.Default)
            }
            drawRunoff(lens, checkNotNull(rain.drops[i]), age)
        }
    }
}

private fun DrawScope.drawBead(lens: ImageBitmap, x: Float, y: Float, radius: Float, opacity: Float) {
    val half = (radius * 1.25f).roundToInt()
    drawImage(
        lens,
        dstOffset = IntOffset(x.roundToInt() - half, y.roundToInt() - half),
        dstSize = IntSize(2 * half, 2 * half),
        alpha = opacity,
    )
}

private fun DrawScope.drawRunoff(lens: ImageBitmap, drop: Runoff, age: Float) {
    val y = drop.y(age)
    val radius = drop.radius
    // A soft patch of wet glass fades behind the moving bead, even when it stops.
    val tail = drop.y(age - .55f)
    val length = y - tail
    if (length > radius) {
        val count = ceil(length * 2 / radius).toInt()
        for (i in 1 until count) {
            val fraction = i.toFloat() / count
            val row = tail + length * fraction
            val strength = fraction * fraction * min(1f, (y - row) / radius)
            val center = androidx.compose.ui.geometry.Offset(drop.x(row), row)
            drawCircle(Color.White.copy(alpha = .009f * strength), radius * 1.04f, center)
            drawCircle(Color.White.copy(alpha = .016f * strength), radius * .65f, center)
        }
    }
    if (y < size.height + radius * 1.25f)
        drawBead(lens, drop.x(y), y, radius, .76f * min(1f, age * 8))
}
