package weather.sky

import org.junit.Assert.*
import org.junit.Test

class CurrentLocationTest {
    @Test
    fun fixAge() {
        assertTrue(recentFix(500_000_000_000L, 200_000_000_000L))
        assertFalse(recentFix(500_000_000_001L, 200_000_000_000L))
        assertFalse(recentFix(500L, 501L))
        assertFalse(recentFix(500L, 0L))
    }
}
