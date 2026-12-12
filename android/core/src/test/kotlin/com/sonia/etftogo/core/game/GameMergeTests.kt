package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sync.SyncMerge
import com.sonia.etftogo.core.sync.SyncPayload
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Port of GameMergeTests.swift. GAME-MERGE: two phones' game progress put together field by field during sync
 * (`SyncMerge.game`), so what either phone earned stays and no reward is paid twice.
 */
class GameMergeTests {
    private val nov = YearMonth(2026, 11)
    private val dec = YearMonth(2026, 12)
    private fun at(day: Int): Instant = Instant.ofEpochSecond(1_795_000_000L + day * 86_400L)

    /** What both phones had when they last synced. */
    private fun base(): GameState = GameState(
        xp = 200, coins = 200,
        dcaMonths = setOf(nov),
        longestStreak = 1,
        collected = mapOf("0050" to at(0)),
        rewardKeys = setOf("dca|2026-11"),
        xpByMonth = mapOf("2026-11" to 200),
        questsDone = mapOf("2026-11" to setOf("firstPlanSet")),
    )

    private fun battle(id: String, day: Int, seen: Boolean = false): BattleRecord =
        BattleRecord(id = id, playedAt = at(day), mySide = BattleSide.A, opponent = "對手", deckA = emptyList(), deckB = emptyList(),
            seed = "0123456789abcdef", winner = BattleSide.A, winsA = 3, winsB = 1, seen = seen)

    /** Swift `XCTAssertNil(g.buyCosmetic(...))` on a `var`: buys, asserts no error, returns the new state. */
    private fun GameState.bought(id: String, now: Instant): GameState {
        val (next, error) = buyCosmetic(id, now)
        assertNull(error, id)
        return next
    }

    /** Swift `g.equipCosmetic(id)` with its result discarded. */
    private fun GameState.wearing(id: String): GameState = equipCosmetic(id).first

    // The audit's case: phone A collects a card offline while phone B logs a DCA month. Both stay.
    @Test fun aCardOnOnePhoneAndADCAOnTheOtherBothStay() {
        val b0 = base()
        val a = b0.copy(
            xp = b0.xp + 30, coins = b0.coins + 30,
            collected = b0.collected + ("00878" to at(3)),
            rewardKeys = b0.rewardKeys + "dex|00878",
            xpByMonth = b0.xpByMonth + ("2026-11" to 230),
            questsDone = b0.questsDone + ("2026-11" to (b0.questsDone["2026-11"] ?: emptySet()) + "collectCard"),
        )
        val b = b0.copy(
            xp = b0.xp + 100, coins = b0.coins + 100,
            dcaMonths = b0.dcaMonths + dec,
            longestStreak = 2,
            rewardKeys = b0.rewardKeys + "dca|2026-12",
            xpByMonth = b0.xpByMonth + ("2026-12" to 100),
        )

        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(setOf("0050", "00878"), merged.collected.keys, "phone A's card stays")
        assertEquals(setOf(nov, dec), merged.dcaMonths, "phone B's month stays")
        assertEquals(setOf("dca|2026-11", "dex|00878", "dca|2026-12"), merged.rewardKeys)
        assertEquals(setOf("firstPlanSet", "collectCard"), merged.questsDone["2026-11"])
        assertEquals(2, merged.longestStreak)
        // The larger total, never a sum: a reward both phones recorded is never paid twice.
        assertEquals(300, merged.xp)
        assertEquals(300, merged.coins)
        assertTrue(merged.xpByMonth.values.sum() <= merged.xp, "the months never add up to more than the total")
    }

    @Test fun theSameRewardOnBothPhonesIsPaidOnce() {
        // Two months in a row on each, so the streak the merge works out from the months is the one they hold.
        val a = base().let { it.copy(xp = 300, rewardKeys = it.rewardKeys + "dca|2026-12", dcaMonths = it.dcaMonths + dec, longestStreak = 2) }
        val b = base().let { it.copy(xp = 300, rewardKeys = it.rewardKeys + "dca|2026-12", dcaMonths = it.dcaMonths + dec, longestStreak = 2) }
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(300, merged.xp)
        assertEquals(1, merged.rewardKeys.count { it == "dca|2026-12" })
        assertEquals(a.checkedForAdoption(), merged, "two equal copies merge to the same copy")
    }

    @Test fun earliestDatesAndTheLargerCounters() {
        val a = base().let {
            it.copy(collected = it.collected + ("00919" to at(9)), unlocked = mapOf("feeSaver" to at(5)),
                counts = mapOf("feeCompared" to 2, "yearReport" to 1))
        }
        val b = base().let {
            it.copy(collected = it.collected + ("00919" to at(4)), unlocked = mapOf("feeSaver" to at(7), "dexCollector" to at(8)),
                counts = mapOf("feeCompared" to 5))
        }
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(at(4), merged.collected["00919"], "the card was first had on day 4")
        assertEquals(at(5), merged.unlocked["feeSaver"])
        assertEquals(at(8), merged.unlocked["dexCollector"])
        assertEquals(mapOf("feeCompared" to 5, "yearReport" to 1), merged.counts)
    }

    // Training: the ledger is a union (the larger entry per key), each card the higher level, and the balance is
    // what the merged ledger earned less what the merged levels cost, never below 0.
    @Test fun trainingLedgerAndCards() {
        val a = base().copy(
            trainingLedger = mapOf("train|checkin|2026-12-01" to 1, "train|dca|2026-11" to 15),
            cardTraining = mapOf(
                "0050" to CardTraining(level = 3, alloc = StatAllocation(atk = 2), lv10 = null, respecMonth = null),
                "00878" to CardTraining(level = 2, alloc = StatAllocation(), lv10 = null, respecMonth = "2026-11"),
            ),
        )
        val b = base().copy(
            trainingLedger = mapOf("train|checkin|2026-12-01" to 1, "train|checkin|2026-12-02" to 1, "train|dca|2026-11" to 20),
            cardTraining = mapOf(
                "0050" to CardTraining(level = 2, alloc = StatAllocation(hp = 1), lv10 = null, respecMonth = null),
                "00878" to CardTraining(level = 2, alloc = StatAllocation(def = 1), lv10 = null, respecMonth = "2026-12"),
                "00919" to CardTraining(level = 2, alloc = StatAllocation(), lv10 = null, respecMonth = null),
            ),
        )
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(mapOf("train|checkin|2026-12-01" to 1, "train|checkin|2026-12-02" to 1, "train|dca|2026-11" to 20), merged.trainingLedger)
        assertEquals(3, merged.cardTraining["0050"]?.level, "the higher level")
        assertEquals(StatAllocation(atk = 2), merged.cardTraining["0050"]?.alloc)
        assertEquals("2026-12", merged.cardTraining["00878"]?.respecMonth, "same level: the later 重新分配")
        assertEquals(StatAllocation(def = 1), merged.cardTraining["00878"]?.alloc)
        assertEquals(2, merged.cardTraining["00919"]?.level, "a card trained on one phone only")
        assertEquals(22, merged.trainingEarned)
        assertEquals(maxOf(0, merged.trainingEarned - merged.trainingSpent), merged.trainingBalance)
        assertTrue(merged.trainingBalance >= 0)
    }

    @Test fun battlesQuizAndSeries() {
        val a = base().copy(
            battleHistory = (0 until 30).map { battle("a$it", it) } + battle("shared", 40, seen = false),
            battleWonSeries = setOf("marketCap"),
            lastQuiz = QuizAnswer(day = "2026-12-03", id = "q1", choice = 0, correct = true),
        )
        val b = base().copy(
            battleHistory = (0 until 30).map { battle("b$it", it + 10) } + battle("shared", 40, seen = true),
            battleWonSeries = setOf("bond"),
            lastQuiz = QuizAnswer(day = "2026-12-05", id = "q2", choice = 1, correct = false),
        )
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(Battle.historyLimit, merged.battleHistory.size)
        assertEquals(Battle.historyLimit, merged.battleHistory.map { it.id }.toSet().size, "each battle once")
        assertEquals("shared", merged.battleHistory.first().id, "newest first")
        assertEquals(true, merged.battleHistory.first().seen, "seen on either phone")
        val dates = merged.battleHistory.map { it.playedAt }
        assertEquals(dates.sortedDescending(), dates)
        assertEquals(setOf("marketCap", "bond"), merged.battleWonSeries)
        assertEquals("q2", merged.lastQuiz?.id, "the later day")
    }

    @Test fun streakCoversRunsJoinedAcrossPhones() {
        val a = base().copy(dcaMonths = setOf(YearMonth(2026, 9), YearMonth(2026, 10)), longestStreak = 2)
        val b = base().copy(dcaMonths = setOf(nov, dec), longestStreak = 2)
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(4, merged.longestStreak, "September to December in a row")
        assertEquals(0, SyncMerge.longestRun(emptySet()))
        assertEquals(2, SyncMerge.longestRun(setOf(YearMonth(2025, 12), YearMonth(2026, 1), nov)), "across a year")
    }

    // Each month's larger figure, unless together they would come to more than the total kept.
    @Test fun monthsFallBackToTheLeadersWhenTheyWouldAddUpTooHigh() {
        val a = base().copy(xp = 230, xpByMonth = mapOf("2026-11" to 230))
        val b = base().copy(xp = 300, xpByMonth = mapOf("2026-11" to 200, "2026-12" to 100))
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(300, merged.xp)
        assertEquals(mapOf("2026-11" to 200, "2026-12" to 100), merged.xpByMonth, "230 + 100 is more than 300: the leader's months")
    }

    @Test fun oneSideMissing() {
        val a = base()
        assertEquals(a, SyncMerge.game(a, null))
        assertEquals(a.checkedForAdoption(), SyncMerge.game(null, a))
        assertNull(SyncMerge.game(null, null))
        // A fresh copy adds nothing and takes nothing away.
        assertEquals(a.xp, SyncMerge.game(a, GameState())?.xp)
        assertEquals(a.collected, SyncMerge.game(GameState(), a)?.collected)
    }

    // Through the whole payload merge, as `CloudSync` runs it.
    @Test fun payloadMergeUsesTheFieldMerge() {
        val phone = Portfolio(game = base().let { it.copy(collected = it.collected + ("00878" to at(2))) })
        val cloud = Portfolio(game = base().let { it.copy(xp = 900, dcaMonths = it.dcaMonths + dec) })
        val merged = SyncMerge.merge(SyncPayload(records = phone, settings = emptyMap()), SyncPayload(records = cloud, settings = emptyMap()))
        assertEquals(900, merged.records.game?.xp)
        assertEquals(at(2), merged.records.game?.collected?.get("00878"))
        assertEquals(setOf(nov, dec), merged.records.game?.dcaMonths)
    }

    // MARK: 金幣商店 (`GameState.mergeCoins`)

    /** Both phones last synced with 1,000 coins. A buys a frame offline; B earns 100 more and buys a back. */
    @Test fun purchasesAreAUnionAndNothingSpentComesBack() {
        val start = base().copy(xp = 1000, coins = 1000)
        val a = start.bought("frame.dots", at(1)).wearing("frame.dots")
        val b = start.copy(xp = start.xp + 100, coins = start.coins + 100).bought("back.plaid", at(2)).wearing("back.plaid")

        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(setOf("frame.dots", "back.plaid"), merged.cosmetics.keys)
        assertEquals(700, merged.coinsSpent)
        assertEquals(1100, merged.coinsEarned, "the larger total earned, as experience")
        assertEquals(400, merged.coins, "earned less both purchases: taking the larger balance would hand one back")
        assertEquals("frame.dots", merged.equipped(CosmeticSlot.CARD_FRAME)?.id)
        assertEquals("back.plaid", merged.equipped(CosmeticSlot.CARD_BACK)?.id, "the other phone's look fills a slot this one never chose")
        val other = assertNotNull(SyncMerge.game(b, a))
        assertEquals(400, other.coins, "the same balance from either side")
        assertEquals(merged.cosmetics, other.cosmetics)
    }

    @Test fun theSameLookBoughtOnBothPhonesIsPaidOnce() {
        val start = base().copy(xp = 1000, coins = 1000)
        val a = start.buyCosmetic("frame.ribbon", at(3)).first
        val b = start.buyCosmetic("frame.ribbon", at(1)).first
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(mapOf("frame.ribbon" to CosmeticPurchase(price = 500, at = at(1))), merged.cosmetics, "kept once, as the earlier purchase")
        assertEquals(500, merged.coins, "one look, one price")
    }

    @Test fun coinsSpentTwiceWhileApartStopAtZero() {
        val start = base().copy(xp = 1000, coins = 1000)
        val a = start.buyCosmetic("frame.vine", at(1)).first
        val b = start.buyCosmetic("back.rings", at(2)).first
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(setOf("frame.vine", "back.rings"), merged.cosmetics.keys, "both looks are kept")
        assertEquals(0, merged.coins, "the same coins spent on both phones: the balance stops at 0, never below")
        assertEquals(a.coinsSinceCelebration, merged.coinsSinceCelebration, "LEVEL×UP's list is untouched by the spending")
    }

    @Test fun thisPhonesWornLookWinsEachSlot() {
        val start = base().copy(xp = 3000, coins = 3000)
            .buyCosmetic("frame.dots", at(1)).first
            .buyCosmetic("frame.checker", at(1)).first
            .buyCosmetic("decor.meadow", at(1)).first
        val a = start.wearing("frame.dots").unequipCosmetic(CosmeticSlot.LOBBY_DECOR)
        val b = start.wearing("frame.checker").wearing("decor.meadow")
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals("frame.dots", merged.equipped(CosmeticSlot.CARD_FRAME)?.id, "this phone's choice")
        assertNull(merged.equipped(CosmeticSlot.LOBBY_DECOR), "emptied on purpose here stays empty")
        assertEquals(a.coins, merged.coins, "the same purchases: nothing more to pay, nothing back")
    }

    @Test fun theCoinsLevelUpListsSurviveTheMerge() {
        val start = base().copy(xp = 1000, coins = 1000, celebratedCoins = 900)
        val b = start.copy(xp = start.xp + 200, coins = start.coins + 200)
        val a = start.buyCosmetic("frame.dots", at(1)).first
        assertEquals(100, a.coinsSinceCelebration)
        assertEquals(300, b.coinsSinceCelebration)
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(900, merged.coins)
        assertEquals(300, merged.coinsSinceCelebration, "earned since the celebration, the purchase takes nothing off")
        val c = b.celebrate(GameRules.level(b.xp))
        val later = assertNotNull(SyncMerge.game(a, c))
        assertEquals(0, later.coinsSinceCelebration, "the later celebration on either phone counts")
        assertEquals(900, later.coins)
    }

    @Test fun equalCopiesWithPurchasesMergeToTheSameCopy() {
        val a = base().copy(xp = 1000, coins = 1000, celebratedCoins = 1000)
            .buyCosmetic("decor.rainbow", at(2)).first
            .wearing("decor.rainbow")
        assertEquals(a.checkedForAdoption(), SyncMerge.game(a, a))
    }

    @Test fun faceToFaceNicknamePrefersThisPhone() {
        var a = base().copy(faceToFaceNickname = "阿明")
        val b = base().copy(faceToFaceNickname = "小存")
        assertEquals("阿明", assertNotNull(SyncMerge.game(a, b)).faceToFaceNickname)
        a = a.copy(faceToFaceNickname = null)
        assertEquals("小存", assertNotNull(SyncMerge.game(a, b)).faceToFaceNickname)
    }

    @Test fun mergedHistoryKeepsTheKind() {
        val f = battle("f1", 5).copy(kind = BattleKind.FACE_TO_FACE)
        val a = base().copy(battleHistory = listOf(f))
        val b = base().copy(battleHistory = listOf(battle("c1", 4)))
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(BattleKind.FACE_TO_FACE, merged.battleHistory.first { it.id == "f1" }.kind)
        assertEquals(BattleKind.CLOUD, merged.battleHistory.first { it.id == "c1" }.kind)
    }
}
