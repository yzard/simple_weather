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
                val drop = Runoff(22f, height, width, width / 2, random)
                var y = 0f
                for (frame in 1..240) {
                    val next = drop.y(frame / 60f)
                    assertTrue(next >= y)
                    assertTrue(abs(drop.x(next) - drop.x(y)) <= next - y + .001f)
                    assertTrue(drop.x(next) in 22f..width - 22f)
                    y = next
                }
                assertTrue(y > height + 22f)
                ends.add(drop.x(y).toInt())
            }
            assertTrue(ends.size > 20)
            assertTrue(ends.min() < width / 2 && ends.max() > width / 2)
        }
    }
}
