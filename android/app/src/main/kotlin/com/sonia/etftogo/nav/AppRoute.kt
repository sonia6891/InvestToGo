package com.sonia.etftogo.nav

import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.YearMonth
import kotlinx.serialization.Serializable

/** The five places the lobby and the quick pick open (iPhone `Feature`, spec 4.1). Each is the first screen above the lobby. */
enum class Feature(val rawValue: String, val title: String, val art: SkinArtName) {
    FIND("find", "找 ETF", SkinArtName.FIND),
    DIVIDENDS("dividends", "配息", SkinArtName.DIVIDENDS),
    POCKET("pocket", "怪獸", SkinArtName.POCKET_ICON),
    TOOLS("tools", "工具", SkinArtName.TOOLS),
    ACHIEVEMENTS("achievements", "成就", SkinArtName.ACHIEVEMENTS);

    companion object {
        fun of(raw: String): Feature? = entries.firstOrNull { it.rawValue == raw }
    }
}

/** The lobby: the navigation root, below every route (iPhone `RootView`'s `LobbyView`). Not an `AppRoute` case. */
@Serializable data object Lobby

/** "2026-12" for a [YearMonth] route argument (routes carry only strings, numbers and booleans). */
fun YearMonth.routeText(): String = "%04d-%02d".format(year, month)
fun yearMonthOf(text: String): YearMonth = text.split("-").let { YearMonth(it[0].toInt(), it[1].toInt()) }

/**
 * Every screen above the lobby: one case per iPhone `AppRoute` case (App/HomeScreens.swift), same names in UpperCamel.
 * Arguments keep their iPhone names; UUIDs travel as their string, `YearMonth` as "yyyy-MM", `Feature` as its raw value.
 * The iPhone also pushes `Fund` values for 詳情: Android uses [FundDetail] with the code.
 *
 * Adding a case: add it here, to [iosName], [title] (and [barTitle]/[hidesGameBar] if it differs), register nothing
 * else: `AppNavHost` registers every subclass from [all], and `RouteScreen` must handle it (the `when` is exhaustive).
 */
@Serializable
sealed interface AppRoute {
    @Serializable data class Feature(val feature: String) : AppRoute {
        constructor(feature: com.sonia.etftogo.nav.Feature) : this(feature.rawValue)
        val value: com.sonia.etftogo.nav.Feature get() = com.sonia.etftogo.nav.Feature.of(feature) ?: com.sonia.etftogo.nav.Feature.FIND
    }
    @Serializable data object DcaHistory : AppRoute
    @Serializable data object Overview : AppRoute
    @Serializable data class MonthDividends(val next: Boolean) : AppRoute
    @Serializable data object Notices : AppRoute
    @Serializable data object Settings : AppRoute
    @Serializable data object Sources : AppRoute
    @Serializable data object Privacy : AppRoute
    @Serializable data object About : AppRoute
    @Serializable data object Account : AppRoute
    /** 設定 › 快速登入: App 上鎖, biometrics and 圖案密碼 (iPhone `quickLogin`, owner 2026-12-17). */
    @Serializable data object QuickLogin : AppRoute
    @Serializable data object RecentDividends : AppRoute
    @Serializable data object YearDividends : AppRoute
    @Serializable data class DividendDetail(val id: String) : AppRoute
    @Serializable data class DividendForm(val id: String? = null, val symbol: String? = null, val officialEx: String? = null, val holding: String? = null) : AppRoute
    @Serializable data class DividendDone(val id: String) : AppRoute
    @Serializable data class HoldingDetail(val id: String) : AppRoute
    @Serializable data class HoldingForm(val id: String? = null, val symbol: String? = null) : AppRoute
    @Serializable data object TradeForm : AppRoute
    @Serializable data object Watchlist : AppRoute
    @Serializable data class Basis(val symbol: String) : AppRoute
    @Serializable data class DexCard(val symbol: String) : AppRoute
    @Serializable data object DexBook : AppRoute
    @Serializable data class FundDetail(val symbol: String) : AppRoute
    @Serializable data object Plan : AppRoute
    @Serializable data object Goal : AppRoute
    @Serializable data object Calculator : AppRoute
    @Serializable data object Comparison : AppRoute
    @Serializable data object Exposure : AppRoute
    @Serializable data object Backup : AppRoute
    @Serializable data object Broker : AppRoute
    @Serializable data object Connection : AppRoute
    @Serializable data object Reminders : AppRoute
    @Serializable data object Member : AppRoute
    @Serializable data object Skins : AppRoute
    @Serializable data object GoalPlanner : AppRoute
    @Serializable data object Backtest : AppRoute
    @Serializable data object ActiveTracking : AppRoute
    @Serializable data object Report : AppRoute
    @Serializable data object PriceAlerts : AppRoute
    @Serializable data class PriceAlert(val symbol: String) : AppRoute
    /** Debug builds only (iPhone `#if DEBUG`). */
    @Serializable data object SkinKitPreview : AppRoute
    /** Debug builds only. */
    @Serializable data object WidgetPreview : AppRoute
    @Serializable data object BattleHome : AppRoute
    @Serializable data class DeckBuilder(val preselect: String? = null, val challenge: String? = null) : AppRoute
    @Serializable data class BattleReplay(val id: String) : AppRoute
    @Serializable data class CardTraining(val code: String) : AppRoute
    @Serializable data class Challenge(val code: String) : AppRoute
    @Serializable data object FaceToFace : AppRoute
    /** 對戰首頁「訓練卡片」打開的挑卡頁（iPhone `trainingPicker`，使用者 2026-12-13 導覽改版），挑一張再進它的 [CardTraining]。 */
    @Serializable data object TrainingPicker : AppRoute
    @Serializable data object DividendCalendar : AppRoute
    @Serializable data class HoldingDividends(val id: String) : AppRoute
    @Serializable data class TradesMonth(val month: String) : AppRoute
    @Serializable data object Combo : AppRoute
    @Serializable data class ComboAdding(val symbol: String) : AppRoute
    @Serializable data object ComboSettings : AppRoute
    @Serializable data object ComboResult : AppRoute
    @Serializable data object Trades : AppRoute
    @Serializable data object Allocation : AppRoute
    @Serializable data object AskPocket : AppRoute
    @Serializable data object Checkup : AppRoute
    @Serializable data class DividendExplain(val code: String) : AppRoute
    @Serializable data class PocketNarrative(val month: String) : AppRoute
    @Serializable data object MemberAI : AppRoute
    @Serializable data object Prospectus : AppRoute
    @Serializable data object HoldingsPDF : AppRoute
    @Serializable data object VoiceEntry : AppRoute
    @Serializable data object CoinShop : AppRoute
    @Serializable data object StockLookup : AppRoute
    @Serializable data object Industry : AppRoute
    @Serializable data object ValueAnalysis : AppRoute
    @Serializable data class FundValue(val symbol: String) : AppRoute
    /**
     * One ETF's holdings on a page of their own (iPhone `ComponentsView`, which 三檔比較's overlap panel pushes with a
     * `NavigationLink(destination:)` rather than an `AppRoute` case): a page pushed the same way here.
     */
    @Serializable data class Components(val symbol: String) : AppRoute
}

/** The iPhone case name, e.g. "dividendForm" (placeholders show it; PARITY.md lists by it). */
val AppRoute.iosName: String get() = this::class.simpleName!!.replaceFirstChar { it.lowercase() }

/** One value of every case, in the iPhone's order: the route list a test checks against App/HomeScreens.swift. */
val allRouteSamples: List<AppRoute> = listOf(
    AppRoute.Feature(Feature.FIND), AppRoute.DcaHistory, AppRoute.Overview, AppRoute.MonthDividends(false), AppRoute.Notices,
    AppRoute.Settings, AppRoute.Sources, AppRoute.Privacy, AppRoute.About, AppRoute.Account, AppRoute.QuickLogin, AppRoute.RecentDividends,
    AppRoute.YearDividends, AppRoute.DividendDetail("x"), AppRoute.DividendForm(), AppRoute.DividendDone("x"),
    AppRoute.HoldingDetail("x"), AppRoute.HoldingForm(), AppRoute.TradeForm, AppRoute.Watchlist, AppRoute.Basis("0050"),
    AppRoute.DexCard("0050"), AppRoute.DexBook, AppRoute.FundDetail("0050"), AppRoute.Plan, AppRoute.Goal, AppRoute.Calculator,
    AppRoute.Comparison, AppRoute.Exposure, AppRoute.Backup, AppRoute.Broker, AppRoute.Connection, AppRoute.Reminders,
    AppRoute.Member, AppRoute.Skins, AppRoute.GoalPlanner, AppRoute.Backtest, AppRoute.ActiveTracking, AppRoute.Report,
    AppRoute.PriceAlerts, AppRoute.PriceAlert("0050"), AppRoute.SkinKitPreview, AppRoute.WidgetPreview, AppRoute.BattleHome,
    AppRoute.DeckBuilder(), AppRoute.BattleReplay("demo-battle"), AppRoute.CardTraining("0050"), AppRoute.Challenge("123456"),
    AppRoute.FaceToFace, AppRoute.TrainingPicker, AppRoute.DividendCalendar, AppRoute.HoldingDividends("x"), AppRoute.TradesMonth("2026-12"),
    AppRoute.Combo, AppRoute.ComboAdding("0050"), AppRoute.ComboSettings, AppRoute.ComboResult, AppRoute.Trades,
    AppRoute.Allocation, AppRoute.AskPocket, AppRoute.Checkup, AppRoute.DividendExplain("0050"), AppRoute.PocketNarrative("2026-11"),
    AppRoute.MemberAI, AppRoute.Prospectus, AppRoute.HoldingsPDF, AppRoute.VoiceEntry, AppRoute.CoinShop, AppRoute.StockLookup,
    AppRoute.Industry, AppRoute.ValueAnalysis, AppRoute.FundValue("0050"),
)

/** Pages the iPhone pushes as a view of their own rather than an `AppRoute` case (see [AppRoute.Components]). */
val pushedPageSamples: List<AppRoute> = listOf(AppRoute.Components("0050"))

/** The screen's own title (iPhone navigation titles), shown by placeholders. */
val AppRoute.title: String
    get() = when (this) {
        is AppRoute.Feature -> value.title
        AppRoute.DcaHistory -> "定投紀錄"
        AppRoute.Overview -> "資產總覽"
        is AppRoute.MonthDividends -> "本月股息"
        AppRoute.Notices -> "通知中心"
        AppRoute.Settings -> "設定"
        AppRoute.Sources -> "資料來源"
        AppRoute.Privacy -> "隱私與安全"
        AppRoute.About -> "關於存股獸"
        AppRoute.Account -> "帳號與雲端備份"
        AppRoute.QuickLogin -> "快速登入"
        AppRoute.RecentDividends -> "近期配息"
        AppRoute.YearDividends -> "年度配息統計"
        is AppRoute.DividendDetail -> "配息明細"
        is AppRoute.DividendForm -> if (id == null) "新增配息" else "編輯配息"
        is AppRoute.DividendDone -> "確認入帳"
        is AppRoute.HoldingDetail -> "持有明細"
        is AppRoute.HoldingForm -> if (id == null) "新增持有" else "編輯持有"
        AppRoute.TradeForm -> "記一筆交易"
        AppRoute.Watchlist -> "我的自選"
        is AppRoute.Basis -> "分類依據"
        is AppRoute.DexCard -> "圖鑑卡"
        AppRoute.DexBook -> "圖鑑"
        is AppRoute.FundDetail -> "ETF 詳情"
        AppRoute.Plan -> "定期定額試算"
        AppRoute.Goal -> "領息目標"
        AppRoute.Calculator -> "股息複利"
        AppRoute.Comparison -> "三檔比較"
        AppRoute.Exposure -> "持股透視"
        AppRoute.Backup -> "備份與雲端"
        AppRoute.Broker -> "券商匯入"
        AppRoute.Connection -> "進階連線"
        AppRoute.Reminders -> "提醒中心"
        AppRoute.Member -> "訂閱方案"
        AppRoute.Skins -> "外觀主題"
        AppRoute.GoalPlanner -> "存錢目標反推"
        AppRoute.Backtest -> "回測"
        AppRoute.ActiveTracking -> "主動式 ETF 追蹤"
        AppRoute.Report -> "怪獸月報"
        AppRoute.PriceAlerts -> "到價提醒"
        is AppRoute.PriceAlert -> "到價提醒"
        AppRoute.SkinKitPreview -> "外觀元件預覽"
        AppRoute.WidgetPreview -> "連續定投小工具"
        AppRoute.BattleHome -> "對戰"
        is AppRoute.DeckBuilder -> "挑牌組"
        is AppRoute.BattleReplay -> "對戰回放"
        is AppRoute.CardTraining -> "卡牌訓練"
        is AppRoute.Challenge -> "應戰"
        AppRoute.FaceToFace -> "面對面對戰"
        AppRoute.TrainingPicker -> "訓練"
        AppRoute.DividendCalendar -> "配息行事曆"
        is AppRoute.HoldingDividends -> "配息紀錄"
        is AppRoute.TradesMonth -> "交易紀錄"
        AppRoute.Combo -> "組合試算"
        is AppRoute.ComboAdding -> "組合試算"
        AppRoute.ComboSettings -> "組合試算設定"
        AppRoute.ComboResult -> "組合試算結果"
        AppRoute.Trades -> "交易紀錄"
        AppRoute.Allocation -> "資產配置"
        AppRoute.AskPocket -> "問怪獸"
        AppRoute.Checkup -> "組合體檢"
        is AppRoute.DividendExplain -> "配息白話解讀"
        is AppRoute.PocketNarrative -> "怪獸戰報"
        AppRoute.MemberAI -> "會員＋AI"
        AppRoute.Prospectus -> "說明書重點"
        AppRoute.HoldingsPDF -> "集保 PDF 匯入"
        AppRoute.VoiceEntry -> "語音記帳"
        AppRoute.CoinShop -> "金幣商店"
        AppRoute.StockLookup -> "成分股反查"
        AppRoute.Industry -> "產業分布"
        AppRoute.ValueAnalysis -> "ETF 價值分析"
        is AppRoute.FundValue -> "價值分析"
        is AppRoute.Components -> "$symbol 成分股"
    }

/** The name on the game bar for a screen opened straight from the lobby (iPhone `AppRoute.barTitle`). */
val AppRoute.barTitle: String
    get() = when (this) {
        is AppRoute.Feature -> value.title
        AppRoute.DexBook -> "圖鑑"
        AppRoute.BattleHome, is AppRoute.DeckBuilder, is AppRoute.BattleReplay, is AppRoute.Challenge, AppRoute.FaceToFace -> "對戰"
        is AppRoute.CardTraining, AppRoute.TrainingPicker -> "訓練"
        AppRoute.Reminders -> "提醒中心"
        AppRoute.Notices -> "通知中心"
        AppRoute.Report -> "怪獸月報"
        AppRoute.Member -> "訂閱方案"
        AppRoute.Skins -> "外觀主題"
        AppRoute.Settings -> "設定"
        AppRoute.DcaHistory -> "定投紀錄"
        AppRoute.Account -> "帳號"
        else -> "大廳"
    }

/** Form screens: the game bar steps aside while one is on top (iPhone `hidesGameBar`, FORM-DISCARD). */
val AppRoute.hidesGameBar: Boolean
    get() = this is AppRoute.HoldingForm || this is AppRoute.DividendForm || this == AppRoute.TradeForm || this == AppRoute.ComboSettings

/** The feature a screen asked for from outside the app opens inside (iPhone `notificationFeature`). */
val AppRoute.notificationFeature: Feature
    get() = if (this == AppRoute.DividendCalendar) Feature.DIVIDENDS else Feature.TOOLS
