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
    /** 「NT$1,290」: `PricingPhase.formattedPrice` of the price that keeps renewing. */
    val display: String,
    val priceMicros: Long,
    /** ISO 4217, 「TWD」. */
    val currency: String,
    /** 「月」, 「年」, 「3 個月」: from the phase's ISO 8601 billing period. */
    val period: String,
    /**
     * The new-subscriber price Play offers this person before [display] (使用者 2026-12-13: 月繳新訂戶第一個月半價),
     * null when Play offers none to them. Never made up here: it is only Play's own first pricing phase.
     */
    val intro: IntroPrice? = null,
) {
    /** 「NT$1,290 / 年」. */
    val slot: String get() = "$display / $period"
    val price: Double get() = priceMicros / 1_000_000.0

    /** 「新訂戶第一個月 NT$75，之後每月 NT$150，可隨時取消」 (iPhone's paywall line), or null without an offer. */
    val introLine: String? get() = intro?.let { "新訂戶${it.length} ${it.display}，之後${every(period)} $display，可隨時取消" }

    /** 「之後每月 NT$150」: the full price under the offer price on the plan card. */
    val afterIntro: String? get() = intro?.let { "之後${every(period)} $display" }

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

        /** 「月」 → 「每月」, 「3 個月」 → 「每 3 個月」. */
        fun every(period: String): String = if (period.first().isDigit()) "每 $period" else "每$period"
    }
}

/** Play's discounted first phase of an offer: [display] for [cycles] periods of [periodIso]. */
data class IntroPrice(val display: String, val priceMicros: Long, val periodIso: String, val cycles: Int) {
    /** 「第一個月」, 「前 3 個月」, 「第一年」, 「前 2 週」. */
    val length: String get() {
        val m = Regex("^P(\\d+)([DWMY])$").matchEntire(periodIso) ?: return "優惠期間"
        val total = m.groupValues[1].toInt() * cycles.coerceAtLeast(1)
        val unit = when (m.groupValues[2]) { "D" -> "天"; "W" -> "週"; "M" -> "個月"; else -> "年" }
        if (total == 1) return when (m.groupValues[2]) { "D" -> "第一天"; "W" -> "第一週"; "M" -> "第一個月"; else -> "第一年" }
        return "前 $total $unit"
    }
}

/**
 * Which of Play's offers to show and sell (`ProductDetails.subscriptionOfferDetails`, which lists only the offers
 * this person is eligible for: https://developer.android.com/google/play/billing/integrate). Pure, so it is tested.
 */
object OfferPick {
    /** `ProductDetails.RecurrenceMode` (billing 9.2.1: INFINITE 1, FINITE 2, NON_RECURRING 3). */
    const val INFINITE = 1
    const val FINITE = 2
    const val ONCE = 3

    data class Phase(val formatted: String, val micros: Long, val currency: String, val periodIso: String, val cycles: Int, val mode: Int)
    data class Offer(val token: String, val phases: List<Phase>)
    data class Pick(val token: String, val quote: PlanQuote)

    /**
     * A new-subscriber offer is two phases: a cheaper paid first phase, then the price that keeps renewing; the
     * cheapest such offer wins. Without one, the plan that only keeps renewing (the base plan). Anything else (a free
     * trial, several steps) is not shown as an offer: its renewing price is sold as before.
     */
    fun choose(offers: List<Offer>): Pick? {
        fun renewing(o: Offer) = o.phases.lastOrNull()?.takeIf { it.mode == INFINITE }
        val intros = offers.filter { o ->
            val last = renewing(o) ?: return@filter false
            val first = o.phases.first()
            o.phases.size == 2 && first.mode != INFINITE && first.micros in 1 until last.micros && first.currency == last.currency
        }
        intros.minByOrNull { it.phases.first().micros }?.let { o ->
            val first = o.phases.first()
            val cycles = if (first.mode == FINITE) first.cycles else 1
            return Pick(o.token, quote(o.phases.last(), IntroPrice(first.formatted, first.micros, first.periodIso, cycles)))
        }
        val base = offers.firstOrNull { it.phases.size == 1 && renewing(it) != null }
            ?: offers.firstOrNull { renewing(it) != null } ?: offers.firstOrNull() ?: return null
        val last = base.phases.lastOrNull() ?: return null
        return Pick(base.token, quote(last, null))
    }

    private fun quote(p: Phase, intro: IntroPrice?) = PlanQuote(p.formatted, p.micros, p.currency, PlanQuote.periodText(p.periodIso), intro)
}
