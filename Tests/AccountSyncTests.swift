import XCTest
@testable import ETFToGo

/// 帳號登入與雲端同步 (2026-12-04 design): the account's phases, the PKCE and nonce hashing, and two phones syncing
/// through an in-memory cloud. Nothing here reaches Apple, Google or Supabase (the unit-test host's account is simulated).
final class AccountSyncTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()
    private func suite() -> UserDefaults {
        let name = "AccountSyncTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }
    private func holding(_ symbol: String) -> Holding {
        Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 50, broker: "", strategy: .saving)
    }

    @MainActor func testPhaseFollowsTheSessionAndTheFirstSync() {
        let session = AccountStore.testSession
        XCTAssertEqual(AccountStore.phase(session: nil, syncedUser: session.userID), .signedOut)
        XCTAssertEqual(AccountStore.phase(session: session, syncedUser: nil), .firstSync, "A new phone syncs first")
        XCTAssertEqual(AccountStore.phase(session: session, syncedUser: "someone-else"), .firstSync, "Another account syncs first")
        XCTAssertEqual(AccountStore.phase(session: session, syncedUser: session.userID), .ready)
    }

    @MainActor func testSignOutForgetsTheAccountButKeepsTheRecords() throws {
        let defaults = suite()
        let vault = MemorySessionVault(AccountStore.testSession)
        defaults.set(AccountStore.testSession.userID, forKey: AccountStore.syncedUserKey)
        // Simulated: signing out never calls the server from a unit test.
        let account = AccountStore(vault: vault, defaults: defaults, simulated: true)
        XCTAssertEqual(account.phase, .ready)
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        account.signOut(clearPhone: false, store: store)
        XCTAssertEqual(account.phase, .signedOut)
        XCTAssertNil(vault.read(), "The session leaves the Keychain")
        XCTAssertNil(defaults.string(forKey: AccountStore.syncedUserKey), "Signing in again asks the first-sync question again")
        XCTAssertEqual(store.data.holdings.map(\.symbol), ["0050"], "The records stay")
    }

    @MainActor func testSessionExpiresAMinuteEarly() {
        var session = AccountStore.testSession
        let now = Date()
        session.expiresAt = now.addingTimeInterval(30)
        XCTAssertTrue(session.expiring(now: now))
        session.expiresAt = now.addingTimeInterval(600)
        XCTAssertFalse(session.expiring(now: now))
    }

    func testPKCEAndNonceHashing() {
        // Python: base64.urlsafe_b64encode(sha256(v)).rstrip('='); hashlib.sha256(b'abc').hexdigest().
        XCTAssertEqual(AuthCrypto.challenge("dBjftJeZ4CVP-mJ92K9mPYfK6Vq8WexQJmVCYP-Bxj0"), "J0Vj6tGWp_Wg868IoVH-ZE5mGeqvHwlaJicH3IJUpqg")
        XCTAssertEqual(AuthCrypto.sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        let verifier = AuthCrypto.randomString(length: 64)
        XCTAssertEqual(verifier.count, 64)
        XCTAssertNil(verifier.range(of: "[^A-Za-z0-9._~-]", options: .regularExpression), "URL-safe only")
        XCTAssertNotEqual(verifier, AuthCrypto.randomString(length: 64))
    }

    func testGoogleStartsOnGoogleForTheOwnIOSClient() throws {
        let url = AuthAPI.googleURL(challenge: "abc", nonceHash: "def")
        let parts = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(parts.host, "accounts.google.com")
        XCTAssertEqual(parts.path, "/o/oauth2/v2/auth")
        let items = Dictionary(uniqueKeysWithValues: (parts.queryItems ?? []).map { ($0.name, $0.value ?? "") })
        XCTAssertEqual(items["client_id"], CloudConfig.googleClientID)
        XCTAssertTrue(CloudConfig.googleClientID.hasSuffix(".apps.googleusercontent.com"))
        XCTAssertFalse(CloudConfig.googleClientID.hasPrefix("740139285694-"), "存股獸's own project, not the shared Meow Work one")
        let reversed = "com.googleusercontent.apps." + CloudConfig.googleClientID.replacingOccurrences(of: ".apps.googleusercontent.com", with: "")
        XCTAssertEqual(items["redirect_uri"], reversed + ":/oauth2redirect")
        XCTAssertEqual(items["response_type"], "code")
        XCTAssertEqual(items["scope"], "openid email profile")
        XCTAssertEqual(items["code_challenge"], "abc")
        XCTAssertEqual(items["code_challenge_method"], "S256")
        XCTAssertEqual(items["nonce"], "def")
        XCTAssertEqual(items["prompt"], "select_account", "Google always opens at its account chooser")
    }

    func testGoogleTokenFormEscapesTheCode() {
        XCTAssertEqual(AuthAPI.formBody(["code": "4/0Ab+c d", "a": "x"]), "a=x&code=4%2F0Ab%2Bc%20d")
    }

    func testMemoryCloudRefusesAStaleVersion() async throws {
        let cloud = MemorySyncBackend()
        let payload = SyncPayload.make(records: Portfolio(), alerts: [], settings: [:])
        let first = try await cloud.save(token: "t", base: 0, payload: payload, device: "test")
        XCTAssertEqual(first.saved, true)
        XCTAssertEqual(first.version, 1)
        let stale = try await cloud.save(token: "t", base: 0, payload: payload, device: "test")
        XCTAssertEqual(stale.saved, false, "Another phone wrote first")
        XCTAssertEqual(stale.version, 1)
        let next = try await cloud.save(token: "t", base: 1, payload: payload, device: "test")
        XCTAssertEqual(next.version, 2)
    }

    /// Phone A signs in first (its records go up), adds a holding (sent on the next sync); phone B, empty, signs in to
    /// the same account and gets everything without being asked.
    @MainActor func testTwoPhonesThroughTheCloud() async throws {
        let cloud = MemorySyncBackend()
        let storeA = PortfolioStore(url: directory.appendingPathComponent("a.json"))
        try storeA.save(holding("0050"))
        let syncA = CloudSync(backend: cloud, defaults: suite())
        syncA.attach(storeA)
        guard case .done = try await syncA.beginFirstSync() else { return XCTFail("One side empty: nothing to ask") }
        let afterFirst = try await cloud.fetch(token: "t")
        XCTAssertEqual(afterFirst?.payload.records.holdings.map(\.symbol), ["0050"])

        try storeA.save(holding("00878"))
        await syncA.sync()
        let afterChange = try await cloud.fetch(token: "t")
        XCTAssertEqual(afterChange?.version, 2)
        XCTAssertEqual(Set(afterChange?.payload.records.holdings.map(\.symbol) ?? []), ["0050", "00878"])
        XCTAssertFalse(syncA.pending)

        let storeB = PortfolioStore(url: directory.appendingPathComponent("b.json"))
        let syncB = CloudSync(backend: cloud, defaults: suite())
        syncB.attach(storeB)
        guard case .done = try await syncB.beginFirstSync() else { return XCTFail("An empty phone takes the cloud's") }
        XCTAssertEqual(Set(storeB.data.holdings.map(\.symbol)), ["0050", "00878"])
    }

    /// Both phones have records: the first sync asks, and 合併 keeps both sides' records.
    @MainActor func testFirstSyncAsksWhenBothHaveRecordsAndMergeKeepsBoth() async throws {
        let cloud = MemorySyncBackend()
        _ = try await cloud.save(token: "t", base: 0, payload: {
            var records = Portfolio(); records.holdings = [holding("006208")]
            return SyncPayload.make(records: records, alerts: [], settings: [:])
        }(), device: "other")
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        let sync = CloudSync(backend: cloud, defaults: suite())
        sync.attach(store)
        guard case .ask(let question) = try await sync.beginFirstSync() else { return XCTFail("Both have records: asked") }
        try await sync.finishFirstSync(.merge, cloud: question.cloud)
        XCTAssertEqual(Set(store.data.holdings.map(\.symbol)), ["0050", "006208"])
        let saved = try await cloud.fetch(token: "t")
        XCTAssertEqual(saved?.version, 2)
        XCTAssertEqual(Set(saved?.payload.records.holdings.map(\.symbol) ?? []), ["0050", "006208"])
    }

    /// Where this phone stood with another account (not the unit-test host's), as `CloudSync` keeps it.
    private func otherAccountsState() -> Data {
        Data(#"{"user":"someone-else","state":{"version":1,"pending":false}}"#.utf8)
    }

    /// Another account signed out here keeping its records; this account's cloud is empty: asked, nothing goes up before
    /// the answer, and 從空白開始 keeps a recovery copy, empties the phone and starts this account's copy empty.
    @MainActor func testAnotherAccountsRecordsAreAskedAboutAndStartingEmptyKeepsARecoveryCopy() async throws {
        let cloud = MemorySyncBackend()
        let defaults = suite()
        defaults.set(otherAccountsState(), forKey: CloudSync.partedKey)
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        let sync = CloudSync(backend: cloud, defaults: defaults)
        sync.attach(store)
        guard case .ask(let question) = try await sync.beginFirstSync() else { return XCTFail("Another account's records: asked") }
        XCTAssertTrue(question.otherAccount)
        XCTAssertNil(question.cloud)
        let before = try await cloud.fetch(token: "t")
        XCTAssertNil(before, "Nothing goes up before the answer")
        try await sync.finishFirstSync(.fresh, cloud: question.cloud)
        XCTAssertTrue(store.data.holdings.isEmpty)
        XCTAssertEqual(store.recoveryCopies().map(\.counts.holdings), [1], "The other account's records are kept aside first")
        let after = try await cloud.fetch(token: "t")
        XCTAssertEqual(after?.version, 1)
        XCTAssertEqual(after?.payload.hasContent, false)
    }

    /// The records of another account whose sign-in ran out here (where this phone stood with it is still kept), and
    /// this account has a cloud copy of its own: asked, and 用雲端的取代 (從空白開始) brings in this account's copy alone.
    @MainActor func testAnotherAccountsRecordsWithACloudCopyOfItsOwn() async throws {
        let cloud = MemorySyncBackend()
        var records = Portfolio(); records.holdings = [holding("006208")]
        _ = try await cloud.save(token: "t", base: 0, payload: SyncPayload.make(records: records, alerts: [], settings: [:]), device: "other")
        let defaults = suite()
        defaults.set(otherAccountsState(), forKey: CloudSync.savedKey)
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        let sync = CloudSync(backend: cloud, defaults: defaults)
        sync.attach(store)
        guard case .ask(let question) = try await sync.beginFirstSync() else { return XCTFail("Another account's records: asked") }
        XCTAssertTrue(question.otherAccount)
        XCTAssertEqual(question.cloud?.payload.records.holdings.map(\.symbol), ["006208"])
        try await sync.finishFirstSync(.fresh, cloud: question.cloud)
        XCTAssertEqual(store.data.holdings.map(\.symbol), ["006208"])
        let after = try await cloud.fetch(token: "t")
        XCTAssertEqual(after?.version, 1, "The cloud's copy is taken as it is")
    }

    /// A cloud whose answer to `fetch` comes back only after `during` has run: a change the person saves while the
    /// download is still on its way (a slow network).
    private final class SlowCloud: SyncBackend {
        let cloud = MemorySyncBackend()
        var during: (@MainActor () throws -> Void)?

        func fetch(token: String) async throws -> CloudCopy? {
            let copy = try await cloud.fetch(token: token)
            if let during {
                self.during = nil
                try await during()
            }
            return copy
        }
        func save(token: String, base: Int, payload: SyncPayload, device: String) async throws -> (saved: Bool, version: Int) {
            try await cloud.save(token: token, base: base, payload: payload, device: device)
        }
        func deleteAccount(token: String, appleCode: String?) async throws {
            try await cloud.deleteAccount(token: token, appleCode: appleCode)
        }
    }

    /// Phone B saves a holding while phone A's newer copy is downloading: the download is merged with it, never
    /// written over it, and the merge goes up.
    @MainActor func testAChangeSavedDuringADownloadIsKept() async throws {
        let slow = SlowCloud()
        let storeA = PortfolioStore(url: directory.appendingPathComponent("a.json"))
        try storeA.save(holding("0050"))
        let syncA = CloudSync(backend: slow.cloud, defaults: suite())
        syncA.attach(storeA)
        guard case .done = try await syncA.beginFirstSync() else { return XCTFail("One side empty: nothing to ask") }
        let storeB = PortfolioStore(url: directory.appendingPathComponent("b.json"))
        let syncB = CloudSync(backend: slow, defaults: suite())
        syncB.attach(storeB)
        guard case .done = try await syncB.beginFirstSync() else { return XCTFail("An empty phone takes the cloud's") }

        try storeA.save(holding("00878"))
        await syncA.sync()
        let added = holding("00919")
        slow.during = { try storeB.save(added) }
        await syncB.sync(check: true)
        XCTAssertEqual(Set(storeB.data.holdings.map(\.symbol)), ["0050", "00878", "00919"], "the change saved during the download stays")
        let after = try await slow.cloud.fetch(token: "t")
        XCTAssertEqual(Set(after?.payload.records.holdings.map(\.symbol) ?? []), ["0050", "00878", "00919"])
        XCTAssertFalse(syncB.pending)
    }

    /// Phone A sells all of a holding (the holding goes, a 賣出 is logged) while phone B, not synced since, saves a
    /// change of its own: merging the two copies does not bring the holding back next to its 賣出.
    @MainActor func testAHoldingSoldOffOnOnePhoneStaysGoneAfterAMerge() async throws {
        let cloud = MemorySyncBackend()
        let storeA = PortfolioStore(url: directory.appendingPathComponent("a.json"))
        try storeA.save(holding("0050"))
        try storeA.save(holding("00878"))
        let syncA = CloudSync(backend: cloud, defaults: suite())
        syncA.attach(storeA)
        guard case .done = try await syncA.beginFirstSync() else { return XCTFail("One side empty: nothing to ask") }
        let storeB = PortfolioStore(url: directory.appendingPathComponent("b.json"))
        let syncB = CloudSync(backend: cloud, defaults: suite())
        syncB.attach(storeB)
        guard case .done = try await syncB.beginFirstSync() else { return XCTFail("An empty phone takes the cloud's") }
        XCTAssertEqual(Set(storeB.data.holdings.map(\.symbol)), ["0050", "00878"])

        try storeA.applyTrade(.sell, symbol: "00878", date: Date(), shares: 100, amount: 6000, broker: "")
        XCTAssertEqual(storeA.data.holdings.map(\.symbol), ["0050"])
        await syncA.sync()
        try storeB.save(holding("00919"))
        await syncB.sync()

        XCTAssertEqual(Set(storeB.data.holdings.map(\.symbol)), ["0050", "00919"], "the sold holding does not come back")
        XCTAssertEqual(storeB.data.trades?.filter { $0.action == .sell }.map(\.symbol), ["00878"], "its 賣出 is there")
        let after = try await cloud.fetch(token: "t")
        XCTAssertEqual(Set(after?.payload.records.holdings.map(\.symbol) ?? []), ["0050", "00919"])
        // Phone A takes the merge without the holding coming back there either.
        await syncA.sync(check: true)
        XCTAssertEqual(Set(storeA.data.holdings.map(\.symbol)), ["0050", "00919"])
    }

    // MARK: LOGIN-TESTS, DELETE-PROVIDER, SIGNIN-FALLBACK, SYNC-ONLINE-RETRY

    /// The cloud copy was deleted on another phone: this phone signs out with a notice, and its records stay.
    @MainActor func testDeletedElsewhereSignsOutWithANoticeAndKeepsTheRecords() throws {
        let defaults = suite()
        let vault = MemorySessionVault(AccountStore.testSession)
        defaults.set(AccountStore.testSession.userID, forKey: AccountStore.syncedUserKey)
        let account = AccountStore(vault: vault, defaults: defaults, simulated: true)
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        account.deletedElsewhere()
        XCTAssertEqual(account.phase, .signedOut)
        XCTAssertNil(vault.read(), "The session leaves the Keychain")
        XCTAssertNil(defaults.string(forKey: AccountStore.syncedUserKey), "The next sign-in syncs first again")
        XCTAssertEqual(account.notice?.contains("其他裝置刪除"), true, "The sign-in screen says why")
        XCTAssertEqual(store.data.holdings.map(\.symbol), ["0050"], "The records stay")
    }

    /// An account linked to Apple asks Apple once more before deleting, whichever way this phone signed in.
    func testDeletingAnAccountWithAnAppleIdentityAsksApple() {
        var session = AccountStore.testSession
        XCTAssertTrue(AccountStore.needsAppleCode(session), "Signed in with Apple")
        session.provider = "google"
        session.providers = nil
        XCTAssertFalse(AccountStore.needsAppleCode(session), "Google only")
        session.providers = ["google", "apple"]
        XCTAssertTrue(AccountStore.needsAppleCode(session), "Signed in with Google, linked to Apple")
        session.providers = ["google"]
        XCTAssertFalse(AccountStore.needsAppleCode(session))
        XCTAssertEqual(session.providerName, "Google", "The account page names the way this phone signed in")
    }

    /// A session saved before the ways of signing in were kept still reads, without them.
    func testASessionSavedWithoutProvidersStillReads() throws {
        let old = #"{"userID":"u","email":null,"provider":"apple","accessToken":"a","refreshToken":"r","expiresAt":0}"#
        let session = try JSONDecoder().decode(AuthSession.self, from: Data(old.utf8))
        XCTAssertNil(session.providers)
        XCTAssertTrue(session.hasApple)
    }

    /// The name Apple gave belongs to the account it came with, and leaves with it.
    @MainActor func testAppleNameIsTheSignedInAccountsOnly() {
        let defaults = suite()
        let vault = MemorySessionVault(AccountStore.testSession)
        let account = AccountStore(vault: vault, defaults: defaults, simulated: true)
        XCTAssertNil(account.appleName, "Nothing kept")
        defaults.set(["user": "someone-else", "name": "王小明"], forKey: AccountStore.appleNameKey)
        XCTAssertNil(account.appleName, "Another account's name is not this one's")
        defaults.set(["user": AccountStore.testSession.userID, "name": "王小明"], forKey: AccountStore.appleNameKey)
        XCTAssertEqual(account.appleName, "王小明")
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        account.signOut(clearPhone: false, store: store)
        XCTAssertNil(account.appleName)
        XCTAssertNil(defaults.object(forKey: AccountStore.appleNameKey), "Signing out forgets it")
    }

    @MainActor func testAppleNameFromTheNameApplesGives() {
        XCTAssertNil(AppleSignIn.name(nil))
        XCTAssertNil(AppleSignIn.name(PersonNameComponents()), "A name hidden from Apple is no name")
        var parts = PersonNameComponents()
        parts.givenName = "Ming"
        parts.familyName = "Wang"
        let name = AppleSignIn.name(parts)
        XCTAssertEqual(name?.contains("Ming"), true)
        XCTAssertEqual(name?.contains("Wang"), true)
    }

    /// 「先不登入」 stays off in the shipped app; only a UI test that asks for it sees it.
    @MainActor func testSkippingSignInIsOffUnlessAUITestAllowsIt() {
        XCTAssertFalse(AccountStore.skipAllowed(arguments: []))
        XCTAssertFalse(AccountStore.skipAllowed(arguments: ["--allow-skip-sign-in"]), "Never outside a UI test")
        XCTAssertTrue(AccountStore.skipAllowed(arguments: ["--ui-testing", "--allow-skip-sign-in"]))
        XCTAssertEqual(AccountStore.skipAllowed(arguments: ["--ui-testing"]), AccountStore.skipSignInEnabled)
        let account = AccountStore(vault: MemorySessionVault(nil), defaults: suite(), simulated: true)
        account.skipSignIn()
        // The unit-test host passes no `--ui-testing`: skipping works only once the fallback is switched on.
        let expected: AccountStore.Phase = AccountStore.skipSignInEnabled ? .ready : .signedOut
        XCTAssertEqual(account.phase, expected)
    }

    /// Coming back online syncs only when something waits: changes not sent, or a round that stopped short.
    func testComingBackOnlineSyncsOnlyWhenSomethingWaits() {
        XCTAssertTrue(CloudSync.retriesOnline(status: .waiting("沒有網路"), pending: false))
        XCTAssertTrue(CloudSync.retriesOnline(status: .synced, pending: true))
        XCTAssertTrue(CloudSync.retriesOnline(status: .failed("x"), pending: true))
        XCTAssertFalse(CloudSync.retriesOnline(status: .synced, pending: false))
        XCTAssertFalse(CloudSync.retriesOnline(status: .idle, pending: false))
        XCTAssertFalse(CloudSync.retriesOnline(status: .failed("x"), pending: false), "A refusal is not fixed by the network")
    }

    /// `--cloud-has-data`: the UI tests' cloud starts with another phone's copy, so a phone with records of its own is
    /// asked the first-sync question.
    @MainActor func testPrefilledCloudAsksTheFirstSyncQuestion() async throws {
        XCTAssertNil(CloudSync.uiTestCloud(arguments: ["--cloud-has-data"]), "Only in UI tests")
        let prefilled = try XCTUnwrap(CloudSync.uiTestCloud(arguments: ["--ui-testing", "--cloud-has-data"]))
        let cloud = MemorySyncBackend(prefilled: prefilled)
        let copy = try await cloud.fetch(token: "t")
        XCTAssertEqual(copy?.version, 1)
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        let sync = CloudSync(backend: cloud, defaults: suite())
        sync.attach(store)
        guard case .ask(let question) = try await sync.beginFirstSync() else { return XCTFail("Both have records: asked") }
        XCTAssertEqual(question.cloud?.payload.records.holdings.map(\.symbol), ["006208"])
        try await sync.finishFirstSync(.merge, cloud: question.cloud)
        XCTAssertEqual(Set(store.data.holdings.map(\.symbol)), ["0050", "006208"])
    }

    /// Reminder and goal-planner settings are synced, so a new phone gets them back (GOAL-PERSIST).
    func testGoalPlannerFieldsAreSyncedSettings() {
        let keys = Set(SyncSettings.all.map(\.key))
        for key in GoalPlannerSettings.keys { XCTAssertTrue(keys.contains(key), "\(key) is synced") }
        XCTAssertTrue(keys.contains(DividendReminders.key))
        XCTAssertTrue(keys.contains(ExDividendReminders.key), "除息提醒's switch travels too")
        XCTAssertTrue(keys.contains(FeeSavings.key))
    }
}
