import Combine
import CryptoKit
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

    /// `prefilled`: the account already has this copy in the cloud (version 1), as if another phone had synced it.
    init(prefilled: SyncPayload? = nil) {
        if let prefilled, let bytes = try? prefilled.encoded() { copy = (1, bytes, Date()) }
    }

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

/// What the first sign-in asks (§3): when the phone and the cloud both have records, and always when the records on this
/// phone are another account's (`otherAccount`: it signed out keeping them, or its sign-in ran out): they are never put
/// into this account, nor replaced, without asking. `cloud` is nil when this account has no copy yet.
struct FirstSyncQuestion {
    let phone: SyncPayload
    let cloud: CloudCopy?
    var otherAccount = false
}

enum FirstSyncStart {
    /// Done without asking (one side was empty).
    case done
    /// Both sides have records, or the phone's are another account's: the person chooses.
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
    /// The payload as last sent or written back (the SHA-256 of its sorted-keys JSON): a change is anything that differs
    /// from it. Kept in `Saved` too, so a change made before the first sync of a launch is still seen as one.
    private var baseline: String?
    private var debounce: Task<Void, Never>?
    private var running = false
    private var runAgain = false
    /// The cloud's copy is being written into the records: the saves that causes are not changes of the person's.
    private var applying = false
    private var lastCheck: Date?

    /// Where this phone stands, for the account it was last synced with.
    private struct Saved: Codable {
        var user: String
        var state: SyncState
        var lastSynced: Date?
        /// The ids of the holdings, dividends and trades in the copy last synced: one the records no longer have was
        /// deleted on this phone (`SyncMerge.deletions`). Nil until the first sync with a version that keeps them.
        var known: Set<UUID>? = nil
        /// That copy's deletions, sent again with this phone's next copy.
        var deleted: [SyncDeletion]? = nil
        /// The fingerprint of the copy last synced (`baseline`). Nil from a version that did not keep it.
        var baseline: String? = nil

        /// `payload` is now the copy this phone and the cloud share.
        mutating func remember(_ payload: SyncPayload) {
            known = SyncMerge.recordIDs(payload.records)
            deleted = payload.deleted
        }
    }
    static let savedKey = "cloudSync.saved"
    /// Where this phone stood with the account that signed out last, kept for that account signing in again.
    static let partedKey = "cloudSync.parted"
    private var saved: Saved?
    private var parted: Saved? { defaults.data(forKey: Self.partedKey).flatMap { try? JSONDecoder().decode(Saved.self, from: $0) } }

    /// `--cloud-has-data` (with `--ui-testing`): the in-memory cloud starts with another phone's copy (one 006208
    /// holding), so signing in on a phone with records of its own asks the first-sync question (LOGIN-TESTS).
    nonisolated static func uiTestCloud(arguments: [String] = ProcessInfo.processInfo.arguments) -> SyncPayload? {
        guard arguments.contains("--ui-testing"), arguments.contains("--cloud-has-data") else { return nil }
        var records = Portfolio()
        records.holdings = [Holding(symbol: "006208", name: "富邦台50", shares: 100, unitCost: 100, broker: "", strategy: .saving)]
        return SyncPayload.make(records: records, alerts: [], settings: [:])
    }

    init(backend: SyncBackend? = nil, defaults: UserDefaults = .standard) {
        self.backend = backend ?? (AccountStore.simulatedLaunch() ? MemorySyncBackend(prefilled: CloudSync.uiTestCloud()) : SupabaseSyncBackend())
        self.defaults = defaults
        // A simulated launch starts with an empty in-memory cloud: a state saved by an earlier test run would read as
        // "deleted on another phone" and sign the app out.
        if backend == nil, AccountStore.simulatedLaunch() {
            defaults.removeObject(forKey: Self.savedKey)
            defaults.removeObject(forKey: Self.partedKey)
        }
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
        var next = next
        if let baseline { next?.baseline = baseline }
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
        // The offline status promises 「連上網路後會自動同步」: the moment the phone is back online, it does
        // (SYNC-ONLINE-RETRY).
        Connectivity.shared.$offline.removeDuplicates().dropFirst().filter { !$0 }
            .receive(on: DispatchQueue.main).sink { [weak self] _ in self?.cameOnline() }.store(in: &observers)
    }

    /// The network is back: changes that waited on the phone are sent, and after a round that could not reach the
    /// cloud it is asked again for another phone's changes.
    func cameOnline() {
        guard account.phase == .ready, Self.retriesOnline(status: status, pending: pending) else { return }
        let check: Bool
        if case .waiting = status { check = true } else { check = false }
        Task { await sync(check: check) }
    }

    /// Whether coming back online starts a sync: something waits (changes not sent yet, or a round that stopped short).
    nonisolated static func retriesOnline(status: Status, pending: Bool) -> Bool {
        if case .waiting = status { return true }
        return pending
    }

    private func changed() {
        guard !applying, account.phase == .ready else { return }
        debounce?.cancel()
        debounce = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            await self?.sync()
        }
    }

    /// The payload this phone would send now, with the caches out.
    private func localPayload(_ store: PortfolioStore) -> SyncPayload {
        SyncPayload.make(records: store.data, alerts: store.alerts, settings: SyncSettings.read(from: defaults))
    }

    /// The deletions are left out: they are not a change of this phone's records, only a record of earlier ones.
    private static func canonical(_ payload: SyncPayload) -> Data {
        var payload = payload
        payload.deleted = nil
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return (try? encoder.encode(payload)) ?? Data()
    }

    /// What `baseline` keeps: the SHA-256 of the canonical JSON, small enough to save with the sync state.
    private static func fingerprint(_ payload: SyncPayload) -> String {
        SHA256.hash(data: canonical(payload)).map { String(format: "%02x", $0) }.joined()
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
        let bytes = Self.fingerprint(localPayload(store))
        // After a relaunch the copy last synced is the saved one: a change made since, before this first sync, is
        // still sent (and merged with another phone's), never downloaded over.
        if baseline == nil { baseline = saved.baseline ?? bytes }
        if bytes != baseline, !saved.state.pending {
            saved.state.pending = true
            persist(saved)
        }
        guard check || saved.state.pending else { return }
        if running { runAgain = true; return }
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
        lastCheck = Date()
        if runAgain { runAgain = false; await sync() }
    }

    /// Back in front: the cloud is asked at most every 30 seconds.
    func returned() async {
        if let lastCheck, Date().timeIntervalSince(lastCheck) < 30 { return }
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
            guard let store, readable(store), current != nil else { return }
            let cloud = try await authorized { try await self.backend.fetch(token: $0) }
            // Read again once the cloud has answered: on a slow network the person may have saved a change meanwhile.
            guard readable(store), var saved = current else { return }
            // The copy this phone knew is gone: the account was deleted on another phone. This phone signs out and
            // keeps its records; nothing is uploaded to bring the deleted copy back.
            if cloud == nil, saved.state.version > 0 {
                account.deletedElsewhere()
                return
            }
            // A cloud copy older than the one this phone knew was started again elsewhere: never downloaded over
            // this phone's records, always merged.
            if let cloud, cloud.version < saved.state.version {
                saved.state = SyncState(version: 0, pending: true)
                persist(saved)
            }
            var local = localPayload(store)
            // A change not sent yet (saved while the cloud's copy was on its way, still in its 2-second wait) makes this
            // a merge: the cloud's copy is never written over it.
            // Saved at once, as `sync` does: if this round's upload loses to another phone, the next round must still
            // merge rather than download over the change.
            if let baseline, Self.fingerprint(local) != baseline, !saved.state.pending {
                saved.state.pending = true
                persist(saved)
            }
            local.deleted = SyncMerge.deletions(kept: saved.deleted, known: saved.known, records: local.records, now: Date())
            switch saved.state.step(cloudVersion: cloud?.version) {
            case .none:
                saved.lastSynced = Date()
                saved.remember(local)
                persist(saved)
                return
            case .download:
                guard let cloud else { return }
                try write(cloud.payload, into: store)
                saved.state = SyncState(version: cloud.version, pending: false)
                saved.lastSynced = Date()
                saved.remember(cloud.payload)
                persist(saved)
                return
            case .upload:
                if try await upload(local, base: cloud?.version ?? 0, saved: &saved) { return }
            case .mergeThenUpload:
                guard let cloud else { return }
                // The cloud's copy is newer than the one this phone last saw, so its deletion list is the one carried
                // forward; from this phone only what it deleted since then. Re-sending this phone's older list would
                // delete again a record another phone has brought back (restored from a backup, same id) meanwhile.
                var phone = local
                phone.deleted = SyncMerge.deletions(kept: nil, known: saved.known, records: local.records, now: Date())
                // Added or brought back here since the last sync: kept even if the cloud lists it as deleted.
                let revived = saved.known.map { SyncMerge.recordIDs(local.records).subtracting($0) } ?? []
                let merged = SyncMerge.merge(phone: phone, cloud: cloud.payload, kept: revived)
                try write(merged, into: store)
                if try await upload(merged, base: cloud.version, saved: &saved) { return }
            }
        }
        throw SyncTransportError.server("另一支手機正在同步")
    }

    /// True when the cloud took it; false when another phone wrote first (the caller goes round again).
    private func upload(_ payload: SyncPayload, base: Int, saved: inout Saved) async throws -> Bool {
        let answer = try await authorized { try await self.backend.save(token: $0, base: base, payload: payload, device: Self.device) }
        guard answer.saved else { return false }
        saved.state = SyncState(version: answer.version, pending: false)
        saved.lastSynced = Date()
        saved.remember(payload)
        baseline = Self.fingerprint(payload)
        persist(saved)
        return true
    }

    /// A call with the access token, refreshed and tried once more when the server refuses it.
    private func authorized<T>(_ call: (String) async throws -> T) async throws -> T {
        let token = try await account.accessToken()
        do {
            return try await call(token)
        } catch SyncTransportError.unauthorized {
            return try await call(account.accessToken(refresh: true))
        }
    }

    /// The model of the phone, never its name (which is often the owner's).
    private static var device: String { "\(UIDevice.current.model) · iOS \(UIDevice.current.systemVersion)" }

    // MARK: Writing a copy into this phone

    /// The records, the alerts and the settings become the payload's; the caches already on this phone (quotes, price
    /// histories, the holdings history) stay.
    private func write(_ payload: SyncPayload, into store: PortfolioStore) throws {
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
        baseline = Self.fingerprint(localPayload(store))
        // 配息提醒 and 除息提醒 may have come on with the other phone's settings: their reminders are made on this
        // phone too (GOAL-PERSIST). Nothing is scheduled while a switch is off.
        let dividends = store.data.dividends
        Task { await DividendReminders.syncIfEnabled(dividends) }
        let official = store.official, records = store.data
        Task { await ExDividendReminders.syncIfEnabled(official: official, portfolio: records) }
    }

    // MARK: First sign-in

    /// Right after signing in, on a phone that has not synced with this account (§3 第一次登入).
    func beginFirstSync() async throws -> FirstSyncStart {
        guard let store else { return .skipped }
        guard readable(store) else { return .skipped }
        // The account that signed out here and kept its records signs in again (owner 2026-12-17: not asked every
        // time): this phone carries on from where it stood at 登出, as if it had only been offline. The usual sync then
        // takes the cloud's newer copy, sends what changed here meanwhile, or puts both together keeping what was
        // deleted deleted; a stale phone's copy never wins over what another device changed meanwhile.
        if account.isReturning, var kept = parted, kept.user == account.session?.userID {
            // Kept by a version without the fingerprint: anything here may be new, so it is put together, never replaced.
            if kept.baseline == nil { kept.state.pending = true }
            baseline = kept.baseline
            persist(kept)
            defaults.removeObject(forKey: Self.partedKey)
            account.firstSyncDone()
            await sync(check: true)
            return .done
        }
        let cloud = try await authorized { try await self.backend.fetch(token: $0) }
        let phone = localPayload(store)
        // The records here are another account's (the one this phone last synced with: it signed out keeping them, or
        // its sign-in ran out): never put into this account, nor replaced, without asking, whatever the cloud holds.
        let owner = saved?.user ?? parted?.user
        let otherAccount = phone.hasContent && owner != nil && owner != account.session?.userID
        if !otherAccount, let choice = SyncMerge.automaticChoice(phone: phone, cloud: cloud?.payload) {
            try await finishFirstSync(choice, cloud: cloud)
            return .done
        }
        return .ask(FirstSyncQuestion(phone: phone, cloud: cloud, otherAccount: otherAccount))
    }

    /// Carries out the first sign-in's answer. What is replaced is saved first in the recovery folder (§3).
    func finishFirstSync(_ choice: FirstSyncChoice, cloud: CloudCopy?) async throws {
        guard let store, readable(store), let user = account.session?.userID else { return }
        let phone = localPayload(store)
        if choice != .keepPhone, phone.hasContent { try store.saveRecoveryCopy(phone.records, label: "cloud-sync") }
        if choice == .keepPhone, let cloud, cloud.payload.hasContent { try store.saveRecoveryCopy(cloud.payload.records, label: "cloud-copy") }
        let result: SyncPayload
        switch choice {
        case .keepPhone:
            result = phone
        case .fresh:
            // 從空白開始: nothing of the other account's stays (its records, alerts and settings), then this account's
            // own copy is written in; without one, the emptied phone is what goes up.
            try clearForFreshStart(store)
            if let cloud {
                try write(cloud.payload, into: store)
                result = cloud.payload
            } else {
                result = localPayload(store)
            }
        case .merge, .keepCloud:
            result = SyncMerge.resolve(choice, phone: phone, cloud: cloud?.payload)
            try write(result, into: store)
        }
        var next = Saved(user: user, state: SyncState(), lastSynced: nil)
        if choice == .keepCloud || choice == .fresh, let cloud {
            next.state = SyncState(version: cloud.version, pending: false)
            next.lastSynced = Date()
            next.remember(cloud.payload)
            baseline = Self.fingerprint(localPayload(store))
            persist(next)
        } else {
            guard try await upload(result, base: cloud?.version ?? 0, saved: &next) else {
                throw SyncTransportError.server("另一支手機剛剛同步過，請再試一次")
            }
        }
        status = .synced
        account.firstSyncDone()
    }

    /// 從空白開始: the records, the alerts and the synced settings emptied (onboarding stays done), as
    /// `AccountStore.clear` empties them at 登出; the skin and the sound back to their defaults with them.
    private func clearForFreshStart(_ store: PortfolioStore) throws {
        applying = true
        defer { applying = false }
        try store.clearAll()
        for setting in SyncSettings.all where setting.key != Onboarding.doneKey { defaults.removeObject(forKey: setting.key) }
        SkinStore.shared.select("")
        SkinStore.shared.soundOn = true
        baseline = Self.fingerprint(localPayload(store))
    }

    // MARK: Leaving

    /// 登出: this phone stops syncing. Where it stood is put aside (`partedKey`): the same account signing in again
    /// carries on from it (`beginFirstSync`); any other account starts afresh.
    func forget() {
        debounce?.cancel()
        debounce = nil
        // Leaving from the first-sync question (nothing synced yet) keeps what was put aside before, as
        // `AccountStore.signOut` keeps the returning account.
        if var last = saved {
            if let baseline { last.baseline = baseline }
            if let bytes = try? JSONEncoder().encode(last) { defaults.set(bytes, forKey: Self.partedKey) }
        }
        baseline = nil
        persist(nil)
        status = .idle
    }

    /// 刪除帳號: the cloud copy (and Apple's authorisation) removed.
    func deleteCloud(appleCode: String?) async throws {
        try await authorized { try await self.backend.deleteAccount(token: $0, appleCode: appleCode) }
    }
}
