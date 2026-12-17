package com.sonia.etftogo.billing

import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode

/**
 * Switching plan while one is held (iPhone: the App Store's subscription group does it; here each plan is its own Play
 * subscription, so a switch is a *replacement* of the held purchase, `SubscriptionProductReplacementParams`, Play Billing
 * Library 8.1+, https://developer.android.com/google/play/billing/subscriptions#change).
 *
 * The modes are chosen to behave as the iPhone does (feature guide 7.4) and as Google recommends
 * (https://developer.android.com/google/play/billing/subscriptions#replacement-recommendations, checked 2026-12-12):
 * - 怪獸會員 → 會員＋AI, same period: an upgrade, on at once, billing date kept, the difference for the rest of the period
 *   charged now: `CHARGE_PRORATED_PRICE` (Google's recommendation for "upgrading to a more expensive tier"). It is
 *   allowed only when the price per unit of time goes up, which holds for every 怪獸會員 → 會員＋AI pair.
 * - 怪獸會員 → 會員＋AI, other period: on at once, the new plan's full price charged now and the unused time of the old plan
 *   credited: `CHARGE_FULL_PRICE` (Google's example usage: "Upgrade from shorter to longer billing period"); the
 *   billing date has to move with the period, which `CHARGE_PRORATED_PRICE` would keep.
 * - 月繳 ↔ 年繳 of the same plan, and 會員＋AI → 怪獸會員: at the next renewal, as on iPhone (「下一期開始換成…，這一期照舊」):
 *   `DEFERRED` (Google's recommendation for "downgrading to a less expensive tier": the person keeps what was paid for
 *   until the next billing date).
 * The four plans are separate subscriptions, so the same-subscription limits (only CHARGE_FULL_PRICE or
 * WITHOUT_PRORATION between base plans of one subscription) do not apply.
 */
object PlanChange {
    data class Replacement(
        /** The held product being replaced (`setOldProductId`). */
        val oldProduct: String,
        /** Its purchase token (`SubscriptionUpdateParams.setOldPurchaseToken`). */
        val oldToken: String,
        /** `SubscriptionProductReplacementParams.ReplacementMode`. */
        val mode: Int,
    ) {
        /** The new plan starts at the next renewal; until then Play still reports the old one. */
        val deferred: Boolean get() = mode == ReplacementMode.DEFERRED
    }

    fun isAI(product: String) = product in MembershipProducts.ai
    fun isYearly(product: String) = product in MembershipProducts.yearly

    /** The mode for replacing [from] with [to]; null when they are the same product (nothing to change). */
    fun mode(from: String, to: String): Int? = when {
        from == to -> null
        !isAI(from) && isAI(to) -> if (isYearly(from) == isYearly(to)) ReplacementMode.CHARGE_PRORATED_PRICE else ReplacementMode.CHARGE_FULL_PRICE
        else -> ReplacementMode.DEFERRED
    }

    /**
     * What buying [target] does for this account: nothing to replace (a new member), or the held plan to replace. The
     * plan replaced is the one held that matters most (會員＋AI before 怪獸會員, 年繳 before 月繳, as [heldProduct]); null
     * also when [target] itself is held (the button says 「目前方案」 and does nothing).
     */
    fun replacement(owned: Entitlement, target: String): Replacement? {
        if (target in owned.owned) return null
        val held = heldProduct(owned.owned) ?: return null
        val token = owned.tokens[held] ?: return null
        return Replacement(held, token, mode(held, target) ?: return null)
    }

    /** A plan other than [target] is held, but Play has not given its purchase token (no [replacement] can be made). */
    fun heldWithoutToken(owned: Entitlement, target: String): Boolean {
        if (target in owned.owned) return false
        val held = heldProduct(owned.owned) ?: return false
        return owned.tokens[held] == null
    }

    /** The plan this account holds, to open the page on (iPhone `MemberPage.heldProduct`). */
    fun heldProduct(owned: Set<String>): String? =
        listOf(MembershipProducts.aiYearly, MembershipProducts.aiMonthly, MembershipProducts.pocketYearly, MembershipProducts.pocketMonthly)
            .firstOrNull { it in owned }
}
