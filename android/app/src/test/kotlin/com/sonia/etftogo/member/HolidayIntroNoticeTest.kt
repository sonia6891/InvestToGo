package com.sonia.etftogo.member

import com.sonia.etftogo.billing.IntroPrice
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.ui.member.HolidayIntroNotice
import com.sonia.etftogo.ui.member.MemberPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class HolidayIntroNoticeTest {
    private val half = PlanQuote("NT$150", 150_000_000, "TWD", "月", IntroPrice("NT$75", 75_000_000, "P1M", 1))
    private val during = Instant.parse("2026-12-20T04:00:00Z")

    @Test fun halfPriceWordsAsOnIPhone() {
        val n = HolidayIntroNotice.of(during, dismissed = null, member = false, quote = half)!!
        assertEquals("年底限定｜新訂戶首月半價", n.title)
        assertEquals("怪獸會員第一個月 NT$75，之後每月 NT$150", n.line)
    }

    @Test fun endsAtMidnightTaiwanTime() {
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), HolidayIntroNotice.end)
        // 2026-12-31 23:59:59 in Taiwan: still on.
        assertEquals("年底限定｜新訂戶首月半價", HolidayIntroNotice.of(Instant.parse("2026-12-31T15:59:59Z"), null, false, half)?.title)
        // 2027-01-01 00:00 in Taiwan: gone, even if Play still listed the offer.
        assertNull(HolidayIntroNotice.of(Instant.parse("2026-12-31T16:00:00Z"), null, false, half))
    }

    @Test fun hiddenForMembersDismissalAndWithoutPlaysOffer() {
        assertNull(HolidayIntroNotice.of(during, null, member = true, quote = half))
        assertNull(HolidayIntroNotice.of(during, HolidayIntroNotice.campaign, false, half))
        assertNull(HolidayIntroNotice.of(during, null, false, half.copy(intro = null)))
        assertNull(HolidayIntroNotice.of(during, null, false, null))
        // A dismissal of another campaign does not hide this one.
        assertEquals("年底限定｜新訂戶首月半價", HolidayIntroNotice.of(during, "xmas-2025", false, half)?.title)
    }

    @Test fun otherOffersAreNamedHonestly() {
        val cheaper = half.copy(intro = IntroPrice("NT$99", 99_000_000, "P1M", 1))
        assertEquals("年底限定｜新訂戶首月優惠", HolidayIntroNotice.words(cheaper)?.title)
        val three = half.copy(intro = IntroPrice("NT$75", 75_000_000, "P1M", 3))
        assertEquals("年底限定｜新訂戶優惠", HolidayIntroNotice.words(three)?.title)
        assertEquals("怪獸會員前 3 個月每月 NT$75，之後每月 NT$150", HolidayIntroNotice.words(three)?.line)
        // A yearly quote is never spoken of.
        assertNull(HolidayIntroNotice.words(half.copy(period = "年")))
    }

    @Test fun uiTestsShowItOnlyForTheDemo() {
        val quotes = mapOf(MembershipProducts.pocketMonthly to half)
        assertNull(HolidayIntroNotice.current(testing = true, demo = false, now = during, dismissed = null, member = false, quotes = quotes))
        val demo = HolidayIntroNotice.current(true, true, Instant.parse("2027-03-01T00:00:00Z"), null, false, emptyMap())
        assertEquals(HolidayIntroNotice.words(MemberPage.introDemo[MembershipProducts.pocketMonthly]), demo)
        assertEquals("怪獸會員第一個月 NT$75，之後每月 NT$150", demo?.line)
        assertEquals("年底限定｜新訂戶首月半價", HolidayIntroNotice.current(false, false, during, null, false, quotes)?.title)
    }
}
