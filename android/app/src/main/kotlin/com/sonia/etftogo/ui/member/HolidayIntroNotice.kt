package com.sonia.etftogo.ui.member

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ui.shell.LocalAppStore
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.PlanQuote
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 年底限定｜新訂戶首月半價 (使用者 2026-12-13, iPhone `HolidayIntroNotice`): a small card in the lobby and a line in
 * 通知中心, until the end of 2026-12-31 in Taiwan, about the monthly plans' first-month offer on Google Play
 * (`first-month-half`, which Play itself stops offering at that moment). Shown only to someone who could really take
 * it: no plan held, and Play lists the offer for this person ([PlanQuote.intro], which Play only returns to someone
 * eligible). The prices are always Play's own; only the UI tests' `--demo-xmas` path uses the store pictures'
 * ([MemberPage.introDemo]). A tap opens 會員; the card's ✕ hides it on this phone for the rest of the campaign.
 */
data class HolidayIntroNotice(
    /** 「年底限定｜新訂戶首月半價」. */
    val title: String,
    /** 「怪獸會員第一個月 NT$75，之後每月 NT$150」. */
    val line: String,
) {
    companion object {
        /** This campaign. A dismissal stores it, so it never hides a later one. */
        const val campaign = "xmas-2026"
        /** Where the lobby remembers the ✕ (iPhone's `UserDefaults` key): the campaign it was tapped on. */
        const val dismissedKey = "holidayIntroDismissed"
        /** Its line in 通知中心; not an 「app-」 id, so it counts as unread for everyone who sees it. */
        const val noticeID = "promo-xmas-2026-intro"
        const val noticeDay = "2026-12-13"
        /** The plan the card speaks of. */
        const val plan = "怪獸會員"
        val product: String = MembershipProducts.pocketMonthly

        /** The first moment after the campaign: 2027-01-01 00:00 in Taiwan, i.e. the end of 2026-12-31 there. */
        val end: Instant = ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneId.of("Asia/Taipei")).toInstant()

        fun inWindow(now: Instant): Boolean = now.isBefore(end)

        /** The ✕ was tapped during this campaign. */
        fun dismissed(stored: String?): Boolean = stored == campaign

        /** The card's words, or null: outside the campaign, dismissed, for someone who holds a plan, or without Play's offer. */
        fun of(now: Instant, dismissed: String?, member: Boolean, quote: PlanQuote?): HolidayIntroNotice? {
            if (!inWindow(now) || dismissed(dismissed) || member) return null
            return words(quote)
        }

        /**
         * What the card says on this phone now. UI tests never show it, whatever Play says, so the lobby they check
         * stays as it was; `--ui-testing --demo-store --demo-intro --demo-xmas` shows it with the store pictures'
         * offer whatever the date (iPhone `current`).
         */
        fun current(testing: Boolean, demo: Boolean, now: Instant, dismissed: String?, member: Boolean,
                    quotes: Map<String, PlanQuote>): HolidayIntroNotice? {
            if (testing) return if (demo && !dismissed(dismissed)) words(MemberPage.introDemo[product]) else null
            return of(now, dismissed, member, quotes[product])
        }

        /**
         * The words alone, when the 會員 page shows the offer on the monthly plan card ([PlanQuote.intro] on a monthly
         * quote). The title says 「首月半價」 only when Play's first month is exactly half the regular one (iPhone
         * `MemberPage.introBadge`).
         */
        fun words(quote: PlanQuote?): HolidayIntroNotice? {
            val q = quote ?: return null
            val intro = q.intro ?: return null
            if (q.period != "月" || intro.priceMicros <= 0 || intro.priceMicros >= q.priceMicros) return null
            val oneMonth = intro.length == "第一個月"
            val badge = when {
                !oneMonth -> "新訂戶優惠"
                intro.priceMicros * 2 == q.priceMicros -> "首月半價"
                else -> "首月優惠"
            }
            val hint = if (badge.startsWith("新訂戶")) badge else "新訂戶$badge"
            val span = if (oneMonth) intro.length else "${intro.length}每月"
            return HolidayIntroNotice("年底限定｜$hint", "$plan$span ${intro.display}，之後每月 ${q.display}")
        }
    }
}

/** [HolidayIntroNotice.current] on this phone now: Play's quotes and plan, the launch arguments, [dismissed] (the ✕'s record). */
@Composable
fun rememberHolidayNotice(dismissed: String?): HolidayIntroNotice? {
    val store = LocalAppStore.current
    val quotes by store.membership.billing.quotes.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    return HolidayIntroNotice.current(store.args.testing, store.args.demoXmas, store.data.now(), dismissed, access.isMember, quotes)
}
