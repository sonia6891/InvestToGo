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

    @MainActor func testSignOutWarnsIfDeviceCopyCouldNotBeCleared() throws {
        let vault = MemorySessionVault(AccountStore.testSession)
        let account = AccountStore(vault: vault, defaults: suite(), simulated: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = directory.appendingPathComponent("unreadable.json")
        let bytes = Data("broken".utf8)
        try bytes.write(to: url)
        let store = PortfolioStore(url: url)
        XCTAssertTrue(store.readFailed)
        account.signOut(clearPhone: true, store: store)
        XCTAssertEqual(account.phase, .signedOut)
        XCTAssertNotNil(account.notice)
        XCTAssertEqual(try Data(contentsOf: url), bytes)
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

    func testGoogleStartsOnSupabaseWithPKCE() throws {
        let url = AuthAPI.googleURL(challenge: "abc")
        let parts = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(parts.host, "bpovoxjdqdwhhlfwgpep.supabase.co")
        XCTAssertEqual(parts.path, "/auth/v1/authorize")
        let items = Dictionary(uniqueKeysWithValues: (parts.queryItems ?? []).map { ($0.name, $0.value ?? "") })
        XCTAssertEqual(items["provider"], "google")
        XCTAssertEqual(items["redirect_to"], "etftogo://auth-callback")
        XCTAssertEqual(items["code_challenge"], "abc")
        XCTAssertEqual(items["code_challenge_method"], "s256")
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

    private final class EditingBackend: SyncBackend {
        let cloud = MemorySyncBackend()
        var edit: (@MainActor () throws -> Void)?
        func fetch(token: String) async throws -> CloudCopy? {
            let copy = try await cloud.fetch(token: token)
            if let edit { self.edit = nil; try await edit() }
            return copy
        }
        func save(token: String, base: Int, payload: SyncPayload, device: String) async throws -> (saved: Bool, version: Int) {
            try await cloud.save(token: token, base: base, payload: payload, device: device)
        }
        func deleteAccount(token: String, appleCode: String?) async throws {}
    }

    @MainActor func testEditDuringDownloadSurvivesAndMerges() async throws {
        let backend = EditingBackend()
        let store = PortfolioStore(url: directory.appendingPathComponent("edit.json"))
        try store.save(holding("0050"))
        let sync = CloudSync(backend: backend, defaults: suite())
        sync.attach(store)
        guard case .done = try await sync.beginFirstSync() else { return XCTFail("Expected first upload") }
        var remote = store.data
        remote.holdings.append(holding("0056"))
        _ = try await backend.save(token: "t", base: 1, payload: SyncPayload.make(records: remote, alerts: [], settings: [:]), device: "other")
        let local = holding("00878")
        backend.edit = { try store.save(local) }
        await sync.sync(check: true)
        let expected: Set<String> = ["0050", "0056", "00878"]
        XCTAssertEqual(Set(store.data.holdings.map(\.symbol)), expected)
        let copy = try await backend.fetch(token: "t")
        XCTAssertEqual(Set(copy?.payload.records.holdings.map(\.symbol) ?? []), expected)
    }

    @MainActor func testDeleteSurvivesRestartAndConcurrentNewHolding() async throws {
        let cloud = MemorySyncBackend()
        let defaults = suite()
        let a = PortfolioStore(url: directory.appendingPathComponent("phone-a.json"))
        let b = PortfolioStore(url: directory.appendingPathComponent("phone-b.json"))
        let original = holding("0050")
        try a.save(original)
        var first: CloudSync? = CloudSync(backend: cloud, defaults: defaults)
        first?.attach(a)
        _ = try await first?.beginFirstSync()
        first = nil
        let second = CloudSync(backend: cloud, defaults: suite())
        second.attach(b)
        _ = try await second.beginFirstSync()
        try a.remove(original)
        try b.save(holding("0056"))
        await second.sync()
        let restarted = CloudSync(backend: cloud, defaults: defaults)
        restarted.attach(a)
        await restarted.sync(check: true)
        await second.sync(check: true)
        XCTAssertEqual(a.data.holdings.map(\.symbol), ["0056"])
        XCTAssertEqual(b.data.holdings.map(\.symbol), ["0056"])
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
}
