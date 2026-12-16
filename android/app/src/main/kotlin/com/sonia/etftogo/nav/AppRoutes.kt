package com.sonia.etftogo.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.sonia.etftogo.ui.lobby.TriedFeatureNote
import com.sonia.etftogo.ui.shell.RouteScreen
import com.sonia.etftogo.ui.shell.pullDownToLobby

/**
 * Registers every [AppRoute] case as a type-safe destination (Navigation Compose 2.10, kotlinx.serialization routes).
 * Generated list: one line per case of AppRoute.kt, in the iPhone's order. A new case needs a line here too (the
 * `RouteListTest` fails until it has one). What each route shows is decided in `RouteScreen`.
 */
fun NavGraphBuilder.appRoutes(registry: RouteRegistry, shell: ShellHooks) {
    screen<AppRoute.Feature>(registry, shell)
    screen<AppRoute.DcaHistory>(registry, shell)
    screen<AppRoute.Overview>(registry, shell)
    screen<AppRoute.MonthDividends>(registry, shell)
    screen<AppRoute.Notices>(registry, shell)
    screen<AppRoute.Settings>(registry, shell)
    screen<AppRoute.Sources>(registry, shell)
    screen<AppRoute.Privacy>(registry, shell)
    screen<AppRoute.About>(registry, shell)
    screen<AppRoute.Account>(registry, shell)
    screen<AppRoute.QuickLogin>(registry, shell)
    screen<AppRoute.RecentDividends>(registry, shell)
    screen<AppRoute.YearDividends>(registry, shell)
    screen<AppRoute.DividendDetail>(registry, shell)
    screen<AppRoute.DividendForm>(registry, shell)
    screen<AppRoute.DividendDone>(registry, shell)
    screen<AppRoute.HoldingDetail>(registry, shell)
    screen<AppRoute.HoldingForm>(registry, shell)
    screen<AppRoute.TradeForm>(registry, shell)
    screen<AppRoute.Watchlist>(registry, shell)
    screen<AppRoute.Basis>(registry, shell)
    screen<AppRoute.DexCard>(registry, shell)
    screen<AppRoute.DexBook>(registry, shell)
    screen<AppRoute.FundDetail>(registry, shell)
    screen<AppRoute.Plan>(registry, shell)
    screen<AppRoute.Goal>(registry, shell)
    screen<AppRoute.Calculator>(registry, shell)
    screen<AppRoute.Comparison>(registry, shell)
    screen<AppRoute.Exposure>(registry, shell)
    screen<AppRoute.Backup>(registry, shell)
    screen<AppRoute.Broker>(registry, shell)
    screen<AppRoute.Connection>(registry, shell)
    screen<AppRoute.Reminders>(registry, shell)
    screen<AppRoute.Member>(registry, shell)
    screen<AppRoute.Skins>(registry, shell)
    screen<AppRoute.GoalPlanner>(registry, shell)
    screen<AppRoute.Backtest>(registry, shell)
    screen<AppRoute.ActiveTracking>(registry, shell)
    screen<AppRoute.Report>(registry, shell)
    screen<AppRoute.PriceAlerts>(registry, shell)
    screen<AppRoute.PriceAlert>(registry, shell)
    screen<AppRoute.SkinKitPreview>(registry, shell)
    screen<AppRoute.WidgetPreview>(registry, shell)
    screen<AppRoute.BattleHome>(registry, shell)
    screen<AppRoute.DeckBuilder>(registry, shell)
    screen<AppRoute.BattleReplay>(registry, shell)
    screen<AppRoute.CardTraining>(registry, shell)
    screen<AppRoute.Challenge>(registry, shell)
    screen<AppRoute.FaceToFace>(registry, shell)
    screen<AppRoute.TrainingPicker>(registry, shell)
    screen<AppRoute.DividendCalendar>(registry, shell)
    screen<AppRoute.HoldingDividends>(registry, shell)
    screen<AppRoute.TradesMonth>(registry, shell)
    screen<AppRoute.Combo>(registry, shell)
    screen<AppRoute.ComboAdding>(registry, shell)
    screen<AppRoute.ComboSettings>(registry, shell)
    screen<AppRoute.ComboResult>(registry, shell)
    screen<AppRoute.Trades>(registry, shell)
    screen<AppRoute.Allocation>(registry, shell)
    screen<AppRoute.AskPocket>(registry, shell)
    screen<AppRoute.Checkup>(registry, shell)
    screen<AppRoute.DividendExplain>(registry, shell)
    screen<AppRoute.PocketNarrative>(registry, shell)
    screen<AppRoute.MemberAI>(registry, shell)
    screen<AppRoute.Prospectus>(registry, shell)
    screen<AppRoute.HoldingsPDF>(registry, shell)
    screen<AppRoute.VoiceEntry>(registry, shell)
    screen<AppRoute.CoinShop>(registry, shell)
    screen<AppRoute.StockLookup>(registry, shell)
    screen<AppRoute.Industry>(registry, shell)
    screen<AppRoute.ValueAnalysis>(registry, shell)
    screen<AppRoute.FundValue>(registry, shell)
    screen<AppRoute.Components>(registry, shell)
}

/** What the shell gives each destination: whether an entry stands right on the lobby, and the way back to it. */
class ShellHooks(val isFirstLayer: (NavBackStackEntry) -> Boolean, val toLobby: () -> Unit)

/**
 * One destination: decoded into its route and drawn by [RouteScreen]. A first layer (right above the lobby) can be
 * pulled down to go back to the lobby (spec 6.1 「第一層往下滑回大廳」). Each one notes the 試試 feature it belongs to
 * ([TriedFeatureNote]).
 */
inline fun <reified T : AppRoute> NavGraphBuilder.screen(registry: RouteRegistry, shell: ShellHooks) {
    registry.add(T::class) { it.toRoute<T>() }
    composable<T> { entry ->
        val route = entry.toRoute<T>()
        val modifier = if (shell.isFirstLayer(entry)) Modifier.pullDownToLobby(shell.toLobby) else Modifier
        Box(modifier.fillMaxSize()) { RouteScreen(route) }
        // 本月任務的「試試○○」：畫面一出現就記下它屬於的功能（iPhone `appRoutes()` 的 `TriedFeatureNote`）。
        TriedFeatureNote(route)
    }
}
