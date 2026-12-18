import Foundation

/// The account on this phone (§3): signed out, signed in waiting for the first sync, or ready. The app is used only
/// when ready (使用者 2026-12-04: 必須登入才能用); the records stay on the phone in every state.
///
/// UI tests and the unit-test host never reach Apple, Google or Supabase: the account is simulated, signed in and ready
/// unless `--signed-out` starts signed out, and the cloud is in memory (`MemorySyncBackend`).
@MainActor final class AccountStore: ObservableObject {
    static let shared = AccountStore()

    enum Phase: Equatable {
        case signedOut
        /// Signed in on a phone that has not synced with this account yet: the first sync (and its question) next.
        case firstSync
        case ready
    }

    @Published private(set) var session: AuthSession?
    @Published private(set) var phase: Phase
    /// Shown on the sign-in screen: why it is there again (the sign-in expired, the account was deleted elsewhere).
    @Published var notice: String?

    let simulated: Bool
    private let vault: SessionVault
    private let defaults: UserDefaults
    /// The account this phone has finished its first sync with.
    nonisolated static let syncedUserKey = "account.syncedUser"
    private var refreshing: Task<AuthSession, Error>?
    private var sessionID = UUID()
    private func endRefresh() {
        sessionID = UUID()
        refreshing?.cancel()
        refreshing = nil
    }

    nonisolated static func simulatedLaunch(arguments: [String] = ProcessInfo.processInfo.arguments,
                                            environment: [String: String] = ProcessInfo.processInfo.environment) -> Bool {
        arguments.contains("--ui-testing") || environment["XCTestConfigurationFilePath"] != nil
    }

    nonisolated static let testSession = AuthSession(userID: "00000000-0000-4000-8000-000000000001", email: "test@privaterelay.appleid.com",
                                         provider: "apple", accessToken: "test", refreshToken: "test",
                                         expiresAt: .distantFuture)

    convenience init() {
        if Self.simulatedLaunch() {
            let signedOut = ProcessInfo.processInfo.arguments.contains("--signed-out")
            self.init(vault: MemorySessionVault(signedOut ? nil : Self.testSession), defaults: .standard, simulated: true)
        } else {
            self.init(vault: KeychainSessionVault(), defaults: .standard, simulated: false)
        }
    }

    init(vault: SessionVault, defaults: UserDefaults, simulated: Bool) {
        self.vault = vault
        self.defaults = defaults
        self.simulated = simulated
        let session = vault.read()
        self.session = session
        if simulated {
            // A simulated account that starts signed in has synced already: every UI test opens on the app.
            phase = session == nil ? .signedOut : .ready
        } else {
            phase = Self.phase(session: session, syncedUser: defaults.string(forKey: Self.syncedUserKey))
        }
    }

    nonisolated static func phase(session: AuthSession?, syncedUser: String?) -> Phase {
        guard let session else { return .signedOut }
        return session.userID == syncedUser ? .ready : .firstSync
    }

    // MARK: Signing in

    func signIn(apple credential: AppleCredential) async throws {
        accept(try await AuthAPI.signInWithApple(idToken: credential.idToken, nonce: credential.rawNonce))
    }

    func signInWithGoogle() async throws {
        accept(try await GoogleSignIn.start())
    }

    /// UI tests: the sign-in buttons sign in the test account at once.
    func signInSimulated() {
        accept(Self.testSession)
    }

    private func accept(_ next: AuthSession) {
        endRefresh()
        try? vault.save(next)
        session = next
        notice = nil
        phase = simulated ? .firstSync : Self.phase(session: next, syncedUser: defaults.string(forKey: Self.syncedUserKey))
    }

    /// The first sync is done: the app opens.
    func firstSyncDone() {
        guard let session else { return }
        defaults.set(session.userID, forKey: Self.syncedUserKey)
        phase = .ready
    }

    /// The records on this phone cannot be read (a damaged file): the app opens without syncing, and the first sync is
    /// asked again at the next launch.
    func openWithoutSync() {
        guard session != nil else { return }
        phase = .ready
    }

    // MARK: The access token

    /// A token good for at least a minute, refreshed when it is not (one refresh at a time). A refresh token that is
    /// refused signs this phone out, keeping its records.
    func accessToken(refresh force: Bool = false) async throws -> String {
        guard let current = session else { throw AuthError.expired }
        if simulated { return current.accessToken }
        if !force, !current.expiring() { return current.accessToken }
        let expected = sessionID
        if let refreshing {
            let next = try await refreshing.value
            guard expected == sessionID, next.userID == session?.userID else { throw AuthError.cancelled }
            return next.accessToken
        }
        let task = Task { try await AuthAPI.refresh(current) }
        refreshing = task
        defer { if expected == sessionID { refreshing = nil } }
        do {
            let next = try await task.value
            // Signed out meanwhile: the refreshed session is not kept (and nothing is said: it was the person's choice).
            guard expected == sessionID, session?.userID == next.userID else { throw AuthError.cancelled }
            try? vault.save(next)
            session = next
            return next.accessToken
        } catch AuthError.expired {
            guard expected == sessionID else { throw AuthError.cancelled }
            expire(AuthError.expired.localizedDescription)
            throw AuthError.expired
        }
    }

    /// Back to the sign-in screen with the records kept; signing in with the same account carries on syncing.
    private func expire(_ message: String?) {
        endRefresh()
        vault.remove()
        session = nil
        phase = .signedOut
        notice = message
    }

    /// The cloud copy this phone knew was deleted on another phone (刪除帳號 there).
    func deletedElsewhere() {
        defaults.removeObject(forKey: Self.syncedUserKey)
        CloudSync.shared.forget()
        expire("這個帳號的雲端資料已在其他裝置刪除，所以這支手機已登出；手機上的資料都還在。")
    }

    // MARK: Signing out, deleting

    /// 登出: `clearPhone` empties the records here too (asked, default no).
    func signOut(clearPhone: Bool, store: PortfolioStore) {
        let ending = session
        endRefresh()
        var warning: String?
        if clearPhone {
            do { try clear(store) }
            catch { warning = "已登出，但這支手機的資料沒有全部清除。請先解鎖手機，再登入原帳號確認。" }
        }
        defaults.removeObject(forKey: Self.syncedUserKey)
        CloudSync.shared.forget()
        vault.remove()
        session = nil
        phase = .signedOut
        notice = warning
        if let ending, !simulated { Task.detached { await AuthAPI.signOut(ending) } }
    }

    /// 刪除帳號與雲端資料: an Apple account signs in with Apple once more, so its authorisation can be revoked; the
    /// cloud copy is deleted; then this phone signs out, emptying its records when `clearPhone`.
    func deleteAccount(clearPhone: Bool, store: PortfolioStore) async throws {
        guard let current = session else { return }
        let expected = sessionID
        var code: String?
        if current.provider == "apple", !simulated {
            code = try await AppleSignIn.request().authorizationCode
        }
        guard expected == sessionID else { throw AuthError.cancelled }
        try await CloudSync.shared.deleteCloud(appleCode: code)
        guard expected == sessionID else { return }
        signOut(clearPhone: clearPhone, store: store)
    }

    /// The records, the alerts and the synced settings removed (the sign-in screen follows, so onboarding is kept done).
    private func clear(_ store: PortfolioStore) throws {
        try store.clearAll()
        for setting in SyncSettings.all where setting.key != Onboarding.doneKey { defaults.removeObject(forKey: setting.key) }
        SkinStore.shared.select("")
        SkinStore.shared.soundOn = true
    }
}
