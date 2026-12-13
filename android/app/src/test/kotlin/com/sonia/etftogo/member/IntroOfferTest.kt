package com.sonia.etftogo.member

import com.sonia.etftogo.billing.IntroPrice
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.OfferPick
import com.sonia.etftogo.billing.OfferPick.FINITE
import com.sonia.etftogo.billing.OfferPick.INFINITE
import com.sonia.etftogo.billing.OfferPick.ONCE
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.ui.member.MemberPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 使用者 2026-12-13: 月繳新訂戶第一個月半價, shown only when Play itself offers it, with the full price stated. */
class IntroOfferTest {
    private fun phase(text: String, ntd: Long, period: String = "P1M", cycles: Int = 0, mode: Int = INFINITE) =
        OfferPick.Phase(text, ntd * 1_000_000, "TWD", period, cycles, mode)

    private val base = OfferPick.Offer("base", listOf(phase("NT$150", 150)))
    private val halfFirstMonth = OfferPick.Offer("intro", listOf(phase("NT$75", 75, cycles = 1, mode = FINITE), phase("NT$150", 150)))

    @Test fun eligiblePersonGetsTheOfferAndItsToken() {
        val pick = OfferPick.choose(listOf(base, halfFirstMonth))!!
        assertEquals("intro", pick.token)
        assertEquals("NT$150", pick.quote.display)
        assertEquals("月", pick.quote.period)
        assertEquals(IntroPrice("NT$75", 75_000_000, "P1M", 1), pick.quote.intro)
        assertEquals("新訂戶第一個月 NT$75，之後每月 NT$150，可隨時取消", pick.quote.introLine)
        assertEquals("之後每月 NT$150", pick.quote.afterIntro)
    }

    @Test fun withoutAnOfferFromPlayNothingChanges() {
        // Play leaves the offer out for someone who is not eligible: only the base plan comes back.
        val pick = OfferPick.choose(listOf(base))!!
        assertEquals("base", pick.token)
        assertNull(pick.quote.intro)
        assertNull(pick.quote.introLine)
        assertEquals("NT$150 / 月", pick.quote.slot)
    }

    @Test fun offerListedFirstOrLastIsFoundTheSame() {
        assertEquals("intro", OfferPick.choose(listOf(halfFirstMonth, base))!!.token)
    }

    @Test fun singlePaymentPhaseCountsAsOnePeriod() {
        val once = OfferPick.Offer("once", listOf(phase("NT$75", 75, mode = ONCE), phase("NT$150", 150)))
        assertEquals("第一個月", OfferPick.choose(listOf(base, once))!!.quote.intro!!.length)
    }

    @Test fun cheapestOfferWinsAndLengthsReadNaturally() {
        val three = OfferPick.Offer("three", listOf(phase("NT$100", 100, cycles = 3, mode = FINITE), phase("NT$150", 150)))
        assertEquals("intro", OfferPick.choose(listOf(three, halfFirstMonth, base))!!.token)
        assertEquals("前 3 個月", IntroPrice("NT$100", 100_000_000, "P1M", 3).length)
        assertEquals("第一年", IntroPrice("NT$900", 900_000_000, "P1Y", 1).length)
        assertEquals("前 2 週", IntroPrice("NT$10", 10_000_000, "P1W", 2).length)
    }

    @Test fun freeTrialsAndOddOffersAreNotShownAsTheOffer() {
        val free = OfferPick.Offer("free", listOf(phase("免費", 0, period = "P3D", mode = ONCE), phase("NT$150", 150)))
        val dearer = OfferPick.Offer("dearer", listOf(phase("NT$200", 200, cycles = 1, mode = FINITE), phase("NT$150", 150)))
        val steps = OfferPick.Offer("steps", listOf(phase("NT$50", 50, cycles = 1, mode = FINITE), phase("NT$75", 75, cycles = 1, mode = FINITE), phase("NT$150", 150)))
        val pick = OfferPick.choose(listOf(free, dearer, steps, base))!!
        assertEquals("base", pick.token)
        assertNull(pick.quote.intro)
    }

    @Test fun yearlyPlanIsUntouched() {
        val yearly = OfferPick.Offer("y", listOf(phase("NT$1,290", 1290, period = "P1Y")))
        val pick = OfferPick.choose(listOf(yearly))!!
        assertEquals("NT$1,290 / 年", pick.quote.slot)
        assertNull(pick.quote.intro)
        assertNull(OfferPick.choose(emptyList()))
    }

    @Test fun finePrintStatesTheFullPrice() {
        val quote = PlanQuote("NT$150", 150_000_000, "TWD", "月", IntroPrice("NT$75", 75_000_000, "P1M", 1))
        val text = MemberPage.finePrint("怪獸會員", quote)
        assertEquals("怪獸會員 新訂戶第一個月 NT$75，之後每月 NT$150，可隨時取消。${MemberPage.renews}", text)
        assertEquals("怪獸會員 NT$150 / 月。${MemberPage.renews}", MemberPage.finePrint("怪獸會員", quote.copy(intro = null)))
        assertEquals(MemberPage.renews, MemberPage.finePrint("怪獸會員", null as PlanQuote?))
        assertEquals("每 3 個月", PlanQuote.every("3 個月"))
    }

    @Test fun demoShowsHalfPriceFirstMonthOnMonthlyOnly() {
        val demo = MemberPage.introDemo
        assertEquals("新訂戶第一個月 NT$75，之後每月 NT$150，可隨時取消", demo.getValue(MembershipProducts.pocketMonthly).introLine)
        assertEquals("新訂戶第一個月 NT$195，之後每月 NT$390，可隨時取消", demo.getValue(MembershipProducts.aiMonthly).introLine)
        assertTrue(MembershipProducts.yearly.all { demo.getValue(it).intro == null })
        // Half of the list price, as decided.
        listOf(MembershipProducts.pocketMonthly, MembershipProducts.aiMonthly).forEach {
            val q = demo.getValue(it)
            assertEquals(q.priceMicros / 2, q.intro!!.priceMicros)
        }
    }
}
