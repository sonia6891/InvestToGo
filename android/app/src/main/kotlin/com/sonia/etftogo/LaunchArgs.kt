package com.sonia.etftogo

import android.content.Intent
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.routeText
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The iPhone's launch arguments (spec 7.12): `--ui-testing`, `--reset`, `--demo-member`, `--demo-store`,
 * `--open <page>`, `--symbol <code>`, `--skin <id>`, `--lock`, `--opening`. On Android they come as the Intent extra
 * "args" (a string array, or one string split on spaces):
 * `adb shell am start -n com.sonia.etftogo.debug/com.sonia.etftogo.MainActivity --esa args --ui-testing,--open,member`.
 * As on iPhone, everything but `--open <feature>` needs `--ui-testing`.
 *
 * `--ui-testing` counts only in debug builds ([allowsTesting]). MainActivity is exported (it is the launcher), so any
 * other app on the phone can start it with these extras: in a release build they would give 會員 for free
 * (`--demo-member`), skip sign-in and touch the real settings. A release build keeps only `--open member|skins`.
 */
class LaunchArgs(val list: List<String>, private val allowsTesting: Boolean = BuildConfig.DEBUG) {
    val testing: Boolean get() = allowsTesting && "--ui-testing" in list
    fun has(flag: String): Boolean = testing && flag in list
    fun value(flag: String): String? = list.indexOf(flag).takeIf { it >= 0 }?.let { list.getOrNull(it + 1) }

    /** `--ui-testing --demo-member`, or `--demo-store` which implies it (iPhone `MembershipStore.demoMember`). */
    val demoMember: Boolean get() = has("--demo-member") || has("--demo-store")

    /** `--demo-store --demo-intro`: the paywall shows the monthly plans' first-month offer as Play would (screenshots only). */
    val demoIntro: Boolean get() = has("--demo-intro")
    /** `--demo-store --demo-intro --demo-xmas` (iPhone `HolidayIntroNotice.demo`): the lobby's 年底限定 card, whatever the date. */
    val demoXmas: Boolean get() = demoIntro && has("--demo-store") && has("--demo-xmas")
    /** `--ui-testing --mascot-live` (iPhone `MascotLive.forcedByTest`): the lobby's real-time mascot moves although UI tests keep everything else still. */
    val liveMascot: Boolean get() = has("--mascot-live")

    /** `--ui-testing --demo-ai` (iPhone `MembershipStore.demoAI`): the AI tools open and answer with fixed samples, no network. */
    val demoAI: Boolean get() = has("--demo-ai")

    /**
     * The stack `--open` starts on (iPhone `AppRoute.launchStack` and `Feature.launch`): above the lobby, bottom first.
     * Empty: the lobby.
     */
    fun openStack(): List<AppRoute> {
        val page = value("--open") ?: return emptyList()
        Feature.of(page)?.let { return listOf(AppRoute.Feature(it)) }
        val symbol = value("--symbol") ?: "0050"
        val thisMonth = YearMonth(ZonedDateTime.now(ZoneId.of("Asia/Taipei")).year, ZonedDateTime.now(ZoneId.of("Asia/Taipei")).monthValue)
        val tools = AppRoute.Feature(Feature.TOOLS)
        val find = AppRoute.Feature(Feature.FIND)
        when (page) {
            "member" -> return listOf(tools, AppRoute.Member)
            "skins" -> return listOf(tools, AppRoute.Member, AppRoute.Skins)
        }
        if (!testing) return emptyList()
        return when (page) {
            "detail" -> listOf(find, AppRoute.FundDetail(symbol))
            "dex" -> listOf(find, AppRoute.DexCard(symbol))
            "dexBook" -> listOf(find, AppRoute.DexBook)
            "reminders" -> listOf(tools, AppRoute.Reminders)
            "goalPlanner" -> listOf(tools, AppRoute.GoalPlanner)
            "backtest" -> listOf(tools, AppRoute.Backtest)
            "activeTracking" -> listOf(tools, AppRoute.ActiveTracking)
            "priceAlerts" -> listOf(tools, AppRoute.PriceAlerts)
            "report" -> listOf(tools, AppRoute.Report)
            "exposure" -> listOf(tools, AppRoute.Exposure)
            "backup" -> listOf(tools, AppRoute.Backup)
            "sources" -> listOf(tools, AppRoute.Sources)
            "privacy" -> listOf(AppRoute.Feature(Feature.POCKET), AppRoute.Settings, AppRoute.Privacy)
            "quickLogin" -> listOf(AppRoute.Feature(Feature.POCKET), AppRoute.Settings, AppRoute.QuickLogin)
            "account" -> listOf(AppRoute.Feature(Feature.POCKET), AppRoute.Settings, AppRoute.Account)
            "settings" -> listOf(AppRoute.Settings)
            "notices" -> listOf(AppRoute.Notices)
            "battle" -> listOf(AppRoute.BattleHome)
            "deckBuilder" -> listOf(AppRoute.BattleHome, AppRoute.DeckBuilder(preselect = symbol))
            "battleReplay" -> listOf(AppRoute.BattleHome, AppRoute.BattleReplay("demo-battle"))
            "training" -> listOf(find, AppRoute.DexCard(symbol), AppRoute.CardTraining(symbol))
            // 對戰首頁「訓練卡片」打開的挑卡頁（iPhone 2026-12-13）。
            "trainingPicker" -> listOf(AppRoute.BattleHome, AppRoute.TrainingPicker)
            "challenge" -> listOf(AppRoute.BattleHome, AppRoute.Challenge("123456"))
            "faceToFace" -> listOf(AppRoute.BattleHome, AppRoute.FaceToFace)
            "dividend-calendar" -> listOf(AppRoute.Feature(Feature.DIVIDENDS), AppRoute.DividendCalendar)
            "trades" -> listOf(tools, AppRoute.Trades)
            "comparison" -> listOf(tools, AppRoute.Comparison)
            "coinShop" -> listOf(tools, AppRoute.CoinShop)
            "stockLookup" -> listOf(tools, AppRoute.Member, AppRoute.StockLookup)
            "industry" -> listOf(tools, AppRoute.Member, AppRoute.Industry)
            "valueAnalysis" -> listOf(tools, AppRoute.Member, AppRoute.ValueAnalysis)
            "fundValue" -> listOf(find, AppRoute.FundValue(symbol))
            "dcaHistory" -> listOf(AppRoute.DcaHistory)
            "tradesMonth" -> listOf(AppRoute.DcaHistory, AppRoute.TradesMonth(thisMonth.routeText()))
            "askPocket" -> listOf(tools, AppRoute.AskPocket)
            "checkup" -> listOf(tools, AppRoute.Checkup)
            "pocketNarrative" -> listOf(tools, AppRoute.PocketNarrative(thisMonth.previous().routeText()))
            "memberAI" -> listOf(tools, AppRoute.MemberAI)
            "dividendExplain" -> listOf(find, AppRoute.FundDetail(symbol), AppRoute.DividendExplain(symbol))
            "prospectus" -> listOf(tools, AppRoute.Prospectus)
            "voiceEntry" -> listOf(tools, AppRoute.VoiceEntry)
            "holdingsPDF" -> listOf(tools, AppRoute.Backup, AppRoute.HoldingsPDF)
            "skinKit" -> if (BuildConfig.DEBUG) listOf(AppRoute.SkinKitPreview) else emptyList()
            "widgetPreview" -> if (BuildConfig.DEBUG) listOf(AppRoute.WidgetPreview) else emptyList()
            else -> emptyList()
        }
    }

    companion object {
        fun from(intent: Intent?): LaunchArgs {
            // Read as a string only when it is not an array: getStringExtra on an array logs a ClassCastException.
            val array = intent?.getStringArrayExtra("args")?.toList()
            val text = if (array == null) intent?.getStringExtra("args")?.split(' ')?.filter { it.isNotBlank() } else null
            return LaunchArgs(array ?: text ?: emptyList())
        }
    }
}
