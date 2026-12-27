package io.github.granuch.tomesmith.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapZonesTest {
    private fun TapZones.tap(x: Float, y: Float, mirrored: Boolean = false) = at(x * 1000, y * 2000, 1000, 2000, mirrored).action

    @Test fun withoutASettingTapsAreAsBefore() {
        val zones = TapZones.decode(null)
        for (y in listOf(0f, 0.2f, 0.5f, 0.8f, 1f)) {
            assertEquals(TapAction.PREVIOUS_PAGE, zones.tap(0f, y))
            assertEquals(TapAction.PREVIOUS_PAGE, zones.tap(0.299f, y))
            assertEquals(TapAction.MENU, zones.tap(0.301f, y))
            assertEquals(TapAction.MENU, zones.tap(0.5f, y))
            assertEquals(TapAction.MENU, zones.tap(0.699f, y))
            assertEquals(TapAction.NEXT_PAGE, zones.tap(0.701f, y))
            assertEquals(TapAction.NEXT_PAGE, zones.tap(1f, y))
        }
    }

    @Test fun everyReadyLayoutDoesWhatItSays() {
        val hand = TapZones(TapLayout.ONE_HAND)
        assertEquals(TapAction.PREVIOUS_PAGE, hand.tap(0.1f, 0.1f))
        assertEquals(TapAction.MENU, hand.tap(0.5f, 0.1f))
        for ((x, y) in listOf(0.9f to 0.1f, 0.1f to 0.5f, 0.5f to 0.5f, 0.1f to 0.9f, 0.5f to 0.9f)) assertEquals("$x, $y", TapAction.NEXT_PAGE, hand.tap(x, y))
        val above = TapZones(TapLayout.ABOVE_AND_BELOW)
        for (x in listOf(0.1f, 0.5f, 0.9f)) {
            assertEquals(TapAction.PREVIOUS_PAGE, above.tap(x, 0.1f))
            assertEquals(TapAction.NEXT_PAGE, above.tap(x, 0.9f))
        }
        assertEquals(TapAction.MENU, above.tap(0.5f, 0.5f))
        for (layout in TapLayout.entries) assertTrue("$layout", TapAction.MENU in TapZones(layout).actions)
    }

    @Test fun inAMangaLeftAndRightChangePlaces() {
        assertEquals(TapAction.NEXT_PAGE, TapZones().tap(0.1f, 0.5f, mirrored = true))
        assertEquals(TapAction.PREVIOUS_PAGE, TapZones().tap(0.9f, 0.5f, mirrored = true))
        assertEquals(TapAction.MENU, TapZones().tap(0.5f, 0.5f, mirrored = true))
        assertEquals(TapAction.PREVIOUS_PAGE, TapZones(TapLayout.ONE_HAND).tap(0.9f, 0.1f, mirrored = true))
    }

    @Test fun theMenuCanAlwaysBeOpened() {
        var zones = TapZones(TapLayout.OWN)
        val menu = zones.own.indexOf(TapAction.MENU)
        assertTrue(zones.isOnlyMenu(menu))
        for (part in 0..8) for (action in TapAction.entries) zones = zones.with(part, action)
        assertTrue(zones.own.toString(), TapAction.MENU in zones.own)
        // With a second one the first is free.
        val two = TapZones(TapLayout.OWN).with(0, TapAction.MENU).with(menu, TapAction.SEARCH)
        assertEquals(TapAction.SEARCH, two.own[menu])
        assertTrue(two.isOnlyMenu(0))
        assertEquals("A backup without a menu gets one", TapAction.MENU, TapZones.decode("OWN:" + List(9) { "NOTHING" }.joinToString(",")).own[4])
    }

    @Test fun whatWasChosenComesBack() {
        val zones = TapZones(TapLayout.OWN).with(8, TapAction.BACK).with(0, TapAction.NOTHING)
        assertEquals(zones, TapZones.decode(zones.encode()))
        // The own layout is not lost while a ready one is used.
        assertEquals(zones.copy(layout = TapLayout.ONE_HAND), TapZones.decode(zones.copy(layout = TapLayout.ONE_HAND).encode()))
        assertEquals(TapZones(), TapZones.decode("DIAGONAL:MENU"))
        assertEquals(TapAction.NOTHING, TapZones.decode("OWN:JUMP,MENU,MENU,MENU,MENU,MENU,MENU,MENU,MENU").own[0])
    }

    @Test fun turningDoesNotWaitAndQuotesStayWhereTheyWere() {
        fun at(zones: TapZones, x: Float, y: Float) = zones.at(x * 100, y * 100, 100, 100)
        val side = at(TapZones(), 0.1f, 0.5f)
        assertFalse(side.waits)
        assertFalse("At the edge a tap has always turned", side.opensQuotes)
        val middle = at(TapZones(), 0.5f, 0.5f)
        assertTrue(middle.waits && middle.opensQuotes)
        val hand = at(TapZones(TapLayout.ONE_HAND), 0.5f, 0.5f)
        assertTrue("Turns at once, but a quote comes first", !hand.waits && hand.opensQuotes)
        assertTrue("A bookmark at the edge", at(TapZones(TapLayout.OWN), 0.9f, 0.1f).let { it.waits && it.opensQuotes })
    }
}
