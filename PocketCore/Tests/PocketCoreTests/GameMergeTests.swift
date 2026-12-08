import XCTest
@testable import PocketCore

/// GAME-MERGE: two phones' game progress put together field by field during sync (`SyncMerge.game`), so what either
/// phone earned stays and no reward is paid twice.
final class GameMergeTests: XCTestCase {
    private let nov = YearMonth(year: 2026, month: 11)
    private let dec = YearMonth(year: 2026, month: 12)
    private func at(_ day: Int) -> Date { Date(timeIntervalSince1970: 1_795_000_000 + Double(day) * 86_400) }

    /// What both phones had when they last synced.
    private func base() -> GameState {
        var g = GameState()
        g.xp = 200; g.coins = 200
        g.dcaMonths = [nov]
        g.longestStreak = 1
        g.collected = ["0050": at(0)]
        g.rewardKeys = ["dca|2026-11"]
        g.xpByMonth = ["2026-11": 200]
        g.questsDone = ["2026-11": ["firstPlanSet"]]
        return g
    }

    private func battle(_ id: String, day: Int, seen: Bool = false) -> BattleRecord {
        BattleRecord(id: id, playedAt: at(day), mySide: .a, opponent: "對手", deckA: [], deckB: [], seed: "0123456789abcdef",
                     winner: .a, winsA: 3, winsB: 1, seen: seen)
    }

    // The audit's case: phone A collects a card offline while phone B logs a DCA month. Both stay.
    func testACardOnOnePhoneAndADCAOnTheOtherBothStay() throws {
        var a = base()
        a.xp += 30; a.coins += 30
        a.collected["00878"] = at(3)
        a.rewardKeys.insert("dex|00878")
        a.xpByMonth["2026-11"] = 230
        a.questsDone["2026-11", default: []].insert("collectCard")
        var b = base()
        b.xp += 100; b.coins += 100
        b.dcaMonths.insert(dec)
        b.longestStreak = 2
        b.rewardKeys.insert("dca|2026-12")
        b.xpByMonth["2026-12"] = 100

        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(Set(merged.collected.keys), ["0050", "00878"], "phone A's card stays")
        XCTAssertEqual(merged.dcaMonths, [nov, dec], "phone B's month stays")
        XCTAssertEqual(merged.rewardKeys, ["dca|2026-11", "dex|00878", "dca|2026-12"])
        XCTAssertEqual(merged.questsDone["2026-11"], ["firstPlanSet", "collectCard"])
        XCTAssertEqual(merged.longestStreak, 2)
        // The larger total, never a sum: a reward both phones recorded is never paid twice.
        XCTAssertEqual(merged.xp, 300)
        XCTAssertEqual(merged.coins, 300)
        XCTAssertLessThanOrEqual(merged.xpByMonth.values.reduce(0, +), merged.xp, "the months never add up to more than the total")
    }

    func testTheSameRewardOnBothPhonesIsPaidOnce() throws {
        // Two months in a row on each, so the streak the merge works out from the months is the one they hold.
        var a = base(); a.xp = 300; a.rewardKeys.insert("dca|2026-12"); a.dcaMonths.insert(dec); a.longestStreak = 2
        var b = base(); b.xp = 300; b.rewardKeys.insert("dca|2026-12"); b.dcaMonths.insert(dec); b.longestStreak = 2
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.xp, 300)
        XCTAssertEqual(merged.rewardKeys.filter { $0 == "dca|2026-12" }.count, 1)
        XCTAssertEqual(merged, a.checkedForAdoption(), "two equal copies merge to the same copy")
    }

    func testEarliestDatesAndTheLargerCounters() throws {
        var a = base(); a.collected["00919"] = at(9); a.unlocked = ["feeSaver": at(5)]; a.counts = ["feeCompared": 2, "yearReport": 1]
        var b = base(); b.collected["00919"] = at(4); b.unlocked = ["feeSaver": at(7), "dexCollector": at(8)]; b.counts = ["feeCompared": 5]
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.collected["00919"], at(4), "the card was first had on day 4")
        XCTAssertEqual(merged.unlocked["feeSaver"], at(5))
        XCTAssertEqual(merged.unlocked["dexCollector"], at(8))
        XCTAssertEqual(merged.counts, ["feeCompared": 5, "yearReport": 1])
    }

    // Training: the ledger is a union (the larger entry per key), each card the higher level, and the balance is
    // what the merged ledger earned less what the merged levels cost, never below 0.
    func testTrainingLedgerAndCards() throws {
        var a = base()
        a.trainingLedger = ["train|checkin|2026-12-01": 1, "train|dca|2026-11": 15]
        a.cardTraining = ["0050": CardTraining(level: 3, alloc: StatAllocation(atk: 2), lv10: nil, respecMonth: nil),
                          "00878": CardTraining(level: 2, alloc: StatAllocation(), lv10: nil, respecMonth: "2026-11")]
        var b = base()
        b.trainingLedger = ["train|checkin|2026-12-01": 1, "train|checkin|2026-12-02": 1, "train|dca|2026-11": 20]
        b.cardTraining = ["0050": CardTraining(level: 2, alloc: StatAllocation(hp: 1), lv10: nil, respecMonth: nil),
                          "00878": CardTraining(level: 2, alloc: StatAllocation(def: 1), lv10: nil, respecMonth: "2026-12"),
                          "00919": CardTraining(level: 2, alloc: StatAllocation(), lv10: nil, respecMonth: nil)]
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.trainingLedger, ["train|checkin|2026-12-01": 1, "train|checkin|2026-12-02": 1, "train|dca|2026-11": 20])
        XCTAssertEqual(merged.cardTraining["0050"]?.level, 3, "the higher level")
        XCTAssertEqual(merged.cardTraining["0050"]?.alloc, StatAllocation(atk: 2))
        XCTAssertEqual(merged.cardTraining["00878"]?.respecMonth, "2026-12", "same level: the later 重新分配")
        XCTAssertEqual(merged.cardTraining["00878"]?.alloc, StatAllocation(def: 1))
        XCTAssertEqual(merged.cardTraining["00919"]?.level, 2, "a card trained on one phone only")
        XCTAssertEqual(merged.trainingEarned, 22)
        XCTAssertEqual(merged.trainingBalance, max(0, merged.trainingEarned - merged.trainingSpent))
        XCTAssertGreaterThanOrEqual(merged.trainingBalance, 0)
    }

    func testBattlesQuizAndSeries() throws {
        var a = base()
        a.battleHistory = (0..<30).map { battle("a\($0)", day: $0) } + [battle("shared", day: 40, seen: false)]
        a.battleWonSeries = ["marketCap"]
        a.lastQuiz = QuizAnswer(day: "2026-12-03", id: "q1", choice: 0, correct: true)
        var b = base()
        b.battleHistory = (0..<30).map { battle("b\($0)", day: $0 + 10) } + [battle("shared", day: 40, seen: true)]
        b.battleWonSeries = ["bond"]
        b.lastQuiz = QuizAnswer(day: "2026-12-05", id: "q2", choice: 1, correct: false)
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.battleHistory.count, Battle.historyLimit)
        XCTAssertEqual(Set(merged.battleHistory.map(\.id)).count, Battle.historyLimit, "each battle once")
        XCTAssertEqual(merged.battleHistory.first?.id, "shared", "newest first")
        XCTAssertEqual(merged.battleHistory.first?.seen, true, "seen on either phone")
        let dates = merged.battleHistory.map(\.playedAt)
        XCTAssertEqual(dates, dates.sorted(by: >))
        XCTAssertEqual(merged.battleWonSeries, ["marketCap", "bond"])
        XCTAssertEqual(merged.lastQuiz?.id, "q2", "the later day")
    }

    func testStreakCoversRunsJoinedAcrossPhones() throws {
        var a = base(); a.dcaMonths = [YearMonth(year: 2026, month: 9), YearMonth(year: 2026, month: 10)]; a.longestStreak = 2
        var b = base(); b.dcaMonths = [nov, dec]; b.longestStreak = 2
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.longestStreak, 4, "September to December in a row")
        XCTAssertEqual(SyncMerge.longestRun([]), 0)
        XCTAssertEqual(SyncMerge.longestRun([YearMonth(year: 2025, month: 12), YearMonth(year: 2026, month: 1), nov]), 2, "across a year")
    }

    // Each month's larger figure, unless together they would come to more than the total kept.
    func testMonthsFallBackToTheLeadersWhenTheyWouldAddUpTooHigh() throws {
        var a = base(); a.xp = 230; a.xpByMonth = ["2026-11": 230]
        var b = base(); b.xp = 300; b.xpByMonth = ["2026-11": 200, "2026-12": 100]
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.xp, 300)
        XCTAssertEqual(merged.xpByMonth, ["2026-11": 200, "2026-12": 100], "230 + 100 is more than 300: the leader's months")
    }

    func testOneSideMissing() {
        let a = base()
        XCTAssertEqual(SyncMerge.game(a, nil), a)
        XCTAssertEqual(SyncMerge.game(nil, a), a.checkedForAdoption())
        XCTAssertNil(SyncMerge.game(nil, nil))
        // A fresh copy adds nothing and takes nothing away.
        XCTAssertEqual(SyncMerge.game(a, GameState())?.xp, a.xp)
        XCTAssertEqual(SyncMerge.game(GameState(), a)?.collected, a.collected)
    }

    // Through the whole payload merge, as `CloudSync` runs it.
    func testPayloadMergeUsesTheFieldMerge() {
        var phone = Portfolio(); phone.game = base(); phone.game?.collected["00878"] = at(2)
        var cloud = Portfolio(); cloud.game = base(); cloud.game?.xp = 900; cloud.game?.dcaMonths.insert(dec)
        let merged = SyncMerge.merge(phone: SyncPayload(records: phone, settings: [:]), cloud: SyncPayload(records: cloud, settings: [:]))
        XCTAssertEqual(merged.records.game?.xp, 900)
        XCTAssertEqual(merged.records.game?.collected["00878"], at(2))
        XCTAssertEqual(merged.records.game?.dcaMonths, [nov, dec])
    }

    // MARK: 金幣商店 (`GameState.mergeCoins`)

    /// Both phones last synced with 1,000 coins. A buys a frame offline; B earns 100 more and buys a back.
    func testPurchasesAreAUnionAndNothingSpentComesBack() throws {
        var a = base(); a.xp = 1000; a.coins = 1000
        var b = a
        XCTAssertNil(a.buyCosmetic("frame.dots", now: at(1)))
        a.equipCosmetic("frame.dots")
        b.xp += 100; b.coins += 100
        XCTAssertNil(b.buyCosmetic("back.plaid", now: at(2)))
        b.equipCosmetic("back.plaid")

        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(Set(merged.cosmetics.keys), ["frame.dots", "back.plaid"])
        XCTAssertEqual(merged.coinsSpent, 700)
        XCTAssertEqual(merged.coinsEarned, 1100, "the larger total earned, as experience")
        XCTAssertEqual(merged.coins, 400, "earned less both purchases: taking the larger balance would hand one back")
        XCTAssertEqual(merged.equipped(.cardFrame)?.id, "frame.dots")
        XCTAssertEqual(merged.equipped(.cardBack)?.id, "back.plaid", "the other phone's look fills a slot this one never chose")
        let other = try XCTUnwrap(SyncMerge.game(b, a))
        XCTAssertEqual(other.coins, 400, "the same balance from either side")
        XCTAssertEqual(other.cosmetics, merged.cosmetics)
    }

    func testTheSameLookBoughtOnBothPhonesIsPaidOnce() throws {
        var a = base(); a.xp = 1000; a.coins = 1000
        var b = a
        a.buyCosmetic("frame.ribbon", now: at(3))
        b.buyCosmetic("frame.ribbon", now: at(1))
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.cosmetics, ["frame.ribbon": CosmeticPurchase(price: 500, at: at(1))], "kept once, as the earlier purchase")
        XCTAssertEqual(merged.coins, 500, "one look, one price")
    }

    func testCoinsSpentTwiceWhileApartStopAtZero() throws {
        var a = base(); a.xp = 1000; a.coins = 1000
        var b = a
        a.buyCosmetic("frame.vine", now: at(1))
        b.buyCosmetic("back.rings", now: at(2))
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(Set(merged.cosmetics.keys), ["frame.vine", "back.rings"], "both looks are kept")
        XCTAssertEqual(merged.coins, 0, "the same coins spent on both phones: the balance stops at 0, never below")
        XCTAssertEqual(merged.coinsSinceCelebration, a.coinsSinceCelebration, "LEVEL×UP's list is untouched by the spending")
    }

    func testThisPhonesWornLookWinsEachSlot() throws {
        var a = base(); a.xp = 3000; a.coins = 3000
        a.buyCosmetic("frame.dots", now: at(1))
        a.buyCosmetic("frame.checker", now: at(1))
        a.buyCosmetic("decor.meadow", now: at(1))
        var b = a
        a.equipCosmetic("frame.dots")
        a.unequipCosmetic(.lobbyDecor)
        b.equipCosmetic("frame.checker")
        b.equipCosmetic("decor.meadow")
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.equipped(.cardFrame)?.id, "frame.dots", "this phone's choice")
        XCTAssertNil(merged.equipped(.lobbyDecor), "emptied on purpose here stays empty")
        XCTAssertEqual(merged.coins, a.coins, "the same purchases: nothing more to pay, nothing back")
    }

    func testTheCoinsLevelUpListsSurviveTheMerge() throws {
        var a = base(); a.xp = 1000; a.coins = 1000; a.celebratedCoins = 900
        var b = a
        b.xp += 200; b.coins += 200
        a.buyCosmetic("frame.dots", now: at(1))
        XCTAssertEqual(a.coinsSinceCelebration, 100)
        XCTAssertEqual(b.coinsSinceCelebration, 300)
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.coins, 900)
        XCTAssertEqual(merged.coinsSinceCelebration, 300, "earned since the celebration, the purchase takes nothing off")
        var c = b
        c.celebrate(GameRules.level(xp: c.xp))
        let later = try XCTUnwrap(SyncMerge.game(a, c))
        XCTAssertEqual(later.coinsSinceCelebration, 0, "the later celebration on either phone counts")
        XCTAssertEqual(later.coins, 900)
    }

    func testEqualCopiesWithPurchasesMergeToTheSameCopy() throws {
        var a = base(); a.xp = 1000; a.coins = 1000; a.celebratedCoins = 1000
        a.buyCosmetic("decor.rainbow", now: at(2))
        a.equipCosmetic("decor.rainbow")
        XCTAssertEqual(SyncMerge.game(a, a), a.checkedForAdoption())
    }

    func testFaceToFaceNicknamePrefersThisPhone() throws {
        var a = base(), b = base()
        a.faceToFaceNickname = "阿明"; b.faceToFaceNickname = "小存"
        XCTAssertEqual(try XCTUnwrap(SyncMerge.game(a, b)).faceToFaceNickname, "阿明")
        a.faceToFaceNickname = nil
        XCTAssertEqual(try XCTUnwrap(SyncMerge.game(a, b)).faceToFaceNickname, "小存")
    }

    func testMergedHistoryKeepsTheKind() throws {
        var a = base(), b = base()
        var f = battle("f1", day: 5)
        f.kind = .faceToFace
        a.battleHistory = [f]
        b.battleHistory = [battle("c1", day: 4)]
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.battleHistory.first { $0.id == "f1" }?.kind, .faceToFace)
        XCTAssertEqual(merged.battleHistory.first { $0.id == "c1" }?.kind, .cloud)
    }
}
