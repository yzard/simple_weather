package weather.sky

import kotlin.math.*
import kotlin.random.Random

internal fun beadScale(sample: Float): Float = 1f + sample * sample * sample

// Impact frame and horizontal pixel in the five-second rim animation.
private val lightHits = intArrayOf(84,1076, 58,260, 168,1700, 18,1108, 57,132, 36,580,
    39,1380, 16,2108, 290,1252, 149,1212)
private val heavyHits = intArrayOf(108,380, 214,436, 128,1660, 288,540, 286,1796,
    32,740, 274,1924, 268,1276, 268,844, 158,124, 241,1036, 63,1996, 48,1444,
    50,964, 74,1300, 167,1028, 164,2108, 146,1236, 15,292, 211,676, 256,1660)

// Coordinates use the reference card scale of 0.36 dp per unit.
internal class GlassBead(var x: Float, var y: Float, var radius: Float, var age: Int, val tilt: Float)

internal class SlidingDrop(
    val origin: Float,
    val baseRadius: Float,
    val impactFrame: Int,
    private val random: Random,
) {
    val trailX = FloatArray(32)
    val trailY = FloatArray(32)
    var trailIndex = 0
    var age = -1
    var x = origin
    var y = 0f
    var radius = baseRadius
    var slope = 0f
    var stretch = 0f
    private var velocity = 0f
    private var pause = 0
    private var kick = 0f
    private var phase = 0f

    fun land() {
        age = 0
        x = origin
        y = 0f
        radius = baseRadius * beadScale(random.nextFloat())
        trailX.fill(x)
        trailY.fill(y)
        phase = random.nextFloat() * 6.28f
        slope = random.nextFloat() * .54f - .27f
        stretch = 0f
        kick = 0f
        velocity = 0f
        pause = random.nextInt(6, 36)
    }

    // The meniscus pulls nearby beads inward before their volumes combine.
    fun absorb(bead: GlassBead): Float {
        val dx = bead.x - x
        val dy = bead.y - y
        val reach = radius + bead.radius
        if (bead.age < 0 || dy < -radius || abs(dx) > reach + 24 || dy > reach + 24) return 0f
        val distance = hypot(dx, dy)
        if (distance < reach * .73f) {
            radius = min(baseRadius * 2, (radius.pow(3) + bead.radius.pow(3)).pow(1f / 3))
            kick = min(100f, kick + bead.radius * 10)
            bead.age = -random.nextInt(45, 200)
        } else if (distance < reach * 1.22f) {
            bead.x -= dx * .14f
            bead.y -= dy * .14f
        }
        return if (distance < reach + 24) dx / (distance + 1) * .3f else 0f
    }

    fun advance(width: Float, height: Float, beads: Array<GlassBead>) {
        if (age < 0) return
        age++
        trailIndex = (trailIndex + 1) % trailX.size
        trailX[trailIndex] = x
        trailY[trailIndex] = y
        if (y > height + radius * 2) return
        var attraction = 0f
        for (bead in beads) attraction += absorb(bead)
        if (pause == 0 && velocity > 180 && random.nextFloat() < .021f && age < 160)
            pause = random.nextInt(4, 18)
        val speed = 145 + min(radius, 15f) * 12 + 60 * sin(phase + y * .03f) + kick
        if (pause > 0) {
            pause--
            velocity *= .51f
        } else velocity += (speed - velocity) * .102f
        kick *= .86f
        val drift = .45f * sin(phase + y * .027f) + .25f * sin(phase * 3 + y * .071f)
        val jitter = (random.nextFloat() - .5f) * .11f
        slope = (.88f * slope + .12f * (attraction + drift) + jitter).coerceIn(-1f, 1f)
        val step = velocity / 60 * max(1f, height / 520f)
        val margin = min(width / 2, baseRadius * 2)
        x = (x + step * slope).coerceIn(margin, width - margin)
        y += step
        stretch += .24f * (.00084f * velocity - stretch)
    }
}

internal class RainPhysics(
    val width: Float,
    val height: Float,
    heavy: Boolean,
    private val random: Random,
) {
    private val hits = if (heavy) heavyHits else lightHits
    val beads = Array(if (heavy) 174 else 126) {
        GlassBead(random.nextFloat() * width, random.nextFloat() * height,
            smallRadius(), random.nextInt(30, 400), random.nextFloat() * .32f - .16f)
    }
    val drops = Array(hits.size / 2) { index ->
        val base = ((if (heavy) 14 else 12) + (index + 1) * 7 % 9) * .5f
        val inset = min(width / 2, 50f)
        val x = inset + (width - 2 * inset) * hits[index * 2 + 1] / 2160f
        SlidingDrop(x, base, hits[index * 2], random)
    }

    private fun smallRadius() = random.nextInt(5, 12) * .5f * beadScale(random.nextFloat())

    fun tick(frame: Int) {
        for (bead in beads) {
            bead.age++
            if (bead.age == 0 || bead.age >= 480) {
                bead.age = 0
                bead.x = width * random.nextFloat()
                bead.y = height * random.nextFloat()
                bead.radius = smallRadius()
            }
        }
        for (drop in drops) {
            if (frame % 300 == drop.impactFrame) drop.land()
            drop.advance(width, height, beads)
        }
    }
}
