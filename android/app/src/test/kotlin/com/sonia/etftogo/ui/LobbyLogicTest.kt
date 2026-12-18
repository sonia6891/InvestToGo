package com.sonia.etftogo.ui

import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.core.design.Skins
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.LobbyReplay
import com.sonia.etftogo.core.game.LobbySnapshot
import com.sonia.etftogo.core.game.Quest
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.XPEvent
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.logBuy
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.ui.lobby.BrokerApps
import com.sonia.etftogo.ui.lobby.CoinInfo
import com.sonia.etftogo.ui.lobby.LevelInfo
import com.sonia.etftogo.ui.lobby.LevelTitle
import com.sonia.etftogo.ui.lobby.LevelUp
import com.sonia.etftogo.ui.lobby.LevelUpMoment
import com.sonia.etftogo.ui.lobby.LobbyDCACall
import com.sonia.etftogo.ui.lobby.LobbyDisplay
import com.sonia.etftogo.ui.lobby.LobbyReplayPlan
import com.sonia.etftogo.ui.lobby.LobbyShortcut
import com.sonia.etftogo.ui.lobby.DockItem
import com.sonia.etftogo.ui.lobby.FloatingGeometry
import com.sonia.etftogo.ui.lobby.LobbyStageGeometry
import com.sonia.etftogo.ui.lobby.LobbyShownStore
import com.sonia.etftogo.ui.lobby.QuestChip
import com.sonia.etftogo.ui.lobby.QuestPlace
import com.sonia.etftogo.ui.lobby.backfillText
import com.sonia.etftogo.ui.lobby.dcaCanLog
import com.sonia.etftogo.ui.lobby.dcaYears
import com.sonia.etftogo.ui.lobby.grouped
import com.sonia.etftogo.ui.lobby.playReplay
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The lobby's pure rules, against the iPhone's (App/Lobby, App/Game/LevelUpView.swift). */
class LobbyLogicTest {
    private val now = Instant.parse("2026-12-11T04:00:00Z")

    @Test
    fun roundObjectsSpeakTheirCountsAndCapTheDotAtNinePlus() {
        assertEquals("通知中心，3 則未讀", LobbyShortcut.spoken(LobbyShortcut.NOTICES, 3))
        assertEquals("卡牌對戰，2 場新對戰", LobbyShortcut.spoken(LobbyShortcut.BATTLE, 2))
        assertEquals("我的圖鑑，1 個新項目", LobbyShortcut.spoken(LobbyShortcut.DEX, 1))
        assertEquals("訂閱方案・外觀主題", LobbyShortcut.spoken(LobbyShortcut.MEMBER, 0))
        assertNull(LobbyShortcut.badgeText(0))
        assertEquals("9", LobbyShortcut.badgeText(9))
        assertEquals("9+", LobbyShortcut.badgeText(10))
        assertEquals(AppRoute.BattleHome, LobbyShortcut.BATTLE.route)
    }

    // The bottom bar and 「我的常用」 (iPhone LobbyShortcutTests, 使用者 2026-12-13).

    @Test
    fun theBarPutsTheToolsFirst() {
        val bar = DockItem.bar(showsAI = true)
        assertEquals(listOf(DockItem.FIND, DockItem.DIVIDENDS, DockItem.POCKET, DockItem.TOOLS), bar.take(4))
        assertEquals(listOf(DockItem.AI, DockItem.COMPARE, DockItem.REMINDERS, DockItem.GOAL), bar.subList(4, 8))
        for (game in listOf(DockItem.BATTLE, DockItem.SHOP, DockItem.SKINS)) assertTrue(bar.indexOf(game) >= 12, "$game")
        assertEquals(bar.size, bar.toSet().size)
        assertEquals(DockItem.entries.size, bar.size)
        assertEquals(listOf("找 ETF", "配息", "怪獸", "工具", "AI 助手", "三檔比較", "提醒中心", "領息目標", "組合試算", "配息行事曆", "定期定額",
            "圖鑑", "成就", "對戰", "金幣商店", "訂閱", "外觀主題", "備份"), bar.map { it.title })
    }

    @Test
    fun aiHelperShowsOnlyWhenTheAiToolsLeadSomewhere() {
        assertFalse(DockItem.AI in DockItem.bar(showsAI = false))
        assertTrue(DockItem.AI in DockItem.bar(showsAI = true))
        assertEquals(listOf(DockItem.DEX), DockItem.favorites("ai,dex", showsAI = false))
        assertEquals(listOf(DockItem.AI, DockItem.DEX), DockItem.favorites("ai,dex", showsAI = true))
        // Never changed: AI 助手 leads the defaults where its tools lead somewhere.
        assertEquals(listOf(DockItem.AI) + DockItem.defaultFavorites, DockItem.favorites(null, showsAI = true))
        assertEquals(DockItem.defaultFavorites, DockItem.favorites(null, showsAI = false))
    }

    @Test
    fun favoritesReadBackAsStored() {
        assertEquals(listOf(DockItem.DEX, DockItem.COMPARE, DockItem.DIVCAL, DockItem.ACHIEVEMENTS), DockItem.favorites(null, false))
        assertEquals(emptyList<DockItem>(), DockItem.favorites("", false))
        assertEquals(listOf(DockItem.BATTLE, DockItem.FIND), DockItem.favorites("battle,gone,battle,find", false))
        val nine = DockItem.entries.take(9).joinToString(",") { it.raw }
        assertEquals(DockItem.maxFavorites, DockItem.favorites(nine, true).size)
        val list = listOf(DockItem.SHOP, DockItem.DEX, DockItem.GOAL)
        assertEquals(list, DockItem.favorites(DockItem.encode(list), false))
        assertEquals("shop,dex,goal", DockItem.encode(list))
    }

    @Test
    fun droppingAnItemPutsItWhereItWasLetGo() {
        val list = listOf(DockItem.DEX, DockItem.COMPARE, DockItem.DIVCAL)
        assertEquals(list + DockItem.BATTLE, DockItem.inserting(DockItem.BATTLE, null, list))
        assertEquals(listOf(DockItem.DEX, DockItem.BATTLE, DockItem.COMPARE, DockItem.DIVCAL), DockItem.inserting(DockItem.BATTLE, DockItem.COMPARE, list))
        assertEquals(listOf(DockItem.DIVCAL, DockItem.DEX, DockItem.COMPARE), DockItem.inserting(DockItem.DIVCAL, DockItem.DEX, list))
        val full = DockItem.entries.take(DockItem.maxFavorites)
        assertEquals(full, DockItem.inserting(DockItem.BACKUP, null, full))
        assertEquals(full[3], DockItem.inserting(full[3], full[0], full).first())
    }

    @Test
    fun everyItemOpensItsScreen() {
        assertEquals(DockItem.Target.OfFeature(Feature.FIND), DockItem.FIND.target)
        assertEquals(DockItem.Target.OfFeature(Feature.ACHIEVEMENTS), DockItem.ACHIEVEMENTS.target)
        assertEquals(DockItem.Target.Lobby(AppRoute.DexBook), DockItem.DEX.target)
        assertEquals(DockItem.Target.Lobby(AppRoute.BattleHome), DockItem.BATTLE.target)
        assertEquals(DockItem.Target.Lobby(AppRoute.Member), DockItem.MEMBER.target)
        assertEquals(DockItem.Target.Lobby(AppRoute.Skins), DockItem.SKINS.target)
        assertEquals(DockItem.Target.Lobby(AppRoute.Reminders), DockItem.REMINDERS.target)
        assertEquals(DockItem.Target.Inside(Feature.DIVIDENDS, AppRoute.DividendCalendar), DockItem.DIVCAL.target)
        assertEquals(DockItem.Target.Inside(Feature.TOOLS, AppRoute.Comparison), DockItem.COMPARE.target)
        assertEquals(DockItem.Target.Inside(Feature.TOOLS, AppRoute.AskPocket), DockItem.AI.target)
        assertEquals(DockItem.Target.Inside(Feature.TOOLS, AppRoute.Backup), DockItem.BACKUP.target)
        assertEquals(DockItem.entries.size, DockItem.entries.map { it.title }.toSet().size)
        assertTrue(DockItem.entries.all { it.title.length <= 5 })
    }

    @Test
    fun everyItemHasItsOwnTile() {
        val tiles = DockItem.entries.map { it.tile }
        assertEquals(tiles.size, tiles.toSet().size)
        assertEquals("Dock/tile_crown", DockItem.MEMBER.tile)
        assertEquals("Dock/tile_reminder", DockItem.REMINDERS.tile)
        assertEquals("Dock/tile_skin", DockItem.SKINS.tile)
        assertEquals("Dock/tile_find", DockItem.FIND.tile)
        for (tile in tiles + "Dock/podium") assertNotNull(com.sonia.etftogo.generated.SharedImages.byName[tile], tile)
    }

    @Test
    fun thePageDotsFollowTheFirstItemInView() {
        assertEquals(0, DockItem.page(0f, 5, atEnd = false))
        assertEquals(1, DockItem.page(4f, 5, atEnd = false))
        assertEquals(1, DockItem.page(5.2f, 5, atEnd = false))
        assertEquals(4, DockItem.page(13.6f, 5, atEnd = true))
    }

    @Test
    fun floatingIconsRiseAndSinkOnASlowBeat() {
        assertEquals(0.0, FloatingGeometry.rise(0.0, 0.0), 1e-9)
        assertEquals(1.0, FloatingGeometry.rise(1.3, 0.0), 1e-9)
        assertEquals(0.0, FloatingGeometry.rise(2.6, 0.0), 1e-9)
        assertEquals(4f, FloatingGeometry.lift)
    }

    /** The film's podium (black-gold) stands where the drum stood: the middle of its top face at the drum's. */
    @Test
    fun thePodiumsTopFaceMeetsTheMascotsSoles() {
        val g = LobbyStageGeometry
        assertEquals(g.topMiddle, g.podiumLift + g.podiumHeight * g.podiumTopMiddle, 0.01f)
        assertTrue(g.podiumLift >= 0)
        assertEquals(g.pedestalWidth * 166 / 810, g.podiumHeight, 0.01f)
        assertEquals(1f, g.fit(335f))
        assertEquals(280f / (g.pedestalWidth + 20), g.fit(280f), 1e-6f)
        assertTrue(g.fit(150f) >= 0.7f)
    }

    @Test
    fun theCallInvitesTheMonthUntilItIsLogged() {
        val fresh = LobbyDCACall.of(GameState(), Portfolio(), now)
        assertFalse(fresh.logged)
        assertEquals("＋ 記一筆本月定投", fresh.title)
        // The month's 100 and the quests it completes (定投 is one of them).
        assertTrue(fresh.reward > GameRules.xp[XPEvent.MONTHLY_DCA]!!)
        assertEquals("完成後 +${fresh.reward} XP・連續第 1 個月", fresh.note)
        assertEquals(LobbyDCACall.reading, fresh.noteShown(locked = true))
        val logged = LobbyDCACall(logged = true, reward = 0, next = 3, streak = 3, asks = true)
        assertEquals("本月已定投 ✓", logged.title)
        assertEquals("連續 3 個月・加碼也能再記一筆", logged.note)
        assertNull(logged.bubble(locked = false))
        assertEquals("完成後連續第 2 個月", LobbyDCACall(false, 0, 2, 1, true).note)
        assertEquals("這個月還沒定投喔！", LobbyDCACall(false, 100, 1, 0, asks = true).bubble(locked = false))
        assertNull(LobbyDCACall(false, 100, 1, 0, asks = false).bubble(locked = false))
        assertNull(LobbyDCACall(false, 100, 1, 0, asks = true).bubble(locked = true))
    }

    @Test
    fun theCallDoesNotChangeTheGame() {
        val game = GameState()
        LobbyDCACall.of(game, Portfolio(), now)
        assertEquals(0, game.xp)
        // What 「記好了」 would add is what the rules add.
        assertEquals(game.logBuy(now, now).first.xp, LobbyDCACall.of(game, Portfolio(), now).reward)
    }

    @Test
    fun questChipsAndPlaces() {
        val titles = QuestTrigger.entries.associateWith { QuestChip.title(Quest("x", "x", it)) }
        assertEquals("定投", titles[QuestTrigger.DCA_LOGGED])
        assertEquals("看配息", titles[QuestTrigger.DIVIDENDS_VIEWED])
        assertEquals("研究新 ETF", titles[QuestTrigger.NEW_ETF_RESEARCHED])
        assertEquals("除息提醒", titles[QuestTrigger.REMINDER_SET])
        assertEquals("對帳", titles[QuestTrigger.RECONCILED])
        assertEquals("第一筆定投", titles[QuestTrigger.FIRST_PLAN_SET])
        assertEquals("第 1 張卡", titles[QuestTrigger.FIRST_DEX_CARD])
        assertNull(QuestPlace.of(QuestTrigger.DCA_LOGGED))
        assertEquals(QuestPlace.OfFeature(Feature.DIVIDENDS), QuestPlace.of(QuestTrigger.DIVIDENDS_VIEWED))
        assertEquals(QuestPlace.OfFeature(Feature.FIND), QuestPlace.of(QuestTrigger.FIRST_DEX_CARD))
        assertEquals(QuestPlace.Screen(Feature.TOOLS, AppRoute.Reminders), QuestPlace.of(QuestTrigger.FIRST_PLAN_SET))
        assertEquals(QuestPlace.Screen(Feature.TOOLS, AppRoute.Broker), QuestPlace.of(QuestTrigger.RECONCILED))
    }

    @Test
    fun levelTitlesAndTheLevelSheet() {
        assertEquals("存股新手", LevelTitle.of(1))
        assertEquals("存股新手", LevelTitle.of(4))
        assertEquals("存股學員", LevelTitle.of(5))
        assertEquals("存股好手", LevelTitle.of(19))
        assertEquals("存股大師", LevelTitle.of(99))
        val p = LevelInfo.progress(150)
        assertEquals(2, p.level)
        assertEquals(50, p.into)
        assertEquals(150, p.needed)
        assertEquals("再 100 XP 升到等級 3。等級 5 會成為「存股學員」。", LevelInfo.nextLine(p))
        assertEquals("再 300 XP 升到等級 31。", LevelInfo.nextLine(LevelInfo.progress(GameRules.xpToReach(30))))
        assertEquals("記下本月的定期定額", LevelInfo.ways.first().title)
        assertEquals(100, LevelInfo.ways.first().points)
        assertEquals("收進一張新的圖鑑卡（每月前 3 張）", LevelInfo.ways[2].title)
        assertEquals("每場 +10 枚，每天前 5 場勝利有金幣；輸了不扣", CoinInfo.ways[1].note)
        assertEquals("1,234", grouped(1234))
    }

    @Test
    fun levelUpSaysWhyAndWhatItGave() {
        assertEquals("累積 0 經驗", LevelUp.reason(GameState(), now))
        assertEquals("完成本月任務", LevelUp.reason(GameState(lastAward = XPEvent.QUEST_DONE), now))
        assertEquals("連續定投 1 個月", LevelUp.reason(GameState(lastAward = XPEvent.MONTHLY_DCA), now))
        assertEquals(1, LevelUp.from(1, 2))
        assertEquals(3, LevelUp.from(3, 6))
        assertEquals(1, LevelUp.from(0, 1))
        val levelSkins = Skins.all.mapNotNull { s -> (s.unlock as? SkinUnlock.Level)?.let { it.level to s.name } }.sortedBy { it.first }
        val (first, name) = levelSkins.first()
        assertEquals("解鎖「$name」外觀主題", LevelUp.skinLine(first))
        assertEquals("LV.$first 解鎖「$name」外觀主題，還差 1 級", LevelUp.skinLine(first - 1))
        assertNull(LevelUp.skinLine(levelSkins.last().first + 1))
        val g = GameState(xp = 120, coins = 120)
        assertEquals("金幣 +120", LevelUp.rewards(g, 2).first())
        val member = LevelUp.moment(g, first, now, member = true)
        assertNull(member.skinLine)
        assertNull(member.unlockedSkin)
        val plain = LevelUp.moment(g, first, now)
        assertEquals(LevelUp.skinUnlocked(first), plain.unlockedSkin)
        assertEquals(plain.rewards.dropLast(1), plain.shown(member = true))
        assertEquals(listOf("a"), LevelUpMoment(1, 2, "r", listOf("a")).shown(member = true))
    }

    @Test
    fun replayPlanMatchesTheIPhoneTimings() {
        val r = LobbyReplay(listOf("a", "b", "c", "d"), 0, 40, 0, 40, 1, 1)
        val plan = LobbyReplayPlan.of(r, lead = 0.5)
        assertEquals(0.15, plan.tickGap, 1e-9) // 0.6 / 4, under 0.22
        assertEquals(listOf(0.5, 0.65, 0.8, 0.95), plan.ticks.map { it.at }.map { Math.round(it * 100) / 100.0 })
        assertEquals(1.1, plan.coinsAt!!, 1e-9)
        assertEquals(1.1 + 0.5 + 0.12, plan.barAt!!, 1e-9)
        assertEquals(plan.barAt!! + 0.75, plan.total, 1e-9)
        val up = LobbyReplayPlan.of(LobbyReplay(emptyList(), 90, 110, 90, 110, 1, 2))
        assertTrue(up.fillsToLevelUp)
        assertEquals(0.62 + 0.45 + 0.3, up.total, 1e-9)
        val training = LobbyReplayPlan.of(LobbyReplay(emptyList(), 0, 0, 0, 0, 1, 1, 3, 4))
        assertEquals(0.0, training.trainingAt!!, 1e-9)
        assertNull(training.barAt)
        assertEquals(0.75, training.total, 1e-9)
    }

    @Test
    fun replayEndsOnTheNewNumbers() = runBlocking {
        val r = LobbyReplay(listOf("q"), 90, 110, 90, 110, 1, 2)
        val shown = mutableListOf<LobbyDisplay>()
        var flashed = false
        playReplay(r, LobbyReplayPlan.of(r), { shown += it }, { if (it) flashed = true }, {}, {})
        assertEquals(setOf("q"), shown.first().unticked)
        assertEquals(90, shown.first().coins)
        val last = shown.last()
        assertEquals(110, last.coins)
        assertEquals(2, last.level)
        assertTrue(last.unticked.isEmpty())
        assertTrue(flashed)
    }

    @Test
    fun shownSnapshotSurvivesInSettings() {
        val settings = MemoryKeyValueStore()
        val store = LobbyShownStore(settings)
        assertNull(store.load())
        val snap = LobbySnapshot(120, 120, "2026-12", setOf("a"), 3)
        store.save(snap)
        assertEquals(snap, LobbyShownStore(settings).load())
        settings.putString("lobby.shownSnapshot", "{broken")
        assertNull(store.load())
    }

    @Test
    fun brokersInFixedPinyinOrderAndNeverRecommended() {
        assertEquals(15, BrokerApps.all.size)
        assertEquals(BrokerApps.all.sortedBy { it.pinyin }, BrokerApps.all)
        assertTrue(BrokerApps.shownWords.none { "推薦" in it })
        assertTrue(BrokerApps.all.all { it.url.startsWith("https://play.google.com/store/search?q=") && it.url.endsWith("&c=apps") })
        val settings = MemoryKeyValueStore()
        assertNull(BrokerApps.chosen(settings))
        BrokerApps.picked(null, settings)
        assertNull(BrokerApps.chosen(settings))
        BrokerApps.picked(BrokerApps.broker("cathay"), settings)
        assertEquals("國泰證券", BrokerApps.chosen(settings)?.name)
    }

    @Test
    fun dcaHistoryYearsAndPrompts() {
        assertEquals(listOf(2026), dcaYears(emptySet(), now))
        assertEquals(listOf(2026, 2025, 2024), dcaYears(setOf(YearMonth(2024, 3), YearMonth(2026, 1)), now))
        assertTrue(dcaCanLog(loggedThisMonth = false, locked = false))
        assertFalse(dcaCanLog(loggedThisMonth = true, locked = false))
        assertFalse(dcaCanLog(loggedThisMonth = false, locked = true))
        assertTrue(backfillText(YearMonth(2026, 10)).startsWith("2026 年 10 月沒有買入紀錄，連勝從那裡斷開。"))
    }
}
