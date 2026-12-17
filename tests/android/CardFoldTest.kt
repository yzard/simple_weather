package weather.sky

import org.junit.Assert.*
import org.junit.Test

class CardFoldTest {
    @Test
    fun pinnedControlsEnterAndLeavePlacementAtTheClipEdges() {
        val card = CardGeometry(100f, 200f)
        for (offset in listOf(100f, 101f, 170f, 299f, 300f, 301f, 299f, 100f)) {
            assertEquals(offset > 100f && offset < 300f, card.fold(offset, 34f).showsTitle())
        }
    }

    @Test
    fun expandedCardsReuseTheirStateUntilClippingStarts() {
        val visible = cardFold(200f, 100f, 34f)
        assertSame(visible, cardFold(0f, 100f, 34f))
        assertEquals(1f, cardFold(-1f, 100f, 34f).cut, 0f)
        assertEquals(CardFold(100f, 0f, 1f), cardFold(-300f, 100f, 34f))
    }

    @Test
    fun scrollingPastACardReusesItsHiddenStateAndReversesAtTheSameOffset() {
        val card = CardGeometry(100f, 200f)
        assertSame(card.fold(300f, 34f), card.fold(920f, 34f))
        for (offset in listOf(95f, 100f, 220f, 299f, 300f, 330f, 299f, 100f)) {
            assertEquals(cardFold(100f - offset, 200f, 34f), card.fold(offset, 34f))
        }
    }

    @Test
    fun followsScrollAndLeavesTitleUntilNextCard() {
        assertEquals(CardFold(0f, 1f, 0f), cardFold(50f, 200f, 34f))
        assertEquals(CardFold(70f, 1f, 1f), cardFold(-70f, 200f, 34f))
        assertEquals(CardFold(166f, 1f, 1f), cardFold(-166f, 200f, 34f))
        assertEquals(CardFold(183f, .5f, 1f), cardFold(-183f, 200f, 34f))
        assertEquals(0f, cardFold(-200f, 200f, 34f).opacity, 0f)
    }

    @Test
    fun neighboringCardsKeepIndependentHeights() {
        assertEquals(1f, cardFold(-112f, 170f, 38f).opacity, 0f)
        assertEquals(0f, cardFold(-112f, 110f, 38f).opacity, 0f)
        assertEquals(1f, cardFold(-1f, 20f, 38f).cut, 0f)
    }

    @Test
    fun dailyCardKeepsItsTopCornersUntilLessThanOneDiameterRemains() {
        for (hidden in listOf(0f, 100f, 418f)) {
            assertEquals(16f, cardRadius(16f, 450f, hidden), 0f)
        }
        assertEquals(9f, cardRadius(16f, 450f, 432f), 0f)
        assertEquals(0f, cardRadius(16f, 450f, 450f), 0f)
    }
}
