import BackgroundTasks
import Foundation
import UserNotifications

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
    /// The account that signed out on this phone keeping its records here (登出 without 清除): signing in with it again
    /// puts the two copies together without asking (owner 2026-12-17: asked again after every sign-out).
    nonisolated static let returningUserKey = "account.returningUser"
    /// The name Apple gave at this account's first authorization, with the account it belongs to (`appleName`).
    nonisolated static let appleNameKey = "account.appleName"
    /// 「先不登入」 was chosen on this phone (`skipSignIn`, only while `skipAllowed`).
    nonisolated static let skippedKey = "account.skippedSignIn"
    private var refreshing: Task<AuthSession, Error>?

    /// What clearing the phone takes away besides the records and the settings (CLEAR-ON-SIGNOUT): the pending and
    /// shown notifications and the price-alert check in the background, then the widget's file. Tests replace them.
    var clearNotifications: @Sendable () async -> Void = { await AccountStore.clearNotificationsLive() }
    var clearWidget: @MainActor () -> Void = { WidgetSync.shared.clear() }
    /// The notifications' clearing started by the last `clear`, so a caller (or a test) can wait for it.
    private(set) var clearing: Task<Void, Never>?

    /// SIGNIN-FALLBACK: sign-in stays required (使用者 2026-12-04). Should App Review refuse that under 5.1.1, turning
    /// this on shows 「先不登入」, which opens the app with no account and no cloud sync; the account page then offers
    /// to sign in. UI tests turn it on with `--allow-skip-sign-in`.
    nonisolated static let skipSignInEnabled = false
    nonisolated static func skipAllowed(arguments: [String] = ProcessInfo.processInfo.arguments) -> Bool {
        skipSignInEnabled || (arguments.contains("--ui-testing") && arguments.contains("--allow-skip-sign-in"))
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
            let arguments = ProcessInfo.processInfo.arguments
            let signedOut = arguments.contains("--signed-out")
            // `--ui-testing --reset` starts as a fresh install: a 「先不登入」 chosen in an earlier UI test is forgotten.
            if arguments.contains("--ui-testing"), arguments.contains("--reset") {
                UserDefaults.standard.removeObject(forKey: Self.skippedKey)
            }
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
        // 「先不登入」 chosen before: the app opens without an account, as long as skipping is allowed at all.
        if session == nil, Self.skipAllowed(), defaults.bool(forKey: Self.skippedKey) { phase = .ready }
    }

    nonisolated static func phase(session: AuthSession?, syncedUser: String?) -> Phase {
        guard let session else { return .signedOut }
        return session.userID == syncedUser ? .ready : .firstSync
    }

    // MARK: Signing in

    func signIn(apple credential: AppleCredential) async throws {
        let next = try await AuthAPI.signInWithApple(idToken: credential.idToken, nonce: credential.rawNonce)
        // Apple sends the name only at an account's first authorization: kept now, or never had.
        if let name = credential.fullName { keepAppleName(name, user: next.userID) }
        accept(next)
    }

    func signInWithGoogle() async throws {
        accept(try await GoogleSignIn.start())
    }

    /// UI tests: the sign-in buttons sign in the test account at once.
    func signInSimulated() {
        accept(Self.testSession)
    }

    private func accept(_ next: AuthSession) {
        try? vault.save(next)
        session = next
        notice = nil
        defaults.removeObject(forKey: Self.skippedKey)
        phase = simulated ? .firstSync : Self.phase(session: next, syncedUser: defaults.string(forKey: Self.syncedUserKey))
    }

    /// 「先不登入」 (SIGNIN-FALLBACK, only while `skipAllowed`): the app opens with no account; `CloudSync` does nothing
    /// without a session. Remembered, so the next launch opens the same way.
    func skipSignIn() {
        guard session == nil, Self.skipAllowed() else { return }
        defaults.set(true, forKey: Self.skippedKey)
        notice = nil
        phase = .ready
    }

    /// From the account page after 「先不登入」: back to the sign-in screen.
    func askToSignIn() {
        guard session == nil else { return }
        defaults.removeObject(forKey: Self.skippedKey)
        phase = .signedOut
    }

    // MARK: The name from Apple

    /// The full name Apple gave when this account first signed in with Apple on this phone (it gives it only that
    /// once), for a default such as the battle nickname, which the person still confirms. Kept on this phone only, never
    /// synced or sent; nil for a Google account, another account, or when the person hid their name from Apple.
    var appleName: String? {
        guard let user = session?.userID, let kept = defaults.dictionary(forKey: Self.appleNameKey),
              kept["user"] as? String == user, let name = kept["name"] as? String, !name.isEmpty else { return nil }
        return name
    }

    private func keepAppleName(_ name: String, user: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        defaults.set(["user": user, "name": trimmed], forKey: Self.appleNameKey)
    }

    /// This account signed out here earlier and kept its records on this phone (`returningUserKey`).
    var isReturning: Bool {
        guard let user = session?.userID else { return false }
        return defaults.string(forKey: Self.returningUserKey) == user
    }

    /// The first sync is done: the app opens.
    func firstSyncDone() {
        guard let session else { return }
        defaults.set(session.userID, forKey: Self.syncedUserKey)
        defaults.removeObject(forKey: Self.returningUserKey)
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
        if let refreshing { return try await refreshing.value.accessToken }
        let task = Task { try await AuthAPI.refresh(current) }
        refreshing = task
        defer { refreshing = nil }
        do {
            let next = try await task.value
            // Signed out meanwhile: the refreshed session is not kept (and nothing is said: it was the person's choice).
            guard session?.userID == next.userID else { throw AuthError.cancelled }
            try? vault.save(next)
            session = next
            return next.accessToken
        } catch AuthError.expired {
            expire(AuthError.expired.localizedDescription)
            throw AuthError.expired
        }
    }

    /// Back to the sign-in screen with the records kept; signing in with the same account carries on syncing.
    private func expire(_ message: String?) {
        vault.remove()
        session = nil
        phase = .signedOut
        notice = message
    }

    /// The cloud copy this phone knew was deleted on another phone (刪除帳號 there).
    func deletedElsewhere() {
        defaults.removeObject(forKey: Self.syncedUserKey)
        defaults.removeObject(forKey: Self.returningUserKey)
        CloudSync.shared.forget()
        expire("這個帳號的雲端資料已在其他裝置刪除，所以這支手機已登出；手機上的資料都還在。")
    }

    // MARK: Signing out, deleting

    /// 登出: `clearPhone` empties the records here too (asked, default no).
    func signOut(clearPhone: Bool, store: PortfolioStore) {
        let ending = session
        if clearPhone { clear(store) }
        // The records kept here are this account's (it had synced): signing in with it again does not ask. Leaving
        // from the first-sync question keeps whatever was remembered before: the records are still that account's.
        if clearPhone {
            defaults.removeObject(forKey: Self.returningUserKey)
        } else if phase == .ready, let user = ending?.userID {
            defaults.set(user, forKey: Self.returningUserKey)
        }
        defaults.removeObject(forKey: Self.syncedUserKey)
        // The name belongs to the account leaving: whoever signs in next does not get it as a default.
        defaults.removeObject(forKey: Self.appleNameKey)
        defaults.removeObject(forKey: Self.skippedKey)
        CloudSync.shared.forget()
        // Emptied here: nothing on this phone is that account's any more, so whoever signs in next is not asked about it.
        if clearPhone { defaults.removeObject(forKey: CloudSync.partedKey) }
        vault.remove()
        session = nil
        phase = .signedOut
        notice = nil
        if let ending, !simulated { Task.detached { await AuthAPI.signOut(ending) } }
    }

    /// 「清除這支手機的資料並登出」: the dialog promises that signing in again brings everything back, so whatever this
    /// phone changed is sent to the cloud first (health check 2026-12-17: a change still waiting, or made offline, was
    /// lost for good). Nothing is cleared and nobody is signed out when that cannot be done (offline, the cloud did not
    /// answer, the first sync not finished): false, and the caller says so.
    func signOutClearingPhone(store: PortfolioStore) async -> Bool {
        if !simulated {
            guard phase == .ready else { return false }
            let cloud = CloudSync.shared
            // A sync already under way finishes first; then one more sends what it may have missed.
            await Self.waitWhileSyncing(cloud)
            await cloud.sync()
            await Self.waitWhileSyncing(cloud)
            // Only a change still not in the cloud stops it (`sync` marks one pending before anything else). An old
            // `.waiting` or `.failed` with nothing pending is not a reason: the cloud already has every record here.
            if cloud.pending || cloud.status == .syncing { return false }
        }
        signOut(clearPhone: true, store: store)
        return true
    }

    private static func waitWhileSyncing(_ cloud: CloudSync) async {
        var waited = 0
        while cloud.status == .syncing, waited < 200 {
            try? await Task.sleep(for: .milliseconds(100))
            waited += 1
        }
    }

    /// 刪除帳號與雲端資料: an account with an Apple identity signs in with Apple once more, so its authorisation can be
    /// revoked, whichever way this phone signed in (an account linked to both Apple and Google, signed in with Google
    /// here, is still an Apple account to the server: DELETE-PROVIDER); the cloud copy is deleted; then this phone
    /// signs out, emptying its records when `clearPhone`.
    func deleteAccount(clearPhone: Bool, store: PortfolioStore) async throws {
        guard var current = session else { return }
        // A session saved before the account's ways of signing in were kept: refreshed once, which brings them.
        if current.providers == nil, !simulated {
            _ = try await accessToken(refresh: true)
            guard let refreshed = session else { return }
            current = refreshed
        }
        var code: String?
        if Self.needsAppleCode(current), !simulated {
            code = try await AppleSignIn.request().authorizationCode
        }
        try await CloudSync.shared.deleteCloud(appleCode: code)
        signOut(clearPhone: clearPhone, store: store)
        // Its cloud copy is gone: nothing to put back together with.
        defaults.removeObject(forKey: Self.returningUserKey)
    }

    /// Whether deleting this account must send a fresh Apple code: the account has an Apple identity.
    nonisolated static func needsAppleCode(_ session: AuthSession) -> Bool { session.hasApple }

    /// The records, the alerts and the synced settings removed (the sign-in screen follows, so onboarding is kept done),
    /// and with them what was made from them: the reminders and alerts waiting or shown, the background price check
    /// and the widget's streak (CLEAR-ON-SIGNOUT).
    private func clear(_ store: PortfolioStore) {
        try? store.clearAll()
        for setting in SyncSettings.all where setting.key != Onboarding.doneKey { defaults.removeObject(forKey: setting.key) }
        SkinStore.shared.select("")
        SkinStore.shared.soundOn = true
        clearWidget()
        let notifications = clearNotifications
        clearing = Task { await notifications() }
    }

    /// The live clearing: the two reminders through their own runners (so a run under way cannot add its requests
    /// back), then every request and shown notification of the app (dividend amounts, prices), and the price-alert
    /// background check.
    nonisolated static func clearNotificationsLive() async {
        await DCAReminders.clear()
        await DividendReminders.clear()
        // 除息提醒 has no runner of its own; cleared by name too, so the list of reminders here stays complete.
        await ExDividendReminders.clear()
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: PriceAlertMonitor.identifier)
    }
}
