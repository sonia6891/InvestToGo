package com.sonia.etftogo.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.AppSheet
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.nav.iosName
import com.sonia.etftogo.nav.title
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText

/**
 * What each route shows (iPhone `RouteView`). Porting a screen = replace its `Placeholder(route)` branch with the
 * screen. The `when` is exhaustive, so a new [AppRoute] case does not compile until it is handled here.
 */
@Composable
fun RouteScreen(route: AppRoute) {
    when (route) {
        AppRoute.Member -> com.sonia.etftogo.ui.member.MemberRoute(ai = false)
        AppRoute.MemberAI -> com.sonia.etftogo.ui.member.MemberRoute(ai = true)
        is AppRoute.HoldingForm -> com.sonia.etftogo.ui.pocket.HoldingFormScreen(route)
        AppRoute.Overview -> com.sonia.etftogo.ui.pocket.OverviewScreen()
        is AppRoute.MonthDividends -> com.sonia.etftogo.ui.pocket.MonthDividendsScreen(route.next)
        AppRoute.RecentDividends -> com.sonia.etftogo.ui.dividends.RecentDividendsScreen()
        AppRoute.YearDividends -> com.sonia.etftogo.ui.dividends.YearDividendsScreen()
        is AppRoute.DividendDetail -> com.sonia.etftogo.ui.dividends.DividendDetailScreen(route.id)
        is AppRoute.DividendForm -> com.sonia.etftogo.ui.dividends.DividendFormScreen(route)
        is AppRoute.DividendDone -> com.sonia.etftogo.ui.dividends.DividendDoneScreen(route.id)
        is AppRoute.HoldingDetail -> com.sonia.etftogo.ui.pocket.HoldingDetailScreen(route.id)
        AppRoute.DividendCalendar -> com.sonia.etftogo.ui.dividends.DividendCalendarScreen()
        is AppRoute.HoldingDividends -> com.sonia.etftogo.ui.dividends.HoldingDividendsScreen(route.id)
        AppRoute.Allocation -> com.sonia.etftogo.ui.pocket.AllocationScreen()
        AppRoute.DcaHistory -> com.sonia.etftogo.ui.lobby.DcaHistoryScreen()
        AppRoute.Trades -> com.sonia.etftogo.ui.records.TradesScreen()
        is AppRoute.TradesMonth -> com.sonia.etftogo.ui.records.TradesScreen(com.sonia.etftogo.nav.yearMonthOf(route.month))
        AppRoute.TradeForm -> com.sonia.etftogo.ui.records.TradeFormScreen()
        AppRoute.Reminders -> com.sonia.etftogo.ui.records.RemindersScreen()
        AppRoute.Notices -> com.sonia.etftogo.ui.records.NoticesScreen()
        AppRoute.Backup -> com.sonia.etftogo.ui.backup.BackupScreen()
        AppRoute.Broker -> com.sonia.etftogo.ui.backup.BrokerScreen()
        AppRoute.HoldingsPDF -> com.sonia.etftogo.ui.backup.HoldingsPdfScreen()
        AppRoute.PriceAlerts -> com.sonia.etftogo.ui.member.PriceAlertsScreen()
        is AppRoute.PriceAlert -> com.sonia.etftogo.ui.member.PriceAlertsScreen(route.symbol)
        AppRoute.ActiveTracking -> com.sonia.etftogo.ui.member.ActiveTrackingScreen()
        AppRoute.Report -> com.sonia.etftogo.ui.member.ReportScreen()
        AppRoute.Settings -> com.sonia.etftogo.ui.settings.SettingsScreen()
        AppRoute.Privacy -> com.sonia.etftogo.ui.settings.PrivacyScreen()
        AppRoute.QuickLogin -> com.sonia.etftogo.ui.settings.QuickLoginScreen()
        AppRoute.About -> com.sonia.etftogo.ui.settings.AboutScreen()
        AppRoute.Skins -> com.sonia.etftogo.ui.skins.SkinsScreen()
        AppRoute.CoinShop -> com.sonia.etftogo.ui.shop.CoinShopScreen()
        AppRoute.BattleHome -> com.sonia.etftogo.ui.battle.BattleHomeScreen()
        is AppRoute.DeckBuilder -> com.sonia.etftogo.ui.battle.DeckBuilderScreen(route)
        is AppRoute.BattleReplay -> com.sonia.etftogo.ui.battle.BattleReplayScreen(route.id)
        is AppRoute.CardTraining -> com.sonia.etftogo.ui.battle.CardTrainingScreen(route.code)
        is AppRoute.Challenge -> com.sonia.etftogo.ui.battle.ChallengeScreen(route.code)
        AppRoute.FaceToFace -> com.sonia.etftogo.ui.battle.FaceToFaceScreen()
        AppRoute.TrainingPicker -> com.sonia.etftogo.ui.battle.TrainingPickerScreen()
        AppRoute.AskPocket -> com.sonia.etftogo.ui.ai.AskPocketScreen()
        AppRoute.Checkup -> com.sonia.etftogo.ui.ai.CheckupScreen()
        is AppRoute.DividendExplain -> com.sonia.etftogo.ui.ai.DividendExplainScreen(route.code)
        is AppRoute.PocketNarrative -> com.sonia.etftogo.ui.ai.PocketNarrativeScreen(
            com.sonia.etftogo.core.game.YearMonth.fromKey(route.month) ?: com.sonia.etftogo.core.game.YearMonth.of(java.time.Instant.now()).previous())
        AppRoute.Prospectus -> com.sonia.etftogo.ui.ai.ProspectusScreen()
        AppRoute.VoiceEntry -> com.sonia.etftogo.ui.ai.VoiceEntryScreen()
        is AppRoute.Feature -> when (route.value) {
            com.sonia.etftogo.nav.Feature.FIND -> com.sonia.etftogo.ui.find.DiscoverScreen()
            com.sonia.etftogo.nav.Feature.ACHIEVEMENTS -> com.sonia.etftogo.ui.game.AchievementsScreen()
            com.sonia.etftogo.nav.Feature.TOOLS -> com.sonia.etftogo.ui.tools.ToolsScreen()
            com.sonia.etftogo.nav.Feature.DIVIDENDS -> com.sonia.etftogo.ui.dividends.DividendsScreen()
            com.sonia.etftogo.nav.Feature.POCKET -> com.sonia.etftogo.ui.pocket.PocketScreen()
        }
        AppRoute.Plan -> com.sonia.etftogo.ui.tools.PlanScreen()
        AppRoute.GoalPlanner -> com.sonia.etftogo.ui.tools.GoalPlannerScreen()
        AppRoute.Backtest -> com.sonia.etftogo.ui.tools.BacktestScreen()
        AppRoute.Exposure -> com.sonia.etftogo.ui.research.ExposureScreen()
        AppRoute.Combo -> com.sonia.etftogo.ui.tools.ComboScreen()
        is AppRoute.ComboAdding -> com.sonia.etftogo.ui.tools.ComboScreen(route.symbol)
        AppRoute.ComboSettings -> com.sonia.etftogo.ui.tools.ComboSettingsScreen()
        AppRoute.ComboResult -> com.sonia.etftogo.ui.tools.ComboResultScreen()
        AppRoute.Goal -> com.sonia.etftogo.ui.tools.GoalScreen()
        AppRoute.Calculator -> com.sonia.etftogo.ui.tools.CalculatorScreen()
        AppRoute.Comparison -> com.sonia.etftogo.ui.tools.ComparisonScreen()
        AppRoute.Watchlist -> com.sonia.etftogo.ui.find.WatchlistScreen()
        is AppRoute.Basis -> com.sonia.etftogo.ui.find.BasisScreen(route.symbol)
        AppRoute.StockLookup -> com.sonia.etftogo.ui.find.StockLookupScreen()
        is AppRoute.FundDetail -> com.sonia.etftogo.ui.detail.FundDetailScreen(route.symbol)
        is AppRoute.FundValue -> com.sonia.etftogo.ui.detail.FundValueScreen(route.symbol)
        is AppRoute.Components -> com.sonia.etftogo.ui.tools.ComponentsScreen(route.symbol)
        AppRoute.ValueAnalysis -> com.sonia.etftogo.ui.detail.ValueAnalysisScreen()
        AppRoute.Industry -> com.sonia.etftogo.ui.detail.IndustryScreen()
        AppRoute.DexBook -> com.sonia.etftogo.ui.dex.DexBookScreen()
        is AppRoute.DexCard -> com.sonia.etftogo.ui.dex.DexCardScreen(route.symbol)
        AppRoute.Sources -> com.sonia.etftogo.ui.sources.SourcesScreen()
        AppRoute.Connection -> com.sonia.etftogo.ui.sources.ConnectionScreen()
        AppRoute.Account -> com.sonia.etftogo.ui.account.AccountScreen()
        AppRoute.SkinKitPreview -> if (com.sonia.etftogo.BuildConfig.DEBUG) SkinKitPreview() else Placeholder(route)
        // No way here in a release build, as on iPhone (LaunchArgs opens it only in debug builds); should one ever arrive,
        // it is the widget's real tiles, never a placeholder.
        AppRoute.WidgetPreview -> WidgetPreview()
    }
}

/**
 * A screen not yet on Android: its iPhone name and title and 「Android 還在做」, so it is visibly unfinished.
 * testTag `placeholder-<iPhone case>`.
 */
@Composable
fun Placeholder(route: AppRoute) {
    val p = LocalSkin.current.palette
    SkinPage(testTag = "placeholder-${route.iosName}") {
        SkinPageTitle(route.title)
        SkinCard {
            SkinTag("Android 還在做")
            Text("這一頁還沒移植到 Android。", style = skinText(SkinFont.Body(15f), p.ink), modifier = Modifier.padding(top = 10.dp))
            Text("iPhone：AppRoute.${route.iosName}", style = skinText(SkinFont.Mono(12f), p.sub), modifier = Modifier.padding(top = 4.dp))
            Text(route.toString(), style = skinText(SkinFont.Mono(11f), p.dim), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** A sheet not yet on Android (none now: 記一筆, 等級說明, 金幣說明 are in ui/lobby/LobbySheets.kt). */
@Composable
fun SheetPlaceholder(sheet: AppSheet) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(24.dp).testTag("placeholder-sheet-${sheet.name.lowercase()}")) {
        Text(sheet.title, style = skinText(SkinFont.Title(18f), p.ink))
        SkinTag("Android 還在做", modifier = Modifier.padding(top = 10.dp))
        Text("iPhone：${sheet.iosName}", style = skinText(SkinFont.Mono(12f), p.sub), modifier = Modifier.padding(top = 8.dp))
    }
}

