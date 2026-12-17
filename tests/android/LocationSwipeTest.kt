package weather.sky

import org.junit.Assert.*
import org.junit.Test

class LocationSwipeTest {
    @Test
    fun horizontalSwipesRevealOrCloseWithoutDeleting() {
        assertFalse(keepDeleteOpen(.4f, 0f))
        assertTrue(keepDeleteOpen(.6f, 0f))
        assertTrue(keepDeleteOpen(.1f, -600f))
        assertFalse(keepDeleteOpen(.9f, 600f))
    }

    @Test
    fun protectFollowedLocationAndLastCity() {
        val local = City(LOCAL, 31.2, 121.5)
        assertFalse(canDeletePlace(local, 2, true))
        assertTrue(canDeletePlace(local, 2, false))
        assertFalse(canDeletePlace(shanghai, 1, false))
        assertTrue(canDeletePlace(shanghai, 2, true))
    }
}
