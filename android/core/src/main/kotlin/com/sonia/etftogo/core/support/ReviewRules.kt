package com.sonia.etftogo.core.support

import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Port of the iPhone's App/Review/ReviewPrompt.swift rules (ReviewDays, ReviewRules).

/** The days of use, as kept on this phone. */
data class ReviewDays(
    /** The first day used, `yyyy-MM-dd` (local). */
    val first: String? = null,
    /** How many distinct local days the app has been used. */
    val days: Int = 0,
    /** The last day counted. */
    val last: String? = null,
    /** The rating sheet has been asked for (once ever). */
    val asked: Boolean = false,
)

/**
 * When the store's rating sheet is asked for (使用者 2026-12-16: the third day; 2026-12-19: on Android too): once ever, on
 * the third distinct day of use, tried again on later opens up to calendar day 7 counted from the first open (day 1),
 * never after. No text of our own and no reward: the store decides whether the sheet shows.
 */
object ReviewRules {
    const val ASK_DAY = 3
    const val LAST_DAY = 7

    /** [today] counted as a day of use (once per day). */
    fun counted(state: ReviewDays, today: String): ReviewDays =
        if (state.last == today) state.copy(first = state.first ?: today)
        else state.copy(first = state.first ?: today, last = today, days = state.days + 1)

    /** Calendar day number since the first open (the first open's day is 1); null when a day cannot be read. */
    fun calendarDay(first: String, today: String): Int? {
        val start = runCatching { LocalDate.parse(first) }.getOrNull() ?: return null
        val now = runCatching { LocalDate.parse(today) }.getOrNull() ?: return null
        return ChronoUnit.DAYS.between(start, now).toInt() + 1
    }

    /** Not asked yet, the third day of use reached, and still within calendar day 7. */
    fun eligible(state: ReviewDays, today: String): Boolean {
        if (state.asked || state.days < ASK_DAY) return false
        val day = calendarDay(state.first ?: return false, today) ?: return false
        return day in 1..LAST_DAY
    }
}
