package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetSnapshotTests {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Instant = taipei(y, m, d, h, min)
    private val now: Instant get() = at(2026, 11, 21)

    private fun months(from: Pair<Int, Int>, count: Int): List<YearMonth> {
        val out = mutableListOf<YearMonth>(); var m = YearMonth(from.first, from.second)
        repeat(count) { out += m; m = m.next() }
        return out
    }
    private fun game(ms: List<YearMonth>, habit: Habit? = Habit.DCA, done: Map<String, Set<String>> = emptyMap()): GameState {
        var g = GameState(habit = habit, questsDone = done)
        for (m in ms) g = g.insertMonth(m).first
        return g
    }
    private fun portfolio(g: GameState, buyOn: Instant? = null): Portfolio {
        val h = Holding(symbol = "0050", name = "測試", shares = 123456.0, unitCost = 80.0, broker = "", strategy = Strategy.SAVING)
        return Portfolio(holdings = listOf(h), trades = buyOn?.let { listOf(Trade.of(TradeAction.BUY, h, it)) }, game = g)
    }
    /** 12 months 2025-12…2026-11 with a buy on 2026-11-05 and dcaLogged done. */
    private fun running(): WidgetSnapshot {
        val g = game(months(2025 to 12, 12), done = mapOf("2026-11" to setOf("dcaLogged")))
        return WidgetSnapshot.of(portfolio(g, buyOn = at(2026, 11, 5)), skinID = "voxel", now = now)
    }
    private fun encode(s: WidgetSnapshot): ByteArray = CoreJson.json.encodeToString(WidgetSnapshot.serializer(), s).toByteArray()

    @Test fun ofCarriesOnlyTheAllowedKeys() {
        val g = game(months(2025 to 12, 12))
        val s = WidgetSnapshot.of(portfolio(g, buyOn = at(2026, 11, 5)), skinID = "voxel", now = now)
        val text = String(encode(s))
        val json = CoreJson.json.parseToJsonElement(text).jsonObject
        assertEquals(setOf("version", "writtenAt", "month", "streak", "longestStreak", "isNewbie", "habit", "dcaMonths", "quests", "skinID"), json.keys)
        assertEquals(setOf("id", "title", "done"), json.getValue("quests").jsonArray[0].jsonObject.keys)
        assertFalse(text.contains("123456")); assertFalse(text.contains("9876543"))
    }

    @Test fun ofReadsStreakAndQuests() {
        val s = running()
        assertEquals("2026-11", s.month); assertEquals(12, s.streak); assertEquals(12, s.longestStreak); assertFalse(s.isNewbie)
        assertEquals(WidgetQuest(id = "dcaLogged", title = "本月定投一次", done = true), s.quests.first())
        assertEquals(3, s.quests.size); assertEquals("2025-12", s.dcaMonths.first()); assertEquals("2026-11", s.dcaMonths.last())
    }

    @Test fun keepsOnlyTheNewest24Months() {
        val s = WidgetSnapshot.of(portfolio(game(months(2024 to 6, 30)), buyOn = at(2026, 11, 5)), skinID = "voxel", now = now)
        assertEquals(24, s.dcaMonths.size); assertEquals("2024-12", s.dcaMonths.first()); assertEquals("2026-11", s.dcaMonths.last())
    }

    @Test fun dcaTickFollowsTheRecords() {
        val g = game(months(2026 to 11, 1), done = mapOf("2026-11" to setOf("dcaLogged")))
        val s = WidgetSnapshot.of(portfolio(g), skinID = "voxel", now = now)
        assertFalse(s.quests[0].done)
    }

    @Test fun newMonthResetsQuests() {
        val d = running().display(at(2026, 12, 1, 9))
        assertEquals("2026-12", d.month); assertEquals(12, d.streak)
        assertEquals(Quests.forMonth(YearMonth(2026, 12), Habit.DCA, isNewbie = false).map { it.id }, d.quests.map { it.id })
        assertTrue(d.quests.all { !it.done })
    }

    @Test fun newMonthAfterAMissedMonth() {
        val g = game(months(2026 to 6, 5))
        val s = WidgetSnapshot.of(portfolio(g), skinID = "voxel", now = at(2026, 10, 20))
        val d = s.display(at(2026, 12, 2))
        assertEquals(0, d.streak)
        assertEquals(WidgetHero(top = "今天開始", value = 1, bottom = "第 1 個月", record = "最長紀錄 5 個月"), WidgetHero.of(d))
    }

    @Test fun newbieQuestsStayDoneAcrossMonths() {
        val g = game(emptyList(), done = mapOf("2026-11" to setOf("firstDexCard")))
        val s = WidgetSnapshot.of(portfolio(g), skinID = "voxel", now = now)
        assertTrue(s.quests.first { it.id == "firstDexCard" }.done)
        val d = s.display(at(2026, 12, 3))
        assertTrue(d.quests.first { it.id == "firstDexCard" }.done)
        assertFalse(d.quests.first { it.id == "firstPlanSet" }.done)
        assertFalse(d.quests.first { it.id == "dcaLogged" }.done)
    }

    @Test fun longStreakBeyondTheWindow() {
        val s = WidgetSnapshot.of(portfolio(game(months(2024 to 6, 30)), buyOn = at(2026, 11, 5)), skinID = "voxel", now = now)
        assertEquals(30, s.streak)
        assertEquals(30, s.display(at(2026, 12, 3)).streak)
    }

    /**
     * Ruling §10.4: the tick, the streak and the widget follow the records. This month's only buy deleted, the month
     * leaves the streak and the stored months; earlier months are history and stay; the best run is not taken back.
     */
    @Test fun deletedBuyTakesThisMonthOffTheStreak() {
        val g = game(months(2025 to 12, 12))
        val kept = WidgetSnapshot.of(portfolio(g, buyOn = at(2026, 11, 5)), skinID = "voxel", now = now)
        assertEquals(12, kept.streak)
        assertEquals("2026-11", kept.dcaMonths.last())
        val deleted = WidgetSnapshot.of(portfolio(g), skinID = "voxel", now = now)
        assertEquals(11, deleted.streak, "November's debit is not made yet, which is not a break")
        assertEquals("2026-10", deleted.dcaMonths.last())
        assertEquals(11, deleted.dcaMonths.size)
        assertEquals(12, deleted.longestStreak)
        assertFalse(deleted.quests[0].done)
        // The game itself keeps the month (so adding the buy again pays nothing twice).
        assertTrue(YearMonth(2026, 11) in g.dcaMonths)
        assertEquals(12, g.streak(now))
    }

    @Test fun standingMonthsOnlyDropTheCurrentMonth() {
        val g = game(months(2026 to 9, 3))
        val p = portfolio(g)
        val standing = g.standingMonths(p, now)
        assertEquals(setOf(YearMonth(2026, 9), YearMonth(2026, 10)), standing, "Earlier months stand without a trade")
        assertEquals(2, g.streak(now, p))
        assertEquals(3, g.streak(now, portfolio(g, buyOn = at(2026, 11, 20))))
        // A buy in another month does not keep this one.
        assertEquals(2, g.streak(now, portfolio(g, buyOn = at(2026, 10, 20))))
        // Next month, November is history and stands as recorded.
        assertEquals(g.dcaMonths, g.standingMonths(p, at(2026, 12, 2)))
        assertEquals(3, GameStreak.streak(g.dcaMonths, now))
    }

    @Test fun sameMonthIsUnchanged() {
        val s = running()
        assertEquals(s, s.display(now.plusSeconds(3 * 86_400L)))
    }

    @Test fun unchangedIgnoresWrittenAt() {
        val p = portfolio(game(months(2025 to 12, 12)))
        val a = WidgetSnapshot.of(p, skinID = "voxel", now = now)
        val b = WidgetSnapshot.of(p, skinID = "voxel", now = now.plusSeconds(60))
        assertNotEquals(a, b); assertEquals(a.unchanged, b.unchanged)
    }

    @Test fun unreadableFileShowsNewbie() {
        assertNull(WidgetSnapshot.decode("{".toByteArray()))
        val s = running().copy(version = 2)
        assertNull(WidgetSnapshot.decode(encode(s)))
        assertEquals(running(), WidgetSnapshot.decode(encode(running())))
        assertEquals(WidgetHero(top = "今天開始", value = 1, bottom = "第 1 個月", record = null), WidgetHero.of(WidgetSnapshot.newbie(now)))
    }

    /** The lobby's words (LobbyHero, 「第 1 個月，今天開始」): the 1 always has its unit under it. */
    @Test fun heroCopy() {
        assertEquals(WidgetHero(top = "連續定投", value = 12, bottom = "個月", record = null), WidgetHero.of(running()))
        var broken = running().copy(streak = 0, longestStreak = 0, isNewbie = false)
        assertEquals(WidgetHero(top = "今天開始", value = 1, bottom = "第 1 個月", record = "最長紀錄 1 個月"), WidgetHero.of(broken))
        broken = broken.copy(longestStreak = 5)
        assertEquals("最長紀錄 5 個月", WidgetHero.of(broken).record)
        assertEquals(WidgetHero(top = "今天開始", value = 1, bottom = "第 1 個月", record = null), WidgetHero.of(WidgetSnapshot.newbie(now)))
    }

    @Test fun questLine() {
        val s = running().copy(quests = listOf(WidgetQuest("a", "a", true), WidgetQuest("b", "b", true), WidgetQuest("c", "c", false)))
        assertEquals("本月任務 2/3", s.questLine)
    }

    @Test fun nextMonthStart() {
        assertEquals(Instant.parse("2026-11-30T16:00:00Z"), WidgetSnapshot.nextMonthStart(now))
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), WidgetSnapshot.nextMonthStart(at(2026, 12, 31, 23, 59)))
    }

    @Test fun sampleTicksTheFirstQuestsAndKeepsTheRun() {
        val s = WidgetSnapshot.sample(streak = 12, done = 2, skinID = "voxel", now = now)
        assertEquals("2026-11", s.month)
        assertEquals(12, s.streak); assertEquals(12, s.longestStreak)
        assertEquals(listOf(true, true) + List(s.quests.size - 2) { false }, s.quests.map { it.done })
        assertEquals(Quests.forMonth(YearMonth(2026, 11), Habit.DCA, false).map { it.id }, s.quests.map { it.id })
        assertEquals("voxel", s.skinID)
        val broken = WidgetSnapshot.sample(streak = 0, longest = 5, done = 0, now = now)
        assertEquals(WidgetHero("今天開始", 1, "第 1 個月", "最長紀錄 5 個月"), WidgetHero.of(broken))
        assertEquals("本月任務 0/${broken.quests.size}", broken.questLine)
    }
}
