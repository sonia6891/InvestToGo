package com.sonia.etftogo.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

/**
 * What the screens and [com.sonia.etftogo.AppStore] use of Google Play Billing, behind an interface so the decisions
 * around it are tested without Play ([BillingRepository] is the real one).
 */
interface BillingGateway {
    /** The plans this Google account holds right now. */
    val entitlement: StateFlow<Entitlement>
    /** Play's price of each plan it returned (a plan Play does not return is not offered). */
    val quotes: StateFlow<Map<String, PlanQuote>>
    /** Play is being asked for the plans. */
    val loading: StateFlow<Boolean>
    /** Play did not answer, or answered without 怪獸會員 (iPhone `MembershipStore.failed`: 「再試一次」). */
    val failed: StateFlow<Boolean>
    /** The last thing to tell the person (iPhone `MembershipStore.message`). */
    val message: StateFlow<String?>
    /**
     * Play cannot be asked here (no Google Play services, no connection, or no answer in time): the kept answer
     * ([EntitlementCache]) decides, and without a kept plan the 3 days' end locks the app as usual.
     */
    val gaveUp: StateFlow<Boolean> get() = neverGivesUp

    fun start()
    /** Reads the purchases again; false when Play could not be asked. */
    suspend fun refresh(): Boolean
    suspend fun loadProducts(): Boolean
    /** 恢復購買: asks Google Play again for this account's subscriptions and says when there is none. */
    suspend fun restore()
    /** Play's purchase sheet for [productId], replacing the plan held when there is one ([PlanChange]). */
    fun purchase(activity: Activity, productId: String): Boolean
    fun clearMessage()

    companion object {
        private val neverGivesUp: StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false)
    }
}

/** A plan's price as Play states it (iPhone `MemberPage.Quote`). */
data class PlanQuote(
    /** 「NT$1,290」: `PricingPhase.formattedPrice`. */
    val display: String,
    val priceMicros: Long,
    /** ISO 4217, 「TWD」. */
    val currency: String,
    /** 「月」, 「年」, 「3 個月」: from the phase's ISO 8601 billing period. */
    val period: String,
) {
    /** 「NT$1,290 / 年」. */
    val slot: String get() = "$display / $period"
    val price: Double get() = priceMicros / 1_000_000.0

    companion object {
        /** `P1M` → 「月」, `P1Y` → 「年」, `P3M` → 「3 個月」, `P1W` → 「週」 (iPhone `MemberView.period`). */
        fun periodText(iso: String): String {
            val m = Regex("^P(\\d+)([DWMY])$").matchEntire(iso) ?: return "期"
            val n = m.groupValues[1].toInt()
            val unit = when (m.groupValues[2]) {
                "D" -> "天"; "W" -> "週"; "M" -> if (n == 1) "月" else "個月"; else -> "年"
            }
            return if (n == 1) unit else "$n $unit"
        }
    }
}
