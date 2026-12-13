package com.sonia.etftogo.ui.lobby

import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.Quests
import com.sonia.etftogo.core.game.TryFeature
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 本月任務的「試試○○」在 App 這邊（iPhone TryQuestPlaceTests，導覽改版 2026-12-13）：每個功能的晶片打開哪裡，以及哪些畫面
 * 算是打開了那個功能（`appRoutes()` 的 [TriedFeatureNote]）。
 */
class TryQuestPlaceTest {
    /** 一個任務位置最後停在的畫面。 */
    private fun screen(place: QuestPlace): AppRoute = when (place) {
        is QuestPlace.OfFeature -> AppRoute.Feature(place.feature)
        is QuestPlace.Screen -> place.route
        is QuestPlace.LobbyScreen -> place.route
    }

    /** 每個「試試」功能的晶片打開的畫面都算那個功能，所以任務一定能從它自己的晶片完成。 */
    @Test fun everyChipOpensAScreenThatFinishesItsQuest() {
        for (feature in TryFeature.entries) assertEquals(feature, TryFeature.of(screen(QuestPlace.of(feature))), "$feature")
    }

    /** 怪獸會員、會員＋AI 的畫面都不算：這一格不會把人帶到上鎖畫面。 */
    @Test fun noMemberOrAIScreenCounts() {
        val paid = listOf(AppRoute.GoalPlanner, AppRoute.Backtest, AppRoute.ActiveTracking, AppRoute.PriceAlerts, AppRoute.Report,
            AppRoute.Industry, AppRoute.StockLookup, AppRoute.ValueAnalysis, AppRoute.AskPocket, AppRoute.Checkup, AppRoute.Prospectus,
            AppRoute.VoiceEntry, AppRoute.Member, AppRoute.MemberAI, AppRoute.Skins)
        for (route in paid) assertNull(TryFeature.of(route), "$route")
    }

    /** 原本三個任務會去的地方是它們的，不是「試試」這一格的。 */
    @Test fun theRegularQuestsPlacesAreLeftOut() {
        val regular = listOf(AppRoute.Feature(Feature.DIVIDENDS), AppRoute.Feature(Feature.FIND), AppRoute.Reminders, AppRoute.Broker,
            AppRoute.Feature(Feature.TOOLS), AppRoute.Feature(Feature.POCKET))
        for (route in regular) assertNull(TryFeature.of(route), "$route")
    }

    @Test fun theChipNamesTheFeature() {
        assertNull(QuestPlace.of(QuestTrigger.FEATURE_TRIED), "the 試試 quest opens its own feature")
        assertEquals("試試對戰", QuestChip.title(Quests.trying(TryFeature.BATTLE)))
        assertEquals(QuestPlace.LobbyScreen(AppRoute.BattleHome), QuestPlace.of(TryFeature.BATTLE))
        assertEquals(QuestPlace.OfFeature(Feature.ACHIEVEMENTS), QuestPlace.of(TryFeature.ACHIEVEMENTS))
        assertEquals(QuestPlace.Screen(Feature.DIVIDENDS, AppRoute.DividendCalendar), QuestPlace.of(TryFeature.DIVIDEND_CALENDAR))
    }

    /** 每個大廳上面的畫面都經過 `screen()`，它記下畫面屬於的功能；任務卡在三格下面多一列 lobby-quest-try。 */
    @Test fun everyScreenNotesItsFeatureAndTheLobbyShowsTheRow() {
        val routes = File("src/main/kotlin/com/sonia/etftogo/nav/AppRoutes.kt").readText()
        assertTrue(routes.contains("TriedFeatureNote(route)"))
        val lobby = File("src/main/kotlin/com/sonia/etftogo/ui/lobby/LobbyScreen.kt").readText()
        assertTrue(lobby.contains("Quests.tryQuest(month, game)"))
        assertTrue(lobby.contains("Quests.lobby(YearMonth.of(t), g)"))
    }
}
