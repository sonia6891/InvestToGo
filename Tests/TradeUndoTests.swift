import XCTest
@testable import ETFToGo

/// TRADE-UNDO: 交易明細's 編輯 and 「刪除紀錄」 with 「同時還原持有」. A 買進 or 賣出 can be undone on the holdings or
/// edited in place; 調整, 移除 and 匯入 only ever leave the log.
final class TradeUndoTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()
    private let broker = "測試證券"
    private let day = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 10, hour: 10))!

    @MainActor private func makeStore() -> PortfolioStore { PortfolioStore(url: directory.appendingPathComponent("p.json")) }
    @MainActor private func trades(_ store: PortfolioStore) -> [Trade] { store.data.trades ?? [] }

    @MainActor func testDeletingABuyWithRestoreRemovesTheHoldingItCreated() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 150_000, broker: broker)
        XCTAssertEqual(store.data.holdings.count, 1)
        let buy = try XCTUnwrap(trades(store).last)
        XCTAssertEqual(buy.action, .buy)

        try store.removeTrade(buy, restoreHolding: true)
        XCTAssertTrue(store.data.holdings.isEmpty, "The holding the buy created goes with it")
        XCTAssertTrue(trades(store).isEmpty)
    }

    @MainActor func testDeletingABuyWithRestoreTakesItOffAMergedHolding() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 500, amount: 60_000, broker: broker)
        XCTAssertEqual(store.data.holdings.first?.shares, 1500)
        let second = try XCTUnwrap(trades(store).last)

        try store.removeTrade(second, restoreHolding: true)
        let holding = try XCTUnwrap(store.data.holdings.first)
        XCTAssertEqual(holding.shares, 1000, accuracy: 1e-9)
        XCTAssertEqual(holding.cost, 100_000, accuracy: 0.01, "The buy's amount comes off the cost")
        XCTAssertEqual(holding.unitCost, 100, accuracy: 1e-9)
        XCTAssertEqual(trades(store).count, 1)
    }

    @MainActor func testDeletingOnlyTheRecordLeavesTheHolding() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        let buy = try XCTUnwrap(trades(store).last)
        try store.removeTrade(buy)
        XCTAssertEqual(store.data.holdings.first?.shares, 1000, "Without 同時還原持有 the holding stays")
        XCTAssertTrue(trades(store).isEmpty)
    }

    @MainActor func testDeletingASellWithRestorePutsTheSharesBackAtTheirCost() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        try store.applyTrade(.sell, symbol: "0050", date: day, shares: 400, amount: 50_000, broker: broker)
        let sell = try XCTUnwrap(trades(store).last)
        XCTAssertEqual(try XCTUnwrap(sell.realized), 10_000, accuracy: 0.01)
        XCTAssertEqual(store.data.holdings.first?.shares, 600)

        try store.removeTrade(sell, restoreHolding: true)
        let holding = try XCTUnwrap(store.data.holdings.first)
        XCTAssertEqual(holding.shares, 1000, accuracy: 1e-9)
        XCTAssertEqual(holding.unitCost, 100, accuracy: 1e-9, "The shares come back at the average cost they were sold at")
        XCTAssertEqual(trades(store).map(\.action), [.buy], "The realised result goes with the entry")
    }

    @MainActor func testRestoringASellThatEmptiedTheHoldingBringsItBack() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        try store.applyTrade(.sell, symbol: "0050", date: day, shares: 1000, amount: 120_000, broker: broker)
        XCTAssertTrue(store.data.holdings.isEmpty)
        let sell = try XCTUnwrap(trades(store).last)

        try store.removeTrade(sell, restoreHolding: true)
        let holding = try XCTUnwrap(store.data.holdings.first)
        XCTAssertEqual(holding.symbol, "0050")
        XCTAssertEqual(holding.broker, broker)
        XCTAssertEqual(holding.shares, 1000, accuracy: 1e-9)
        XCTAssertEqual(holding.unitCost, 100, accuracy: 1e-9)
    }

    @MainActor func testRestoringABuyAfterAPartialSellIsRefusedAndChangesNothing() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        let buy = try XCTUnwrap(trades(store).last)
        try store.applyTrade(.sell, symbol: "0050", date: day, shares: 600, amount: 66_000, broker: broker)

        XCTAssertThrowsError(try store.removeTrade(buy, restoreHolding: true))
        XCTAssertEqual(store.data.holdings.first?.shares, 400, "A refused undo leaves the holding as it was")
        XCTAssertEqual(trades(store).count, 2, "…and the log too")
        try store.removeTrade(buy)
        XCTAssertEqual(trades(store).map(\.action), [.sell], "Deleting only the record still works")
    }

    @MainActor func testAdjustRemoveAndImportOnlyLeaveTheLog() throws {
        XCTAssertTrue(PortfolioStore.undoable(.buy))
        XCTAssertTrue(PortfolioStore.undoable(.sell))
        XCTAssertFalse(PortfolioStore.undoable(.adjust))
        XCTAssertFalse(PortfolioStore.undoable(.remove))
        XCTAssertFalse(PortfolioStore.undoable(.brokerImport))

        let store = makeStore()
        var holding = Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 100, broker: broker, strategy: .saving)
        try store.save(holding)
        holding.shares = 1200
        try store.save(holding)
        let adjust = try XCTUnwrap(trades(store).last)
        XCTAssertEqual(adjust.action, .adjust)

        try store.removeTrade(adjust, restoreHolding: true)
        XCTAssertEqual(store.data.holdings.first?.shares, 1200, "An adjustment is never undone on the holding")
        XCTAssertFalse(trades(store).contains { $0.id == adjust.id })
        XCTAssertThrowsError(try store.replaceTrade(adjust, with: .buy, symbol: "0050", date: day, shares: 1, amount: 100, broker: broker)) { error in
            XCTAssertEqual(error.localizedDescription, "只有買進與賣出可以編輯。")
        }
    }

    /// Editing the only 買進 of a holding keeps it the same holding: its id (so its 配息 stay on it), its own name and
    /// strategy, and a purchase date set apart from the buy.
    @MainActor func testEditingTheOnlyBuyKeepsTheHolding() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0056", date: day, shares: 1000, amount: 36_000, broker: broker)
        var held = try XCTUnwrap(store.data.holdings.first)
        held.name = "我的高股息"
        try store.save(held)
        let buy = try XCTUnwrap(trades(store).last { $0.action == .buy })

        try store.replaceTrade(buy, with: .buy, symbol: "0056", date: day, shares: 1200, amount: 43_000, broker: broker)
        let after = try XCTUnwrap(store.data.holdings.first)
        XCTAssertEqual(store.data.holdings.count, 1)
        XCTAssertEqual(after.id, held.id, "The same holding: its 配息 stay on it")
        XCTAssertEqual(after.name, "我的高股息")
        XCTAssertEqual(after.shares, 1200, accuracy: 1e-9)
    }

    /// Undoing a 賣出 that sold everything brings the holding back under the id its 配息 still point at.
    @MainActor func testUndoingASellOfEverythingBringsTheSameHoldingBack() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0056", date: day, shares: 1000, amount: 36_000, broker: broker)
        let id = try XCTUnwrap(store.data.holdings.first?.id)
        var paid = Dividend(symbol: "0056", date: day, amount: 1000, status: .paid)
        paid.holdingID = id
        try store.saveDividend(paid, rewardNew: false)
        try store.applyTrade(.sell, symbol: "0056", date: day, shares: 1000, amount: 38_000, broker: broker)
        XCTAssertTrue(store.data.holdings.isEmpty)
        let sell = try XCTUnwrap(trades(store).last)

        try store.removeTrade(sell, restoreHolding: true)
        XCTAssertEqual(store.data.holdings.first?.id, id)
    }

    @MainActor func testEditingABuyReplacesItInPlace() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        try store.applyTrade(.buy, symbol: "0056", date: day, shares: 500, amount: 18_000, broker: broker)
        let first = try XCTUnwrap(trades(store).first)

        try store.replaceTrade(first, with: .buy, symbol: "0050", date: day, shares: 2000, amount: 210_000, broker: broker)
        let holding = try XCTUnwrap(store.data.holdings.first { $0.symbol == "0050" })
        XCTAssertEqual(holding.shares, 2000, accuracy: 1e-9)
        XCTAssertEqual(holding.cost, 210_000, accuracy: 0.01)
        XCTAssertEqual(trades(store).count, 2)
        XCTAssertEqual(trades(store).first?.id, first.id, "The entry keeps its id and its place")
        XCTAssertEqual(trades(store).first?.shares, 2000)
        XCTAssertEqual(store.data.holdings.first { $0.symbol == "0056" }?.shares, 500, "Other holdings are untouched")
    }

    @MainActor func testAnEditThatCannotApplyChangesNothing() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        let buy = try XCTUnwrap(trades(store).last)
        // Undoing the buy empties the holding, so there is nothing left to sell.
        XCTAssertThrowsError(try store.replaceTrade(buy, with: .sell, symbol: "0050", date: day, shares: 1000, amount: 110_000, broker: broker))
        XCTAssertEqual(store.data.holdings.first?.shares, 1000)
        XCTAssertEqual(trades(store).map(\.action), [.buy])
    }

    @MainActor func testEditingAnEntryThatIsGoneIsRefused() throws {
        let store = makeStore()
        try store.applyTrade(.buy, symbol: "0050", date: day, shares: 1000, amount: 100_000, broker: broker)
        let buy = try XCTUnwrap(trades(store).last)
        try store.removeTrade(buy)
        XCTAssertThrowsError(try store.replaceTrade(buy, with: .buy, symbol: "0050", date: day, shares: 10, amount: 1000, broker: broker)) { error in
            XCTAssertEqual(error.localizedDescription, "找不到這筆交易紀錄，可能已刪除。")
        }
    }
}
