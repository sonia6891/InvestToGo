package com.sonia.etftogo.ui.lobby

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.sonia.etftogo.core.game.TryFeature
import com.sonia.etftogo.core.game.noteTried
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.ui.shell.LocalAppStore

// 本月任務的「試試○○」（導覽改版 2026-12-13，core 的 TryFeature；照 iPhone App/Lobby/TryQuestPlaces.swift）：哪些畫面算是
// 打開了那個功能。大廳上面的每個畫面都經過 `appRoutes()` 的 `screen()`，畫面一出現就記下來，不管是怎麼走到的（任務晶片、
// 工具、底部列）。從大廳打開的地方在 `QuestPlace.of(TryFeature)`。

/**
 * 畫面屬於哪一個「試試」功能，不是其中之一就是 null（iPhone `TryFeature.of(_: AppRoute)`）。怪獸會員的產業分布
 * （[AppRoute.Industry]）是自己的會員畫面，不算持股透視。
 */
fun TryFeature.Companion.of(route: AppRoute): TryFeature? = when (route) {
    AppRoute.Calculator -> TryFeature.CALCULATOR
    AppRoute.BattleHome -> TryFeature.BATTLE
    AppRoute.Comparison -> TryFeature.COMPARISON
    AppRoute.DividendCalendar -> TryFeature.DIVIDEND_CALENDAR
    AppRoute.CoinShop -> TryFeature.COIN_SHOP
    AppRoute.Combo, is AppRoute.ComboAdding -> TryFeature.COMBO
    AppRoute.Watchlist -> TryFeature.WATCHLIST
    AppRoute.DexBook -> TryFeature.DEX_BOOK
    AppRoute.Goal -> TryFeature.GOAL
    AppRoute.Exposure -> TryFeature.EXPOSURE
    is AppRoute.Feature -> if (route.value == Feature.ACHIEVEMENTS) TryFeature.ACHIEVEMENTS else null
    AppRoute.Plan -> TryFeature.COMPOUND
    else -> null
}

/**
 * 畫面出現時記下它屬於的「試試」功能（iPhone `TriedFeatureNote`，`GameState.noteTried`）：保留第一次打開的月份，它是這個月
 * 的「試試」功能時完成「試試」任務。沒有變化就不寫檔（`PortfolioStore.updateGame` 會比較），所以再打開同一個畫面不花一次寫入。
 */
@Composable
fun TriedFeatureNote(route: AppRoute) {
    val feature = TryFeature.of(route) ?: return
    val data = LocalAppStore.current.data
    LaunchedEffect(route) { data.updateGame { it.noteTried(feature, data.now()).first } }
}
