package weather.sky

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GlassDropsTest {
    @Test
    fun smallBeadsPredominateAndTheLargestIsDouble() {
        val sizes = (0..1000).map { beadScale(it / 1000f) }
        assertEquals(1f, sizes.min(), 0f)
        assertEquals(2f, sizes.max(), 0f)
        assertTrue(sizes.count { it <= 1.25f } > 600)
    }

    @Test
    fun runsVaryAndReachBottomWithinTheAngleLimit() {
        for ((width, height) in listOf(1100f to 406f, 820f to 222f, 1400f to 910f)) {
            val random = Random(38)
            val ends = mutableSetOf<Int>()
            repeat(60) {
                val drop = SlidingDrop(width / 2, 11f, 0, random)
                drop.land()
                repeat(299) {
                    val x = drop.x
                    val y = drop.y
                    drop.advance(width, height, emptyArray())
                    assertTrue(drop.y >= y)
                    assertTrue(abs(drop.x - x) <= drop.y - y + .001f)
                    assertTrue(drop.x in 22f..width - 22f)
                }
                assertTrue(drop.y > height)
                ends.add(drop.x.toInt())
            }
            assertTrue(ends.size > 20)
            assertTrue(ends.min() < width / 2 && ends.max() > width / 2)
        }
    }

    @Test
    fun mergingConservesVolumeUntilSizeLimitAndCannotAbsorbTheSameBeadTwice() {
        val drop = SlidingDrop(50f, 8f, 0, Random(17))
        drop.land()
        drop.radius = 8f
        val bead = GlassBead(50f, 3f, 6f, 80, 0f)
        drop.absorb(bead)
        val merged = drop.radius
        assertEquals(728f, merged * merged * merged, .01f)
        assertTrue(bead.age < 0)
        drop.absorb(bead)
        assertEquals(merged, drop.radius, 0f)
        repeat(20) { drop.absorb(GlassBead(50f, 1f, 9f, 30, 0f)) }
        assertEquals(16f, drop.radius, 0f)
    }

    @Test
    fun bothScenesLeaveTransientTrailsAndReseedAfterEachLoop() {
        for (heavy in listOf(false, true)) {
            val rain = RainPhysics(1100f, 430f, heavy, Random(73))
            val first = rain.drops.minBy { it.impactFrame }
            var trails = 0
            for (frame in 0 until 300) {
                rain.tick(frame)
                rain.drawWater({ _, _, _, _, _ -> }, { _, _, _, amount ->
                    assertTrue(amount in 0f..1f)
                    trails++
                })
            }
            assertTrue(trails > 0)
            val radius = first.radius
            assertTrue(first.y > rain.height)
            for (frame in 300..300 + first.impactFrame) rain.tick(frame)
            assertEquals(0f, first.y, 0f)
            assertNotEquals(radius, first.radius)
        }
    }
}
