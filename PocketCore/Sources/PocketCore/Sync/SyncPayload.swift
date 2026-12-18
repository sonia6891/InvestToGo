import Foundation

// 雲端同步 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §4): what one account keeps in
// the cloud, how it is made from this phone's records and settings, and how two copies are put together.
// Pure: no network, no Keychain, no files. The app reads and writes the records and UserDefaults around it.

/// One setting kept in UserDefaults, with the kind of value the app stores under it.
struct SyncSetting: Equatable {
    enum Kind: Equatable { case bool, int, double, string, data }
    let key: String
    let kind: Kind
}

/// A setting's value as it travels. Typed, so a Bool never comes back as 1 and a Double never as an Int.
enum SettingValue: Codable, Equatable {
    case bool(Bool), int(Int), double(Double), string(String), data(Data)
}

enum SyncSettings {
    /// Every setting that is the viewer's own choice (§4 「設定」). Not here, on purpose: the Fugle key and App 上鎖
    /// (Keychain, this phone only), membership (Apple's own restore), usage statistics and the review prompt's
    /// counters (each phone counts its own), caches that can be fetched again.
    static let all: [SyncSetting] = [
        .init(key: "appearance", kind: .string),
        .init(key: "hideAmounts", kind: .bool),
        .init(key: "readNotices", kind: .string),
        .init(key: "goalMonthlyIncome", kind: .double),
        .init(key: "goalAssumedYield", kind: .double),
        .init(key: "goalCapital", kind: .double),
        .init(key: "backtest.symbols", kind: .string),
        .init(key: "backtest.weights", kind: .string),
        .init(key: "backtest.monthly", kind: .string),
        .init(key: "backtest.years", kind: .int),
        .init(key: "backtest.reinvest", kind: .bool),
        .init(key: "reportShowDividends", kind: .bool),
        .init(key: "reportSeenMonth", kind: .string),
        .init(key: "onboarded", kind: .bool),
        .init(key: "onboarding.monthly", kind: .int),
        .init(key: "onboarding.symbol", kind: .string),
        .init(key: "onboarding.debitDay", kind: .int),
        .init(key: "onboarding.remind", kind: .bool),
        .init(key: "onboarding.remindMinutes", kind: .int),
        .init(key: "onboarding.remindEve", kind: .bool),
        .init(key: "dcaReminder.showAmount", kind: .bool),
        .init(key: "pocket.skin", kind: .string),
        .init(key: "pocket.sound", kind: .bool),
        .init(key: "netMarketValue", kind: .bool),
        .init(key: "brokerFeeRates", kind: .data),
    ]
    /// Never synced, whatever is added to `all` later: a test holds the two lists apart.
    static let neverSynced: Set<String> = [
        "appLock.on", "appLock.faceID", "appLock.backoff",
        "usageStats.on", "usageStats.queue", "usageStats.firstOpenQueued", "usageStats.lastDailyDay",
        "review.asked", "review.days", "review.firstDay", "review.lastDay",
    ]

    /// The settings this store holds, by key; a key never set is left out (the app's own default then applies).
    static func read(from defaults: UserDefaults) -> [String: SettingValue] {
        var found: [String: SettingValue] = [:]
        for setting in all where defaults.object(forKey: setting.key) != nil {
            switch setting.kind {
            case .bool: found[setting.key] = .bool(defaults.bool(forKey: setting.key))
            case .int: found[setting.key] = .int(defaults.integer(forKey: setting.key))
            case .double: found[setting.key] = .double(defaults.double(forKey: setting.key))
            case .string: if let text = defaults.string(forKey: setting.key) { found[setting.key] = .string(text) }
            case .data: if let bytes = defaults.data(forKey: setting.key) { found[setting.key] = .data(bytes) }
            }
        }
        return found
    }

    /// Writes the values for known keys whose kind matches; anything else (a key this build does not know, a value
    /// of the wrong kind) is skipped, so a newer phone's settings can never break an older one.
    static func write(_ values: [String: SettingValue], to defaults: UserDefaults) {
        for setting in all {
            guard let value = values[setting.key] else { continue }
            switch (setting.kind, value) {
            case (.bool, .bool(let v)): defaults.set(v, forKey: setting.key)
            case (.int, .int(let v)): defaults.set(v, forKey: setting.key)
            case (.double, .double(let v)) where v.isFinite: defaults.set(v, forKey: setting.key)
            case (.string, .string(let v)): defaults.set(v, forKey: setting.key)
            case (.data, .data(let v)): defaults.set(v, forKey: setting.key)
            default: continue
            }
        }
    }
}

/// Everything one account keeps in the cloud.
struct SyncPayload: Codable {
    var schema = 1
    /// The records: holdings, trades, dividends, favourites, comparison, combo, quick DCA, game, legacy data, fees,
    /// imported fund holdings, and 到價提醒 in `alerts` (as in a backup). Never quotes, price histories or the
    /// holdings history: caches that are fetched again, and what would make the payload large.
    var records: Portfolio
    var settings: [String: SettingValue]

    /// Over this, nothing is uploaded: the same limit as a backup.
    static let byteLimit = 5_000_000

    /// The payload for these records, alerts and settings, with the caches taken out.
    static func make(records: Portfolio, alerts: [PriceAlert], settings: [String: SettingValue]) -> SyncPayload {
        var kept = records
        kept.quotes = [:]
        kept.histories = nil
        kept.componentHistory = nil
        kept.alerts = alerts.isEmpty ? nil : alerts
        return SyncPayload(records: kept, settings: settings)
    }

    func encoded() throws -> Data {
        let bytes = try JSONEncoder().encode(self)
        guard bytes.count <= Self.byteLimit else { throw SyncError.tooLarge }
        return bytes
    }

    /// A payload from the cloud, checked the way a backup is: anything the records' own checks refuse is refused.
    static func decode(_ bytes: Data) throws -> SyncPayload {
        guard bytes.count <= byteLimit else { throw SyncError.tooLarge }
        let payload: SyncPayload
        do { payload = try JSONDecoder().decode(SyncPayload.self, from: bytes) } catch { throw SyncError.unreadable }
        guard payload.schema == 1 else { throw SyncError.newerSchema }
        do { _ = try Portfolio.decodeBackup(JSONEncoder().encode(payload.records)) } catch { throw SyncError.unreadable }
        return payload
    }

    /// Whether there is anything of the viewer's own in it: the first sign-in asks only when both sides have some.
    var hasContent: Bool {
        !records.holdings.isEmpty || !records.dividends.isEmpty || !(records.trades ?? []).isEmpty
            || !records.favorites.isEmpty || !(records.alerts ?? []).isEmpty || !(records.game?.isFresh ?? true)
    }
}

enum SyncError: Error, Equatable, LocalizedError {
    case tooLarge, unreadable, newerSchema
    var errorDescription: String? {
        switch self {
        case .tooLarge: return "資料超過 5 MB 上限，這次沒有同步；手機上的資料沒有變。"
        case .unreadable: return "雲端的資料無法讀取，這次沒有同步；手機上的資料沒有變。"
        case .newerSchema: return "雲端的資料來自較新版本的 App，請先更新 App 再同步。"
        }
    }
}

/// The three answers to the first sign-in when the phone and the cloud both have records (§3).
enum FirstSyncChoice: Equatable { case merge, keepCloud, keepPhone }

/// Device-local fingerprints of the last acknowledged version. No amounts or names
/// are copied into preferences. Without a common ancestor, never infer deletion.
struct SyncAncestor: Codable, Equatable {
    typealias Digests = [String: Data]
    let holdings, dividends, trades, alerts: Digests
    let favorites: Set<Data>

    static func digest<T: Encodable>(_ item: T) -> Data? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        guard let bytes = try? encoder.encode(item) else { return nil }
        return Data(SHA256Digest.hash(bytes))
    }

    private static func index<T: Identifiable & Encodable>(_ rows: [T]) -> Digests where T.ID == UUID {
        var result: Digests = [:]
        for row in rows { result[row.id.uuidString] = digest(row) }
        return result
    }

    init(_ payload: SyncPayload) {
        let records = payload.records
        holdings = Self.index(records.holdings)
        dividends = Self.index(records.dividends)
        trades = Self.index(records.trades ?? [])
        alerts = Self.index(records.alerts ?? [])
        favorites = Set(records.favorites.compactMap { Self.digest($0) })
    }
}

enum SyncMerge {
    /// What the first sign-in does without asking: nothing to choose when one side is empty.
    static func automaticChoice(phone: SyncPayload, cloud: SyncPayload?) -> FirstSyncChoice? {
        guard let cloud, cloud.hasContent else { return .keepPhone }
        return phone.hasContent ? nil : .keepCloud
    }

    /// The two copies together, as importing a backup puts them together: records matched by their stable ids
    /// (the phone's copy of a record both have wins), lists joined, the phone's settings kept and the cloud's added
    /// where the phone has none. Game progress: the one with more experience (a fresh one never wins over progress).
    /// With a common version, deletion beats an unchanged copy, but an edit beats deletion.
    static func merge(phone: SyncPayload, cloud: SyncPayload, ancestor: SyncAncestor? = nil) -> SyncPayload {
        var next = phone.records
        let other = cloud.records
        next.holdings = joined(phone.records.holdings, other.holdings, base: ancestor?.holdings)
        next.dividends = joined(phone.records.dividends, other.dividends, base: ancestor?.dividends)
        let trades = joined(phone.records.trades ?? [], other.trades ?? [], base: ancestor?.trades)
        next.trades = trades.isEmpty ? nil : trades
        next.favorites.formUnion(other.favorites)
        if let ancestor {
            let oneSide = phone.records.favorites.symmetricDifference(other.favorites)
            for symbol in oneSide {
                if let hash = SyncAncestor.digest(symbol), ancestor.favorites.contains(hash) { next.favorites.remove(symbol) }
            }
        }
        next.comparison = next.comparison ?? other.comparison
        next.combo = next.combo ?? other.combo
        next.quickDCA = next.quickDCA ?? other.quickDCA
        next.legacyPlan = next.legacyPlan ?? other.legacyPlan
        next.legacyPrices = filled(next.legacyPrices, other.legacyPrices)
        next.legacyDividends = filled(next.legacyDividends, other.legacyDividends)
        next.components = filled(next.components, other.components)
        next.fees = filled(next.fees, other.fees)
        // 到價提醒: the phone's first, then the cloud's it does not have, while there is room.
        let alerts = Array(joined(phone.records.alerts ?? [], other.alerts ?? [], base: ancestor?.alerts).prefix(AlertEngine.limit))
        next.alerts = alerts.isEmpty ? nil : alerts
        next.game = game(phone.records.game, other.game)
        let settings = phone.settings.merging(cloud.settings) { mine, _ in mine }
        return SyncPayload(records: next, settings: settings)
    }

    /// The payload the first sign-in leaves on both sides.
    static func resolve(_ choice: FirstSyncChoice, phone: SyncPayload, cloud: SyncPayload?) -> SyncPayload {
        switch choice {
        case .keepPhone: return phone
        case .keepCloud: return cloud ?? phone
        case .merge: return cloud.map { merge(phone: phone, cloud: $0) } ?? phone
        }
    }

    private static func joined<T: Identifiable & Encodable>(_ mine: [T], _ theirs: [T],
            base: SyncAncestor.Digests?) -> [T] where T.ID == UUID {
        var remaining = Dictionary(theirs.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        var result: [T] = []
        for row in mine {
            let other = remaining.removeValue(forKey: row.id)
            if let prior = base?[row.id.uuidString], SyncAncestor.digest(row) == prior {
                if let other { result.append(other) }
            } else {
                result.append(row)
            }
        }
        for row in theirs where remaining.removeValue(forKey: row.id) != nil {
            if let prior = base?[row.id.uuidString], SyncAncestor.digest(row) == prior { continue }
            result.append(row)
        }
        return result
    }
    private static func filled<V>(_ mine: [String: V]?, _ theirs: [String: V]?) -> [String: V]? {
        guard let theirs, !theirs.isEmpty else { return mine }
        return (mine ?? [:]).merging(theirs) { kept, _ in kept }
    }
    private static func game(_ mine: GameState?, _ theirs: GameState?) -> GameState? {
        guard let theirs, !theirs.isFresh else { return mine }
        guard let mine, !mine.isFresh else { return theirs.checkedForAdoption() }
        return theirs.xp > mine.xp ? theirs.checkedForAdoption() : mine
    }
}

/// Where this phone stands with the cloud copy: the version it last saw, and whether it has changes not yet sent.
struct SyncState: Codable, Equatable {
    var version = 0
    var pending = false

    enum Step: Equatable {
        /// Nothing to do.
        case none
        /// Send this phone's records, telling the cloud the version they were based on.
        case upload
        /// Take the cloud's copy: this phone has nothing new.
        case download
        /// Both changed since the last sync: merge, then upload the merge.
        case mergeThenUpload
    }

    /// What to do given the cloud's version (nil: the account has no cloud copy yet).
    func step(cloudVersion: Int?) -> Step {
        guard let cloudVersion else { return .upload }
        if cloudVersion > version { return pending ? .mergeThenUpload : .download }
        return pending ? .upload : .none
    }
}
