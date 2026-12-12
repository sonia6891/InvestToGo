import XCTest
@testable import PocketCore

final class DCAStreakTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }
    private func ym(_ y: Int, _ m: Int) -> YearMonth { YearMonth(year: y, month: m) }
    private func months(_ list: [(Int, Int)]) -> Set<YearMonth> { Set(list.map { ym($0.0, $0.1) }) }
    /// 2026 年 3 月中：1、2、3 月是今年的過去與本月。
    private var now: Date { date(2026, 3, 15) }

    func testNoHistoryShowsNothing() {
        let r = DCAStreak.report(buyMonths: [], backfilledMonths: [], now: now)
        XCTAssertFalse(r.hasHistory)
        XCTAssertEqual(r.currentStreak, 0)
        XCTAssertEqual(r.longestStreak, 0)
        XCTAssertFalse(r.investedThisMonth)
        XCTAssertNil(r.backfillCandidate)
        XCTAssertTrue(r.coveredMonths.isEmpty)
    }

    func testSingleBuyThisMonth() {
        let r = DCAStreak.report(buyMonths: months([(2026, 3)]), backfilledMonths: [], now: now)
        XCTAssertTrue(r.hasHistory)
        XCTAssertEqual(r.currentStreak, 1)
        XCTAssertEqual(r.longestStreak, 1)
        XCTAssertTrue(r.investedThisMonth)
        XCTAssertNil(r.backfillCandidate)
    }

    func testConsecutiveMonths() {
        let r = DCAStreak.report(buyMonths: months([(2026, 1), (2026, 2), (2026, 3)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 3)
        XCTAssertEqual(r.longestStreak, 3)
        XCTAssertEqual(r.currentStreakBackfills, 0)
    }

    func testCurrentMonthPendingIsNotABreak() {
        // 本月還沒買不算中斷：連勝數到上個月為止的那一段。
        let r = DCAStreak.report(buyMonths: months([(2026, 1), (2026, 2)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 2)
        XCTAssertFalse(r.investedThisMonth)
    }

    func testGapBreaksStreakAndOffersThatMonthAsCandidate() {
        let r = DCAStreak.report(buyMonths: months([(2026, 1), (2026, 3)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 1)
        XCTAssertEqual(r.longestStreak, 1)
        XCTAssertEqual(r.backfillCandidate, ym(2026, 2))
    }

    func testLongestCanExceedCurrent() {
        let r = DCAStreak.report(buyMonths: months([(2025, 11), (2025, 12), (2026, 1), (2026, 3)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 1)
        XCTAssertEqual(r.longestStreak, 3)
    }

    func testStreakEndedTwoMonthsAgoIsZero() {
        let r = DCAStreak.report(buyMonths: months([(2026, 1)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 0)
        XCTAssertEqual(r.longestStreak, 1)
        // 連勝已結束就不提示回補：先重新開始買，提示自然會回來。
        XCTAssertNil(r.backfillCandidate)
    }

    func testFutureBuysAreIgnored() {
        let r = DCAStreak.report(buyMonths: months([(2026, 7)]), backfilledMonths: [], now: now)
        XCTAssertFalse(r.hasHistory)
        XCTAssertTrue(r.coveredMonths.isEmpty)
    }

    // MARK: Backfill

    func testBackfillJoinsTwoRuns() {
        let r = DCAStreak.report(buyMonths: months([(2025, 12), (2026, 1), (2026, 3)]),
                                 backfilledMonths: months([(2026, 2)]), now: now)
        XCTAssertEqual(r.currentStreak, 4)
        XCTAssertEqual(r.currentStreakBackfills, 1)
        XCTAssertEqual(r.longestStreak, 4)
        XCTAssertEqual(r.backfilledMonths, months([(2026, 2)]))
        // 補完之後，連勝段起點是 2025 年 12 月，它的上一個月之前沒有紀錄，不再提示。
        XCTAssertNil(r.backfillCandidate)
    }

    func testBackfillWithoutALaterBuyDoesNotCount() {
        // 2 月被標了回補，但之後沒有任何買入可以認給它：不成立。
        let r = DCAStreak.report(buyMonths: months([(2026, 1)]), backfilledMonths: months([(2026, 2)]), now: now)
        XCTAssertTrue(r.backfilledMonths.isEmpty)
        XCTAssertEqual(r.coveredMonths, months([(2026, 1)]))
        XCTAssertEqual(r.currentStreak, 0)
    }

    func testBackfillOfCurrentMonthDoesNotCount() {
        // 本月還沒過完，不算漏，不能回補本月。
        let r = DCAStreak.report(buyMonths: months([(2026, 1), (2026, 2)]), backfilledMonths: months([(2026, 3)]), now: now)
        XCTAssertTrue(r.backfilledMonths.isEmpty)
        XCTAssertEqual(r.currentStreak, 2)
        XCTAssertFalse(r.investedThisMonth)
    }

    func testNoCandidateWhenRunReachesTheFirstRecord() {
        // 連勝段一路接到最早的紀錄：它之前沒有更早的投入，沒東西可以接回去。
        let r = DCAStreak.report(buyMonths: months([(2026, 2), (2026, 3)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 2)
        XCTAssertNil(r.backfillCandidate)
    }

    func testCandidateAlsoOfferedWhileCurrentMonthPending() {
        // 本月還沒買，但連勝段（到上個月）之前有缺口，一樣提示那個缺口。
        let r = DCAStreak.report(buyMonths: months([(2025, 12), (2026, 2)]), backfilledMonths: [], now: now)
        XCTAssertEqual(r.currentStreak, 1)
        XCTAssertEqual(r.backfillCandidate, ym(2026, 1))
    }

    // MARK: GameState.markBackfill

    func testMarkBackfillRules() {
        var game = GameState()
        _ = game.recordDCA(on: date(2026, 1, 5))
        // 該月本來就有定投紀錄，不用補。
        XCTAssertFalse(game.markBackfill(ym(2026, 1), now: now))
        // 本月與未來月份不能補。
        XCTAssertFalse(game.markBackfill(ym(2026, 3), now: now))
        XCTAssertFalse(game.markBackfill(ym(2026, 5), now: now))
        // 漏掉的上個月可以補，而且只記一次。
        XCTAssertTrue(game.markBackfill(ym(2026, 2), now: now))
        XCTAssertFalse(game.markBackfill(ym(2026, 2), now: now))
        XCTAssertEqual(game.dcaBackfills, months([(2026, 2)]))
        // 回補不給經驗，也不進定投月份。
        XCTAssertEqual(game.xp, GameRules.xp[.monthlyDCA] ?? 0)
        XCTAssertEqual(game.dcaMonths, months([(2026, 1)]))
    }

    func testOldSaveWithoutBackfillsDecodes() throws {
        let game = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":120}"#.utf8))
        XCTAssertTrue(game.dcaBackfills.isEmpty)
    }
}
