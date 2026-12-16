import XCTest
@testable import ETFToGo

/// CLEAR-ON-SIGNOUT: 「清除這支手機的資料並登出」 (and deleting the account with the same choice) empties the records
/// and the synced settings, and with them what was made from them: the reminders and alerts waiting or shown, the
/// background price check, and the widget's streak. Nothing here touches the real notification centre or App Group.
final class SignOutClearTests: XCTestCase {
    /// How often each stand-in was called. A box rather than captured counters: the closures it is read from may be
    /// sendable ones, which must not change a captured variable.
    private final class Calls: @unchecked Sendable {
        private let lock = NSLock()
        private var counts: [String: Int] = [:]
        func note(_ name: String) { lock.lock(); counts[name, default: 0] += 1; lock.unlock() }
        func count(_ name: String) -> Int { lock.lock(); defer { lock.unlock() }; return counts[name] ?? 0 }
    }

    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("signout-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()

    private func suite() -> UserDefaults {
        let name = "SignOutClearTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }

    @MainActor func testClearingThePhoneEmptiesTheRecordsTheSettingsAndWhatWasMadeFromThem() async throws {
        let defaults = suite()
        defaults.set(true, forKey: DividendReminders.key)
        defaults.set("5000000", forKey: GoalPlannerSettings.targetKey)
        defaults.set(true, forKey: Onboarding.doneKey)
        let account = AccountStore(vault: MemorySessionVault(AccountStore.testSession), defaults: defaults, simulated: true)
        let calls = Calls()
        account.clearNotifications = { calls.note("notifications") }
        account.clearWidget = { calls.note("widget") }
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 100, unitCost: 50, broker: "", strategy: .saving))

        account.signOut(clearPhone: true, store: store)
        await account.clearing?.value

        XCTAssertEqual(account.phase, .signedOut)
        XCTAssertTrue(store.data.holdings.isEmpty, "The records are emptied")
        XCTAssertNil(defaults.object(forKey: DividendReminders.key), "The reminder setting is gone")
        XCTAssertNil(defaults.object(forKey: GoalPlannerSettings.targetKey), "and the goal planner's")
        XCTAssertTrue(defaults.bool(forKey: Onboarding.doneKey), "Onboarding stays done: the sign-in screen follows")
        XCTAssertEqual(calls.count("notifications"), 1, "Waiting and shown notifications are cleared")
        XCTAssertEqual(calls.count("widget"), 1, "The widget no longer shows the streak")
    }

    /// 「清除這支手機的資料並登出」 before this phone's records are in the cloud (here: the first sync not finished)
    /// clears nothing and signs nobody out: the dialog promises that signing in again brings everything back.
    @MainActor func testClearingWaitsForTheCloudToHaveEverything() async throws {
        let defaults = suite()
        let account = AccountStore(vault: MemorySessionVault(AccountStore.testSession), defaults: defaults, simulated: false)
        let calls = Calls()
        account.clearNotifications = { calls.note("notifications") }
        account.clearWidget = { calls.note("widget") }
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 100, unitCost: 50, broker: "", strategy: .saving))
        XCTAssertNotEqual(account.phase, .ready, "No first sync yet")

        let done = await account.signOutClearingPhone(store: store)

        XCTAssertFalse(done)
        XCTAssertEqual(store.data.holdings.map(\.symbol), ["0050"], "Nothing is cleared")
        XCTAssertNotEqual(account.phase, .signedOut, "and nobody is signed out")
        XCTAssertEqual(calls.count("widget"), 0)
    }

    /// Keeping the records clears nothing.
    @MainActor func testKeepingThePhoneClearsNothing() throws {
        let defaults = suite()
        defaults.set(true, forKey: DividendReminders.key)
        let account = AccountStore(vault: MemorySessionVault(AccountStore.testSession), defaults: defaults, simulated: true)
        let calls = Calls()
        account.clearNotifications = { calls.note("notifications") }
        account.clearWidget = { calls.note("widget") }
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 100, unitCost: 50, broker: "", strategy: .saving))

        account.signOut(clearPhone: false, store: store)

        XCTAssertNil(account.clearing)
        XCTAssertEqual(store.data.holdings.map(\.symbol), ["0050"])
        XCTAssertTrue(defaults.bool(forKey: DividendReminders.key))
        XCTAssertEqual(calls.count("notifications"), 0)
        XCTAssertEqual(calls.count("widget"), 0)
    }

    /// The widget's file goes back to a newcomer's, even while the records are locked (signing out is the person's
    /// own choice, made in the open app), and the widget is asked to read it again.
    @MainActor func testWidgetClearWritesANewcomersFile() throws {
        let calls = Calls()
        let widget = WidgetSync(directory: directory, reload: { calls.note("reload") }, skinID: { "blackgold" }, locked: { false })
        var records = Portfolio()
        records.holdings = [Holding(symbol: "0050", name: "元大台灣50", shares: 100, unitCost: 50, broker: "", strategy: .saving)]
        var game = GameState()
        game.dcaMonths = [YearMonth(Date()).previous(), YearMonth(Date())]
        records.game = game
        widget.sync(records)
        widget.locked = { true }
        let before = widget.writes

        widget.clear()

        XCTAssertEqual(widget.writes, before + 1)
        XCTAssertGreaterThanOrEqual(calls.count("reload"), 1)
        let data = try Data(contentsOf: directory.appendingPathComponent(WidgetFile.name))
        let written = try JSONDecoder().decode(WidgetSnapshot.self, from: data)
        XCTAssertEqual(written.streak, 0, "No streak is left on the home screen")
        XCTAssertEqual(written.unchanged, WidgetSnapshot.of(Portfolio(), skinID: "blackgold", now: Date()).unchanged)
    }

    /// Without an App Group nothing is written, and the widget is still told to look again.
    @MainActor func testWidgetClearWithoutAContainerOnlyReloads() {
        let calls = Calls()
        let widget = WidgetSync(directory: nil, reload: { calls.note("reload") }, skinID: { "blackgold" }, locked: { false })
        widget.clear()
        XCTAssertEqual(widget.writes, 0)
        XCTAssertEqual(calls.count("reload"), 1)
    }
}
