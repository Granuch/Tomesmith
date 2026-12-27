package io.github.granuch.tomesmith.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLinesTest {
    @Test fun withoutASettingThePageIsAsBefore() {
        val lines = PageLines.decode(null)
        assertEquals(listOf(LineItem.CLOCK, LineItem.CHAPTER), lines.at(LinePlace.TOP_LEFT))
        assertEquals(listOf(LineItem.BATTERY), lines.at(LinePlace.TOP_RIGHT))
        assertEquals(listOf(LineItem.PAGE), lines.at(LinePlace.BOTTOM_LEFT))
        assertEquals(listOf(LineItem.TIME_LEFT_IN_CHAPTER, LineItem.TIME_LEFT_IN_BOOK), lines.at(LinePlace.BOTTOM_MIDDLE))
        assertEquals(listOf(LineItem.PERCENT), lines.at(LinePlace.BOTTOM_RIGHT))
        assertTrue(lines.chapterBar)
    }

    @Test fun whatWasChosenComesBack() {
        val lines = PageLines().toggled(LinePlace.TOP_RIGHT, LineItem.BATTERY).toggled(LinePlace.BOTTOM_LEFT, LineItem.READ_TODAY).copy(chapterBar = false)
        val back = PageLines.decode(lines.encode())
        for (place in LinePlace.entries) assertEquals(lines.at(place), back.at(place))
        assertFalse(back.chapterBar)
        assertEquals("Nothing is not the same as not chosen", emptyList<LineItem>(), back.at(LinePlace.TOP_RIGHT))
    }

    @Test fun strangeWordsAreLeftOut() {
        val lines = PageLines.decode("TOP_LEFT=MOON,CLOCK,CLOCK;NOWHERE=CLOCK;BOTTOM_LEFT=PAGE,PERCENT,CLOCK;CHAPTER_BAR=perhaps;x")
        assertEquals(listOf(LineItem.CLOCK), lines.at(LinePlace.TOP_LEFT))
        assertEquals(listOf(LineItem.PAGE, LineItem.PERCENT), lines.at(LinePlace.BOTTOM_LEFT))
        assertEquals(listOf(LineItem.BATTERY), lines.at(LinePlace.TOP_RIGHT))
        assertTrue(lines.chapterBar)
    }

    @Test fun aPlaceHasRoomForTwo() {
        val lines = PageLines().toggled(LinePlace.BOTTOM_LEFT, LineItem.BOOK_TITLE).toggled(LinePlace.BOTTOM_LEFT, LineItem.READ_TODAY)
        assertEquals("The oldest one makes room", listOf(LineItem.BOOK_TITLE, LineItem.READ_TODAY), lines.at(LinePlace.BOTTOM_LEFT))
        assertFalse(LineItem.PAGE in lines)
    }

    @Test fun nothingStandsOnThePageTwice() {
        val lines = PageLines().toggled(LinePlace.BOTTOM_RIGHT, LineItem.CLOCK)
        assertEquals(listOf(LineItem.CHAPTER), lines.at(LinePlace.TOP_LEFT))
        assertEquals(listOf(LineItem.PERCENT, LineItem.CLOCK), lines.at(LinePlace.BOTTOM_RIGHT))
    }

    @Test fun anEmptyLineIsKnown() {
        val top = PageLines(mapOf(LinePlace.TOP_LEFT to emptyList(), LinePlace.TOP_RIGHT to emptyList()))
        assertFalse(top.hasTop)
        assertTrue(top.hasBottom)
    }
}
