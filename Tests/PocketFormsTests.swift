import XCTest
@testable import ETFToGo

/// The pocket's shared pieces: the fund picker's suggestions (FORM-SEARCH), a holding's dividend records by year
/// (HOLDING-DIVS), the backup's file name and recovery copies' labels (POCKET-COPY), and achievements waiting to be
/// celebrated after a save (`pendingUnlocks`).
final class PocketFormsTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()
    private func taipei(_ year: Int, _ month: Int, _ day: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: year, month: month, day: day, hour: 9))!
    }
    /// A short list in a fixed order, as the catalogue would give it.
    private let funds: [Fund] = [
        Fund(id: "0050", name: "元大台灣50", strategy: .saving),
        Fund(id: "006208", name: "富邦台50", strategy: .saving),
        Fund(id: "0056", name: "元大高股息", strategy: .income),
        Fund(id: "00878", name: "國泰永續高股息", strategy: .income),
        Fund(id: "00919", name: "群益台灣精選高息", strategy: .income),
        Fund(id: "00631L", name: "元大台灣50正2", strategy: .risk),
    ]

    // MARK: FundPickerField

    @MainActor func testPickerSuggestsCodesFirstThenNames() {
        XCTAssertTrue(FundPickerField.matches("", in: funds).isEmpty)
        XCTAssertTrue(FundPickerField.matches("   ", in: funds).isEmpty)
        XCTAssertTrue(FundPickerField.matches("0050", in: funds).isEmpty, "A code typed in full needs no list")
        XCTAssertTrue(FundPickerField.matches("00631l", in: funds).isEmpty, "Typed in lower case, still the full code")
        XCTAssertEqual(FundPickerField.matches("005", in: funds).map(\.id), ["0050", "0056"])
        XCTAssertEqual(FundPickerField.matches("高股息", in: funds).map(\.id), ["0056", "00878"])
        XCTAssertEqual(FundPickerField.matches("50", in: funds).map(\.id), ["0050", "006208", "00631L"],
                       "Codes containing it, then names containing it, each fund once")
    }

    @MainActor func testPickerListsAtMostTheLimitInListOrder() {
        XCTAssertEqual(FundPickerField.matches("00", in: funds).map(\.id), funds.map(\.id))
        XCTAssertEqual(FundPickerField.matches("00", in: funds, limit: 2).map(\.id), ["0050", "006208"])
        XCTAssertTrue(FundPickerField.matches("00", in: funds, limit: 0).isEmpty)
        XCTAssertTrue(FundPickerField.matches("沒有這檔", in: funds).isEmpty)
    }

    // MARK: HoldingDividendsView

    @MainActor func testAHoldingsRecordsAreItsOwnAndTheCodesShared() {
        let cash = Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 100, broker: "甲證券", strategy: .saving)
        let other = Holding(symbol: "0050", name: "元大台灣50", shares: 500, unitCost: 100, broker: "乙證券", strategy: .saving)
        let shared = Dividend(symbol: "0050", date: taipei(2025, 7, 20), amount: 900, status: .paid)
        var own = Dividend(symbol: "0050", date: taipei(2026, 1, 20), amount: 1000, status: .paid)
        own.holdingID = cash.id
        var announced = Dividend(symbol: "0050", date: taipei(2026, 7, 20), amount: 1100, status: .announced)
        announced.holdingID = cash.id
        var theirs = Dividend(symbol: "0050", date: taipei(2026, 1, 20), amount: 500, status: .paid)
        theirs.holdingID = other.id
        let elsewhere = Dividend(symbol: "0056", date: taipei(2026, 1, 20), amount: 300, status: .paid)

        let records = HoldingDividendsView.records(for: cash, in: [shared, own, theirs, elsewhere, announced])
        XCTAssertEqual(records.map(\.id), [announced.id, own.id, shared.id], "Newest first; another holding's and another code's stay out")

        let years = HoldingDividendsView.byYear(records, calendar: GameRules.taipei)
        XCTAssertEqual(years.map(\.year), [2026, 2025])
        XCTAssertEqual(years.first?.items.map(\.id), [announced.id, own.id])
        XCTAssertEqual(years.first?.received, 1000, "Only received records add up")
        XCTAssertEqual(years.last?.received, 900)
        XCTAssertTrue(HoldingDividendsView.byYear([]).isEmpty)
    }

    // MARK: Copy

    @MainActor func testBackupFileIsNamedForTheApp() {
        XCTAssertEqual(PortfolioStore.backupName(on: taipei(2026, 12, 6)), "存股獸備份-2026-12-06.json")
    }

    func testRecoveryCopiesAreLabelledByWhatTheyWereSavedBefore() {
        let id = UUID().uuidString
        XCTAssertEqual(RecoveryCopy.label(fileName: "before-import-\(id).json"), "匯入前")
        XCTAssertEqual(RecoveryCopy.label(fileName: "before-cloud-sync-\(id).json"), "同步前的手機資料")
        XCTAssertEqual(RecoveryCopy.label(fileName: "before-cloud-copy-\(id).json"), "同步前的雲端資料")
        XCTAssertEqual(RecoveryCopy.label(fileName: "something-else.json"), "復原副本")
    }

    // MARK: pendingUnlocks

    @MainActor func testAGameChangeThatUnlocksAnAchievementWaitsToBeCelebratedOnce() throws {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        XCTAssertTrue(store.pendingUnlocks.isEmpty)
        try store.updateGame { $0.count(.battlePlayed) }
        XCTAssertTrue(store.pendingUnlocks.contains("battleFirst"), "第一場對戰 unlocks in the same save")
        XCTAssertNotNil(store.data.game?.unlocked["battleFirst"], "…and is saved unlocked")
        XCTAssertEqual(store.pendingUnlocks.filter { $0 == "battleFirst" }.count, 1)

        store.clearPendingUnlocks()
        XCTAssertTrue(store.pendingUnlocks.isEmpty)
        try store.updateGame { $0.count(.battlePlayed) }
        XCTAssertFalse(store.pendingUnlocks.contains("battleFirst"), "An achievement is celebrated once")
    }

    @MainActor func testAPlainSaveWithoutProgressUnlocksNothing() throws {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 100, broker: "", strategy: .saving))
        XCTAssertNil(store.data.game, "No game is started by a plain save")
        XCTAssertTrue(store.pendingUnlocks.isEmpty)
    }

    @MainActor func testAnImportedBackupIsTakenAsItIs() throws {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        var game = GameState()
        game.count(.battlePlayed)
        var incoming = Portfolio()
        incoming.game = game
        try store.importBackup(try JSONEncoder().encode(incoming))
        XCTAssertTrue(store.pendingUnlocks.isEmpty, "Nothing is celebrated for a backup's progress")
    }
}
