import SwiftUI
import LocalAuthentication
import Security

// App 上鎖 (docs/superpowers/specs/2026-11-22-app-lock-design.md): the lock's state, the Keychain that holds the
// passcode's hash and LocalAuthentication for Face ID and the phone owner. Nothing here touches the network.

/// The phone's biometric sensor, by the name the device gives it.
enum LockBiometry: Equatable {
    case none, faceID, touchID, opticID
    var name: String {
        switch self {
        case .faceID: return "Face ID"
        case .touchID: return "Touch ID"
        case .opticID: return "Optic ID"
        case .none: return ""
        }
    }
    var symbol: String {
        switch self {
        case .touchID: return "touchid"
        case .opticID: return "opticid"
        default: return "faceid"
        }
    }
}

enum LockAuthResult: Equatable {
    case success
    /// Cancelled, or 「輸入密碼」 chosen instead: nothing to say.
    case cancelled
    /// Failed or not possible, with the reason to show.
    case failed(String)
}

/// Face ID / Touch ID, and the phone owner (Face ID or the phone's passcode) for 忘記密碼.
protocol LockAuthenticator {
    var biometry: LockBiometry { get }
    /// The phone has a passcode, so the owner can be asked for when the app passcode is forgotten.
    var ownerCheckAvailable: Bool { get }
    func biometrics(reason: String) async -> LockAuthResult
    func owner(reason: String) async -> LockAuthResult
}

struct SystemAuthenticator: LockAuthenticator {
    var biometry: LockBiometry {
        let context = LAContext()
        // biometryType is filled in by canEvaluatePolicy, also when Face ID is not enrolled or not allowed.
        _ = context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: nil)
        switch context.biometryType {
        case .faceID: return .faceID
        case .touchID: return .touchID
        case .opticID: return .opticID
        case .none: return .none
        @unknown default: return .none
        }
    }

    var ownerCheckAvailable: Bool { LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) }

    func biometrics(reason: String) async -> LockAuthResult {
        let context = LAContext()
        context.localizedFallbackTitle = "輸入密碼"
        context.localizedCancelTitle = "取消"
        return await evaluate(context, .deviceOwnerAuthenticationWithBiometrics, reason: reason)
    }

    func owner(reason: String) async -> LockAuthResult {
        let context = LAContext()
        context.localizedCancelTitle = "取消"
        return await evaluate(context, .deviceOwnerAuthentication, reason: reason)
    }

    private func evaluate(_ context: LAContext, _ policy: LAPolicy, reason: String) async -> LockAuthResult {
        let name = biometry.name
        var error: NSError?
        guard context.canEvaluatePolicy(policy, error: &error) else { return .failed(Self.message(error, biometry: name)) }
        do {
            return try await context.evaluatePolicy(policy, localizedReason: reason) ? .success : .failed(Self.message(nil, biometry: name))
        } catch {
            let code = LAError.Code(rawValue: (error as NSError).code)
            switch code {
            case .userCancel, .userFallback, .systemCancel, .appCancel: return .cancelled
            default: return .failed(Self.message(error as NSError, biometry: name))
            }
        }
    }

    static func message(_ error: NSError?, biometry name: String) -> String {
        let sensor = name.isEmpty ? "Face ID" : name
        switch error.flatMap({ LAError.Code(rawValue: $0.code) }) {
        case .biometryNotEnrolled: return "這支 iPhone 還沒有設定 \(sensor)。"
        case .biometryNotAvailable: return "無法使用 \(sensor)：可到 iPhone 設定 › 存股獸 允許使用 \(sensor)。"
        case .biometryLockout: return "\(sensor) 失敗太多次，暫時無法使用，請先輸入密碼。"
        case .passcodeNotSet: return "這支 iPhone 沒有設定密碼。"
        default: return "沒有通過驗證，請再試一次。"
        }
    }
}

/// UI tests (`--ui-testing`): no Face ID, and no phone owner to ask.
struct UITestAuthenticator: LockAuthenticator {
    var biometry: LockBiometry { .none }
    var ownerCheckAvailable: Bool { true }
    func biometrics(reason: String) async -> LockAuthResult { .failed("UI 測試不使用 Face ID。") }
    func owner(reason: String) async -> LockAuthResult { .failed("UI 測試無法確認 iPhone 的主人。") }
}

enum VaultRead {
    case found(PasscodeHash)
    case missing
    /// The Keychain cannot be read now (the phone is locked): the lock keeps its state.
    case unreadable
}

/// Where the passcode's hash is kept.
protocol PasscodeVault: AnyObject {
    func read() -> VaultRead
    func save(_ hash: PasscodeHash) throws
    func remove() throws
}

/// The Keychain, on this device only and readable only while it is unlocked: never in a device backup, never in
/// iCloud Keychain, never in the app's own backup file.
final class KeychainPasscodeVault: PasscodeVault {
    private let query: [String: Any]

    /// `passcode-hash` for the passcode, `pattern-hash` for the 圖案密碼 (快速登入).
    init(account: String = "passcode-hash") {
        query = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "ETFToGo.AppLock",
            kSecAttrAccount as String: account,
        ]
    }

    func read() -> VaultRead {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(q as CFDictionary, &item)
        if status == errSecItemNotFound { return .missing }
        guard status == errSecSuccess, let bytes = item as? Data else { return .unreadable }
        guard let hash = try? JSONDecoder().decode(PasscodeHash.self, from: bytes) else { return .missing }
        return .found(hash)
    }

    func save(_ hash: PasscodeHash) throws {
        // Replaced whole, so the item always carries this accessibility (an item left by an earlier install too).
        let removed = SecItemDelete(query as CFDictionary)
        guard removed == errSecSuccess || removed == errSecItemNotFound else { throw StoreError.keychain(removed) }
        var add = query
        add[kSecValueData as String] = try JSONEncoder().encode(hash)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        let status = SecItemAdd(add as CFDictionary, nil)
        guard status == errSecSuccess else { throw StoreError.keychain(status) }
    }

    func remove() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw StoreError.keychain(status) }
    }
}

/// UI tests and unit tests: nothing is written to the simulator's Keychain.
final class MemoryPasscodeVault: PasscodeVault {
    private var hash: PasscodeHash?
    func read() -> VaultRead { hash.map { .found($0) } ?? .missing }
    func save(_ hash: PasscodeHash) throws { self.hash = hash }
    func remove() throws { hash = nil }
}

/// The lock. `isOn` is a flag in UserDefaults (it says only that the lock is on); the passcode lives only as a hash
/// in the vault, and the lock counts as on only while both are there: a phone restored from a backup carries the flag
/// but not the this-device-only Keychain item, and then the lock is off. Nothing here is part of the app's backup
/// file, so importing one never carries or changes the lock.
///
/// It locks on every cold launch once the opening has gone (`openingEnded`), and on a return from the background
/// after more than 60 s; with the lock on, a cover hides the screen as the app leaves the front, so the app-switcher
/// snapshot shows the cover. Onboarding is never locked. Both the lock screen and the cover are drawn by `LockWindow`,
/// above every sheet and alert.
@MainActor final class AppLock: ObservableObject {
    static let shared = AppLock()
    nonisolated static let onKey = "appLock.on", faceIDKey = "appLock.faceID", backoffKey = "appLock.backoff"
    nonisolated static let patternKey = "appLock.pattern"

    @Published private(set) var isOn: Bool
    @Published private(set) var faceIDOn: Bool
    /// 圖案密碼 (快速登入): the lock screen asks for the pattern first, and 「改用密碼」 still takes the passcode. Like the
    /// lock itself, on only while its hash is in the Keychain too.
    @Published private(set) var patternOn: Bool
    @Published private(set) var locked = false
    @Published private(set) var covered = false
    /// The lobby may be built: the cold launch has been decided and the app is unlocked. Stays true once set.
    @Published private(set) var lobbyReleased = false
    @Published private(set) var backoff: PasscodeBackoff
    @Published private(set) var biometry: LockBiometry
    /// The scene is in front (the lock screen's Face ID prompt waits for it).
    @Published private(set) var active = false
    /// Counts the times the app has locked, so the lock screen opens Face ID by itself once each time.
    @Published private(set) var lockCount = 0

    let authenticator: LockAuthenticator
    private let vault: PasscodeVault
    private let patternVault: PasscodeVault
    private let defaults: UserDefaults
    private let testing: Bool
    /// Puts the keyboard away (the app itself; nothing in unit tests, which have no app).
    private let resignKeyboard: @MainActor () -> Void
    private var cachedHash: PasscodeHash?
    private var cachedPattern: PasscodeHash?
    /// The cold launch has not been decided yet.
    private var coldPending = true
    /// The opening has gone (or there was none), so a cold launch may lock now.
    private var openingDone = false
    private var phase: ScenePhase?
    private var awaySince: Date?
    /// A Face ID or phone-passcode prompt is up: the scene goes inactive under it, which is not leaving the app.
    private var authenticating = false
    /// System prompts the app opens itself (a permission alert, the App Store purchase sheet, Sign in with Apple, the
    /// rating alert) also make the scene inactive while the app stays on screen behind them: the cover would flash
    /// there (owner 2026-12-17: 「開 App 上鎖時…把它修好」). `prompts` counts the ones being awaited
    /// (`beginSystemPrompt`/`endSystemPrompt`); `promptUntil` is one expected but not awaited (`expectSystemPrompt`),
    /// which counts until the app is active again or the time runs out. Leaving for the background still covers.
    private var prompts = 0
    private var promptUntil: Date?

    convenience init() {
        let arguments = ProcessInfo.processInfo.arguments
        if AppLockRules.isUITesting(arguments) {
            // UI tests: in memory, starting fresh every launch; on with 123456 only under `--lock`.
            let suite = "ETFToGo.ui-test.app-lock"
            let defaults = UserDefaults(suiteName: suite) ?? .standard
            defaults.removePersistentDomain(forName: suite)
            let vault = MemoryPasscodeVault()
            let patternVault = MemoryPasscodeVault()
            if let code = AppLockRules.uiTestPasscode(arguments) {
                try? vault.save(.make(code))
                defaults.set(true, forKey: Self.onKey)
                if let dots = AppLockRules.uiTestPattern(arguments) {
                    try? patternVault.save(.make(LockPattern.code(dots)))
                    defaults.set(true, forKey: Self.patternKey)
                }
            }
            self.init(vault: vault, patternVault: patternVault, authenticator: UITestAuthenticator(), defaults: defaults, testing: true,
                      resignKeyboard: Self.resignFirstResponder)
        } else {
            self.init(vault: KeychainPasscodeVault(), patternVault: KeychainPasscodeVault(account: "pattern-hash"),
                      authenticator: SystemAuthenticator(), defaults: .standard, testing: false, resignKeyboard: Self.resignFirstResponder)
        }
    }

    private static func resignFirstResponder() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    }

    init(vault: PasscodeVault, patternVault: PasscodeVault = MemoryPasscodeVault(), authenticator: LockAuthenticator,
         defaults: UserDefaults, testing: Bool, resignKeyboard: @escaping @MainActor () -> Void = {}) {
        self.resignKeyboard = resignKeyboard
        self.vault = vault
        self.patternVault = patternVault
        self.authenticator = authenticator
        self.defaults = defaults
        self.testing = testing
        isOn = defaults.bool(forKey: Self.onKey)
        faceIDOn = defaults.bool(forKey: Self.faceIDKey)
        patternOn = defaults.bool(forKey: Self.onKey) && defaults.bool(forKey: Self.patternKey)
        var backoff = (defaults.data(forKey: Self.backoffKey)).flatMap { try? JSONDecoder().decode(PasscodeBackoff.self, from: $0) } ?? PasscodeBackoff()
        backoff.settle(at: Date())
        self.backoff = backoff
        biometry = authenticator.biometry
    }

    // MARK: Launch and the scene

    /// The opening has gone, or there was none: a cold launch locks now (with the lock on). `onboarding`: the
    /// first-launch flow is showing, which is never locked.
    func openingEnded(onboarding: Bool) {
        guard coldPending else { return }
        openingDone = true
        if onboarding {
            coldPending = false
            lobbyReleased = true
            return
        }
        // With the lock off, a launch in the background waits for the front before building the lobby: the flag may
        // not have been readable yet (UserDefaults before the phone's first unlock).
        if isOn || active || testing { decideColdLaunch() }
    }

    /// A scene that never reports itself active (it should) is still decided a second after the opening.
    func openingFallback() {
        guard coldPending, openingDone, phase != .background else { return }
        decideColdLaunch()
    }

    func scene(_ new: ScenePhase, now: Date = Date()) {
        let previous = phase
        phase = new
        switch new {
        case .background:
            active = false
            promptUntil = nil
            if awaySince == nil { awaySince = now }
            if isOn { covered = true }
        case .inactive:
            active = false
            // Only on leaving the front (the app switcher, Control Center), never while a launch passes through
            // inactive before its first frame, nor under the Face ID prompt or another system prompt the app opened.
            if isOn, previous == .active, !authenticating, !promptUp(now) { covered = true }
        case .active:
            refresh()
            if coldPending {
                if openingDone { decideColdLaunch() }
            } else if let away = awaySince, AppLockRules.shouldLock(lockOn: isOn, coldLaunch: false, away: now.timeIntervalSince(away)) {
                lock()
            }
            awaySince = nil
            promptUntil = nil
            covered = false
            active = true
        @unknown default:
            break
        }
    }

    // MARK: System prompts

    /// Before awaiting a system prompt (a permission request, a purchase, Sign in with Apple); `endSystemPrompt` after.
    func beginSystemPrompt() { prompts += 1 }
    func endSystemPrompt() { prompts = max(0, prompts - 1) }

    /// A system prompt that may come up without being awaited (the rating alert, Bluetooth's permission alert): the
    /// next inactive within `seconds` is that prompt.
    func expectSystemPrompt(now: Date = Date(), within seconds: TimeInterval = 10) {
        promptUntil = now.addingTimeInterval(seconds)
    }

    private func promptUp(_ now: Date) -> Bool {
        prompts > 0 || (promptUntil.map { now < $0 } ?? false)
    }

    private func decideColdLaunch() {
        coldPending = false
        refresh()
        if AppLockRules.shouldLock(lockOn: isOn, coldLaunch: true, away: nil) { lock() } else { lobbyReleased = true }
    }

    private func lock() {
        guard !locked else { return }
        // The keyboard's window sits above the lock's: a field being typed in when the app locks gives up its
        // keyboard, so no key lands in the screen behind the lock.
        resignKeyboard()
        locked = true
        lockCount += 1
    }

    /// The flag without its hash (a phone restored from a backup) is off. A Keychain that cannot be read yet keeps
    /// the lock as it is. Face ID's availability may have changed in iPhone settings.
    private func refresh() {
        isOn = defaults.bool(forKey: Self.onKey)
        faceIDOn = defaults.bool(forKey: Self.faceIDKey)
        patternOn = isOn && defaults.bool(forKey: Self.patternKey)
        biometry = authenticator.biometry
        guard isOn else { return }
        if case .missing = vault.read() {
            cachedHash = nil
            setFlags(on: false, faceID: false)
            setPatternFlag(false)
            return
        }
        if patternOn, case .missing = patternVault.read() {
            cachedPattern = nil
            setPatternFlag(false)
        }
    }

    private func setPatternFlag(_ on: Bool) {
        defaults.set(on, forKey: Self.patternKey)
        patternOn = on
    }

    private func setFlags(on: Bool, faceID: Bool) {
        defaults.set(on, forKey: Self.onKey)
        defaults.set(faceID, forKey: Self.faceIDKey)
        isOn = on
        faceIDOn = faceID
    }

    // MARK: Checking

    enum Check: Equatable { case right, wrong, blocked }

    /// Checks a passcode against the stored hash, with the back-off: during a block nothing is checked.
    func check(_ code: String, now: Date = Date()) -> Check {
        if backoff.isBlocked(at: now) { return .blocked }
        guard let hash = storedHash() else { return .wrong }
        if hash.matches(code) {
            backoff.recordRight()
            saveBackoff()
            return .right
        }
        backoff.recordWrong(at: now)
        saveBackoff()
        return .wrong
    }

    /// Checks a 圖案密碼 against its hash, with the same back-off as the passcode (a wrong pattern counts as a wrong
    /// try). A line through fewer than four dots is not a try at all: the screen says so and nothing is counted.
    func checkPattern(_ dots: [Int], now: Date = Date()) -> Check {
        if backoff.isBlocked(at: now) { return .blocked }
        guard patternOn, let hash = storedPattern() else { return .wrong }
        if hash.matches(LockPattern.code(dots)) {
            backoff.recordRight()
            saveBackoff()
            return .right
        }
        backoff.recordWrong(at: now)
        saveBackoff()
        return .wrong
    }

    /// The lock screen's 圖案密碼.
    func unlock(pattern dots: [Int]) -> Check {
        let result = checkPattern(dots)
        if result == .right { unlocked() }
        return result
    }

    /// The lock screen's passcode.
    func unlock(_ code: String) -> Check {
        let result = check(code)
        if result == .right { unlocked() }
        return result
    }

    /// The lock screen's Face ID.
    func unlockWithBiometrics() async -> LockAuthResult {
        let result = await biometricCheck(reason: "解鎖存股獸")
        if result == .success { unlocked() }
        return result
    }

    /// Face ID in place of the passcode (also during a block); a success starts the back-off over.
    func biometricCheck(reason: String) async -> LockAuthResult {
        guard faceIDOn else { return .cancelled }
        let result = await authenticate { await self.authenticator.biometrics(reason: reason) }
        if result == .success {
            backoff.recordRight()
            saveBackoff()
        }
        return result
    }

    /// 忘記密碼: the phone's owner, by Face ID or the phone's passcode.
    func verifyOwner() async -> LockAuthResult {
        await authenticate { await self.authenticator.owner(reason: "確認你是這支 iPhone 的主人，就能設定新的 App 密碼") }
    }

    private func authenticate(_ body: () async -> LockAuthResult) async -> LockAuthResult {
        authenticating = true
        defer { authenticating = false }
        return await body()
    }

    private func unlocked() {
        backoff.recordRight()
        saveBackoff()
        withAnimation(.easeOut(duration: 0.25)) {
            locked = false
            lobbyReleased = true
        }
    }

    private func storedPattern() -> PasscodeHash? {
        if let cachedPattern { return cachedPattern }
        guard case .found(let hash) = patternVault.read() else { return nil }
        cachedPattern = hash
        return hash
    }

    private func storedHash() -> PasscodeHash? {
        if let cachedHash { return cachedHash }
        guard case .found(let hash) = vault.read() else { return nil }
        cachedHash = hash
        return hash
    }

    private func saveBackoff() {
        defaults.set(try? JSONEncoder().encode(backoff), forKey: Self.backoffKey)
    }

    // MARK: Settings

    func turnOn(passcode: String) throws {
        try store(passcode)
        backoff = PasscodeBackoff()
        saveBackoff()
        setFlags(on: true, faceID: false)
    }

    func change(to passcode: String) throws { try store(passcode) }

    /// After 忘記密碼: the new passcode, and the app opens. The records stay as they are. A 圖案密碼 goes off with
    /// it (someone who forgot the passcode may well have forgotten the pattern too); it can be set again in 快速登入.
    func reset(to passcode: String) throws {
        try store(passcode)
        setFlags(on: true, faceID: faceIDOn)
        turnOffPattern()
        unlocked()
    }

    func turnOff() {
        try? vault.remove()
        cachedHash = nil
        turnOffPattern()
        backoff = PasscodeBackoff()
        saveBackoff()
        setFlags(on: false, faceID: false)
    }

    /// 用 Face ID 解鎖. Turning it on asks for Face ID once, which is also when iOS asks to allow it. A message when
    /// it could not be turned on.
    func setFaceID(_ on: Bool) async -> String? {
        guard on else { setFlags(on: isOn, faceID: false); return nil }
        guard isOn else { return nil }
        let result = await authenticate { await self.authenticator.biometrics(reason: "開啟後，就能用 \(self.biometry.name) 解鎖存股獸") }
        biometry = authenticator.biometry
        switch result {
        case .success: setFlags(on: true, faceID: true); return nil
        case .cancelled: return nil
        case .failed(let message): return message
        }
    }

    /// 快速登入 › 圖案密碼: a new pattern (drawn twice in the sheet), only while the lock is on: the passcode stays
    /// the way in when the pattern is forgotten.
    func setPattern(_ dots: [Int]) throws {
        guard isOn, LockPattern.isValid(dots) else { throw StoreError.keychain(errSecParam) }
        let hash = PasscodeHash.make(LockPattern.code(dots))
        try patternVault.save(hash)
        cachedPattern = hash
        setPatternFlag(true)
    }

    func turnOffPattern() {
        try? patternVault.remove()
        cachedPattern = nil
        setPatternFlag(false)
    }

    private func store(_ passcode: String) throws {
        guard Passcode.isValid(passcode) else { throw StoreError.keychain(errSecParam) }
        let hash = PasscodeHash.make(passcode)
        try vault.save(hash)
        cachedHash = hash
    }
}
