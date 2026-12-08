import XCTest
@testable import PocketCore

final class GameStateTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }

    func testFrontLoadedLevelCurve() {
        XCTAssertEqual(GameRules.level(xp: 0), 1); XCTAssertEqual(GameRules.level(xp: 99), 1)
        XCTAssertEqual(GameRules.level(xp: 100), 2); XCTAssertEqual(GameRules.level(xp: 249), 2)
        XCTAssertEqual(GameRules.level(xp: 250), 3); XCTAssertEqual(GameRules.level(xp: 700), 5)
        XCTAssertEqual(GameRules.level(xp: 2200), 10); XCTAssertEqual(GameRules.level(xp: 2499), 10); XCTAssertEqual(GameRules.level(xp: 2500), 11)
        XCTAssertEqual(GameRules.xpToReach(level: 7), 1300)
        XCTAssertEqual(GameRules.xpToReach(level: 1), 0)
        XCTAssertEqual(GameRules.xpToReach(level: 4), 450)
        XCTAssertTrue(GameRules.progress(xp: 250) == (0, 200)); XCTAssertTrue(GameRules.progress(xp: 449) == (199, 200))
        XCTAssertTrue(GameRules.progress(xp: 1000) == (0, 300))
    }

    func testOldSaveKeepsXPAndCelebratesOnce() throws {
        var g = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":900,"coins":900,"celebratedLevel":4}"#.utf8))
        XCTAssertEqual(GameRules.level(xp: g.xp), 5)
        XCTAssertEqual(g.levelUpDue, 5)
        g.celebrate(5)
        XCTAssertNil(g.levelUpDue)
    }

    func testStreakAcrossYearBoundaryAndGaps() {
        var g = GameState()
        _ = g.recordDCA(on: date(2025, 11, 5))
        _ = g.recordDCA(on: date(2025, 12, 5))
        _ = g.recordDCA(on: date(2026, 1, 5))
        XCTAssertEqual(g.streak(now: date(2026, 1, 15)), 3)
        _ = g.recordDCA(on: date(2026, 3, 5))
        XCTAssertEqual(g.streak(now: date(2026, 3, 10)), 1)
        XCTAssertEqual(g.longestStreak, 3)
    }

    func testStreakStillAliveBeforeThisMonthsDebit() {
        var g = GameState()
        for m in 8...10 { _ = g.recordDCA(on: date(2026, m, 5)) }
        XCTAssertEqual(g.streak(now: date(2026, 11, 2)), 3)
        XCTAssertEqual(g.streak(now: date(2026, 12, 1)), 0)
    }

    func testSameMonthCountsOnce() {
        var g = GameState()
        XCTAssertEqual(g.recordDCA(on: date(2026, 5, 3)), [.monthlyDCA])
        XCTAssertEqual(g.xp, 100)
        XCTAssertEqual(g.recordDCA(on: date(2026, 5, 20)), [])
        XCTAssertEqual(g.xp, 100)
        XCTAssertEqual(g.coins, 100)
    }

    func testTwelveMonthDemoStreak() {
        var g = GameState()
        for i in 0..<12 { _ = g.recordDCA(on: date(2025 + (i + 0) / 12, 1 + i % 12, 8)) }
        XCTAssertEqual(g.streak(now: date(2025, 12, 20)), 12)
        XCTAssertEqual(g.longestStreak, 12)
    }

    func testAwardAddsXPAndCoins() {
        var g = GameState()
        g.award(.questDone)
        g.award(.dividendLogged)
        XCTAssertEqual(g.xp, 60)
        XCTAssertEqual(g.coins, 60)
    }

    func testGameStateRoundTripsThroughJSON() throws {
        var g = GameState()
        _ = g.recordDCA(on: date(2026, 2, 3))
        g.collected["0050"] = date(2026, 2, 3)
        g.questsDone["2026-02"] = ["a", "b"]
        let back = try JSONDecoder().decode(GameState.self, from: JSONEncoder().encode(g))
        XCTAssertEqual(back, g)
        let empty = try JSONDecoder().decode(GameState.self, from: JSONEncoder().encode(GameState()))
        XCTAssertEqual(empty, GameState())
    }

    // MARK: Importing a backup (final review A6)

    /// A phone with no progress yet takes the backup's whole; the months 月報 and 年報 read come with it.
    func testFreshGameAdoptsTheBackups() {
        var backup = GameState()
        _ = backup.recordDCA(on: date(2026, 10, 5), now: date(2026, 10, 5))
        backup.award(.dividendLogged, at: date(2026, 11, 3))
        backup.collected["0050"] = date(2026, 10, 6)
        backup.rewardKeys = ["dividend|00878|2026-11"]
        XCTAssertFalse(backup.isFresh)
        XCTAssertGreaterThan(backup.xp, 0)

        XCTAssertTrue(GameState().isFresh)
        // A phone just set up: onboarding and the launch migration have run, nothing has been earned.
        var local = GameState()
        local.habit = .dca
        local.migration = 3
        local.migratedAt = date(2026, 11, 14)
        XCTAssertTrue(local.isFresh)

        for start in [nil, GameState(), local] as [GameState?] {
            let result = GameState.afterImport(local: start, incoming: backup)
            XCTAssertEqual(result.game, backup, "Adopted whole: level, streak, cards, reward keys")
            XCTAssertFalse(result.skipped)
            XCTAssertEqual(result.game?.xpByMonth.values.reduce(0, +), backup.xp, "The experience by month still adds up to the experience")
        }
    }

    /// A phone that has its own progress keeps it untouched: nothing is merged, and the caller is told.
    func testGameWithProgressIsKept() {
        var backup = GameState()
        backup.award(.questDone, at: date(2026, 10, 3))
        backup.collected["0056"] = date(2026, 10, 6)
        for change in 0..<4 {
            var local = GameState()
            switch change {
            case 0: local.award(.dividendLogged, at: date(2026, 11, 3))
            case 1: local.dcaMonths = [YearMonth(year: 2026, month: 11)]
            case 2: local.collected["0050"] = date(2026, 11, 2)
            default: local.rewardKeys = ["reconciled|2026-11"]
            }
            XCTAssertFalse(local.isFresh, "case \(change)")
            let result = GameState.afterImport(local: local, incoming: backup)
            XCTAssertEqual(result.game, local, "case \(change): not a point, month or card is added")
            XCTAssertTrue(result.skipped, "case \(change)")
        }
        // Nothing to say when the backup has no progress, none at all, or the very same one.
        var local = GameState()
        local.award(.dividendLogged, at: date(2026, 11, 3))
        XCTAssertFalse(GameState.afterImport(local: local, incoming: nil).skipped)
        XCTAssertEqual(GameState.afterImport(local: local, incoming: nil).game, local)
        XCTAssertFalse(GameState.afterImport(local: local, incoming: GameState()).skipped)
        XCTAssertFalse(GameState.afterImport(local: local, incoming: local).skipped)
        XCTAssertNil(GameState.afterImport(local: nil, incoming: nil).game)
    }

    /// A backup whose months add up to more than its experience (or go below zero) loses the months, not the total.
    func testAdoptedExperienceByMonthNeverExceedsTheTotal() {
        var odd = GameState()
        odd.xp = 100
        odd.xpByMonth = ["2026-10": 80, "2026-11": 90]
        XCTAssertEqual(GameState.afterImport(local: nil, incoming: odd).game?.xpByMonth, [:])
        XCTAssertEqual(GameState.afterImport(local: nil, incoming: odd).game?.xp, 100)
        odd.xpByMonth = ["2026-10": -5]
        XCTAssertEqual(odd.checkedForAdoption().xpByMonth, [:])
        odd.xpByMonth = ["2026-10": Int.max, "2026-11": Int.max]
        XCTAssertEqual(odd.checkedForAdoption().xpByMonth, [:], "No overflow on a file made to break the sum")
        odd.xpByMonth = ["2026-10": 60, "2026-11": 40]
        XCTAssertEqual(odd.checkedForAdoption().xpByMonth, ["2026-10": 60, "2026-11": 40])
        odd.xp = -30; odd.coins = -1; odd.xpByMonth = [:]
        XCTAssertEqual(odd.checkedForAdoption().xp, 0)
        XCTAssertEqual(odd.checkedForAdoption().coins, 0)
    }

    func testPortfolioWithoutGameDecodes() throws {
        let json = #"{"schema":1,"holdings":[],"dividends":[],"favorites":[],"quotes":{}}"#
        let p = try JSONDecoder().decode(Portfolio.self, from: Data(json.utf8))
        XCTAssertNil(p.game)
        XCTAssertEqual(p.game ?? GameState(), GameState())
    }

    // MARK: Battle, training and the daily question (contract §A.15)

    func testOldSaveWithoutTheNewFieldsDecodes() throws {
        let json = #"{"xp":300,"coins":300,"rewardKeys":["reconciled|2026-10"],"migration":1}"#
        let g = try JSONDecoder().decode(GameState.self, from: Data(json.utf8))
        XCTAssertEqual(g.trainingLedger, [:])
        XCTAssertEqual(g.cardTraining, [:])
        XCTAssertEqual(g.battleHistory, [])
        XCTAssertEqual(g.battleWonSeries, [])
        XCTAssertNil(g.lastQuiz)
        XCTAssertEqual(g.trainingBalance, 0)
    }

    func testNewFieldsRoundTripWithTheirKeys() throws {
        var g = GameState()
        g.trainingLedger = ["train|checkin|2026-12-06": 1, "train|dca|2026-12": 10]
        g.cardTraining["0050"] = CardTraining(level: 10, alloc: StatAllocation(atk: 3, def: 2, hp: 2, spd: 2), lv10: .move, respecMonth: "2026-12")
        g.battleHistory = [Battle.demoRecord(now: date(2026, 12, 6))]
        g.battleWonSeries = ["bond"]
        g.lastQuiz = QuizAnswer(day: "2026-12-06", id: "q070", choice: 2, correct: true)
        g.count(.battlePlayed)
        let data = try JSONEncoder().encode(g)
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: data), g)
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        for key in ["trainingLedger", "cardTraining", "battleHistory", "battleWonSeries", "lastQuiz"] { XCTAssertNotNil(object[key], key) }
        let card = try XCTUnwrap((object["cardTraining"] as? [String: Any])?["0050"] as? [String: Any])
        XCTAssertEqual(card["level"] as? Int, 10)
        XCTAssertEqual(card["lv10"] as? String, "move")
        XCTAssertEqual((card["alloc"] as? [String: Any])?["atk"] as? Int, 3)
        XCTAssertEqual((object["counts"] as? [String: Any])?["battlePlayed"] as? Int, 1)
    }

    func testOneUnreadableBattleDoesNotLoseTheProgress() throws {
        let json = #"{"xp":50,"battleHistory":[{"id":"x"}],"lastQuiz":{"day":1},"cardTraining":{"0050":{"level":42,"lv10":"later"}}}"#
        let g = try JSONDecoder().decode(GameState.self, from: Data(json.utf8))
        XCTAssertEqual(g.xp, 50)
        XCTAssertEqual(g.battleHistory, [])
        XCTAssertNil(g.lastQuiz)
        XCTAssertEqual(g.cardTraining["0050"]?.level, 10, "A level is kept to 1…10")
        XCTAssertNil(g.cardTraining["0050"]?.lv10, "A choice a later build added reads as none")
    }

    func testAdoptionCleansTheTraining() {
        var g = GameState()
        g.trainingLedger = ["train|checkin|2026-12-01": 1, "train|bad": 0, "train|worse": -5]
        g.cardTraining = [
            "0050": CardTraining(level: 0, alloc: StatAllocation(atk: 1), lv10: .boost),
            "0056": CardTraining(level: 4, alloc: StatAllocation(atk: 2, def: 1), lv10: .move),
            "00878": CardTraining(level: 3, alloc: StatAllocation(atk: -1, hp: 2)),
            "00919": CardTraining(level: 10, alloc: StatAllocation(atk: 9), lv10: .boost),
        ]
        g.battleHistory = (0..<60).map { i in
            var r = Battle.demoRecord(now: date(2026, 10, 1).addingTimeInterval(Double(i) * 3600))
            r.id = "b\(i)"
            return r
        }
        let c = g.checkedForAdoption()
        XCTAssertEqual(c.trainingLedger, ["train|checkin|2026-12-01": 1])
        XCTAssertEqual(c.cardTraining["0050"], CardTraining(level: 1, alloc: StatAllocation(), lv10: nil))
        XCTAssertEqual(c.cardTraining["0056"], CardTraining(level: 4, alloc: StatAllocation(atk: 2, def: 1), lv10: nil))
        XCTAssertEqual(c.cardTraining["00878"]?.alloc, StatAllocation(), "A negative point resets the card's points")
        XCTAssertEqual(c.cardTraining["00919"], CardTraining(level: 10, alloc: StatAllocation(atk: 9), lv10: .boost))
        XCTAssertEqual(c.battleHistory.count, Battle.historyLimit)
        XCTAssertEqual(c.battleHistory.first?.id, "b59", "The newest are kept")
        XCTAssertEqual(c.battleHistory.last?.id, "b10")
    }

    func testTrainingIsNotProgressForAdoption() {
        // A new phone checks in before signing in: the cloud's progress can still take its place (§A.11).
        var g = GameState()
        g.checkIn(now: date(2026, 12, 6))
        XCTAssertEqual(g.trainingEarned, 1)
        XCTAssertTrue(g.isFresh)
    }

    // MARK: 金幣商店

    /// A save from before the shop: nothing bought, the default looks, and the coins held stay as they were.
    func testSaveFromBeforeTheShopDecodesWithNothingBought() throws {
        let g = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":900,"coins":640,"celebratedCoins":500}"#.utf8))
        XCTAssertEqual(g.cosmetics, [:])
        XCTAssertEqual(g.equippedCosmetics, [:])
        XCTAssertEqual(g.coins, 640, "coins already held are kept")
        XCTAssertEqual(g.coinsSpent, 0)
        XCTAssertEqual(g.coinsEarned, 640)
        XCTAssertEqual(g.coinsSinceCelebration, 140)
        for slot in CosmeticSlot.allCases { XCTAssertNil(g.equipped(slot)) }
        // Unreadable shop fields read as none rather than losing the progress.
        let odd = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":10,"coins":10,"cosmetics":7,"equippedCosmetics":[1]}"#.utf8))
        XCTAssertEqual(odd.xp, 10)
        XCTAssertEqual(odd.cosmetics, [:])
        XCTAssertEqual(odd.equippedCosmetics, [:])
    }

    func testShopFieldsRoundTripWithTheirKeys() throws {
        var g = GameState(); g.xp = 2000; g.coins = 2000
        g.buyCosmetic("back.starry", now: date(2026, 12, 6))
        g.equipCosmetic("back.starry")
        g.unequipCosmetic(.lobbyDecor)
        let data = try JSONEncoder().encode(g)
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: data), g)
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let worn = try XCTUnwrap(object["equippedCosmetics"] as? [String: String])
        XCTAssertEqual(worn["cardBack"], "back.starry")
        XCTAssertEqual(worn["lobbyDecor"], "", "a slot emptied on purpose is saved as such")
        let bought = try XCTUnwrap((object["cosmetics"] as? [String: Any])?["back.starry"] as? [String: Any])
        XCTAssertEqual(bought["price"] as? Int, 600)
        XCTAssertNotNil(bought["at"])
    }

    func testFaceToFaceNicknameRoundTripsAndDefaultsToNil() throws {
        XCTAssertNil(GameState().faceToFaceNickname)
        let old = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":40}"#.utf8))
        XCTAssertNil(old.faceToFaceNickname)
        var g = GameState()
        g.faceToFaceNickname = "阿明"
        let back = try JSONDecoder().decode(GameState.self, from: JSONEncoder().encode(g))
        XCTAssertEqual(back.faceToFaceNickname, "阿明")
    }
}
