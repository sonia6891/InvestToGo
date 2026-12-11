import XCTest
@testable import ETFToGo

/// CONFIRM-PAID-XP: a record that becomes received (確認入帳, 標為已入帳, or edited to 證券帳務) is the viewer logging
/// that dividend, so it earns the 記一筆配息 +20 in the same write: held codes only, once per code and payment month.
final class ConfirmPaidRewardTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()

    /// A store holding 0050 only.
    @MainActor private func makeStore() throws -> PortfolioStore {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 100, broker: "", strategy: .saving))
        return store
    }
    /// A record paid a minute ago: this month (or last), never after `now`.
    private func record(_ symbol: String, _ status: DividendStatus, now: Date) -> Dividend {
        Dividend(symbol: symbol, date: now.addingTimeInterval(-60), amount: 1000, status: status)
    }

    @MainActor func testConfirmingAnAnnouncedRecordEarnsTwentyOnce() throws {
        let store = try makeStore()
        let now = Date()
        let announced = record("0050", .announced, now: now)
        try store.saveDividend(announced)
        XCTAssertEqual(store.data.game?.xp ?? 0, 0, "Saving an announcement is not logging it")

        let confirmed = try store.confirmPaid(announced, now: now)
        XCTAssertEqual(confirmed.status, .paid)
        XCTAssertEqual(confirmed.source, DividendSource.broker.rawValue)
        XCTAssertEqual(store.data.game?.xp, 20)
        XCTAssertEqual(store.pendingReward, 20, "The root toast shows it")
        XCTAssertEqual(store.data.game?.counter(.dividendLogged), 1)

        try store.confirmPaid(confirmed, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "Confirming again earns nothing")
        let another = record("0050", .announced, now: now)
        try store.saveDividend(another)
        try store.confirmPaid(another, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "Once per code and payment month")
        XCTAssertEqual(store.pendingReward, 20)
    }

    @MainActor func testConfirmingAFuturePaymentDatesItToday() throws {
        let store = try makeStore()
        let now = Date()
        let coming = Dividend(symbol: "0050", date: now.addingTimeInterval(10 * 86_400), amount: 1000, status: .announced)
        try store.saveDividend(coming)
        let confirmed = try store.confirmPaid(coming, now: now)
        XCTAssertEqual(confirmed.date, Calendar.current.startOfDay(for: now), "Received today, not on a day still to come")
        XCTAssertEqual(store.data.game?.xp, 20)
    }

    @MainActor func testMarkingPaidEarnsOnceAndNotForAReceivedRecord() throws {
        let store = try makeStore()
        let now = Date()
        let estimated = record("0050", .estimated, now: now)
        try store.saveDividend(estimated)
        try store.markPaid(estimated, now: now)
        XCTAssertEqual(store.data.dividends.first?.status, .paid)
        XCTAssertEqual(store.data.game?.xp, 20)
        try store.markPaid(estimated, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "Already received: nothing more")
        XCTAssertEqual(store.pendingReward, 20)
    }

    @MainActor func testEditingToBrokerEarnsAndOtherEditsDoNot() throws {
        let store = try makeStore()
        let now = Date()
        var item = record("0050", .announced, now: now)
        try store.saveDividend(item, rewardNew: false, now: now)
        item.note = "改備註"
        try store.saveDividend(item, now: now)
        XCTAssertEqual(store.data.game?.xp ?? 0, 0, "An edit that stays announced earns nothing")
        item.status = .paid
        item.source = DividendSource.broker.rawValue
        try store.saveDividend(item, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "Edited to 證券帳務: logged")
        item.amount = 900
        try store.saveDividend(item, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "Editing a received record earns nothing")
    }

    @MainActor func testACodeNotHeldEarnsNothing() throws {
        let store = try makeStore()
        let now = Date()
        let other = record("0056", .announced, now: now)
        try store.saveDividend(other)
        let confirmed = try store.confirmPaid(other, now: now)
        XCTAssertEqual(confirmed.status, .paid, "Still marked received")
        XCTAssertEqual(store.data.game?.xp ?? 0, 0)
        XCTAssertEqual(store.pendingReward, 0)
    }

    @MainActor func testAnAnnouncementRewardedWhenLoggedEarnsNothingMoreWhenConfirmed() throws {
        let store = try makeStore()
        let now = Date()
        let announced = record("0050", .announced, now: now)
        try store.saveDividend(announced, rewardNew: true, now: now)
        XCTAssertEqual(store.data.game?.xp, 20, "記一筆配息 of an announcement already earned it")
        try store.confirmPaid(announced, now: now)
        XCTAssertEqual(store.data.game?.xp, 20)
        XCTAssertEqual(store.pendingReward, 20)
    }
}
