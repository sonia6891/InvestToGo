package com.sonia.etftogo.billing

import android.app.Activity
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenNote
import com.sonia.etftogo.core.models.MemoryMemberOpenVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [MembershipStore] with a fake Play ([BillingGateway]) and a fixed clock: Play's answer and the 7 days together. */
class MembershipStoreTest {
    private class FakeBilling : BillingGateway {
        override val entitlement = MutableStateFlow(Entitlement())
        override val quotes = MutableStateFlow<Map<String, PlanQuote>>(emptyMap())
        override val loading = MutableStateFlow(false)
        override val failed = MutableStateFlow(false)
        override val message = MutableStateFlow<String?>(null)
        override fun start() = Unit
        override suspend fun refresh() = true
        override suspend fun loadProducts() = true
        override suspend fun restore() = Unit
        override fun purchase(activity: Activity, productId: String) = false
        override fun clearMessage() { message.value = null }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val start = Instant.parse("2026-12-01T06:30:00Z")
    private var now = start
    private val billing = FakeBilling()
    private val vault = MemoryMemberOpenVault()
    private val store = MembershipStore(billing, scope).also { it.attach(MemberOpenDays(vault, now = { now })) }

    @AfterTest fun tearDown() = scope.cancel()

    /** 使用者 2026-12-19: 7 天到了不鎖整個 App. 「先用基本版」 brings the lobby back; the member tools and themes stay closed. */
    @Test
    fun choosingTheBasicVersionLiftsThePaywallButOpensNoMemberTool() {
        billing.entitlement.value = Entitlement(answered = true)
        now = start.plusSeconds(7 * 86_400 + 5)
        store.refreshOpen()
        assertTrue(store.paywalled.value)
        store.chooseBasic()
        assertFalse(store.paywalled.value)
        assertFalse(store.access.value.has(com.sonia.etftogo.core.models.MemberFeature.BACKTEST))
        assertFalse(store.access.value.wearsMemberSkins)
        assertFalse(store.access.value.hasAI)
    }

    @Test
    fun day8WithoutAPlanIsThePaywallAndAPurchaseLiftsIt() {
        billing.entitlement.value = Entitlement(answered = true)
        assertFalse(store.paywalled.value)
        now = start.plusSeconds(6 * 86_400 + 5)
        store.refreshOpen()
        assertFalse(store.paywalled.value, "day 7 is still open")
        now = start.plusSeconds(7 * 86_400 + 5)
        store.refreshOpen()
        assertTrue(store.paywalled.value)
        billing.entitlement.value = Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.pocketYearly), true, true, "t")))
        assertFalse(store.paywalled.value)
        // Kept on the record: a later lapse shows 「嗚…會員到期了」 (挽回).
        assertTrue(store.wasMember)
        billing.entitlement.value = Entitlement(answered = true)
        assertTrue(store.paywalled.value)
    }

    @Test
    fun day1sNoteIsDueOnceAndNeverForAMember() {
        billing.entitlement.value = Entitlement(answered = true)
        store.refreshOpen()
        assertEquals(MemberOpenNote.DAY1, store.dueNote.value)
        store.markSeen(MemberOpenNote.DAY1)
        assertNull(store.dueNote.value)
        now = start.plusSeconds(6 * 86_400 + 60)
        store.refreshOpen()
        assertEquals(MemberOpenNote.LAST_DAY, store.dueNote.value)
        billing.entitlement.value = Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.aiMonthly), true, true, "t")))
        assertNull(store.dueNote.value)
    }

    @Test
    fun aiOnSaleFollowsPlaysProducts() {
        assertFalse(store.access.value.showsAIPlan)
        billing.quotes.value = mapOf(MembershipProducts.aiMonthly to PlanQuote("NT$390", 390_000_000, "TWD", "月"))
        assertTrue(store.access.value.showsAIPlan)
    }
}
