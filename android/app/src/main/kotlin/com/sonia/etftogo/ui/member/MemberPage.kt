package com.sonia.etftogo.ui.member

import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.billing.IntroPrice
import com.sonia.etftogo.billing.PlanQuote
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenCopy
import com.sonia.etftogo.core.models.MemberOpenInfo
import com.sonia.etftogo.nav.AppRoute
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The 會員 page's words and sums (iPhone `App/Membership/MemberPage.swift`, plain functions read by MemberPageTest).
 * Identical to the iPhone's except where the store is named: Android says Google Play (feature guide §10).
 */
object MemberPage {
    enum class Period(val rawValue: String, val title: String) { MONTHLY("monthly", "月繳"), YEARLY("yearly", "年繳") }

    /** The paid plans (there is no free plan: after the 7 days the app needs one of them). */
    enum class Plan(val rawValue: String, val title: String) {
        POCKET("pocket", "怪獸會員"), AI("ai", "會員＋AI");

        fun product(period: Period): String = when (this) {
            POCKET -> if (period == Period.YEARLY) MembershipProducts.pocketYearly else MembershipProducts.pocketMonthly
            AI -> if (period == Period.YEARLY) MembershipProducts.aiYearly else MembershipProducts.aiMonthly
        }
        val products: List<String> get() = if (this == POCKET) MembershipProducts.pocket else MembershipProducts.ai
        /** Read out as the card's description (iPhone `Plan.detail`). */
        val detail: String get() = if (this == POCKET) MemberTools.planLine else aiPlanLine
    }

    const val subtitle = "讓我幫你把存股顧好！"

    const val dataTitle = "帳號與資料"
    const val accountRow = "帳號"
    const val accountLine = "登出、刪除帳號、管理訂閱"
    const val backupRow = "匯出備份"
    const val backupLine = "把你的紀錄存成備份檔"

    /** iPhone `MemberOpenCopy.renews`, with Google Play in place of the App Store (feature guide §10). */
    const val renews = "訂閱會自動續訂，不想用了隨時到 Google Play 的訂閱設定取消。價格以 Google Play 顯示的為準。"
    /** A subscription is the store's: one bought on iPhone does not carry over (feature guide §10). */
    const val iPhoneNote = "在 iPhone 上訂閱的方案只在 iPhone 有效；在 Android 上請用 Google Play 訂閱。"

    // Messages (iPhone `MembershipStore.message`, store named as Google Play).
    const val pendingMessage = "購買還在等確認，好了我就自動幫你打開。"
    const val purchaseFailed = "這次沒買成，等一下再試一次。"
    const val restoreFailed = "恢復購買沒成功，等一下再試一次。"
    /** A plan is held but Play has not answered yet (only the kept answer): changing plans waits for it. */
    const val planNotConfirmed = "還在向 Google Play 確認你目前的方案，請稍後再試一次。"
    const val nothingToRestore = "這個 Google 帳號沒有找到會員方案喔。"

    /** The site's pages (iPhone `MemberView.privacy`). The iPhone uses Apple's standard EULA for 條款; Android needs the
     *  site's own terms page, which is not online yet (2026-12-12: /terms/ answers 404, docs/promo/store-listing.md). */
    const val privacy = "https://investtogo.pocketjoystudio.com/privacy/"
    const val terms = "https://investtogo.pocketjoystudio.com/terms/"
    const val packageName = "com.sonia.etftogo"

    /**
     * Google Play's management page for one subscription
     * (https://developer.android.com/google/play/billing/subscriptions#deep-link: `…/subscriptions?sku=<productId>&package=<package>`),
     * or the whole list when no plan is held.
     */
    fun manageUrl(product: String?): String =
        if (product == null) "https://play.google.com/store/account/subscriptions"
        else "https://play.google.com/store/account/subscriptions?sku=$product&package=$packageName"

    /** The price shown as a label while Play has not answered (使用者 2026-12-07 pricing), never sold from. */
    val listPrice: Map<String, PlanQuote> = mapOf(
        MembershipProducts.pocketMonthly to PlanQuote("NT$150", 150_000_000, "TWD", "月"),
        MembershipProducts.aiMonthly to PlanQuote("NT$390", 390_000_000, "TWD", "月"),
        MembershipProducts.pocketYearly to PlanQuote("NT$1,290", 1_290_000_000, "TWD", "年"),
        MembershipProducts.aiYearly to PlanQuote("NT$2,990", 2_990_000_000, "TWD", "年"),
    )

    /**
     * The store pictures with `--demo-intro` (模擬器截圖): the monthly plans as Play would show them to a new subscriber
     * with the first-month offer (使用者 2026-12-13: 第一個月半價). Never sold from, like [listPrice].
     */
    val introDemo: Map<String, PlanQuote> = listPrice + mapOf(
        MembershipProducts.pocketMonthly to listPrice.getValue(MembershipProducts.pocketMonthly).copy(intro = IntroPrice("NT$75", 75_000_000, "P1M", 1)),
        MembershipProducts.aiMonthly to listPrice.getValue(MembershipProducts.aiMonthly).copy(intro = IntroPrice("NT$195", 195_000_000, "P1M", 1)),
    )

    /** The switch shows only when Play sells a yearly plan here or one is held (or the store pictures). */
    fun showsPeriods(yearlyOnSale: Boolean, demoStore: Boolean): Boolean = yearlyOnSale || demoStore

    fun offer(monthly: String, yearly: String, period: Period, yearlyAvailable: Boolean): String =
        if (period == Period.YEARLY && yearlyAvailable) yearly else monthly

    fun showsRetry(failed: Boolean, loading: Boolean, demoStore: Boolean): Boolean = failed && !loading && !demoStore

    /** 「省 X%」: 1 − yearly ÷ (12 × monthly), rounded down; null when either is missing or nothing is saved. */
    fun savePercent(monthly: Double, yearly: Double): Int? {
        if (monthly <= 0 || yearly <= 0) return null
        val percent = floor((1 - yearly / (monthly * 12)) * 100 + 1e-9).toInt()
        return percent.takeIf { it > 0 }
    }

    fun periodTitle(period: Period, save: Int?): String =
        if (period == Period.YEARLY && save != null) "${period.title} 省 $save%" else period.title

    /** 「一年付一次，平均每月 108 元」 in Taiwan dollars; the product's own price text otherwise is not attempted (null). */
    fun perMonth(quote: PlanQuote): String? {
        if (quote.currency != "TWD") return null
        return "一年付一次，平均每月 ${(quote.price / 12).roundToInt()} 元"
    }

    fun buyTitle(plan: String, yearly: Boolean, owned: Boolean, pending: Boolean = false): String {
        val period = if (yearly) Period.YEARLY.title else Period.MONTHLY.title
        if (owned) return "目前方案"
        return if (pending) "下期起改為$plan・$period" else "訂閱$plan・$period"
    }

    /** After Play accepted a plan that is not yet the one held (a change at the next renewal): what to say. */
    fun changeNotice(bought: String, owned: Set<String>): String? {
        if (bought in owned || owned.isEmpty() || bought !in MembershipProducts.all) return null
        val plan = if (bought in MembershipProducts.ai) "會員＋AI" else "怪獸會員"
        val period = if (bought in MembershipProducts.yearly) Period.YEARLY.title else Period.MONTHLY.title
        return "改好了！下一期開始換成$plan・$period，這一期照舊。"
    }

    fun finePrint(plan: String, price: String?): String = if (price == null) renews else "$plan $price。$renews"

    /** With Play's new-subscriber offer: the offer, then the full price after it, then the renewal terms. */
    fun finePrint(plan: String, quote: PlanQuote?): String =
        quote?.introLine?.let { "$plan $it。$renews" } ?: finePrint(plan, quote?.slot)

    // 前 7 天全開

    fun openBanner(info: MemberOpenInfo, open: Boolean, member: Boolean, demoMember: Boolean, answered: Boolean): String? {
        if (!open || !info.active || info.daysLeft <= 0 || member || demoMember || !answered) return null
        return "新朋友前 ${MemberOpenInfo.days} 天我全部打開・還剩 ${info.daysLeft} 天"
    }

    fun openEnds(end: String): String = "可以用到 $end。不用綁卡，時間到之後會員工具要訂閱，記帳可以繼續免費用。"

    /** The line under 怪獸會員 (iPhone `MemberView.tag`). */
    fun tag(member: Boolean, ai: Boolean): String = when {
        member && ai -> "你是會員＋AI！外觀主題隨你換"
        member -> "你是怪獸會員！外觀主題隨你換"
        else -> "看懂・規劃・回顧"
    }

    /** The paywall card's title: 「嗚…會員到期了」 for someone who was a member on this phone (挽回), else the 7 days'. */
    fun paywallTitle(wasMember: Boolean): String = if (wasMember) MemberOpenCopy.paywallLapsedTitle else MemberOpenCopy.paywallTitle

    // 怪獸會員，我能幫你做這些

    const val perksTitle = "怪獸會員，我能幫你做這些"
    const val skinsPerk = "skins"

    data class Perk(val id: String, val title: String, val line: String)

    fun perks(themes: Int): List<Perk> = listOf(
        Perk("understand", "看懂", "如果以前就每月定投，現在會有多少？（回測）"),
        Perk("plan", "規劃", "想存到目標，每月該投多少？（目標反推）"),
        Perk("review", "回顧", "每月、每年我幫你整理成績單（月報年報）"),
        Perk("alerts", "提醒", "到價了我叫你，還能看成分重疊、產業分布"),
        Perk(skinsPerk, "外觀", "$themes 款外觀隨你換"),
    )

    // 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手

    /**
     * 會員＋AI's own perks (iPhone `MemberPage.aiPerksTitle` and `aiPerks`; the owner, 2026-12-18: 「AI 的功能列出來的太弱了」):
     * every AI tool once, in the same cards as 怪獸會員's perks, each with the tool's own line ([AITools]). Shown wherever
     * the page offers 會員＋AI.
     */
    const val aiPerksTitle = "會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手"

    /** 集保 PDF 幫讀 is the import's AI reading, so it has no pitch of its own. */
    const val pdfPerkLine = "集保對帳單匯不進來時，我幫你讀"

    /** One per AI kind, its id the service's kind ([AIKind.raw]). */
    fun aiPerks(): List<Perk> {
        fun tool(kind: AIKind, id: String) = AITools.all.single { it.id == id }.let { Perk(kind.raw, it.title, it.pitch) }
        return listOf(
            tool(AIKind.ASK, "ask"),
            tool(AIKind.CHECKUP, "checkup"),
            tool(AIKind.VOICE_ENTRY, "voice"),
            tool(AIKind.EXPLAIN_DIVIDEND, "explainDividend"),
            tool(AIKind.PROSPECTUS, "prospectus"),
            Perk(AIKind.PDF_HOLDINGS.raw, "集保 PDF 幫讀", pdfPerkLine),
            tool(AIKind.NARRATIVE, "narrative"),
        )
    }

    // What each plan has

    data class CompareRow(val title: String, val pocket: Boolean, val ai: Boolean, val features: List<MemberFeature>, val detail: String? = null)

    val compareRows: List<CompareRow> = listOf(
        CompareRow("基本功能", true, true, emptyList(), "記帳・配息・圖鑑・對戰"),
        CompareRow("回測・目標反推", true, true, listOf(MemberFeature.BACKTEST, MemberFeature.GOAL_PLANNER)),
        CompareRow("月報年報", true, true, listOf(MemberFeature.REPORT)),
        CompareRow("到價提醒", true, true, listOf(MemberFeature.PRICE_ALERTS)),
        CompareRow("成分重疊・產業分布", true, true, listOf(MemberFeature.OVERLAP, MemberFeature.INDUSTRY)),
        CompareRow("更多研究工具", true, true,
            listOf(MemberFeature.ACTIVE_TRACKING, MemberFeature.SCENARIOS, MemberFeature.VALUE_ANALYSIS, MemberFeature.REVERSE_LOOKUP),
            "主動式追蹤・多情境試算・價值分析・成分股反查"),
        CompareRow("全部外觀主題", true, true, emptyList()),
        CompareRow("7 個 AI 幫手", false, true, emptyList(), "問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳・PDF 幫讀"),
    )

    fun rows(showsAI: Boolean): List<CompareRow> = if (showsAI) compareRows else compareRows.filter { it.pocket }
    fun columns(showsAI: Boolean): List<String> = if (showsAI) listOf("怪獸", "＋AI") else listOf("怪獸")
    fun compareTitle(showsAI: Boolean): String = if (showsAI) "兩種方案比一比" else "怪獸會員有什麼"

    /** What TalkBack reads for a row (iPhone `MemberPage.speech`). */
    fun speech(row: CompareRow, showsAI: Boolean): String {
        fun say(has: Boolean) = if (has) "有" else "沒有"
        val parts = mutableListOf("怪獸會員${say(row.pocket)}")
        if (showsAI) parts += "會員＋AI ${say(row.ai)}"
        val name = row.detail?.let { "${row.title}，$it" } ?: row.title
        return "$name：" + parts.joinToString("，")
    }

    /** The one line on each plan's card that says how the two differ (使用者 2026-12-19: people could not tell them apart). */
    fun planNote(plan: Plan): String = if (plan == Plan.POCKET) "全部工具和外觀主題" else "怪獸會員全部，再加 7 個 AI 幫手"

    /** 會員＋AI's line (iPhone `AITool.planLine`). */
    const val aiPlanLine = "怪獸會員全部功能・問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳"
}

/** The 怪獸會員 tools and where each opens (iPhone `MemberTools`). */
object MemberTools {
    fun route(feature: MemberFeature): AppRoute = when (feature) {
        MemberFeature.OVERLAP -> AppRoute.Exposure
        MemberFeature.ACTIVE_TRACKING -> AppRoute.ActiveTracking
        MemberFeature.SCENARIOS -> AppRoute.Combo
        MemberFeature.GOAL_PLANNER -> AppRoute.GoalPlanner
        MemberFeature.REPORT -> AppRoute.Report
        MemberFeature.BACKTEST -> AppRoute.Backtest
        MemberFeature.PRICE_ALERTS -> AppRoute.PriceAlerts
        MemberFeature.VALUE_ANALYSIS -> AppRoute.ValueAnalysis
        MemberFeature.REVERSE_LOOKUP -> AppRoute.StockLookup
        MemberFeature.INDUSTRY -> AppRoute.Industry
    }

    fun short(feature: MemberFeature): String = when (feature) {
        MemberFeature.OVERLAP -> "成分重疊"
        MemberFeature.ACTIVE_TRACKING -> "主動式追蹤"
        MemberFeature.SCENARIOS -> "多情境試算"
        MemberFeature.GOAL_PLANNER -> "目標反推"
        MemberFeature.REPORT -> "月報年報"
        MemberFeature.BACKTEST -> "回測"
        MemberFeature.PRICE_ALERTS -> "到價提醒"
        MemberFeature.VALUE_ANALYSIS -> "價值分析"
        MemberFeature.REVERSE_LOOKUP -> "成分股反查"
        MemberFeature.INDUSTRY -> "產業分布"
    }

    val listed: List<MemberFeature> get() = MemberFeature.entries

    val planLine: String get() = (listed.map(::short) + "全部外觀主題").joinToString("・")
}
