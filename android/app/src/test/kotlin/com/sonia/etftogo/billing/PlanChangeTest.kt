package com.sonia.etftogo.billing

import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode
import com.sonia.etftogo.billing.MembershipProducts.aiMonthly
import com.sonia.etftogo.billing.MembershipProducts.aiYearly
import com.sonia.etftogo.billing.MembershipProducts.pocketMonthly
import com.sonia.etftogo.billing.MembershipProducts.pocketYearly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanChangeTest {
    private fun held(vararg ids: String) = Entitlement.from(ids.map { OwnedPurchase(listOf(it), true, true, "t-$it") })

    @Test
    fun anUpgradeToAIIsAtOnce() {
        assertEquals(ReplacementMode.CHARGE_PRORATED_PRICE, PlanChange.mode(pocketMonthly, aiMonthly))
        assertEquals(ReplacementMode.CHARGE_PRORATED_PRICE, PlanChange.mode(pocketYearly, aiYearly))
        assertEquals(ReplacementMode.CHARGE_FULL_PRICE, PlanChange.mode(pocketMonthly, aiYearly))
        assertEquals(ReplacementMode.CHARGE_FULL_PRICE, PlanChange.mode(pocketYearly, aiMonthly))
    }

    @Test
    fun periodChangesAndDowngradesWaitForTheNextRenewal() {
        for ((from, to) in listOf(pocketMonthly to pocketYearly, pocketYearly to pocketMonthly, aiMonthly to aiYearly,
            aiYearly to aiMonthly, aiMonthly to pocketMonthly, aiYearly to pocketMonthly, aiMonthly to pocketYearly, aiYearly to pocketYearly)) {
            assertEquals(ReplacementMode.DEFERRED, PlanChange.mode(from, to), "$from -> $to")
        }
        assertNull(PlanChange.mode(pocketMonthly, pocketMonthly))
    }

    @Test
    fun theReplacementNamesTheHeldPlanAndItsToken() {
        val r = PlanChange.replacement(held(pocketMonthly), aiYearly)!!
        assertEquals(pocketMonthly, r.oldProduct); assertEquals("t-$pocketMonthly", r.oldToken); assertFalse(r.deferred)
        assertTrue(PlanChange.replacement(held(aiYearly), pocketYearly)!!.deferred)
    }

    @Test
    fun aNewMemberOrTheSamePlanReplacesNothing() {
        assertNull(PlanChange.replacement(Entitlement(answered = true), pocketMonthly))
        assertNull(PlanChange.replacement(held(pocketYearly), pocketYearly))
    }

    /** The kept answer has the plans but no purchase tokens: a plan change must wait for Play, never start a second plan. */
    @Test
    fun aHeldPlanWithoutItsTokenBlocksAPlanChange() {
        val kept = Entitlement(owned = setOf(pocketMonthly), cached = true)
        assertNull(PlanChange.replacement(kept, aiYearly))
        assertTrue(PlanChange.heldWithoutToken(kept, aiYearly))
        assertFalse(PlanChange.heldWithoutToken(kept, pocketMonthly), "the plan held: nothing is bought")
        assertFalse(PlanChange.heldWithoutToken(held(pocketMonthly), aiYearly), "Play's answer has the token")
        assertFalse(PlanChange.heldWithoutToken(Entitlement(answered = true), aiYearly), "a new member")
    }

    @Test
    fun theHeldPlanIsTheMostImportantOne() {
        assertEquals(aiYearly, PlanChange.heldProduct(setOf(pocketMonthly, aiYearly)))
        assertEquals(pocketYearly, PlanChange.heldProduct(setOf(pocketMonthly, pocketYearly)))
        assertNull(PlanChange.heldProduct(emptySet()))
    }
}
