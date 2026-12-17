package weather.sky

import kotlin.math.*

// Samples span the full displayed square, including its two edges.
internal const val side = 9
internal const val middle = side * side / 2

internal class MapField(private val samples: FloatArray) {
    init {
        require(samples.size == side * side)
    }

    fun sample(u: Float, v: Float): Float {
        if (u !in 0f..1f || v !in 0f..1f) return Float.NaN
        val x = u * (side - 1)
        val y = v * (side - 1)
        val left = x.toInt().coerceAtMost(side - 2)
        val top = y.toInt().coerceAtMost(side - 2)
        val i = top * side + left
        val north = mix(samples[i], samples[i + 1], x - left)
        val south = mix(samples[i + side], samples[i + side + 1], x - left)
        return mix(north, south, y - top)
    }

    private fun mix(a: Float, b: Float, fraction: Float) =
        when (fraction) {
            0f -> a
            1f -> b
            else -> a + (b - a) * fraction
        }
}

// Meteorological bearings describe the source of the wind. Screen y increases southward.
internal class WindField(speed: FloatArray, bearing: FloatArray) {
    val east =
        MapField(
            FloatArray(speed.size) {
                -speed[it] * sin(Math.toRadians(bearing[it].toDouble())).toFloat()
            }
        )
    val south =
        MapField(
            FloatArray(speed.size) {
                speed[it] * cos(Math.toRadians(bearing[it].toDouble())).toFloat()
            }
        )

    fun traces(): List<FloatArray> {
        val random = kotlin.random.Random(17)
        return buildList {
            repeat(2100) {
                var x = random.nextFloat()
                var y = random.nextFloat()
                val path = FloatArray(42)
                for (step in 0..20) {
                    path[2 * step] = x
                    path[2 * step + 1] = y
                    val dx = east.sample(x, y)
                    val dy = south.sample(x, y)
                    if (!dx.isFinite() || !dy.isFinite() || abs(dx) + abs(dy) < .2f) break
                    if (step == 20) add(path)
                    val interval = .00022f / max(1f, hypot(dx, dy) / 55f)
                    x += dx * interval
                    y += dy * interval
                }
            }
        }
    }
}

internal fun Layer.scaleStops(): FloatArray =
    when (this) {
        Layer.Rain -> floatArrayOf(0f, .1f, .5f, 1.5f, 3f, 7f, 16f, 35f)
        Layer.Wind -> floatArrayOf(0f, 10f, 25f, 45f, 75f, 120f)
        Layer.Heat -> floatArrayOf(-40f, -20f, -10f, 0f, 10f, 20f, 30f, 40f, 55f)
        Layer.Air -> floatArrayOf(0f, 50f, 100f, 150f, 200f, 300f, 500f)
        Layer.Dust -> floatArrayOf(0f, 15f, 30f, 60f, 90f, 120f, 250f)
    }

internal fun colorIndex(value: Float, stops: FloatArray): Float {
    if (value <= stops.first()) return 0f
    for (i in 1..stops.lastIndex) {
        if (value <= stops[i]) return i - 1 + (value - stops[i - 1]) / (stops[i] - stops[i - 1])
    }
    return stops.lastIndex.toFloat()
}
