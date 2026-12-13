import XCTest
@testable import ETFToGo

/// 定投紀錄 (DCA-HISTORY-ACTION): 「記一筆」 shows while this month's DCA does not stand in the records, and the years
/// run from the first ticked month to now.
final class DCAHistoryTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!

    private func buy(_ on: Date) -> Trade {
        Trade(date: on, action: .buy, holding: Holding(symbol: "0050", name: "測試", shares: 100, unitCost: 10, broker: "", strategy: .saving))
    }

    func testLogPromptShowsUntilThisMonthStands() {
        var records = Portfolio()
        XCTAssertTrue(DCAHistoryView.canLog(records, now: now, locked: false), "Nothing logged this month")
        XCTAssertFalse(DCAHistoryView.canLog(records, now: now, locked: true), "Records that cannot be written offer nothing")

        var game = GameState()
        game.dcaMonths = [YearMonth(now)]
        records.game = game
        XCTAssertTrue(DCAHistoryView.canLog(records, now: now, locked: false), "A tick with no buy standing still asks")

        records.trades = [buy(now)]
        XCTAssertFalse(DCAHistoryView.canLog(records, now: now, locked: false), "This month's DCA stands")

        let lastMonth = GameRules.taipei.date(from: DateComponents(year: 2026, month: 10, day: 12, hour: 12))!
        records.trades = [buy(lastMonth)]
        game.dcaMonths = [YearMonth(lastMonth)]
        records.game = game
        XCTAssertTrue(DCAHistoryView.canLog(records, now: now, locked: false), "Last month's buy is not this month's")
    }

    @MainActor func testYearsRunFromTheFirstTickToNow() {
        var game = GameState()
        XCTAssertEqual(DCAHistoryView.years(game, now: now), [2026], "No ticks: this year only")
        game.dcaMonths = [YearMonth(year: 2024, month: 3), YearMonth(year: 2026, month: 1)]
        XCTAssertEqual(DCAHistoryView.years(game, now: now), [2026, 2025, 2024], "Newest first, a year with no tick included")
    }
}
