package com.sonia.etftogo.billing

/**
 * The paid plans' product ids, identical to the iPhone's (App/Membership/MemberView.swift `MembershipProducts`).
 *
 * How they map onto Google Play: **four subscriptions**, one per iPhone product, each with a single base plan
 * (`monthly` or `yearly`, auto-renewing). That keeps every id exactly as on the App Store and on the AI server
 * (`etftogo-ai` checks the product id). The other layout, one subscription per tier with monthly/yearly base plans, would
 * need ids like `tw.sonia.etftogo.member.pocket` plus a base plan id, which no longer match iOS. Play allows these ids:
 * a product id starts with a lowercase letter or digit, may hold lowercase letters, digits, `_` and `.`, at most 40
 * characters (https://support.google.com/googleplay/android-developer/answer/140504, checked 2026-12-11); the longest
 * here is 38. Switching plan (月繳 ↔ 年繳, 怪獸會員 ↔ 會員＋AI) is a subscription replacement in the purchase flow.
 *
 * Prices are set in Play Console (使用者 2026-12-07: 怪獸會員 NT$150／月、NT$1,290／年；會員＋AI NT$390／月、NT$2,990／年) and
 * are never written into the app: the plan page shows what Play returns.
 */
object MembershipProducts {
    const val pocketMonthly = "tw.sonia.etftogo.member.pocket.monthly"
    const val pocketYearly = "tw.sonia.etftogo.member.pocket.yearly"
    const val aiMonthly = "tw.sonia.etftogo.member.ai.monthly"
    const val aiYearly = "tw.sonia.etftogo.member.ai.yearly"

    /** 怪獸會員's two periods, and 會員＋AI's. */
    val pocket = listOf(pocketMonthly, pocketYearly)
    val ai = listOf(aiMonthly, aiYearly)
    val yearly = listOf(pocketYearly, aiYearly)
    /** Every plan that makes a member. */
    val all = listOf(pocketMonthly, aiMonthly, pocketYearly, aiYearly)
}

/** What one purchase from Play says, reduced to what the entitlement needs (testable without Play). */
data class OwnedPurchase(
    val products: List<String>,
    /** `Purchase.PurchaseState.PURCHASED`; a PENDING purchase gives nothing yet. */
    val purchased: Boolean,
    val acknowledged: Boolean,
    val token: String,
    /**
     * `Purchase.isSuspended`: bought but not active (paused, or paused after a declined payment); gives nothing until
     * Play resumes it (https://developer.android.com/reference/com/android/billingclient/api/Purchase#isSuspended()).
     */
    val suspended: Boolean = false,
    /** `Purchase.isAutoRenewing`: false once cancelled (still held until the period ends). */
    val autoRenewing: Boolean = true,
)

/**
 * Whether this Google account has a membership (iPhone `MembershipStore.owned`/`isMember`/`isAIMember`). Membership is
 * what Play's current purchases say (no server, spec 7.9). [demo] is `--ui-testing --demo-member`.
 */
data class Entitlement(
    val owned: Set<String> = emptySet(),
    val answered: Boolean = false,
    val demo: Boolean = false,
    /** The purchase token of each plan held (the old purchase a plan change replaces, [PlanChange]). */
    val tokens: Map<String, String> = emptyMap(),
    /** The plans are the last ones Play confirmed on this phone ([EntitlementCache]), not a fresh answer. */
    val cached: Boolean = false,
) {
    val isMember: Boolean get() = owned.isNotEmpty()
    val isAIMember: Boolean get() = owned.any { it in MembershipProducts.ai }
    /** A plan is held or the demo member (the 3 days and the developer account are added by [MemberAccess]). */
    val hasMemberFeatures: Boolean get() = isMember || demo

    companion object {
        /**
         * The plans held, from Play's purchase list: purchased (not pending) purchases of our products. An unacknowledged
         * purchase still counts (it is acknowledged right after); Play refunds it after 3 days if that never happens.
         */
        fun from(purchases: List<OwnedPurchase>, demo: Boolean = false): Entitlement {
            val active = purchases.filter { it.purchased && !it.suspended }
            val tokens = active.flatMap { p -> p.products.filter { it in MembershipProducts.all }.map { it to p.token } }.toMap()
            return Entitlement(tokens.keys, answered = true, demo = demo, tokens = tokens)
        }

        /** Purchases to acknowledge: ours, purchased, not yet acknowledged. */
        fun toAcknowledge(purchases: List<OwnedPurchase>): List<OwnedPurchase> =
            purchases.filter { p -> p.purchased && !p.acknowledged && p.products.any { it in MembershipProducts.all } }
    }
}
