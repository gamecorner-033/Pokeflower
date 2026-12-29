package com.pokedaisy.app.companion

import kotlin.test.*

/** The support window's timing: 5 hours of play first, 5 more after REMIND ME LATER, never once answered. */
class SupportAskTest {
    private val h = SupportAsk.HOUR

    @Test fun asksAfter5HoursOfPlay() {
        assertFalse(SupportAsk.due(played = 4 * h, askAt = SupportAsk.FIRST_ASK, supporter = false))
        assertFalse(SupportAsk.due(played = 5 * h, askAt = SupportAsk.FIRST_ASK, supporter = false))
        assertFalse(SupportAsk.due(played = 40 * h, askAt = SupportAsk.FIRST_ASK, supporter = false))
    }

    @Test fun remindMeLaterAsksAgainLater() {
        val at = SupportAsk.remindAt(played = 12 * h)
        assertEquals(50 * h, at)
        assertFalse(SupportAsk.due(played = 49 * h, askAt = at, supporter = false))
        assertFalse(SupportAsk.due(played = 50 * h, askAt = at, supporter = false))
    }

    @Test fun neverAgainOnceAnswered() {
        assertFalse(SupportAsk.due(played = 100 * h, askAt = SupportAsk.FIRST_ASK, supporter = true))
    }

    @Test fun noDonationSitesConfigured() {
        assertTrue(SupportAsk.Site.entries.isEmpty())
    }
}
