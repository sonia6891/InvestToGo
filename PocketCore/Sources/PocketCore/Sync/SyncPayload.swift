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
        // 存錢目標反推's four fields (GoalPlannerView), kept as typed.
        .init(key: "goalPlanner.target", kind: .string),
        .init(key: "goalPlanner.years", kind: .string),
        .init(key: "goalPlanner.current", kind: .string),
        .init(key: "goalPlanner.return", kind: .string),
        .init(key: "backtest.symbols", kind: .string),
        .init(key: "backtest.weights", kind: .string),
        .init(key: "backtest.monthly", kind: .string),
        .init(key: "backtest.years", kind: .int),
        .init(key: "backtest.reinvest", kind: .bool),
        .init(key: "reportShowDividends", kind: .bool),
        .init(key: "reportSeenMonth", kind: .string),
        // 怪獸月報's 費用比較 estimates (`FeeSavings`), so a new phone's report has them too.
        .init(key: "report.feeSavings", kind: .data),
        .init(key: "onboarded", kind: .bool),
        .init(key: "onboarding.monthly", kind: .int),
        .init(key: "onboarding.symbol", kind: .string),
        .init(key: "onboarding.debitDay", kind: .int),
        .init(key: "onboarding.remind", kind: .bool),
        .init(key: "onboarding.remindMinutes", kind: .int),
        .init(key: "onboarding.remindEve", kind: .bool),
        .init(key: "dcaReminder.showAmount", kind: .bool),
        // 配息提醒's switch (DividendReminders.key); the app schedules the reminders again after a sync turns it on.
        .init(key: "dividendReminders", kind: .bool),
        // 除息提醒's switch (ExDividendReminders.key); the app schedules them again after a sync turns it on.
        .init(key: "exDividendReminders", kind: .bool),
        .init(key: "pocket.skin", kind: .string),
        .init(key: "pocket.sound", kind: .bool),
        .init(key: "netMarketValue", kind: .bool),
        .init(key: "brokerFeeRates", kind: .data),
        // The broker app the lobby's 「打開我的券商」 opens (BrokerApps.chosenKey, App/Lobby/BrokerLink.swift): its key only.
        .init(key: "brokerApp.chosen", kind: .string),
    ]
    /// Never synced, whatever is added to `all` later: a test holds the two lists apart.
    static let neverSynced: Set<String> = [
        "appLock.on", "appLock.faceID", "appLock.backoff", "appLock.pattern",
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
    /// Holdings, dividends and trades deleted on a phone, so putting two copies together does not bring them back
    /// (`SyncMerge.merge`). Absent in copies written before it existed; older versions skip it.
    var deleted: [SyncDeletion]? = nil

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

/// A record (holding, dividend or trade, by its id) deleted on one phone, and when: a copy that still has it does not
/// bring it back. Kept `SyncMerge.deletionsKept`, then forgotten.
struct SyncDeletion: Codable, Equatable {
    var id: UUID
    var at: Date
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

/// The answers to the first sign-in when the phone and the cloud both have records (§3). `fresh`: the records on this
/// phone are another account's and are not wanted: this account starts from its own cloud copy, or from nothing.
enum FirstSyncChoice: Equatable { case merge, keepCloud, keepPhone, fresh }

enum SyncMerge {
    /// What the first sign-in does without asking: nothing to choose when one side is empty, nor when both hold the
    /// same holdings, dividends and trades (signing in again with the account this phone already had: owner
    /// 2026-12-17, the question showed two identical sides). Then they are put together (`merge`), which loses nothing.
    static func automaticChoice(phone: SyncPayload, cloud: SyncPayload?) -> FirstSyncChoice? {
        guard let cloud, cloud.hasContent else { return .keepPhone }
        guard phone.hasContent else { return .keepCloud }
        return sameRecords(phone, cloud) ? .merge : nil
    }

    /// The same holdings, dividends and trades on both sides: the same ids, each record with the same content. With none
    /// on either side any two accounts would match, so then the 自選 and the price alerts must be the same, and not both
    /// empty (game progress alone tells nothing): another account's favourites, coins and cards are not put into this
    /// one without asking.
    static func sameRecords(_ a: SyncPayload, _ b: SyncPayload) -> Bool {
        guard same(a.records.holdings, b.records.holdings) && same(a.records.dividends, b.records.dividends)
            && same(a.records.trades ?? [], b.records.trades ?? []) else { return false }
        let none = a.records.holdings.isEmpty && a.records.dividends.isEmpty && (a.records.trades ?? []).isEmpty
        let alerts = Set((a.records.alerts ?? []).map(\.id))
        return !none || ((!a.records.favorites.isEmpty || !alerts.isEmpty) && a.records.favorites == b.records.favorites
            && alerts == Set((b.records.alerts ?? []).map(\.id)))
    }

    private static func same<T: Encodable & Identifiable>(_ a: [T], _ b: [T]) -> Bool where T.ID == UUID {
        guard a.count == b.count, let left = keyed(a), let right = keyed(b) else { return false }
        return left == right
    }

    /// Each record's JSON (keys sorted) by its id; nil when an id repeats or a record cannot be written.
    private static func keyed<T: Encodable & Identifiable>(_ list: [T]) -> [UUID: Data]? where T.ID == UUID {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        var out: [UUID: Data] = [:]
        for item in list {
            guard out[item.id] == nil, let data = try? encoder.encode(item) else { return nil }
            out[item.id] = data
        }
        return out
    }

    /// The two copies together, as importing a backup puts them together: records matched by their stable ids
    /// (the phone's copy of a record both have wins), lists joined, the phone's settings kept and the cloud's added
    /// where the phone has none. Game progress is put together field by field (`game`), so what either phone earned
    /// stays and nothing is paid twice. A holding, dividend or trade either side lists as deleted (`deleted`) stays
    /// deleted: a holding sold off on one phone never comes back from the other next to its 賣出 record.
    /// `kept`: records this phone added or brought back since its last sync (a backup restored, same ids). They win over
    /// a deletion either side lists, and that deletion is dropped: the person's latest act on this phone was to have them.
    static func merge(phone: SyncPayload, cloud: SyncPayload, now: Date = Date(), kept: Set<UUID> = []) -> SyncPayload {
        var next = phone.records
        let other = cloud.records
        let deleted = deletions(phone.deleted, cloud.deleted, now: now).flatMap { list -> [SyncDeletion]? in
            let left = list.filter { !kept.contains($0.id) }
            return left.isEmpty ? nil : left
        }
        let gone = Set((deleted ?? []).map(\.id))
        next.holdings = joined(phone.records.holdings, other.holdings).filter { !gone.contains($0.id) }
        next.dividends = joined(phone.records.dividends, other.dividends).filter { !gone.contains($0.id) }
        let trades = joined(phone.records.trades ?? [], other.trades ?? []).filter { !gone.contains($0.id) }
        next.trades = trades.isEmpty ? nil : trades
        next.favorites.formUnion(other.favorites)
        next.comparison = next.comparison ?? other.comparison
        next.combo = next.combo ?? other.combo
        next.quickDCA = next.quickDCA ?? other.quickDCA
        next.legacyPlan = next.legacyPlan ?? other.legacyPlan
        next.legacyPrices = filled(next.legacyPrices, other.legacyPrices)
        next.legacyDividends = filled(next.legacyDividends, other.legacyDividends)
        next.components = filled(next.components, other.components)
        next.fees = filled(next.fees, other.fees)
        // 到價提醒: the phone's first, then the cloud's it does not have, while there is room.
        var alerts = phone.records.alerts ?? []
        for item in other.alerts ?? [] where !alerts.contains(where: { $0.id == item.id }) && alerts.count < AlertEngine.limit { alerts.append(item) }
        next.alerts = alerts.isEmpty ? nil : alerts
        next.game = game(phone.records.game, other.game)
        let settings = phone.settings.merging(cloud.settings) { mine, _ in mine }
        return SyncPayload(records: next, settings: settings, deleted: deleted)
    }

    /// How long a deletion is remembered: a phone that has not synced for longer than this may bring the record back.
    static let deletionsKept: TimeInterval = 365 * 24 * 3600

    /// The ids a deletion can name: the holdings, dividends and trades.
    static func recordIDs(_ records: Portfolio) -> Set<UUID> {
        Set(records.holdings.map(\.id)).union(records.dividends.map(\.id)).union((records.trades ?? []).map(\.id))
    }

    /// The deletions a phone sends with its records: those of the copy it last synced (`kept`) less any record it has
    /// again, and every record of that copy (`known`, its ids) the records no longer have, deleted `now`. Nil when none.
    static func deletions(kept: [SyncDeletion]?, known: Set<UUID>?, records: Portfolio, now: Date) -> [SyncDeletion]? {
        let present = recordIDs(records)
        var list = (kept ?? []).filter { !present.contains($0.id) && now.timeIntervalSince($0.at) < deletionsKept }
        let listed = Set(list.map(\.id))
        let removed = (known ?? []).subtracting(present).subtracting(listed)
        list += removed.sorted { $0.uuidString < $1.uuidString }.map { SyncDeletion(id: $0, at: now) }
        return list.isEmpty ? nil : list
    }

    /// Both sides' deletions once each (the later time), without those older than `deletionsKept`.
    private static func deletions(_ mine: [SyncDeletion]?, _ theirs: [SyncDeletion]?, now: Date) -> [SyncDeletion]? {
        var at: [UUID: Date] = [:]
        for item in (mine ?? []) + (theirs ?? []) where now.timeIntervalSince(item.at) < deletionsKept {
            at[item.id] = max(at[item.id] ?? item.at, item.at)
        }
        let list = at.map { SyncDeletion(id: $0.key, at: $0.value) }
            .sorted { $0.at != $1.at ? $0.at < $1.at : $0.id.uuidString < $1.id.uuidString }
        return list.isEmpty ? nil : list
    }

    /// The payload the first sign-in leaves on both sides.
    static func resolve(_ choice: FirstSyncChoice, phone: SyncPayload, cloud: SyncPayload?) -> SyncPayload {
        switch choice {
        case .keepPhone: return phone
        case .keepCloud: return cloud ?? phone
        case .merge: return cloud.map { merge(phone: phone, cloud: $0) } ?? phone
        case .fresh: return cloud ?? SyncPayload.make(records: Portfolio(), alerts: [], settings: [:])
        }
    }

    private static func joined<T: Identifiable>(_ mine: [T], _ theirs: [T]) -> [T] where T.ID == UUID {
        let ids = Set(mine.map(\.id))
        return mine + theirs.filter { !ids.contains($0.id) }
    }
    private static func filled<V>(_ mine: [String: V]?, _ theirs: [String: V]?) -> [String: V]? {
        guard let theirs, !theirs.isEmpty else { return mine }
        return (mine ?? [:]).merging(theirs) { kept, _ in kept }
    }

    /// Two phones' game progress put together field by field (contract §A.18), for every sync that merges; a backup
    /// import still keeps one side whole (`GameState.afterImport`). Every rule is a union or a maximum, never a sum,
    /// so a reward both phones paid is paid once:
    /// - experience and coins earned: the larger total (adding them up would pay a reward both phones recorded twice);
    /// - the shop (`GameState.mergeCoins`): purchases are a union, an item bought on both phones paid once; the balance
    ///   is the coins earned less what the union cost, never below 0, so nothing spent on either phone comes back;
    ///   the look worn in a slot is this phone's choice, the other's only where this one never chose;
    /// - months, cards, achievements, quests, reward keys, the training ledger, battles and series won: the union;
    /// - counters: the larger count per key; a card's training: the higher level, then the later 重新分配;
    /// - the last daily question: the later day.
    /// The training balance is not stored: it is the merged ledger minus what the merged levels cost, never below 0.
    /// `mine` (this phone) wins every tie.
    static func game(_ mine: GameState?, _ theirs: GameState?) -> GameState? {
        guard let theirs else { return mine }
        let other = theirs.checkedForAdoption()
        guard let mine else { return other }
        return combined(mine, other).checkedForAdoption()
    }

    private static func combined(_ a: GameState, _ b: GameState) -> GameState {
        // The side with more experience gives the figures that only make sense together with it.
        let aLeads = a.xp >= b.xp
        var g = a
        g.xp = max(a.xp, b.xp)
        g.dcaMonths = a.dcaMonths.union(b.dcaMonths)
        g.longestStreak = max(a.longestStreak, b.longestStreak, longestRun(g.dcaMonths))
        // The earliest date: when the card or achievement was first had, on either phone.
        g.collected = a.collected.merging(b.collected) { min($0, $1) }
        g.unlocked = a.unlocked.merging(b.unlocked) { min($0, $1) }
        g.questsDone = a.questsDone.merging(b.questsDone) { $0.union($1) }
        g.habit = a.habit ?? b.habit
        g.faceToFaceNickname = a.faceToFaceNickname ?? b.faceToFaceNickname
        g.counts = a.counts.merging(b.counts) { max($0, $1) }
        g.celebratedLevel = max(a.celebratedLevel, b.celebratedLevel)
        g.lastAward = aLeads ? a.lastAward : b.lastAward
        // Coins, the shop's purchases, the looks worn and the coins LEVEL×UP lists (`GameState.mergeCoins`): coins earned
        // take the larger total, purchases are a union paid once, and the balance is the one less the other.
        g.mergeCoins(a, b)
        g.celebratedAchievements = a.celebratedAchievements.union(b.celebratedAchievements)
        g.rewardKeys = a.rewardKeys.union(b.rewardKeys)
        // Each month's larger figure, unless together they come to more than the experience kept (a month both
        // phones earned in differently): then the leading side's months, which add up with its total.
        let months = a.xpByMonth.merging(b.xpByMonth) { max($0, $1) }
        let monthsTotal = months.values.reduce(0.0) { $0 + Double($1) }
        g.xpByMonth = monthsTotal <= Double(g.xp) ? months : (aLeads ? a.xpByMonth : b.xpByMonth)
        g.migration = max(a.migration, b.migration)
        g.migratedAt = [a.migratedAt, b.migratedAt].compactMap { $0 }.min()
        g.trainingLedger = a.trainingLedger.merging(b.trainingLedger) { max($0, $1) }
        g.cardTraining = a.cardTraining.merging(b.cardTraining) { mine, theirs in preferred(mine, theirs) }
        g.battleHistory = battles(a.battleHistory, b.battleHistory)
        g.battleWonSeries = a.battleWonSeries.union(b.battleWonSeries)
        g.lastQuiz = later(a.lastQuiz, b.lastQuiz)
        // The earlier month a feature was first opened, on either phone (the lobby's 試試 quest).
        g.featuresTried = a.featuresTried.merging(b.featuresTried) { min($0, $1) }
        return g
    }

    /// The longest run of consecutive months in `months`.
    static func longestRun(_ months: Set<YearMonth>) -> Int {
        var best = 0
        for month in months where !months.contains(month.previous()) {
            var run = 1
            var m = month.next()
            while months.contains(m) { run += 1; m = m.next() }
            best = max(best, run)
        }
        return best
    }

    /// One card trained on two phones: the higher level; then the later 重新分配 month; then the one with more points
    /// handed out, or with its level-10 choice made; then this phone's.
    private static func preferred(_ mine: CardTraining, _ theirs: CardTraining) -> CardTraining {
        if mine.level != theirs.level { return mine.level > theirs.level ? mine : theirs }
        if mine.respecMonth != theirs.respecMonth { return (theirs.respecMonth ?? "") > (mine.respecMonth ?? "") ? theirs : mine }
        if mine.alloc.total != theirs.alloc.total { return theirs.alloc.total > mine.alloc.total ? theirs : mine }
        if mine.lv10 == nil, theirs.lv10 != nil { return theirs }
        return mine
    }

    /// Both phones' battles once each (by id), seen when either phone has seen it, newest first, at most
    /// `Battle.historyLimit`.
    private static func battles(_ mine: [BattleRecord], _ theirs: [BattleRecord]) -> [BattleRecord] {
        var byID: [String: BattleRecord] = [:]
        for record in theirs { byID[record.id] = record }
        for record in mine {
            var kept = record
            if byID[record.id]?.seen == true { kept.seen = true }
            byID[record.id] = kept
        }
        let sorted = byID.values.sorted { $0.playedAt != $1.playedAt ? $0.playedAt > $1.playedAt : $0.id > $1.id }
        return Array(sorted.prefix(Battle.historyLimit))
    }

    /// The daily question answered last ("yyyy-MM-dd" days compare as text); this phone's on the same day.
    private static func later(_ mine: QuizAnswer?, _ theirs: QuizAnswer?) -> QuizAnswer? {
        guard let theirs else { return mine }
        guard let mine else { return theirs }
        return theirs.day > mine.day ? theirs : mine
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
