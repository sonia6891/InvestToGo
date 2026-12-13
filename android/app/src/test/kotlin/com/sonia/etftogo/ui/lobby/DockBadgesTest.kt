package com.sonia.etftogo.ui.lobby

import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.checkIn
import com.sonia.etftogo.core.game.markBattleSeen
import com.sonia.etftogo.core.game.recordBattle
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 底部列「對戰」的紅點（iPhone LobbyShortcutTests `testTheBattleDotCountsNewBattlesAndAWaitingCheckIn`，使用者 2026-12-13
 * 導覽改版）：每日簽到和每日一題從大廳的每日卡移到對戰頁，卡上的紅點也移到底部列的「對戰」：還沒看的對戰，加上今天還在等的簽到。
 */
class DockBadgesTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private val now = LocalDateTime.of(2026, 12, 13, 9, 0).atZone(zone).toInstant()
    private val tomorrow = LocalDateTime.of(2026, 12, 14, 9, 0).atZone(zone).toInstant()

    @Test fun theBattleDotCountsNewBattlesAndAWaitingCheckIn() {
        var game = GameState()
        assertEquals(1, DockItem.badges(0, game, now, recordsReady = true)[DockItem.BATTLE], "today's check-in waits")
        assertEquals(0, DockItem.badges(0, game, now, recordsReady = false)[DockItem.BATTLE],
            "records not read yet: the game reads as empty, so no dot for the check-in")
        game = game.checkIn(now).first
        assertEquals(mapOf(DockItem.ACHIEVEMENTS to 2, DockItem.BATTLE to 0), DockItem.badges(2, game, now, recordsReady = true))
        val record = BattleRecord(id = "b1", playedAt = now, mySide = BattleSide.A, opponent = "對手", deckA = Battle.demoDeckA,
            deckB = Battle.demoDeckB, seed = Battle.demoSeed, winner = BattleSide.A, winsA = 3, winsB = 1)
        game = game.recordBattle(record, now).first
        assertEquals(1, DockItem.badges(0, game, now, recordsReady = true)[DockItem.BATTLE], "a new battle")
        assertEquals(2, DockItem.badges(0, game, tomorrow, recordsReady = true)[DockItem.BATTLE], "a new battle and a new day's check-in")
        assertEquals(1, DockItem.badges(0, game, tomorrow, recordsReady = false)[DockItem.BATTLE],
            "the battle still counts while the check-in does not")
        game = game.markBattleSeen("b1")
        assertEquals(0, DockItem.badges(0, game, now, recordsReady = true)[DockItem.BATTLE], "looked at")
        assertEquals(0, DockItem.badges(-3, game, now, recordsReady = true)[DockItem.ACHIEVEMENTS])
    }

    /** 大廳把紅點交給底部列，每日卡不在大廳了；每日卡在對戰頁最上面，對戰頁有「訓練卡片」。 */
    @Test fun theDailyCardMovedToTheBattlePage() {
        val lobby = File("src/main/kotlin/com/sonia/etftogo/ui/lobby/LobbyScreen.kt").readText()
        assertTrue(lobby.contains("DockItem.badges("))
        assertFalse(lobby.contains("DailyCard("))
        val battle = File("src/main/kotlin/com/sonia/etftogo/ui/battle/BattleHomeScreen.kt").readText()
        assertTrue(battle.contains("DailyCard()"))
        assertTrue(battle.indexOf("DailyCard()") < battle.indexOf("if (!signedIn) SkinCard"), "above the sign-in card")
        assertTrue(battle.contains("AppRoute.TrainingPicker") && battle.contains("\"battle-train\""))
    }
}
