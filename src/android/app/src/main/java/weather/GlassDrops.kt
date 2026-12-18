package weather.sky

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.isActive

@Composable
internal fun GlassDrops(
    heavy: Boolean,
    modifier: Modifier,
    effect: MutableState<RenderEffect?>,
) {
    val unit = with(LocalDensity.current) { .36.dp.toPx() }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    Spacer(modifier.onSizeChanged { bounds = it })
    if (bounds.width <= 0 || bounds.height <= 0) return
    val rain = remember(bounds, unit, heavy) {
        RainPhysics(bounds.width / unit, bounds.height / unit, heavy, Random.Default)
    }
    val optics = remember(rain) {
        if (Build.VERSION.SDK_INT >= 33) createRainOptics(rain, unit) else null
    }
    var fallbackFrame by remember { mutableIntStateOf(0) }
    LaunchedEffect(rain, optics) {
        val start = withFrameNanos { it }
        var previous = -1
        try {
            while (isActive) {
                val frame = withFrameNanos { ((it - start) * 60 / 1_000_000_000L).toInt() }
                if (previous == frame) continue
                for (tick in max(previous + 1, frame - 6)..frame) rain.tick(tick)
                previous = frame
                if (optics == null) fallbackFrame = frame else effect.value = optics.render()
            }
        } finally {
            effect.value = null
        }
    }
    if (optics == null) {
        val lens = ImageBitmap.imageResource(R.drawable.glass_bead)
        Canvas(modifier.clip(RoundedCornerShape(16.dp)).graphicsLayer()) {
            if (fallbackFrame == 0) return@Canvas
            scale(unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                rain.drawWater(
                    bead = { x, y, radius, _, _ -> drawBead(lens, x, y, radius) },
                    trail = { x, y, radius, amount ->
                        drawCircle(Color.White.copy(alpha = amount * .019f), radius,
                            androidx.compose.ui.geometry.Offset(x, y))
                    },
                )
            }
        }
    }
}

internal inline fun RainPhysics.drawWater(
    bead: (Float, Float, Float, Float, Float) -> Unit,
    trail: (Float, Float, Float, Float) -> Unit,
) {
    for (seed in beads) {
        if (seed.age <= 0) continue
        val fade = min(seed.age, 480 - seed.age).coerceAtMost(30) / 30f
        bead(seed.x, seed.y, seed.radius * fade, seed.tilt, .04f)
    }
    for (drop in drops) {
        if (drop.age <= 0) continue
        var lastX = drop.x
        var lastY = drop.y
        for (i in 0 until min(drop.age, drop.trailX.size)) {
            val index = (drop.trailIndex - i + drop.trailX.size) % drop.trailX.size
            val y = drop.trailY[index]
            if (lastY - y < drop.radius * .32f) continue
            val x = drop.trailX[index]
            val amount = 1f - i.toFloat() / drop.trailX.size
            val count = ceil((lastY - y) / (drop.radius * .45f)).toInt()
            for (j in 1..count) {
                val t = j.toFloat() / count
                trail(lastX + (x - lastX) * t, lastY + (y - lastY) * t, drop.radius, amount * amount)
            }
            lastX = x
            lastY = y
        }
        if (drop.y < height + drop.radius * 2)
            bead(drop.x, drop.y, drop.radius * min(1f, drop.age / 10f), drop.slope * .46f, drop.stretch)
    }
}

private fun DrawScope.drawBead(lens: ImageBitmap, x: Float, y: Float, radius: Float) {
    val half = (radius * 1.25f).roundToInt()
    if (half == 0) return
    drawImage(
        lens,
        dstOffset = IntOffset(x.roundToInt() - half, y.roundToInt() - half),
        dstSize = IntSize(2 * half, 2 * half),
        alpha = if (radius > 6f) .76f else .49f,
    )
}
