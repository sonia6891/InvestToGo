package com.sonia.etftogo.billing

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EntitlementTest {
    private fun bought(id: String, purchased: Boolean = true, acknowledged: Boolean = true) = OwnedPurchase(listOf(id), purchased, acknowledged, "t-$id")

    @Test
    fun theIdsAreTheIPhonesOwn() {
        val swift = File("../../App/Membership/MemberView.swift").readText()
        MembershipProducts.all.forEach { assertTrue("\"$it\"" in swift, "$it is not an iPhone product id") }
        // Google Play: lowercase letter or digit first; lowercase, digits, _ and . ; at most 40 characters.
        MembershipProducts.all.forEach { assertTrue(Regex("^[a-z0-9][a-z0-9_.]{0,39}$").matches(it), it) }
    }

    @Test
    fun nothingHeldIsNoMember() {
        val e = Entitlement.from(emptyList())
        assertFalse(e.isMember); assertTrue(e.answered); assertFalse(e.hasMemberFeatures)
    }

    @Test
    fun aPurchasedPlanMakesAMemberAndAIOnlyForTheAIPlans() {
        val pocket = Entitlement.from(listOf(bought(MembershipProducts.pocketYearly)))
        assertTrue(pocket.isMember); assertFalse(pocket.isAIMember)
        val ai = Entitlement.from(listOf(bought(MembershipProducts.aiMonthly)))
        assertTrue(ai.isMember); assertTrue(ai.isAIMember)
    }

    @Test
    fun aPendingPurchaseOrAnotherProductGivesNothing() {
        assertFalse(Entitlement.from(listOf(bought(MembershipProducts.pocketMonthly, purchased = false))).isMember)
        assertFalse(Entitlement.from(listOf(bought("some.other.product"))).isMember)
    }

    @Test
    fun anUnacknowledgedPurchaseCountsAndIsAcknowledged() {
        val list = listOf(bought(MembershipProducts.pocketMonthly, acknowledged = false), bought(MembershipProducts.aiYearly),
            bought(MembershipProducts.aiMonthly, purchased = false, acknowledged = false))
        assertTrue(Entitlement.from(list).isMember)
        assertEquals(listOf("t-${MembershipProducts.pocketMonthly}"), Entitlement.toAcknowledge(list).map { it.token })
    }

    @Test
    fun theDemoMemberHasTheFeaturesWithoutAPlan() {
        val e = Entitlement.from(emptyList(), demo = true)
        assertFalse(e.isMember); assertTrue(e.hasMemberFeatures)
    }
}
