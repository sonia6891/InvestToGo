package com.sonia.etftogo.billing

import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenInfo
import java.time.Instant

/**
 * Who may use what right now (iPhone `MembershipStore.has`, `hasAI`, `openNow`, `paywalled`, `seesAsMember`): Google
 * Play's answer ([entitlement]) put together with this phone's 7 days ([open], judged at [judgedAt], the clock never
 * earlier than the latest moment it has shown). Pure, so the paywall decision is unit-tested.
 *
 * [developer]: the 開發者帳號 (`AppStore.developer`, through [MembershipStore]). [skipsAnswer]: UI tests do not wait for Play.
 */
data class MemberAccess(
    val entitlement: Entitlement,
    val open: MemberOpenInfo,
    val judgedAt: Instant,
    val developer: Boolean = false,
    val skipsAnswer: Boolean = false,
    /** Play sells 會員＋AI here (a product came back for it). */
    val aiOnSale: Boolean = false,
    /** Play cannot be asked ([BillingGateway.gaveUp]): the kept answer in [entitlement] is final for now. */
    val playGaveUp: Boolean = false,
    /** `--ui-testing --demo-ai` (iPhone `MembershipStore.demoAI`): the AI tools open, with canned answers (`AIDemoTransport`). */
    val demoAI: Boolean = false,
    /** 「先用基本版」 was chosen on this phone ([MembershipStore.chooseBasic]): the plan page no longer takes the lobby's place. */
    val basic: Boolean = false,
) {
    /** Play's answer, or the kept one when Play cannot be asked: the paywall and the notes may be decided. */
    private val settled: Boolean get() = entitlement.answered || skipsAnswer || playGaveUp

    val isMember: Boolean get() = entitlement.isMember
    val demoMember: Boolean get() = entitlement.demo

    /** Neither a 7 days' note nor its banner: a member, the demo member or a developer. */
    val seesAsMember: Boolean get() = isMember || demoMember || developer

    /** The 7 days are running right now (checked against their end too, so the gate never stays open past it). */
    val openNow: Boolean get() = open.active && (open.end?.let { judgedAt < it } ?: false)

    /** The one gate of every 怪獸會員 feature (iPhone `has(_:)`): the 7 days open them exactly as a plan does. */
    fun has(@Suppress("UNUSED_PARAMETER") feature: MemberFeature): Boolean = isMember || demoMember || openNow || developer

    /** The AI tools: 會員＋AI only (the 7 days never open them: each answer is a paid model call). */
    val hasAI: Boolean get() = entitlement.isAIMember || developer || demoAI

    /**
     * 前 7 天的 AI 試用 (使用者 2026-12-19: 10 answers in all during the 7 days, counted by the server,
     * Backend/supabase/20261219_etftogo_ai_trial.sql): the AI screens open and the server says when the 10 are spent.
     */
    val aiTrial: Boolean get() = openNow && !hasAI

    /** 全部外觀主題 are a member's, and so the 7 days'. */
    val wearsMemberSkins: Boolean get() = isMember || openNow || developer

    /** The 會員＋AI plan card is on the page: on sale, or already held. */
    val showsAIPlan: Boolean get() = aiOnSale || entitlement.isAIMember

    /**
     * The whole app is behind the plan page: the 7 days have a start and are over (or the clock has passed their end
     * between two refreshes), the clock is not behind the start, nobody here holds a plan, and Play has answered (a
     * member never sees it flash). Never with the days off (no start).
     */
    val paywalled: Boolean get() {
        if (isMember || demoMember || developer || basic) return false
        if (!settled) return false
        val end = open.end ?: return false
        if (open.clockBehind) return false
        return open.ended || judgedAt >= end
    }

    /** The lobby's banner and the notes may show (iPhone: not before Play has answered, so a member never sees them flash). */
    val opensBanner: Boolean get() = openNow && !seesAsMember && settled
}
