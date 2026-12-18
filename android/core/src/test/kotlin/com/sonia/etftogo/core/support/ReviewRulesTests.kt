package com.sonia.etftogo.core.support

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The rating sheet's days (iPhone ReviewPromptTests). */
class ReviewRulesTests {
    @Test fun aDayCountsOnce() {
        var s = ReviewRules.counted(ReviewDays(), "2026-12-19")
        s = ReviewRules.counted(s, "2026-12-19")
        assertEquals(ReviewDays(first = "2026-12-19", days = 1, last = "2026-12-19"), s)
        s = ReviewRules.counted(s, "2026-12-21")
        assertEquals(2, s.days)
        assertEquals("2026-12-19", s.first)
    }

    @Test fun asksOnTheThirdDayOfUseUpToCalendarDaySeven() {
        var s = ReviewDays()
        for (day in listOf("2026-12-19", "2026-12-20")) s = ReviewRules.counted(s, day)
        assertFalse(ReviewRules.eligible(s, "2026-12-20"), "Two days of use")
        s = ReviewRules.counted(s, "2026-12-25")
        assertTrue(ReviewRules.eligible(s, "2026-12-25"), "Third day of use, calendar day 7")
        assertFalse(ReviewRules.eligible(s, "2026-12-26"), "Calendar day 8: never after")
        assertFalse(ReviewRules.eligible(s.copy(asked = true), "2026-12-25"), "Once ever")
        assertFalse(ReviewRules.eligible(s.copy(first = "x"), "2026-12-25"))
        assertFalse(ReviewRules.eligible(s, "2026-12-01"), "The clock went back")
    }

    @Test fun calendarDayOneIsTheFirstOpen() {
        assertEquals(1, ReviewRules.calendarDay("2026-12-19", "2026-12-19"))
        assertEquals(7, ReviewRules.calendarDay("2026-12-19", "2026-12-25"))
        assertEquals(14, ReviewRules.calendarDay("2026-12-19", "2027-01-01"))
    }
}
