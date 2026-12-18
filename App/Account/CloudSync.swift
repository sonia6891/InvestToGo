import Combine
import Foundation
import UIKit

// 雲端同步 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §3–§6): one copy per account in
// Supabase (`etftogo.user_data`), reached only through the three functions in
// Backend/supabase/20261204_etftogo_cloud_sync.sql. What goes in it, how the first sign-in and two phones are put
// together and which step comes next are PocketCore's (`SyncPayload`, `SyncMerge`, `SyncState`); this file moves the
// copy and writes it back into the records, the alerts and the settings.

/// The cloud's copy of the account's data.
struct CloudCopy {
    let version: Int
    let payload: SyncPayload
    let updatedAt: Date?
}

enum SyncTransportError: Error, LocalizedError {
    /// The access token was refused: refreshed once and tried again.
    case unauthorized
    case offline
    case server(String)

    var errorDescription: String? {
        switch self {
        case .unauthorized: return "登入已過期，請重新登入。"
        case .offline: return "沒有網路，資料先存在手機，連上網路後會自動同步。"
        case .server(let text): return "雲端暫時無法使用（\(text)），資料先存在手機，稍後會自動再試。"
        }
    }
}

protocol SyncBackend: AnyObject {
    /// The account's copy, or nil when it has none.
    func fetch(token: String) async throws -> CloudCopy?
    /// Saves `payload` if the cloud is still at `base` (0: no copy yet); otherwise `saved` is false with the cloud's version.
    func save(token: String, base: Int, payload: SyncPayload, device: String) async throws -> (saved: Bool, version: Int)
    /// 刪除帳號: the cloud copy deleted, and Sign in with Apple revoked when `appleCode` is given.
    func deleteAccount(token: String, appleCode: String?) async throws
}

/// The project's REST endpoints, called with the account's own access token.
final class SupabaseSyncBackend: SyncBackend {
    private let session = URLSession(configuration: .ephemeral)

    func fetch(token: String) async throws -> CloudCopy? {
        let bytes = try await post("rest/v1/rpc/etftogo_sync_get", body: [:], token: token)
        guard let rows = try? JSONSerialization.jsonObject(with: bytes) as? [[String: Any]] else { throw SyncError.unreadable }
        guard let row = rows.first else { return nil }
        guard let version = (row["version"] as? NSNumber)?.intValue, let object = row["payload"],
              JSONSerialization.isValidJSONObject(object) else { throw SyncError.unreadable }
        let payload = try SyncPayload.decode(JSONSerialization.data(withJSONObject: object))
        return CloudCopy(version: version, payload: payload, updatedAt: (row["updated_at"] as? String).flatMap(Self.date))
    }

    func save(token: String, base: Int, payload: SyncPayload, device: String) async throws -> (saved: Bool, version: Int) {
        let object = try JSONSerialization.jsonObject(with: payload.encoded())
        let bytes = try await post("rest/v1/rpc/etftogo_sync_put",
                                   body: ["base_version": base, "new_payload": object, "new_schema": payload.schema, "device_name": device],
                                   token: token)
        guard let rows = try? JSONSerialization.jsonObject(with: bytes) as? [[String: Any]], let row = rows.first,
              let saved = row["saved"] as? Bool, let version = (row["version"] as? NSNumber)?.intValue else {
            throw SyncTransportError.server("回應無法讀取")
        }
        return (saved, version)
    }

    func deleteAccount(token: String, appleCode: String?) async throws {
        var body: [String: Any] = [:]
        if let appleCode { body["apple_code"] = appleCode }
        _ = try await post("functions/v1/etftogo-delete-account", body: body, token: token)
    }

    private func post(_ path: String, body: [String: Any], token: String) async throws -> Data {
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent(path), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let bytes: Data
        let response: URLResponse
        do { (bytes, response) = try await session.data(for: request) } catch { throw SyncTransportError.offline }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if status == 401 { throw SyncTransportError.unauthorized }
        guard (200..<300).contains(status) else {
            let object = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any]
            let said = (object?["message"] as? String) ?? (object?["error"] as? String)
            throw SyncTransportError.server(said ?? "錯誤 \(status)")
        }
        return bytes
    }

    private static func date(_ text: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: text) { return date }
        formatter.formatOptions = [.withInternetDateTime]
        // Postgres gives microseconds; without the fraction the time is still right to the second.
        return formatter.date(from: text.replacingOccurrences(of: #"\.\d+"#, with: "", options: .regularExpression))
    }
}

/// UI tests: a cloud in memory, for the life of the process.
final class MemorySyncBackend: SyncBackend {
    private var copy: (version: Int, bytes: Data, at: Date)?

    func fetch(token: String) async throws -> CloudCopy? {
        guard let copy else { return nil }
        return CloudCopy(version: copy.version, payload: try SyncPayload.decode(copy.bytes), updatedAt: copy.at)
    }

    func save(token: String, base: Int, payload: SyncPayload, device: String) async throws -> (saved: Bool, version: Int) {
        let current = copy?.version
        if let current, current != base { return (false, current) }
        let next = (current ?? 0) + 1
        let bytes = try payload.encoded()
        copy = (next, bytes, Date())
        return (true, next)
    }

    func deleteAccount(token: String, appleCode: String?) async throws { copy = nil }
}

/// What the first sign-in asks when the phone and the cloud both have records (§3).
struct FirstSyncQuestion {
    let phone: SyncPayload
    let cloud: CloudCopy
}

enum FirstSyncStart {
    /// Done without asking (one side was empty).
    case done
    /// Both sides have records: the person chooses.
    case ask(FirstSyncQuestion)
    /// The records on this phone could not be read (a damaged file): nothing is synced, so nothing is lost.
    case skipped
}

@MainActor final class CloudSync: ObservableObject {
    static let shared = CloudSync()

    enum Status: Equatable {
        case idle, syncing, synced
        /// Changes wait on the phone (offline, or the cloud did not answer), with what happened.
        case waiting(String)
        case failed(String)
    }

    @Published private(set) var status: Status = .idle
    @Published private(set) var lastSynced: Date?
    /// Changes on this phone the cloud does not have yet.
    @Published private(set) var pending = false

    let backend: SyncBackend
    private weak var store: PortfolioStore?
    private let defaults: UserDefaults
    private var observers: Set<AnyCancellable> = []
    /// The payload as last sent or written back, sorted-keys JSON: a change is anything that differs from it.
    private var baseline: Data?
    private var debounce: Task<Void, Never>?
    private var sessionGeneration = UUID()
    private var running = false
    private var runAgain = false
    /// The cloud's copy is being written into the records: the saves that causes are not changes of the person's.
    private var applying = false
    private var lastCheck: Date?

    /// Where this phone stands, for the account it was last synced with.
    private struct Saved: Codable {
        var user: String
        var ancestor: SyncAncestor? = nil
        var state: SyncState
        var lastSynced: Date?
    }
    static let savedKey = "cloudSync.saved"
    private var saved: Saved?

    init(backend: SyncBackend? = nil, defaults: UserDefaults = .standard) {
        self.backend = backend ?? (AccountStore.simulatedLaunch() ? MemorySyncBackend() : SupabaseSyncBackend())
        self.defaults = defaults
        // A simulated launch starts with an empty in-memory cloud: a state saved by an earlier test run would read as
        // "deleted on another phone" and sign the app out.
        if backend == nil, AccountStore.simulatedLaunch() { defaults.removeObject(forKey: Self.savedKey) }
        saved = defaults.data(forKey: Self.savedKey).flatMap { try? JSONDecoder().decode(Saved.self, from: $0) }
        lastSynced = saved?.lastSynced
        pending = saved?.state.pending ?? false
    }

    private var account: AccountStore { AccountStore.shared }

    /// The state saved for the signed-in account; nil before its first sync on this phone.
    private var current: Saved? {
        guard let saved, saved.user == account.session?.userID else { return nil }
        return saved
    }

    private func persist(_ next: Saved?) {
        saved = next
        if let next, let bytes = try? JSONEncoder().encode(next) { defaults.set(bytes, forKey: Self.savedKey) } else { defaults.removeObject(forKey: Self.savedKey) }
        lastSynced = next?.lastSynced
        pending = next?.state.pending ?? false
    }

    // MARK: Following the phone's changes

    /// Called once at launch: every save of the records, of the alerts and of a setting starts the 2-second wait.
    func attach(_ store: PortfolioStore) {
        self.store = store
        observers.removeAll()
        store.$data.dropFirst().receive(on: DispatchQueue.main).sink { [weak self] _ in self?.changed() }.store(in: &observers)
        store.$alerts.dropFirst().receive(on: DispatchQueue.main).sink { [weak self] _ in self?.changed() }.store(in: &observers)
        NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification)
            .receive(on: DispatchQueue.main).sink { [weak self] _ in self?.changed() }.store(in: &observers)
    }

    private func changed() {
        guard !applying, account.phase == .ready else { return }
        debounce?.cancel()
        debounce = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            // Only cancel the delay. Its own defaults writes must not cancel a network exchange.
            self?.debounce = nil
            await self?.sync()
        }
    }

    /// The payload this phone would send now, with the caches out.
    private func localPayload(_ store: PortfolioStore) -> SyncPayload {
        SyncPayload.make(records: store.data, alerts: store.alerts, settings: SyncSettings.read(from: defaults))
    }

    private static func canonical(_ payload: SyncPayload) -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return (try? encoder.encode(payload)) ?? Data()
    }

    /// Nothing is read, sent or written while the records cannot be trusted: a locked phone (they read as empty) or a
    /// damaged file. Sending them would put an empty copy over the cloud's.
    private func readable(_ store: PortfolioStore) -> Bool {
        !store.recordsLocked && !store.readFailed && !store.alertsUnknown
    }

    // MARK: Syncing

    /// Sends what changed. `check` (back in front, 立即同步) also asks the cloud for another phone's changes;
    /// otherwise the network is used only when there is something to send.
    func sync(check: Bool = false) async {
        guard let store, account.phase == .ready, var saved = current, readable(store) else { return }
        let local = localPayload(store)
        let bytes = Self.canonical(local)
        let changedOnDisk = baseline == nil && (saved.ancestor.map { $0 != SyncAncestor(local) } ?? false)
        if baseline == nil { baseline = bytes }
        if (changedOnDisk || bytes != baseline), !saved.state.pending {
            saved.state.pending = true
            persist(saved)
        }
        guard check || saved.state.pending else { return }
        if running { runAgain = true; return }
        let generation = sessionGeneration
        running = true
        status = .syncing
        do {
            try await exchange()
            status = .synced
        } catch let error as AuthError {
            status = error == .expired ? .idle : .waiting(error.localizedDescription)
        } catch let error as SyncTransportError {
            status = .waiting(error.localizedDescription)
        } catch {
            status = .failed(error.localizedDescription)
        }
        running = false
        if generation == sessionGeneration { lastCheck = Date() } else { status = .idle }
        if runAgain { runAgain = false; await sync() }
    }

    /// Back in front: the cloud is asked at most every 30 seconds.
    func returned() async {
        if !pending, let lastCheck, Date().timeIntervalSince(lastCheck) < 30 { return }
        await sync(check: true)
    }

    /// Going to the background: a change still in its 2-second wait is sent now, with the time iOS gives.
    func leaving() {
        guard debounce != nil || pending, account.phase == .ready else { return }
        debounce?.cancel()
        debounce = nil
        endBackgroundTask()
        // iOS calls the expiry handler on the main thread.
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "cloud-sync") { [weak self] in
            MainActor.assumeIsolated { self?.endBackgroundTask() }
        }
        Task {
            await sync()
            endBackgroundTask()
        }
    }
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private func endBackgroundTask() {
        guard backgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }

    /// One round with the cloud: download, upload or merge, as `SyncState` says; tried again when another phone wrote
    /// in between.
    private func exchange() async throws {
        for _ in 0..<3 {
            guard let store, readable(store), var saved = current else { return }
            let generation = sessionGeneration
            let cloud = try await authorized { try await self.backend.fetch(token: $0) }
            guard generation == sessionGeneration, current?.user == saved.user,
                  account.phase == .ready, readable(store) else { throw CancellationError() }
            // A local edit can happen while fetch is suspended, before the debounce fires.
            if current?.state.pending == true || Self.canonical(localPayload(store)) != baseline {
                saved.state.pending = true
                persist(saved)
            }
            // The copy this phone knew is gone: the account was deleted on another phone. This phone signs out and
            // keeps its records; nothing is uploaded to bring the deleted copy back.
            if cloud == nil, saved.state.version > 0 {
                account.deletedElsewhere()
                return
            }
            // A cloud copy older than the one this phone knew was started again elsewhere: never downloaded over
            // this phone's records, always merged.
            if let cloud, cloud.version < saved.state.version {
                saved.ancestor = nil
                saved.state = SyncState(version: 0, pending: true)
            }
            let local = localPayload(store)
            switch saved.state.step(cloudVersion: cloud?.version) {
            case .none:
                if saved.ancestor == nil, let cloud { saved.ancestor = SyncAncestor(cloud.payload) }
                saved.lastSynced = Date()
                persist(saved)
                return
            case .download:
                guard let cloud else { return }
                try write(cloud.payload, into: store)
                saved.ancestor = SyncAncestor(cloud.payload)
                saved.state = SyncState(version: cloud.version, pending: false)
                saved.lastSynced = Date()
                persist(saved)
                return
            case .upload:
                if try await upload(local, base: cloud?.version ?? 0, saved: &saved) { return }
            case .mergeThenUpload:
                guard let cloud else { return }
                let merged = SyncMerge.merge(phone: local, cloud: cloud.payload, ancestor: saved.ancestor)
                try write(merged, into: store)
                if try await upload(merged, base: cloud.version, saved: &saved) { return }
            }
        }
        throw SyncTransportError.server("另一支手機正在同步")
    }

    /// True when the cloud took it; false when another phone wrote first (the caller goes round again).
    private func upload(_ payload: SyncPayload, base: Int, saved: inout Saved) async throws -> Bool {
        let generation = sessionGeneration
        let sentUser = saved.user
        guard let store, readable(store), account.session?.userID == sentUser else { throw CancellationError() }
        let before = Self.canonical(localPayload(store))
        let answer = try await authorized { try await self.backend.save(token: $0, base: base, payload: payload, device: Self.device) }
        guard generation == sessionGeneration, account.session?.userID == sentUser, readable(store) else { throw CancellationError() }
        guard answer.saved else { return false }
        let changedDuringSave = Self.canonical(localPayload(store)) != before
        saved.ancestor = SyncAncestor(payload)
        saved.state = SyncState(version: answer.version, pending: changedDuringSave)
        if changedDuringSave { changed() }
        saved.lastSynced = Date()
        persist(saved)
        baseline = Self.canonical(payload)
        return true
    }

    /// A call with the access token, refreshed and tried once more when the server refuses it.
    private func authorized<T>(_ call: (String) async throws -> T) async throws -> T {
        let generation = sessionGeneration
        guard let user = account.session?.userID else { throw AuthError.expired }
        func checkSession() throws {
            guard generation == sessionGeneration, user == account.session?.userID else { throw CancellationError() }
        }
        let token = try await account.accessToken()
        try checkSession()
        do {
            let result = try await call(token)
            try checkSession()
            return result
        } catch SyncTransportError.unauthorized {
            try checkSession()
            let renewed = try await account.accessToken(refresh: true)
            try checkSession()
            let result = try await call(renewed)
            try checkSession()
            return result
        }
    }

    /// The model of the phone, never its name (which is often the owner's).
    private static var device: String { "\(UIDevice.current.model) · iOS \(UIDevice.current.systemVersion)" }

    // MARK: Writing a copy into this phone

    /// The records, the alerts and the settings become the payload's; the caches already on this phone (quotes, price
    /// histories, the holdings history) stay.
    private func write(_ payload: SyncPayload, into store: PortfolioStore) throws {
        // A union can exceed backup limits even when each input passed validation.
        // Validate before overwriting either the local records or the alert file.
        _ = try SyncPayload.decode(payload.encoded())
        applying = true
        defer { applying = false }
        var next = payload.records
        next.quotes = store.data.quotes
        next.histories = store.data.histories
        next.componentHistory = store.data.componentHistory
        let alerts = next.alerts ?? []
        next.alerts = nil
        try store.commit(next)
        if alerts != store.alerts { try store.saveAlerts(alerts) }
        SyncSettings.write(payload.settings, to: defaults)
        // The worn skin and the sound are held by SkinStore, not read from the settings on every screen.
        let skins = SkinStore.shared
        let skinID = defaults.string(forKey: SkinStore.skinKey) ?? ""
        if skins.skin.id != Skins.named(skinID).id { skins.select(skinID) }
        if let sound = defaults.object(forKey: SkinStore.soundKey) as? Bool, sound != skins.soundOn { skins.soundOn = sound }
        // The lobby shows the numbers as they now are, without replaying them (as after a backup import).
        LobbyShownStore().reset()
        baseline = Self.canonical(localPayload(store))
    }

    // MARK: First sign-in

    /// Right after signing in, on a phone that has not synced with this account (§3 第一次登入).
    func beginFirstSync() async throws -> FirstSyncStart {
        guard let store else { return .skipped }
        guard readable(store) else { return .skipped }
        let cloud = try await authorized { try await self.backend.fetch(token: $0) }
        let phone = localPayload(store)
        if let choice = SyncMerge.automaticChoice(phone: phone, cloud: cloud?.payload) {
            try await finishFirstSync(choice, cloud: cloud)
            return .done
        }
        guard let cloud else { return .skipped }
        return .ask(FirstSyncQuestion(phone: phone, cloud: cloud))
    }

    /// Carries out the first sign-in's answer. What is replaced is saved first in the recovery folder (§3).
    func finishFirstSync(_ choice: FirstSyncChoice, cloud: CloudCopy?) async throws {
        guard let store, readable(store), let user = account.session?.userID else { return }
        let phone = localPayload(store)
        let result = SyncMerge.resolve(choice, phone: phone, cloud: cloud?.payload)
        if choice != .keepPhone, phone.hasContent { try store.saveRecoveryCopy(phone.records, label: "cloud-sync") }
        if choice == .keepPhone, let cloud, cloud.payload.hasContent { try store.saveRecoveryCopy(cloud.payload.records, label: "cloud-copy") }
        if choice != .keepPhone { try write(result, into: store) }
        var next = Saved(user: user, state: SyncState(), lastSynced: nil)
        if choice == .keepCloud, let cloud {
            next.ancestor = SyncAncestor(cloud.payload)
            next.state = SyncState(version: cloud.version, pending: false)
            next.lastSynced = Date()
            persist(next)
            baseline = Self.canonical(localPayload(store))
        } else {
            guard try await upload(result, base: cloud?.version ?? 0, saved: &next) else {
                throw SyncTransportError.server("另一支手機剛剛同步過，請再試一次")
            }
        }
        status = .synced
        account.firstSyncDone()
        if pending { changed() }
    }

    // MARK: Leaving

    /// 登出: this phone forgets where it stood with the account (signing in again asks again, nothing lost).
    func forget() {
        sessionGeneration = UUID()
        runAgain = false
        lastCheck = nil
        debounce?.cancel()
        debounce = nil
        baseline = nil
        persist(nil)
        status = .idle
    }

    /// 刪除帳號: the cloud copy (and Apple's authorisation) removed.
    func deleteCloud(appleCode: String?) async throws {
        try await authorized { try await self.backend.deleteAccount(token: $0, appleCode: appleCode) }
    }
}
