package weather.sky

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ForecastIdleTest {
    @Test
    fun concurrentDashboardPreparationLeavesDisplayedScrollUntouched() = runBlocking {
        val displayed = androidx.compose.foundation.ScrollState(48)
        List(3) { launch { prepareScroll() } }.joinAll()
        assertFalse(displayed.isScrollInProgress)
        assertEquals(48, displayed.value)
    }

    @Test
    fun publishesImmediatelyWhenIdle() = runBlocking {
        val task = async(start = CoroutineStart.UNDISPATCHED) { awaitForecastIdle { false } }
        assertTrue(task.isCompleted)
    }

    @Test
    fun waitsForBothColumnsAndCancelsObsoleteResults() = runBlocking {
        val primary = mutableStateOf(true)
        val secondary = mutableStateOf(true)
        val scrolling = { primary.value || secondary.value }
        val task = async(start = CoroutineStart.UNDISPATCHED) { awaitForecastIdle(scrolling) }
        val obsolete = async(start = CoroutineStart.UNDISPATCHED) { awaitForecastIdle(scrolling) }
        obsolete.cancelAndJoin()
        primary.value = false
        Snapshot.sendApplyNotifications()
        yield()
        assertFalse(task.isCompleted)
        secondary.value = false
        Snapshot.sendApplyNotifications()
        withTimeout(3000L) { task.await() }
        assertTrue(obsolete.isCancelled)
    }
}
