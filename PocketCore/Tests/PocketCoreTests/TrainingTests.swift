import XCTest
@testable import PocketCore

/// Card training (contract §A.10–A.12): costs, caps, the ledger that never pays twice, the monthly respec, the level 5
/// and 10 milestones, the daily check-in, and that no amount of money makes a card stronger.
final class TrainingTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int, hour: Int = 12, minute: Int = 0) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: hour, minute: minute))!
    }
    private var now: Date { date(2026, 12, 6) }

    /// A player who has collected `codes` and earned `points` training points.
    private func player(collected codes: [String] = ["0050"], points: Int = 0) -> GameState {
        var g = GameState()
        for code in codes { g.collected[code] = date(2026, 11, 1) }
        if points > 0 { g.trainingLedger["train|demo"] = points }
        return g
    }

    // MARK: Costs and keys

    func testLevelCostIsFiveTimesTheLevel() {
        XCTAssertEqual((1...9).map { Training.cost(level: $0) }, [5, 10, 15, 20, 25, 30, 35, 40, 45])
        XCTAssertEqual(Training.totalCost(toReach: 1), 0)
        XCTAssertEqual(Training.totalCost(toReach: 2), 5)
        XCTAssertEqual(Training.totalCost(toReach: 5), 50)
        XCTAssertEqual(Training.totalCost(toReach: 10), 225)
        XCTAssertEqual(Training.totalCost(toReach: 11), 225, "Kept to 1…10")
        XCTAssertEqual(Training.totalCost(toReach: 0), 0)
        XCTAssertEqual(Training.totalCost(toReach: 10), (1...9).map { Training.cost(level: $0) }.reduce(0, +))
    }

    func testWeekKeysAreISOWeeksInTaipeiTime() {
        XCTAssertEqual(Training.weekKey(date(2026, 12, 6)), "2026-W49", "A Sunday ends its week")
        XCTAssertEqual(Training.weekKey(date(2026, 12, 7)), "2026-W50", "Weeks start on Monday")
        XCTAssertEqual(Training.weekKey(date(2026, 12, 31)), "2026-W53")
        XCTAssertEqual(Training.weekKey(date(2027, 1, 1)), "2026-W53", "The new year's first days can be last year's week")
        XCTAssertEqual(Training.weekKey(date(2027, 1, 4)), "2027-W01")
        XCTAssertEqual(Training.weekKey(date(2026, 1, 1)), "2026-W01")
        // Taipei midnight, not UTC: Monday 00:30 in Taipei is still Sunday in UTC.
        XCTAssertEqual(Training.weekKey(date(2026, 12, 6, hour: 23, minute: 30)), "2026-W49")
        XCTAssertEqual(Training.weekKey(date(2026, 12, 7, hour: 0, minute: 30)), "2026-W50")
    }

    func testLedgerKeysAndSources() {
        XCTAssertEqual(Training.key(.checkin, "2026-12-06"), "train|checkin|2026-12-06")
        XCTAssertEqual(Training.key(.quest, "2026-11", "dcaLogged"), "train|quest|2026-11|dcaLogged")
        XCTAssertEqual(Training.key(.battle, "2026-12-06", "abc"), "train|battle|2026-12-06|abc")
        for source in Training.Source.allCases {
            XCTAssertEqual(Training.source(ofKey: Training.key(source, "2026-12")), source)
            XCTAssertFalse(source.label.isEmpty)
            XCTAssertFalse(source.cadence.isEmpty)
        }
        XCTAssertNil(Training.source(ofKey: "train|demo"))
        XCTAssertNil(Training.source(ofKey: "train|unknown|2026-12"))
        XCTAssertNil(Training.source(ofKey: "battle|abc"))
        XCTAssertNil(Training.source(ofKey: ""))
        XCTAssertEqual(Training.Source.allCases.map(\.points), [1, 1, 1, 5, 2, 10, 3, 3, 3])
    }

    func testStreakDots() {
        XCTAssertEqual([-3, 0, 1, 2, 6, 7, 8, 13, 14, 15].map(Training.streakDots), [0, 0, 1, 2, 6, 7, 1, 6, 7, 1])
    }

    // MARK: Levels

    func testLevelUpCostsPointsAndStopsAtTen() {
        var g = player(points: 225)
        XCTAssertEqual(g.trainingBalance, 225)
        for level in 1..<10 {
            XCTAssertEqual(g.training("0050").level, level)
            XCTAssertNil(g.levelUp(code: "0050"))
            XCTAssertEqual(g.trainingSpent, Training.totalCost(toReach: level + 1))
        }
        XCTAssertEqual(g.training("0050").level, 10)
        XCTAssertEqual(g.trainingBalance, 0)
        g.trainingLedger["train|more"] = 100
        XCTAssertEqual(g.levelUp(code: "0050"), .maxLevel, "Never past 10, whatever the points")
        XCTAssertEqual(g.training("0050").level, 10)
        XCTAssertEqual(g.trainingBalance, 100, "Nothing spent on a refused level")
    }

    func testLevelUpNeedsEnoughPoints() {
        var g = player(points: 4)
        XCTAssertEqual(g.levelUp(code: "0050"), .notEnoughPoints(need: 5, have: 4))
        XCTAssertEqual(g.training("0050").level, 1)
        g.trainingLedger["train|more"] = 1
        XCTAssertNil(g.levelUp(code: "0050"))
        XCTAssertEqual(g.levelUp(code: "0050"), .notEnoughPoints(need: 10, have: 0))
        XCTAssertEqual(TrainingError.notEnoughPoints(need: 10, have: 0).message, "訓練點不夠：要 10 點，現在有 0 點。")
    }

    func testAnyCollectedCardCanBeTrainedHeldOrNot() {
        // The game state knows nothing of holdings: a card collected and never bought (or sold since) trains the same.
        var g = player(collected: ["0050", "00878"], points: 20)
        XCTAssertNil(g.levelUp(code: "00878"))
        XCTAssertEqual(g.training("00878").level, 2)
        // A card not collected yet can not, even with points to spare; that check comes first.
        XCTAssertEqual(g.levelUp(code: "0056"), .notCollected)
        XCTAssertNil(g.cardTraining["0056"])
        var broke = player(collected: [], points: 0)
        XCTAssertEqual(broke.levelUp(code: "0050"), .notCollected)
    }

    func testBalanceIsNeverNegative() {
        var g = player(points: 10)
        g.cardTraining["0050"] = CardTraining(level: 10)
        XCTAssertEqual(g.trainingSpent, 225)
        XCTAssertEqual(g.trainingBalance, 0, "A damaged file spends more than it earned: 0, not negative")
        XCTAssertEqual(g.levelUp(code: "0050"), .maxLevel)
        g.collected["00878"] = now
        XCTAssertEqual(g.levelUp(code: "00878"), .notEnoughPoints(need: 5, have: 0))
    }

    // MARK: Stat points

    func testAllocationNeedsAFreePoint() {
        var g = player(points: 15)
        XCTAssertEqual(g.freePoints("0050"), 0)
        XCTAssertEqual(g.allocate(code: "0050", stat: .atk), .noFreePoint)
        XCTAssertNil(g.levelUp(code: "0050"))
        XCTAssertNil(g.levelUp(code: "0050"))
        XCTAssertEqual(g.freePoints("0050"), 2, "One a level above 1")
        XCTAssertNil(g.allocate(code: "0050", stat: .atk))
        XCTAssertNil(g.allocate(code: "0050", stat: .hp))
        XCTAssertEqual(g.allocate(code: "0050", stat: .spd), .noFreePoint)
        XCTAssertEqual(g.training("0050").alloc, StatAllocation(atk: 1, def: 0, hp: 1, spd: 0))
        XCTAssertEqual(g.training("0050").alloc.value(.atk), 12)
        XCTAssertEqual(g.training("0050").alloc.value(.hp), 36)
        XCTAssertEqual(g.trainingBalance, 0, "Handing out stat points costs no training points")
    }

    func testRespecOnceAMonthHandsThePointsBack() {
        var g = player(points: 225)
        for _ in 1..<10 { XCTAssertNil(g.levelUp(code: "0050")) }
        for stat in [BattleStat.atk, .atk, .def, .hp] { XCTAssertNil(g.allocate(code: "0050", stat: stat)) }
        XCTAssertNil(g.chooseLv10(code: "0050", choice: .boost))
        XCTAssertTrue(g.canRespec(code: "0050", now: now))
        XCTAssertNil(g.respec(code: "0050", now: now))
        var t = g.training("0050")
        XCTAssertEqual(t.level, 10, "The level stays")
        XCTAssertEqual(t.alloc, StatAllocation())
        XCTAssertNil(t.lv10, "The level-10 choice is chosen again")
        XCTAssertEqual(t.respecMonth, "2026-12")
        XCTAssertEqual(g.freePoints("0050"), 9)
        XCTAssertEqual(g.trainingBalance, 0, "No training point comes back")
        // Once a Taipei month per card.
        XCTAssertFalse(g.canRespec(code: "0050", now: date(2026, 12, 31, hour: 23)))
        XCTAssertEqual(g.respec(code: "0050", now: date(2026, 12, 31, hour: 23)), .respecUsed)
        XCTAssertNil(g.respec(code: "0050", now: date(2027, 1, 1, hour: 0, minute: 30)), "A new month in Taipei")
        t = g.training("0050")
        XCTAssertEqual(t.respecMonth, "2027-01")
        // Another card has its own month.
        g.collected["00878"] = now
        XCTAssertNil(g.respec(code: "00878", now: now))
    }

    // MARK: Milestones

    func testLevelFiveEnhancesTheMove() {
        var g = player(points: 50)
        for _ in 1..<4 { XCTAssertNil(g.levelUp(code: "0050")) }
        let opponent = DeckCard(code: "2004", order: 1, series: .bond)
        XCTAssertFalse(BattleFighter.make(g.deckCard(code: "0050", order: 1, series: .marketCap), side: .a, opponent: opponent).enhanced)
        XCTAssertNil(g.levelUp(code: "0050"))
        XCTAssertEqual(g.training("0050").level, Training.enhanceLevel)
        XCTAssertTrue(BattleFighter.make(g.deckCard(code: "0050", order: 1, series: .marketCap), side: .a, opponent: opponent).enhanced)
    }

    func testLevelTenOffersOneChoice() {
        var g = player(points: 225)
        XCTAssertEqual(g.chooseLv10(code: "0050", choice: .move), .notLevel10)
        for _ in 1..<9 { XCTAssertNil(g.levelUp(code: "0050")) }
        XCTAssertEqual(g.chooseLv10(code: "0050", choice: .move), .notLevel10, "Level 9")
        XCTAssertNil(g.levelUp(code: "0050"))
        XCTAssertNil(g.chooseLv10(code: "0050", choice: .move))
        XCTAssertEqual(g.chooseLv10(code: "0050", choice: .boost), .lv10Chosen)
        let card = g.deckCard(code: "0050", order: 1, series: .marketCap)
        XCTAssertEqual(card.lv10, .move)
        XCTAssertEqual(BattleMoves.moves(for: card), [.lastStand, .insight])
        // A respec clears it, so the other one can be chosen.
        XCTAssertNil(g.respec(code: "0050", now: now))
        XCTAssertNil(g.chooseLv10(code: "0050", choice: .boost))
        XCTAssertEqual(g.deckCard(code: "0050", order: 1, series: .marketCap).lv10, .boost)
        XCTAssertEqual(BattleMoves.moves(for: g.deckCard(code: "0050", order: 1, series: .marketCap)), [.lastStand])
    }

    func testDeckCardIsAlwaysValid() {
        var g = player(collected: ["0050", "00878", "006208", "00679B", "00713"])
        // A damaged file: a level past 10, stat points that do not fit, a level-10 choice below level 10.
        g.cardTraining["0050"] = CardTraining(level: 15, alloc: StatAllocation(atk: 50, def: 0, hp: 0, spd: 0), lv10: .boost)
        g.cardTraining["00878"] = CardTraining(level: 9, alloc: StatAllocation(atk: 2, def: 0, hp: 0, spd: 0), lv10: .move)
        g.cardTraining["006208"] = CardTraining(level: -2, alloc: StatAllocation(atk: -1, def: 1, hp: 0, spd: 0))
        let deck = Battle.demoDeckA.map { g.deckCard(code: $0.code, order: $0.order, series: $0.series) }
        XCTAssertTrue(Battle.isValid(deck))
        XCTAssertEqual(deck[0].level, 10)
        XCTAssertEqual(deck[0].alloc, StatAllocation(), "50 points do not fit level 10")
        XCTAssertEqual(deck[0].lv10, .boost)
        XCTAssertEqual(deck[1].level, 9)
        XCTAssertEqual(deck[1].alloc, StatAllocation(atk: 2, def: 0, hp: 0, spd: 0))
        XCTAssertNil(deck[1].lv10)
        XCTAssertEqual(deck[2].level, 1)
        XCTAssertEqual(deck[2].alloc, StatAllocation())
        XCTAssertEqual(g.freePoints("0050"), 9)
        // Training a damaged card works from the cleaned-up values.
        g.trainingLedger["train|demo"] = 1_000
        XCTAssertEqual(g.levelUp(code: "0050"), .maxLevel)
        XCTAssertNil(g.allocate(code: "0050", stat: .def))
        XCTAssertEqual(g.training("0050").alloc, StatAllocation(atk: 0, def: 1, hp: 0, spd: 0))
    }

    func testCardTrainingReadsOlderAndDamagedFiles() throws {
        let empty = try JSONDecoder().decode(CardTraining.self, from: Data("{}".utf8))
        XCTAssertEqual(empty, CardTraining())
        let damaged = try JSONDecoder().decode(CardTraining.self, from: Data(#"{"level":99,"lv10":"both"}"#.utf8))
        XCTAssertEqual(damaged.level, 10)
        XCTAssertNil(damaged.lv10, "A choice this build does not know reads as none")
        let low = try JSONDecoder().decode(CardTraining.self, from: Data(#"{"level":-5}"#.utf8))
        XCTAssertEqual(low.level, 1)
        let full = CardTraining(level: 10, alloc: StatAllocation(atk: 3, def: 2, hp: 2, spd: 2), lv10: .move, respecMonth: "2026-12")
        XCTAssertEqual(try JSONDecoder().decode(CardTraining.self, from: JSONEncoder().encode(full)), full)
    }

    // MARK: The ledger

    func testLedgerPaysEachKeyOnce() {
        var g = GameState()
        XCTAssertEqual(g.earnTraining("train|dividend|2026-12", 3), 3)
        XCTAssertEqual(g.earnTraining("train|dividend|2026-12", 3), 0, "Deleting the record and adding it again pays nothing")
        XCTAssertEqual(g.earnTraining("train|dividend|2026-12", 30), 0)
        XCTAssertEqual(g.earnTraining("train|zero", 0), 0)
        XCTAssertEqual(g.earnTraining("train|negative", -5), 0)
        XCTAssertEqual(g.trainingLedger, ["train|dividend|2026-12": 3])
        XCTAssertEqual(g.trainingEarned, 3)
    }

    func testDCATrainingIgnoresTheAmount() {
        // Two players, one buying a single share and one buying a fortune, the same month.
        let small = Holding(symbol: "0050", name: "元大台灣50", shares: 1, unitCost: 50, broker: "", strategy: .saving)
        let large = Holding(symbol: "0050", name: "元大台灣50", shares: 100_000, unitCost: 200, broker: "", strategy: .saving)
        var modest = Portfolio(), wealthy = Portfolio()
        modest.log(.buy, small, date: date(2026, 12, 3), amount: 50)
        wealthy.log(.buy, large, date: date(2026, 12, 3), amount: 20_000_000)
        wealthy.log(.buy, large, date: date(2026, 12, 4), amount: 20_000_000)
        var a = GameState(), b = GameState()
        for trade in modest.trades ?? [] where trade.action == .buy { _ = a.logBuy(on: trade.date, now: now) }
        for trade in wealthy.trades ?? [] where trade.action == .buy { _ = b.logBuy(on: trade.date, now: now) }
        XCTAssertEqual(a.trainingLedger["train|dca|2026-12"], Training.Source.dca.points)
        XCTAssertEqual(a.trainingLedger, b.trainingLedger, "The same points, whatever the amount or the number of buys")
        XCTAssertEqual(a.trainingEarned, b.trainingEarned)
        // The same card trains to the same level either way.
        a.collected["0050"] = now
        b.collected["0050"] = now
        while a.levelUp(code: "0050") == nil {}
        while b.levelUp(code: "0050") == nil {}
        XCTAssertEqual(a.training("0050"), b.training("0050"))
        // Deleting the buy and typing it in again pays nothing more.
        let before = a.trainingLedger
        _ = a.logBuy(on: date(2026, 12, 3), now: now)
        XCTAssertEqual(a.trainingLedger, before)
    }

    func testNewCardPointsOnceAWeek() {
        var g = GameState()
        _ = g.collect("0050", now: date(2026, 12, 7))
        _ = g.collect("00878", now: date(2026, 12, 9))
        _ = g.collect("0056", now: date(2026, 12, 13, hour: 23))
        XCTAssertEqual(g.trainingLedger, ["train|newcard|2026-W50": 2], "One week, one payment")
        _ = g.collect("00919", now: date(2026, 12, 14))
        XCTAssertEqual(g.trainingLedger["train|newcard|2026-W51"], 2)
        // A card already collected pays nothing, even in a new week.
        _ = g.collect("0050", now: date(2026, 12, 21))
        XCTAssertNil(g.trainingLedger["train|newcard|2026-W52"])
        // Paid even when the month's card experience is used up.
        var full = GameState()
        for (i, code) in ["1001", "1002", "1003"].enumerated() { _ = full.collect(code, now: date(2026, 12, 1 + i)) }
        XCTAssertEqual(full.collect("1004", now: date(2026, 12, 8)), [], "No more card experience this month")
        XCTAssertEqual(full.trainingLedger["train|newcard|2026-W50"], 2)
    }

    // MARK: Daily check-in (§A.12)

    func testCheckInOnceADayWithABonusEverySevenDays() {
        var g = GameState()
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 1)), 0)
        var earned: [Int] = []
        for day in 1...14 { earned.append(g.checkIn(now: date(2026, 12, day, hour: 8))) }
        XCTAssertEqual(earned, [1, 1, 1, 1, 1, 1, 6, 1, 1, 1, 1, 1, 1, 6])
        XCTAssertEqual(g.checkIn(now: date(2026, 12, 14, hour: 22)), 0, "Once a Taipei day")
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 14)), 14)
        XCTAssertEqual(g.trainingEarned, 24)
        XCTAssertEqual(g.trainingLedger["train|streak7|2026-12-07"], 5)
        XCTAssertEqual(g.trainingLedger["train|streak7|2026-12-14"], 5)
        XCTAssertTrue(g.checkedIn(on: "2026-12-14"))
        XCTAssertFalse(g.checkedIn(on: "2026-12-15"))
    }

    func testAMissedDayStartsTheStreakAgain() {
        var g = GameState()
        for day in 1...5 { g.checkIn(now: date(2026, 12, day)) }
        // Not checked in yet today is not a break.
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 6)), 5)
        // A whole day missed is.
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 7)), 0)
        var earned: [Int] = []
        for day in 7...13 { earned.append(g.checkIn(now: date(2026, 12, day))) }
        XCTAssertEqual(earned, [1, 1, 1, 1, 1, 1, 6], "The bonus comes on the new streak's seventh day")
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 13)), 7)
        XCTAssertEqual(Training.streakDots(g.checkInStreak(now: date(2026, 12, 13))), 7)
    }

    func testCheckInFollowsTaipeiMidnight() {
        var g = GameState()
        XCTAssertEqual(g.checkIn(now: date(2026, 12, 6, hour: 23, minute: 59)), 1)
        XCTAssertEqual(g.checkIn(now: date(2026, 12, 7, hour: 0, minute: 1)), 1, "Two minutes later is another Taipei day")
        XCTAssertEqual(g.checkInStreak(now: date(2026, 12, 7)), 2)
    }
}
