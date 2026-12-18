import Foundation
import Security
import SwiftUI

@MainActor final class PortfolioStore: ObservableObject {
    @Published private(set) var data = Portfolio()
    @Published var message: String?
    /// 記一筆配息 rewards earned but not yet shown, in experience. In memory only: the root-level `RewardToast`
    /// shows them wherever the viewer is once the form has closed, then clears them (ruling R25).
    @Published var pendingReward = 0
    /// A one-line notice for the same root toast region (e.g. a membership lapse), shown once and cleared.
    @Published var pendingNotice: String?
    /// Achievement ids newly unlocked by a game change, in the order they were unlocked, waiting for the lobby to
    /// celebrate them (ACH-UNLOCK). In memory only, like `pendingReward`; whoever shows them calls `clearPendingUnlocks()`.
    @Published var pendingUnlocks: [String] = []
    func clearPendingUnlocks() { pendingUnlocks = [] }
    /// Adds ids not already waiting, keeping their order.
    private func announceUnlocks(_ ids: [String]) {
        for id in ids where !pendingUnlocks.contains(id) { pendingUnlocks.append(id) }
    }
    /// A refresh somebody asked for is under way: 更新報價 and 立即更新 say 「更新中…」 and wait.
    @Published var refreshing = false
    /// A quiet refresh (到價提醒's own check) is under way. Not published and never shown: the buttons above are not
    /// the ones that started it, so they stay as they are and a tap on them is answered.
    private(set) var quietRefreshing = false
    /// Either kind is asking for prices; live polling draws on the same request allowance and waits for both.
    var fetchingQuotes: Bool { refreshing || quietRefreshing }
    /// Every replacement (a cached copy read at launch, a refresh) hands the dex its listing: the series achievements
    /// count the funds listed now (`DexSeries.useListing`, which ignores an empty list).
    @Published private(set) var catalog = CatalogSnapshot.bundled() {
        didSet { DexSeries.useListing(dexFunds) }
    }
    @Published var catalogMessage: String?
    @Published var catalogRefreshing = false
    /// The last 更新上市櫃名單 failed; 找 ETF shows LoadFailed over the list it still has.
    @Published var catalogFailed = false
    /// The last quote refresh started from a detail page failed, in plain words; nil after a success.
    @Published var quoteFailure: String?
    @Published private(set) var official = OfficialDividends.bundled()
    @Published var officialRefreshing = false
    @Published var officialMessage: String?
    /// The last official dividend refresh failed; 配息 shows LoadFailed over the announcements it still has.
    @Published var officialFailed = false
    /// 加權 / 櫃買 index closes, keyed "taiex" and "tpex", as the exchanges' open data brings them with the day's prices.
    /// No screen shows them now, so nothing polls Fugle for them; they cost nothing extra to keep.
    @Published var indices: [String: Quote] = [:]
    /// Prices pushed or polled during the trading session; kept in memory and saved for holdings and watchlist when the app leaves.
    @Published var liveQuotes: [String: Quote] = [:]
    @Published var liveStatus = LiveStatus()
    /// The stock or ETF page on screen, streamed first.
    @Published var liveFocus: String?
    /// Set by the home page: open 探索 on stocks or ETFs, optionally with the search field focused.
    @Published var discoverRequest: DiscoverRequest?
    /// The latest trading day's prices from the exchanges' open data (OpenData), cached on the device.
    @Published var daily: OpenData.Day?
    var dailyAttemptAt: Date?
    lazy var live = LiveFeed(store: self)
    var funds: [Fund] { catalog?.funds ?? [] }
    private let url: URL
    /// How many times the three side files (`.catalog`, `.official`, `.daily`) have been read from disk; tests only.
    private(set) var sideFileReads = 0
    private var sideFileTask: Task<Void, Never>?
    /// A catalogue fetched on this run has been published: an older cached one must not replace it.
    private var catalogPublished = false
    /// Reads the cached catalogue, official dividends and day's closes off the main thread, once, and publishes them.
    /// `init` no longer does this, so the first screen does not wait for it. Every caller, including concurrent ones,
    /// awaits the same task. Whatever a refresh has already published wins over the older cached copy.
    func ensureSideFiles() async {
        if let running = sideFileTask { await running.value; return }
        let base = url
        let task = Task { @MainActor in
            sideFileReads += 1
            let loaded = await Task.detached(priority: .userInitiated) { Self.readSideFiles(base) }.value
            applySideFiles(loaded)
        }
        sideFileTask = task
        await task.value
    }
    private struct SideFiles {
        var catalog: CatalogSnapshot?
        var official: OfficialDividends?
        var daily: OpenData.Day?
    }
    /// The rules `init` used to apply: a missing or invalid file is skipped.
    nonisolated private static func readSideFiles(_ base: URL) -> SideFiles {
        var found = SideFiles()
        if let bytes = try? Data(contentsOf: base.appendingPathExtension("catalog")), let cached = try? JSONDecoder().decode(CatalogSnapshot.self, from: bytes), (try? cached.validate()) != nil { found.catalog = cached }
        if let bytes = try? Data(contentsOf: base.appendingPathExtension("official")), let cached = try? JSONDecoder().decode(OfficialDividends.self, from: bytes), cached.since != nil { found.official = cached }
        if let bytes = try? Data(contentsOf: base.appendingPathExtension("daily")), let cached = try? JSONDecoder().decode(OpenData.Day.self, from: bytes),
           cached.quotes.allSatisfy({ $0.key == $0.value.symbol && $0.value.isValid }), cached.indices.values.allSatisfy(\.isValid) { found.daily = cached }
        return found
    }
    private func applySideFiles(_ loaded: SideFiles) {
        if let cached = loaded.catalog, !catalogPublished { catalog = cached }
        if let cached = loaded.official, cached.isNewer(than: official) { official = overlaid(cached) }
        if let cached = loaded.daily {
            if daily == nil { daily = cached }
            indices.merge(cached.indices) { current, old in current.fetchedAt >= old.fetchedAt ? current : old }
        }
    }
    init(url: URL? = nil, reset: Bool = false) {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        self.url = url ?? base.appendingPathComponent("ETFToGo/portfolio.json")
        if reset { try? FileManager.default.removeItem(at: self.url); try? FileManager.default.removeItem(at: historiesURL); try? FileManager.default.removeItem(at: componentHistoryURL); try? FileManager.default.removeItem(at: alertsURL) }
        // The alerts first: whether they have a file of their own decides what is done with any still in the records.
        loadAlerts()
        loadRecords()
        // `didSet` does not run for the initial catalogue, so the dex gets it here.
        DexSeries.useListing(dexFunds)
    }
    /// Reads the records file and the two files kept beside it.
    private func loadRecords() {
        var loaded = Portfolio()
        readFailure = false; recordsLocked = false
        if FileManager.default.fileExists(atPath: url.path) {
            do { loaded = try Portfolio.decodeBackup(Data(contentsOf: url), limit: 100_000_000) }
            catch {
                readFailure = true
                // 到價提醒's background check can start the app while the phone is locked: the file is there and whole,
                // but iOS will not open it yet. Nothing is wrong, so nothing is said; `reloadIfLocked` reads it later.
                if Self.isProtected(error) { recordsLocked = true } else { message = "無法讀取既有資料，原始檔已保留。請先匯出或檢查備份。" }
            }
        }
        // 到價提醒 written into the records by an earlier build move to their own file: written there first, dropped
        // from the records by the next save, so nothing is lost if the app is stopped between the two. A later load
        // that finds them in both places keeps the file's (it is the one kept up to date since).
        let inRecords = loaded.alerts ?? []
        loaded.alerts = nil
        if !inRecords.isEmpty, !alertsOnFile, !alertsLocked {
            alerts = inRecords
            do { try writeAlerts(inRecords); alertsOnFile = true } catch { alertsUnsaved = true }
        }
        historiesSaved = (loaded.histories ?? [:]).isEmpty
        // Earlier versions kept histories in the records file; the next save moves them out. A history that does not
        // validate is dropped, since it can be fetched again.
        if let bytes = try? Data(contentsOf: historiesURL), let cached = try? JSONDecoder().decode([String: PriceHistory].self, from: bytes) {
            let valid = cached.filter { $0.key == $0.value.symbol && (try? $0.value.validate()) != nil }
            if !valid.isEmpty { loaded.histories = (loaded.histories ?? [:]).merging(valid) { _, cached in cached } }
        }
        // The holdings history is kept apart from the records in the same way; a records file that still holds it
        // (written before it had its own file) is moved over by the next save. The file's days win over the records'.
        componentHistorySaved = (loaded.componentHistory ?? [:]).isEmpty
        if let valid = readComponentHistory(), !valid.isEmpty {
            loaded.componentHistory = (loaded.componentHistory ?? [:]).merging(valid) { _, cached in cached }
        }
        data = loaded
    }
    /// The holdings history on file, the ETFs that validate. Nil when there is no file or it does not decode; nil
    /// too, with `componentHistoryLocked` set, when the file is there but iOS will not open it yet.
    private func readComponentHistory() -> [String: [ComponentSnapshot]]? {
        componentHistoryLocked = false
        let bytes: Data
        do { bytes = try Data(contentsOf: componentHistoryURL) } catch {
            if Self.isProtected(error) { componentHistoryLocked = true }
            return nil
        }
        guard let cached = try? JSONDecoder().decode([String: [ComponentSnapshot]].self, from: bytes) else { return nil }
        return cached.filter { (try? Portfolio.validate(history: $0.value, of: $0.key)) != nil }
    }
    /// The holdings history file could not be opened although the records could (the phone locked between the two
    /// reads, or was unlocking): the history in memory is then not what is on file. Like `recordsLocked` for that one
    /// file: nothing is saved over it until it has been read (`mergeLockedComponentHistory`).
    private(set) var componentHistoryLocked = false
    /// Tries the locked history file again. Once it opens, `history` (what was added while it could not be read)
    /// joins what the file holds, day by day; nil while it is still locked.
    private func mergeLockedComponentHistory(_ history: [String: [ComponentSnapshot]]?) -> [String: [ComponentSnapshot]]? {
        let onFile = readComponentHistory()
        guard !componentHistoryLocked else { return nil }
        var merged = Portfolio()
        merged.componentHistory = onFile
        // Oldest first, so that the newest days are the ones kept when an ETF has more than the limit.
        for snapshot in (history ?? [:]).values.joined().sorted(by: { $0.date < $1.date }) { merged.remember(snapshot) }
        return merged.componentHistory ?? [:]
    }
    // MARK: 到價提醒's own file

    /// 到價提醒, in the order they were added. They live in a file of their own beside the records, protected only
    /// until the phone's first unlock after a restart: the background check mostly runs while the phone is locked,
    /// when the records (complete protection) cannot be opened, and it has to read the alerts, judge them and save
    /// which ones fired. The file holds the alerts and nothing else: a code, a price, 高於 or 低於, on or off, and when
    /// it fired. In memory `data.alerts` is always nil; `Portfolio.alerts` is only the field a backup carries them in.
    @Published private(set) var alerts: [PriceAlert] = []
    private var alertsURL: URL { url.appendingPathExtension("alerts") }
    /// The alerts' own file has been read or written: it is where they live from then on.
    private var alertsOnFile = false
    /// The alerts' file is there but iOS will not open it yet (a restart, and no unlock since). Like `recordsLocked`:
    /// the list is empty, not gone, and nothing is saved over it until `reloadIfLocked` has read it.
    private(set) var alertsLocked = false
    /// Alerts taken out of the records whose own file could not be written: they stay in the records until it can.
    private var alertsUnsaved = false
    /// Nothing can be said about the alerts yet: their file is locked, or there is none and the records that may
    /// still hold them (an earlier build's) are locked.
    var alertsUnknown: Bool { alertsLocked || (recordsLocked && !alertsOnFile) }

    private static func alertsValid(_ list: [PriceAlert]) -> Bool {
        list.count <= AlertEngine.limit && Set(list.map(\.id)).count == list.count && list.allSatisfy(\.isValid)
    }
    private func loadAlerts() {
        alertsLocked = false
        let bytes: Data
        do { bytes = try Data(contentsOf: alertsURL) } catch {
            if Self.isProtected(error) { alertsLocked = true }
            return
        }
        // A file that does not hold a list of alerts counts as none: alerts still in the records take its place.
        guard let list = try? JSONDecoder().decode([PriceAlert].self, from: bytes), Self.alertsValid(list) else { return }
        alerts = list
        alertsOnFile = true
    }
    private func writeAlerts(_ list: [PriceAlert]) throws {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(list).write(to: alertsURL, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
    /// Saves the whole list to the alerts' file; the records file is not touched, so this works on a locked phone.
    func saveAlerts(_ list: [PriceAlert]) throws {
        guard !alertsUnknown else { throw AppDataError("提醒暫時無法儲存，請解鎖 iPhone 後再試。") }
        guard Self.alertsValid(list) else { throw AppDataError("請輸入正確的代號與大於 0 的價格。") }
        try writeAlerts(list)
        alertsOnFile = true; alertsUnsaved = false
        alerts = list
    }

    private var readFailure = false
    /// The records file is there but could not be read: a damaged file (「無法讀取既有資料」), or a locked phone
    /// (`recordsLocked` too). `data` is then empty, so the widget's file is not written from it.
    var readFailed: Bool { readFailure }
    /// The records could not be opened at launch because the phone was locked (they are saved with complete file
    /// protection). Until `reloadIfLocked` reads them, `data` is empty and nothing can be saved.
    private(set) var recordsLocked = false
    /// Run after `reloadIfLocked` has read the records: what launch does with them (set by the app).
    var onRecordsRead: (PortfolioStore) -> Void = { _ in }
    /// Called with the records after every save (the widget's file follows them).
    var onCommit: ((Portfolio) -> Void)?
    /// The file exists but may not be read: the phone is locked, not a damaged file.
    private static func isProtected(_ error: Error) -> Bool {
        let cocoa = error as NSError
        if cocoa.domain == NSCocoaErrorDomain, cocoa.code == CocoaError.Code.fileReadNoPermission.rawValue { return true }
        let posix = (cocoa.userInfo[NSUnderlyingErrorKey] as? NSError) ?? cocoa
        return posix.domain == NSPOSIXErrorDomain && (posix.code == Int(EPERM) || posix.code == Int(EACCES))
    }
    /// After a launch on a locked phone: reads the records now, if iOS lets it. False only while they are still
    /// locked; true at once when they never were.
    @discardableResult func reloadIfLocked() -> Bool {
        // The alerts' file first, as at launch.
        if alertsLocked { loadAlerts() }
        guard recordsLocked else {
            // The records were read but the holdings history was not: read now, it joins what is in memory and is
            // written back by the next save.
            if componentHistoryLocked, let merged = mergeLockedComponentHistory(data.componentHistory) {
                data.componentHistory = merged.isEmpty ? nil : merged
                componentHistorySaved = false
            }
            return true
        }
        loadRecords()
        guard !recordsLocked else { return false }
        onRecordsRead(self)
        return true
    }
    /// Price histories are large and can be fetched again, so they are saved apart from the records: a save of the
    /// records stays small and fast, and many histories never push the records past the backup size limit.
    private var historiesURL: URL { url.appendingPathExtension("histories") }
    /// Up to twelve days of holdings for every ETF looked at: with many broad ETFs that is megabytes, so it has its own
    /// file too and never counts against the records' 5 MB. Unlike price histories it goes into backups (`export`).
    private var componentHistoryURL: URL { url.appendingPathExtension("holdings") }
    /// Saves the records. When the game changed, its achievements are checked in the same write and any it unlocks wait
    /// in `pendingUnlocks` for the lobby to celebrate (ACH-UNLOCK).
    func commit(_ next: Portfolio) throws { try commit(next, unlocking: true) }
    /// `unlocking: false` is for an imported backup: its progress is taken as it is, nothing is unlocked or replayed.
    private func commit(_ next: Portfolio, unlocking: Bool) throws {
        guard !readFailure else { throw StoreError.unsupportedBackup }
        var next = next
        var unlocked: [String] = []
        if unlocking, var game = next.game, game != data.game {
            unlocked = game.refreshAchievements(next, now: Date())
            if !unlocked.isEmpty { next.game = game }
        }
        // A history file that could not be read is never saved over: it is tried again here, and what it holds is
        // kept together with what this save adds. While it stays locked the records are saved without it and the
        // history waits in memory (`componentHistorySaved` false) for a save that can read the file first.
        if componentHistoryLocked {
            if let merged = mergeLockedComponentHistory(next.componentHistory) { next.componentHistory = merged.isEmpty ? nil : merged }
            componentHistorySaved = false
        }
        // 到價提醒 are saved by `saveAlerts`, never here: the records are written without them. The one exception is
        // alerts an earlier build left in the records whose own file could not be written yet. It is tried again
        // now, and until it works they stay in the records.
        next.alerts = nil
        var records = next; records.histories = nil; records.componentHistory = nil
        if alertsUnsaved {
            if (try? writeAlerts(alerts)) != nil { alertsOnFile = true; alertsUnsaved = false } else { records.alerts = alerts.isEmpty ? nil : alerts }
        }
        let encoded = try JSONEncoder().encode(records)
        guard encoded.count <= 5_000_000 else { throw AppDataError("紀錄超過 5 MB 上限，這次變更未儲存；現有資料未變更。") }
        _ = try Portfolio.decodeBackup(encoded)
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        if next.histories != data.histories || !historiesSaved {
            try JSONEncoder().encode(next.histories ?? [:]).write(to: historiesURL, options: [.atomic, .completeFileProtection])
            historiesSaved = true
        }
        if !componentHistoryLocked, next.componentHistory != data.componentHistory || !componentHistorySaved {
            try JSONEncoder().encode(next.componentHistory ?? [:]).write(to: componentHistoryURL, options: [.atomic, .completeFileProtection])
            componentHistorySaved = true
        }
        try encoded.write(to: url, options: [.atomic, .completeFileProtection])
        data = next
        onCommit?(next)
        announceUnlocks(unlocked)
    }
    /// Changes the game progress and saves it with the records; nothing is written when it does not change.
    func updateGame(_ change: (inout GameState) -> Void) throws {
        let before = data.game ?? GameState()
        var game = before
        change(&game)
        guard game != before else { return }
        // A change that unlocks achievements itself (成就's own check on appear) is announced like those the save finds.
        let direct = Achievements.all.map(\.id).filter { game.unlocked[$0] != nil && before.unlocked[$0] == nil }
        var next = data; next.game = game
        try commit(next)
        announceUnlocks(direct)
    }
    /// False while the records file still holds histories from an earlier version, so the next save moves them out.
    private var historiesSaved = false
    /// The same for the holdings history.
    private var componentHistorySaved = false
    /// With `logBuy` (新增持有's 儲存), a new holding with a purchase date is the user's buy: it records the DCA month
    /// and its capped experience in the same write (`GameState.logBuy`). Edits, imports and seeding earn nothing.
    func save(_ holding: Holding, logBuy: Bool = false, now: Date = Date()) throws {
        try holding.validate()
        var next = data
        if let i = next.holdings.firstIndex(where: { $0.id == holding.id }) {
            let old = next.holdings[i]
            next.holdings[i] = holding
            if old.symbol != holding.symbol || old.shares != holding.shares || old.unitCost != holding.unitCost || old.broker != holding.broker { next.log(.adjust, holding) }
        } else {
            next.holdings.append(holding)
            next.log(.buy, holding, date: holding.purchaseDate ?? Date(), amount: holding.cost)
            if logBuy, let bought = holding.purchaseDate {
                var game = next.game ?? GameState()
                _ = game.logBuy(on: bought, now: now)
                next.game = game
            }
        }
        try commit(next)
        if logBuy { MetaEvents.firstRecord() }
    }
    func remove(_ holding: Holding) throws {
        var next = data
        guard let stored = next.holdings.first(where: { $0.id == holding.id }) else { return }
        next.holdings.removeAll { $0.id == holding.id }
        next.log(.remove, stored)
        try commit(next)
    }
    func favorite(_ symbol: String) {
        var next = data
        if next.favorites.contains(symbol) { next.favorites.remove(symbol) } else { next.favorites.insert(symbol) }
        do { try commit(next) } catch { message = error.localizedDescription }
    }
    /// 除息季: a dividend paid in July to September, saved by any flow (or arriving in a backup), unlocks 收成 in the
    /// same write. No experience, so nothing else changes.
    private func withDividendSeason(_ next: inout Portfolio, now: Date) {
        var game = next.game ?? GameState()
        if game.recordDividendSeason(next, now: now) { next.game = game }
    }
    func record(_ dividend: Dividend) throws { var next = data; next.dividends.append(dividend); withDividendSeason(&next, now: Date()); try commit(next) }
    /// Marks a record as received. A record that was not received yet earns the 記一筆配息 experience (`rewardPaid`).
    func markPaid(_ dividend: Dividend, now: Date = Date()) throws {
        var next = data
        guard let i = next.dividends.firstIndex(where: { $0.id == dividend.id }) else { return }
        let wasPaid = next.dividends[i].status == .paid
        next.dividends[i].status = .paid
        let earned = wasPaid ? 0 : rewardPaid(next.dividends[i], in: &next, now: now)
        withDividendSeason(&next, now: now)
        try commit(next)
        if earned > 0 { pendingReward += earned }
    }
    /// A record that becomes received (確認入帳, 標為已入帳, or edited to 證券帳務) is the viewer logging that dividend:
    /// it earns the 記一筆配息 experience and the month's training points in the same write, on its payment date, within
    /// `GameState.logDividend`'s limits (a held code, paid this month or last, once per code and payment month, three a
    /// month). An announced record already rewarded when it was logged earns nothing more. Returns the experience.
    private func rewardPaid(_ dividend: Dividend, in next: inout Portfolio, now: Date) -> Int {
        let before = next.game ?? GameState()
        var game = before
        let held = next.holdings.contains { $0.symbol == dividend.symbol }
        _ = game.logDividend(symbol: dividend.symbol, paid: dividend.date, held: held, now: now)
        guard game != before else { return 0 }
        next.game = game
        return game.xp - before.xp
    }
    func addToComparison(_ symbol: String) {
        let list = data.comparison ?? []
        if list.contains(symbol) { message = "\(symbol) 已在比較清單，可到「工具 › 三檔比較」查看。"; return }
        do { try appendToComparison(symbol); message = "已加入比較：\((data.comparison ?? []).joined(separator: "、"))。可到「工具 › 三檔比較」查看。" } catch { message = error.localizedDescription }
    }
    func removeDividend(_ dividend: Dividend) throws { var next = data; next.dividends.removeAll { $0.id == dividend.id }; try commit(next) }
    /// Saves a dividend record. With `rewardNew` (「記一筆配息」), a new record also earns the flat 記一筆配息 experience
    /// in the same write — the same +20 for any amount (spec 6), within the limits of `GameState.logDividend` (a held
    /// code, paid recently, once per code and payment month, three a month). Editing a record earns nothing, except an
    /// edit that turns it into a received one (紀錄類型 證券帳務), which is logging it (`rewardPaid`).
    func saveDividend(_ dividend: Dividend, rewardNew: Bool = false, now: Date = Date()) throws {
        guard !dividend.symbol.isEmpty, dividend.amount.isFinite, dividend.amount > 0, dividend.detailsValid else { throw AppDataError("請填寫代號、股數與每股配息；扣繳後的入帳金額必須大於 0。") }
        var next = data
        var earned = 0
        if let i = next.dividends.firstIndex(where: { $0.id == dividend.id }) {
            let wasPaid = next.dividends[i].status == .paid
            next.dividends[i] = dividend
            if !wasPaid, dividend.status == .paid { earned = rewardPaid(dividend, in: &next, now: now) }
        } else {
            next.dividends.append(dividend)
            if rewardNew { earned = rewardPaid(dividend, in: &next, now: now) }
        }
        withDividendSeason(&next, now: now)
        try commit(next)
        if earned > 0 { pendingReward += earned }
        if rewardNew { MetaEvents.firstRecord() }
    }
    /// Marks a record as received; a payment date still in the future becomes today. A record not received before earns
    /// the 記一筆配息 experience on that date (`rewardPaid`), shown by the root toast.
    @discardableResult func confirmPaid(_ dividend: Dividend, now: Date = Date()) throws -> Dividend {
        var next = data
        guard let i = next.dividends.firstIndex(where: { $0.id == dividend.id }) else { return dividend }
        let wasPaid = next.dividends[i].status == .paid
        next.dividends[i].status = .paid
        next.dividends[i].source = DividendSource.broker.rawValue
        if next.dividends[i].date > now { next.dividends[i].date = Calendar.phone.startOfDay(for: now) }
        let earned = wasPaid ? 0 : rewardPaid(next.dividends[i], in: &next, now: now)
        withDividendSeason(&next, now: now)
        try commit(next)
        if earned > 0 { pendingReward += earned }
        return next.dividends[i]
    }
    /// A buy adds to the holding of the same ETF and broker (re-averaging its cost) or creates one;
    /// a sell reduces it at its average cost, records the realised result and removes it at zero.
    /// With `logBuy` (新增交易紀錄's 儲存紀錄), a buy also records the DCA month and its capped experience in the same write.
    func applyTrade(_ action: TradeAction, symbol: String, date: Date, shares: Double, amount: Double, broker: String, logBuy: Bool = false, now: Date = Date(), quickDCA: QuickDCAPreset? = nil) throws {
        guard action == .buy || action == .sell else { return }
        var next = data
        let trade = try applied(action, symbol: symbol, date: date, shares: shares, amount: amount, broker: broker, to: &next)
        next.log(trade)
        if logBuy, action == .buy {
            var game = next.game ?? GameState()
            _ = game.logBuy(on: date, now: now)
            next.game = game
        }
        if let quickDCA { next.quickDCA = quickDCA }
        try commit(next)
        if logBuy, action == .buy { MetaEvents.firstRecord() }
    }
    /// Applies a 買進 or 賣出 to the holdings of `next` and returns the trade to log for it (not logged here).
    /// `fallbackName`: the name of the holding an edit took away, for a code no longer on the list (an older non-ETF one).
    private func applied(_ action: TradeAction, symbol: String, date: Date, shares: Double, amount: Double, broker: String, to next: inout Portfolio,
                         fallbackName: String? = nil) throws -> Trade {
        guard action == .buy || action == .sell else { throw AppDataError("只有買進與賣出會改動持有。") }
        guard DataChecks.code(symbol) else { throw AppDataError("請輸入正確的 ETF 代號。") }
        guard shares.isFinite, shares > 0, shares <= 1e10, amount.isFinite, amount >= 0, amount <= 1e12 else { throw AppDataError("請填寫股數與成交金額。") }
        let held = next.holdings
        let same = held.indices.filter { held[$0].symbol == symbol }
        let target = broker.isEmpty ? (same.count == 1 ? same.first : same.first(where: { held[$0].broker.isEmpty })) : same.first(where: { held[$0].broker == broker })
        let fundName = funds.first { $0.id == symbol }?.name ?? fallbackName
        var realized: Double? = nil
        if action == .buy {
            if let i = target {
                let total = next.holdings[i].cost + amount
                next.holdings[i].shares += shares
                next.holdings[i].unitCost = total / next.holdings[i].shares
            } else {
                guard let fundName else { throw AppDataError("清單沒有這檔，請先用「新增持有」填寫名稱。") }
                let strategy = funds.first(where: { $0.id == symbol })?.strategy ?? .unclassified
                next.holdings.append(Holding(symbol: symbol, name: fundName, shares: shares, unitCost: amount / shares, broker: broker, strategy: strategy, purchaseDate: date))
            }
        } else {
            guard let i = target else { throw AppDataError(same.count > 1 ? "這檔在多個券商都有持有，請填寫券商。" : "找不到這檔的持有，無法賣出。") }
            guard shares <= next.holdings[i].shares + 1e-9 else { throw AppDataError("賣出股數超過持有（\(decimal(next.holdings[i].shares)) 股）。") }
            realized = ((amount - shares * next.holdings[i].unitCost) * 100).rounded() / 100
            next.holdings[i].shares -= shares
            if next.holdings[i].shares <= 1e-9 { next.holdings.remove(at: i) }
        }
        let holdingName = target.map { held[$0].name }
        return Trade(date: date, action: action, symbol: symbol, name: fundName ?? holdingName ?? symbol, shares: shares, amount: amount, broker: broker.isEmpty ? (target.map { held[$0].broker } ?? "") : broker, realized: realized)
    }
    /// 交易明細's 「刪除紀錄」. With `restoreHolding` (「同時還原持有」), a 買進 or 賣出 is undone on the holdings in the
    /// same write (`reverse`); 調整, 移除 and 匯入 only ever leave the log. Nothing changes in the game: a month's DCA
    /// that was logged stays logged, as deleting a holding never took one back either.
    /// A 賣出 of the same ETF and broker logged after `buy` (a later day, or later in the log on the same day). Taking
    /// the 買進 out of the holding then, or changing its shares or amount, would leave the average cost wrong: that 賣出
    /// took its cost at the average the 買進 was part of (buy 1,000 @100 and 1,000 @120, sell 500, then undo the second
    /// buy: 500 @90 instead of 500 @100).
    nonisolated static func hasLaterSell(_ buy: Trade, in trades: [Trade]) -> Bool {
        guard buy.action == .buy else { return false }
        let at = trades.firstIndex { $0.id == buy.id } ?? -1
        return trades.enumerated().contains { i, t in
            t.id != buy.id && t.action == .sell && t.symbol == buy.symbol && t.broker == buy.broker
                && (t.date > buy.date || (t.date == buy.date && i > at))
        }
    }
    nonisolated static let laterSellUndo = "這筆買進之後還有同一檔的賣出紀錄，自動還原會讓平均成本不準。請選「只刪除紀錄」，再到持有明細修改股數與成本。"
    nonisolated static let laterSellEdit = "這筆買進之後還有同一檔的賣出紀錄，改股數、金額或代號會讓平均成本不準。請刪除這筆紀錄（不還原持有）後重新記一筆，再到持有明細修改成本。"

    func removeTrade(_ trade: Trade, restoreHolding: Bool = false) throws {
        var next = data
        let stored = next.trades?.first { $0.id == trade.id } ?? trade
        if restoreHolding, Self.hasLaterSell(stored, in: next.trades ?? []) { throw AppDataError(Self.laterSellUndo) }
        if restoreHolding { try reverse(stored, in: &next) }
        next.trades?.removeAll { $0.id == trade.id }
        try commit(next)
    }
    /// 交易明細's 「編輯」: the logged 買進 or 賣出 is undone on the holdings and the edited one applied in its place, in
    /// one write. The entry keeps its id and its place in the log; nothing is earned, the original already counted.
    func replaceTrade(_ old: Trade, with action: TradeAction, symbol: String, date: Date, shares: Double, amount: Double, broker: String) throws {
        guard Self.undoable(old.action), Self.undoable(action) else { throw AppDataError("只有買進與賣出可以編輯。") }
        var next = data
        guard let index = next.trades?.firstIndex(where: { $0.id == old.id }), let stored = next.trades?[index] else { throw AppDataError("找不到這筆交易紀錄，可能已刪除。") }
        // Only the date (or nothing) changed: the holding's shares and cost stay as they are.
        let sameAmounts = action == stored.action && symbol == stored.symbol && broker == stored.broker
            && shares == stored.shares && abs(amount - stored.total) < 0.005
        if !sameAmounts, Self.hasLaterSell(stored, in: next.trades ?? []) { throw AppDataError(Self.laterSellEdit) }
        // A later 賣出 may have left fewer shares than this 買進, so undoing it would fail: only the record's date moves.
        if sameAmounts, Self.hasLaterSell(stored, in: next.trades ?? []) {
            next.trades?[index].date = date
            try commit(next)
            return
        }
        let removed = try reverse(stored, in: &next)
        next.trades?.remove(at: index)
        let before = Set(next.holdings.map(\.id))
        var edited = try applied(action, symbol: symbol, date: date, shares: shares, amount: amount, broker: broker, to: &next,
                                 fallbackName: removed?.symbol == symbol ? removed?.name : nil)
        edited.id = stored.id
        // Editing the only 買進 of a holding takes the holding away and makes it again: it stays the same holding (its
        // id, so its 配息 stay on it; its name, 策略, account and purchase date, the date following the edited 買進's).
        if let removed, let i = next.holdings.firstIndex(where: { !before.contains($0.id) }),
           next.holdings[i].symbol == removed.symbol, next.holdings[i].broker == removed.broker {
            next.holdings[i].id = removed.id
            next.holdings[i].name = removed.name
            next.holdings[i].strategy = removed.strategy
            next.holdings[i].sourceAccount = removed.sourceAccount
            if let kept = removed.purchaseDate, !Calendar.phone.isDate(kept, inSameDayAs: stored.date) {
                next.holdings[i].purchaseDate = kept
            }
        }
        var list = next.trades ?? []
        list.insert(edited, at: min(index, list.count))
        next.trades = list
        try commit(next)
    }
    /// Kinds whose holding change can be undone or edited: the ones `applyTrade` makes.
    static func undoable(_ action: TradeAction) -> Bool {
        switch action {
        case .buy, .sell: return true
        case .adjust, .remove, .brokerImport: return false
        }
    }
    /// Undoes a logged trade on the holdings of `next`. A buy takes its shares and amount back off the holding of that
    /// code and broker, and removes the holding when nothing is left (the one the buy created). A sell puts its shares
    /// back at the average cost they were sold at (what was received less the result), into that broker's holding or a
    /// new one. Other kinds change nothing.
    /// Returns the holding a reversed 買進 took away (nothing left of it), so an edit can give it back.
    @discardableResult
    private func reverse(_ trade: Trade, in next: inout Portfolio) throws -> Holding? {
        let held = next.holdings
        let same = held.indices.filter { held[$0].symbol == trade.symbol }
        let sameBroker: Int? = same.first(where: { (i: Int) -> Bool in held[i].broker == trade.broker })
        let onlyOne: Int? = trade.broker.isEmpty && same.count == 1 ? same.first : nil
        let target: Int? = sameBroker ?? onlyOne
        switch trade.action {
        case .buy:
            guard let i = target else { throw AppDataError("找不到這筆買進的持有，可能已賣出或刪除；可以只刪除紀錄。") }
            let left = next.holdings[i].shares - trade.shares
            guard left >= -1e-6 else { throw AppDataError("目前持有比這筆買進少，可能已部分賣出；可以只刪除紀錄，或到持有明細修改。") }
            if left <= 1e-6 {
                return next.holdings.remove(at: i)
            } else {
                let cost = max(next.holdings[i].cost - trade.total, 0)
                next.holdings[i].shares = left
                next.holdings[i].unitCost = cost / left
            }
        case .sell:
            // Older entries have no result: the shares go back at the holding's average cost, else at the price sold.
            let basis: Double = trade.realized.map { (realized: Double) -> Double in trade.total - realized }
                ?? target.map { (i: Int) -> Double in held[i].unitCost * trade.shares }
                ?? trade.total
            if let i = target {
                let total = next.holdings[i].cost + max(basis, 0)
                next.holdings[i].shares += trade.shares
                next.holdings[i].unitCost = total / next.holdings[i].shares
            } else {
                let strategy = funds.first(where: { $0.id == trade.symbol })?.strategy ?? .unclassified
                let unit: Double = trade.shares > 0 ? max(basis, 0.0) / trade.shares : 0.0
                var holding = Holding(symbol: trade.symbol, name: trade.name.isEmpty ? trade.symbol : trade.name, shares: trade.shares, unitCost: unit, broker: trade.broker, strategy: strategy)
                // The sale had taken the whole holding: its 配息 still point at it, so the one brought back takes its id.
                let ids = Set(next.holdings.map(\.id))
                if let earlier = next.dividends.first(where: { $0.symbol == trade.symbol && $0.holdingID.map { !ids.contains($0) } == true })?.holdingID {
                    holding.id = earlier
                }
                next.holdings.append(holding)
            }
        case .adjust, .remove, .brokerImport:
            return nil
        }
        return nil
    }
    func refreshOfficial() async {
        await ensureSideFiles()
        guard !officialRefreshing else { return }
        officialRefreshing = true; defer { officialRefreshing = false }
        do {
            let markets = Dictionary(uniqueKeysWithValues: (catalog?.funds ?? Fund.starters).map { ($0.id, $0.market ?? "") })
            if Connectivity.forcedOffline { throw AppDataError("目前沒有網路，先顯示上次的配息資料。") }
            var fresh = try await OfficialDividends.fetch(merging: official, markets: markets)
            fresh.fetchedAt = Date()
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(fresh).write(to: url.appendingPathExtension("official"), options: .atomic)
            official = overlaid(fresh); officialMessage = "已更新官方配息資料。"; officialFailed = false
        } catch {
            officialMessage = error is URLError ? "無法更新官方配息資料，保留原本資料。\(error.localizedDescription)" : error.localizedDescription
            officialFailed = true
            CrashReporting.capture(error, context: "dividends", offline: Connectivity.shared.offline)
        }
    }
    /// Announcements shown on top of the record for this launch only; nothing is saved. `--demo-store`'s 「即將除息」
    /// (`DemoArguments.seedStore`), which is the only caller.
    func showOfficial(_ extra: [String: [OfficialDistribution]]) {
        for (symbol, events) in extra { officialExtra[symbol, default: []].append(contentsOf: events) }
        official = overlaid(official)
    }
    /// The demo announcements from `showOfficial`, kept so a later cached or refreshed record cannot wipe them.
    private var officialExtra: [String: [OfficialDistribution]] = [:]
    private func overlaid(_ base: OfficialDividends) -> OfficialDividends {
        var next = base
        for (symbol, events) in officialExtra {
            var list = next.events[symbol] ?? []
            for event in events where !list.contains(where: { $0.ex == event.ex }) { list.append(event) }
            next.events[symbol] = list
        }
        return next
    }
    func saveDaily() {
        guard let daily else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? JSONEncoder().encode(daily).write(to: url.appendingPathExtension("daily"), options: .atomic)
    }
    /// The backup's file name says what it is and when: 「存股獸備份-2026-12-06.json」. A second export the same day
    /// replaces the first in the temporary folder; the share sheet has already taken the earlier one.
    static func backupName(on date: Date = Date()) -> String { "存股獸備份-\(DataChecks.day(date)).json" }
    func export() throws -> URL {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(Self.backupName())
        // Preserve recoverable bytes when decoding failed; never export an empty replacement.
        // Price histories are left out: they can be fetched again and would make the backup too large to import.
        // 到價提醒 come from their own file and travel in the backup's `alerts` field, as before.
        var records = data; records.histories = nil; records.alerts = alerts.isEmpty ? nil : alerts
        var bytes = readFailure ? try Data(contentsOf: url) : try JSONEncoder().encode(records)
        // The holdings history is part of a backup, but a backup over 5 MB cannot be imported: when it is the
        // history that makes it too large, fewer days of each ETF are kept (the newest), down to none.
        if !readFailure {
            for days in [6, 3, 1, 0] where bytes.count > 5_000_000 {
                records.componentHistory = data.componentHistory?.mapValues { Array($0.sorted { $0.date > $1.date }.prefix(days)) }.filter { !$0.value.isEmpty }
                bytes = try JSONEncoder().encode(records)
            }
        }
        try bytes.write(to: file, options: .atomic)
        return file
    }
    /// What an import left out, for the message that follows it.
    struct ImportSummary: Equatable {
        /// The backup had game progress and this phone already has its own: the phone's was kept.
        var gameSkipped = false
        static let done = "匯入完成，匯入前資料已保存於復原副本。"
        static let gameKept = "遊戲進度沒有匯入：這支手機已經有進度。"
        var message: String { gameSkipped ? Self.done + Self.gameKept : Self.done }
    }
    @discardableResult func importBackup(_ bytes: Data) throws -> ImportSummary {
        let incoming = try BackupImport.decode(bytes)
        // Merge by stable IDs; incoming records update matches, existing unmatched records are retained.
        var next = data
        for item in incoming.holdings {
            if let i = next.holdings.firstIndex(where: { $0.id == item.id }) { next.holdings[i] = item } else { next.holdings.append(item) }
        }
        for item in incoming.dividends {
            if let i = next.dividends.firstIndex(where: { $0.id == item.id }) { next.dividends[i] = item } else { next.dividends.append(item) }
        }
        for item in incoming.trades ?? [] {
            if next.trades == nil { next.trades = [] }
            if let i = next.trades?.firstIndex(where: { $0.id == item.id }) { next.trades?[i] = item } else { next.trades?.append(item) }
        }
        next.favorites.formUnion(incoming.favorites)
        next.combo = incoming.combo ?? next.combo
        next.comparison = incoming.comparison ?? next.comparison
        next.quickDCA = incoming.quickDCA ?? next.quickDCA
        next.legacyPlan = incoming.legacyPlan ?? next.legacyPlan
        next.legacyPrices = (next.legacyPrices ?? [:]).merging(incoming.legacyPrices ?? [:]) { _, new in new }
        next.legacyDividends = (next.legacyDividends ?? [:]).merging(incoming.legacyDividends ?? [:]) { _, new in new }
        next.components = (next.components ?? [:]).merging(incoming.components ?? [:]) { _, new in new }
        for snapshot in (incoming.componentHistory ?? [:]).values.joined() { next.remember(snapshot) }
        // The backup's alerts join the ones here, in the alerts' own file (saved below, once the records are).
        var alertBook = Portfolio(); alertBook.alerts = alerts
        alertBook.mergeAlerts(incoming.alerts ?? [])
        next.histories = (next.histories ?? [:]).merging(incoming.histories ?? [:]) { _, new in new }
        next.fees = (next.fees ?? [:]).merging(incoming.fees ?? [:]) { _, new in new }
        // Restore missing cached quotes; retain quotes already on this device.
        for (symbol, quote) in incoming.quotes where next.quotes[symbol] == nil { next.quotes[symbol] = quote }
        // Game progress (level, streak, cards, the months behind 月報 and 年報): a phone with none yet takes the
        // backup's whole; one that has its own keeps it untouched and the message says so.
        let game = GameState.afterImport(local: data.game, incoming: incoming.game)
        next.game = game.game
        withDividendSeason(&next, now: Date())
        try saveRecovery()
        // The backup's progress is taken as it is: nothing is unlocked or celebrated for it.
        try commit(next, unlocking: false)
        // The lobby shows the restored numbers as they are, without replaying them (spec 5.3); reset with the records, so a
        // failing alerts save below cannot leave a snapshot that would replay them.
        LobbyShownStore().reset()
        let merged = alertBook.alerts ?? []
        if merged != alerts { try saveAlerts(merged) }
        return ImportSummary(gameSkipped: game.skipped)
    }
    func saveRecovery() throws {
        guard !readFailure else { throw StoreError.unsupportedBackup }
        if FileManager.default.fileExists(atPath: url.path) {
            let directory = url.deletingLastPathComponent().appendingPathComponent("Recovery")
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try Data(contentsOf: url).write(to: directory.appendingPathComponent("before-import-\(UUID().uuidString).json"), options: [.atomic, .completeFileProtection])
        }
    }
    /// 雲端同步's first sign-in: the copy about to be replaced (this phone's, or the cloud's), saved in the same
    /// recovery folder as a backup file that 匯入 reads, 到價提醒 included.
    func saveRecoveryCopy(_ records: Portfolio, label: String) throws {
        let directory = url.deletingLastPathComponent().appendingPathComponent("Recovery")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try JSONEncoder().encode(records).write(to: directory.appendingPathComponent("before-\(label)-\(UUID().uuidString).json"), options: [.atomic, .completeFileProtection])
    }
    /// The recovery copies on this phone, newest first, at most `limit`. A file that cannot be read back as a backup is
    /// left out: it could not be restored either.
    func recoveryCopies(limit: Int = 20) -> [RecoveryCopy] {
        let directory = url.deletingLastPathComponent().appendingPathComponent("Recovery")
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        let dated = files.filter { $0.pathExtension == "json" }.map { file in
            (file: file, date: (try? file.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? .distantPast)
        }
        var copies: [RecoveryCopy] = []
        for item in dated.sorted(by: { $0.date > $1.date }) where copies.count < limit {
            guard let bytes = try? Data(contentsOf: item.file), let records = try? BackupImport.decode(bytes) else { continue }
            let counts = RecoveryCopy.Counts(holdings: records.holdings.count, dividends: records.dividends.count, trades: records.trades?.count ?? 0)
            copies.append(RecoveryCopy(url: item.file, date: item.date, label: RecoveryCopy.label(fileName: item.file.lastPathComponent), counts: counts))
        }
        return copies
    }
    /// 還原 a recovery copy: imported like a backup file (`importBackup`), so what is here now is saved as a recovery
    /// copy first and nothing on this phone is lost.
    @discardableResult func restoreRecovery(_ copy: RecoveryCopy) throws -> ImportSummary {
        try importBackup(Data(contentsOf: copy.url))
    }
    /// 登出 or 刪除帳號 with 「清除這支手機的資料」: the records and the alerts emptied (caches go with them).
    func clearAll() throws {
        try commit(Portfolio())
        if !alerts.isEmpty { try saveAlerts([]) }
        LobbyShownStore().reset()
    }
    /// `automatic` (at launch) skips the three requests when today's list is already on the device; the 立即更新 buttons always fetch.
    func refreshCatalog(automatic: Bool = false) async {
        await ensureSideFiles()
        guard !catalogRefreshing, !(automatic && catalog?.fetchedDay == DataChecks.day()) else { return }
        catalogRefreshing = true; defer { catalogRefreshing = false }
        do {
            if Connectivity.forcedOffline { throw AppDataError("目前沒有網路，先顯示上次的 ETF 名單。") }
            var next = try await CatalogAPI.fetch(previous: catalog)
            next.fetchedAt = Date()
            if let old = catalog {
                guard next.listedDate >= old.listedDate else { throw AppDataError("新取得的資料日期比目前舊，未覆寫。") }
                for market in ["TWSE", "TPEx"] {
                    guard Double(next.funds.filter { $0.market == market }.count) >= Double(old.funds.filter { $0.market == market }.count) * 0.8 else { throw AppDataError("名單數量異常減少，保留原有清單。") }
                }
            }
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(next).write(to: url.appendingPathExtension("catalog"), options: .atomic)
            catalog = next; catalogPublished = true; catalogMessage = "已更新上市與上櫃 ETF 名單。"; catalogFailed = false
        } catch { catalogMessage = error.localizedDescription; catalogFailed = true; CrashReporting.capture(error, context: "catalog", offline: Connectivity.shared.offline) }
    }
    /// Saves an ETF's holdings as its current ones and files them in its history (12 newest dates, one per date).
    func saveComponents(_ value: ComponentSnapshot) throws { try value.validate(); var next = data; if next.components == nil { next.components = [:] }; next.components?[value.symbol] = value; next.remember(value); try commit(next) }
    /// The holdings saved for an ETF over time, newest first; at most `Portfolio.historyLimit` dates.
    func componentHistory(for symbol: String) -> [ComponentSnapshot] { (data.componentHistory?[symbol] ?? []).sorted { $0.date > $1.date } }
    func saveHistory(_ value: PriceHistory) throws { try value.validate(); var next = data; if next.histories == nil { next.histories = [:] }; next.histories?[value.symbol] = value; try commit(next) }
    func saveFee(_ value: FeeRecord) throws { try value.validate(); var next = data; if next.fees == nil { next.fees = [:] }; next.fees?[value.symbol] = value; try commit(next) }
    /// `inline`: a failure is kept in `quoteFailure` for the page's own LoadFailed instead of the app-wide alert.
    /// `quiet` (到價提醒's own check, which nobody asked for by hand): the quotes are refreshed and saved the same way,
    /// but nothing is said on screen and nothing is reported, whatever happens.
    func refresh(symbols: [String]? = nil, inline: Bool = false, quiet: Bool = false) async {
        await ensureSideFiles()
        guard beginRefresh(quiet: quiet) else { return }
        defer { endRefresh(quiet: quiet) }
        if !quiet { message = nil }
        if inline { quoteFailure = nil }
        let started = Date()
        do {
            let key = try SecureKey.read()
            let targets = Array(Set(symbols ?? data.holdings.map(\.symbol))).sorted()
            guard !targets.isEmpty else { if !quiet { message = "請先新增持有，或到單檔 ETF 頁面更新報價。" }; return }
            // Offline, the bar at the top already says so: only a page's own LoadFailed hears about it, never the alert.
            if Connectivity.forcedOffline { if inline { throw AppDataError("目前沒有網路，先顯示上次的報價。") } else { return } }
            var fetched: [String: Quote] = [:]
            if key.isEmpty {
                // No Fugle key: the latest trading day's closes from the exchanges' open data, saved where newer.
                guard await refreshDaily(manual: true), let closes = daily?.quotes else { throw AppDataError("暫時取不到收盤資料，保留上次報價。") }
                let wanted = Set(targets)
                guard wanted.contains(where: { closes[$0] != nil }) else { throw AppDataError("目前沒有這些代號的收盤資料，保留上次報價。") }
                fetched = closes.filter { wanted.contains($0.key) && $0.value.fetchedAt > (data.quotes[$0.key]?.fetchedAt ?? .distantPast) }
                guard !fetched.isEmpty else { if !quiet { message = "收盤資料已是最新（\((daily?.day ?? "").replacingOccurrences(of: "-", with: "/"))）。" }; return }
            } else {
                // In a list, prices streamed in the last minute are already current. PublicHTTP spaces the requests so
                // they stay within the plan together with live polling; what arrived before an error is still kept.
                let stale = targets.count == 1 ? targets : targets.filter { (liveQuotes[$0]?.fetchedAt.timeIntervalSinceNow ?? -.infinity) < -60 }
                do {
                    for symbol in stale { fetched[symbol] = try await Fugle.quote(symbol: symbol, key: key, currency: data.quotes[symbol]?.currency) }
                } catch {
                    if !fetched.isEmpty { try? keepFetched(fetched, since: started) }
                    throw error
                }
            }
            try keepFetched(fetched, since: started)
        } catch {
            if quiet { return }
            // Only the detail page's LoadFailed (inline) is reported; the app-wide alert path is not a load failure page.
            if inline { quoteFailure = error.localizedDescription; CrashReporting.capture(error, context: "market", offline: Connectivity.shared.offline) } else { message = error.localizedDescription }
        }
    }
    /// Takes the turn for a refresh; false when it has to be skipped. One asked for by hand waits only for another
    /// asked for by hand. A quiet one is nobody's request, so it gives way to any refresh already running, and it
    /// leaves `refreshing` alone. The two kinds may then overlap: each saves through `keepFetched`, which merges into
    /// the records as they are at that moment and keeps the later price of each code, so neither undoes the other.
    func beginRefresh(quiet: Bool) -> Bool {
        if quiet {
            guard !fetchingQuotes else { return false }
            quietRefreshing = true
        } else {
            guard !refreshing else { return false }
            refreshing = true
        }
        return true
    }
    func endRefresh(quiet: Bool) { if quiet { quietRefreshing = false } else { refreshing = false } }
    /// Saves refreshed quotes, merged into the current data since the user may have edited holdings meanwhile.
    /// Trial-match prices only show (through liveQuotes) and are never saved as the day's price.
    /// A quote already saved that was fetched later stays: of two refreshes that overlap, the slower one may finish
    /// last with the older price, and the price on screen must not go back to it.
    func keepFetched(_ fetched: [String: Quote], since started: Date) throws {
        let trial = fetched.filter { $0.value.trial == true }
        // A real trade streamed in while the requests were running, or anything newer, is kept.
        if !trial.isEmpty { liveQuotes.merge(trial) { old, new in (old.trial != true && old.date == new.date && old.fetchedAt >= started) || old.fetchedAt > new.fetchedAt ? old : new } }
        var next = data
        next.quotes.merge(fetched.filter { $0.value.trial != true }) { saved, refreshed in saved.fetchedAt > refreshed.fetchedAt ? saved : refreshed }
        try commit(next)
    }
}
/// A copy of the records saved in the Recovery folder before an import or a first cloud sign-in replaced them
/// (`PortfolioStore.recoveryCopies`), for 備份與還原 to list and restore.
struct RecoveryCopy: Identifiable, Equatable {
    struct Counts: Equatable {
        var holdings = 0
        var dividends = 0
        var trades = 0
    }
    let url: URL
    /// When the copy was saved.
    let date: Date
    /// What it was saved before: 「匯入前」, 「同步前的手機資料」 or 「同步前的雲端資料」.
    let label: String
    let counts: Counts
    var id: URL { url }

    /// The label for a recovery file's name, "before-<kind>-<UUID>.json" (`saveRecovery`, `saveRecoveryCopy`).
    static func label(fileName: String) -> String {
        var kind = fileName.hasSuffix(".json") ? String(fileName.dropLast(5)) : fileName
        if kind.hasPrefix("before-") { kind = String(kind.dropFirst(7)) }
        // The UUID (36 characters) and the dash before it.
        if kind.count > 37 { kind = String(kind.dropLast(37)) }
        switch kind {
        case "import": return "匯入前"
        case "cloud-sync": return "同步前的手機資料"
        case "cloud-copy": return "同步前的雲端資料"
        default: return "復原副本"
        }
    }
}
enum SecureKey {
    private static let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "ETFToGo.Fugle", kSecAttrAccount as String: "personal-api-key"]
    static func save(_ key: String) throws {
        let bytes = Data(key.trimmingCharacters(in: .whitespacesAndNewlines).utf8)
        if bytes.isEmpty { try remove(); return }
        let status = SecItemUpdate(query as CFDictionary, [kSecValueData as String: bytes] as CFDictionary)
        if status == errSecItemNotFound {
            var add = query; add[kSecValueData as String] = bytes; add[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            let result = SecItemAdd(add as CFDictionary, nil); guard result == errSecSuccess else { throw StoreError.keychain(result) }
        } else if status != errSecSuccess { throw StoreError.keychain(status) }
    }
    static func read() throws -> String {
        var q = query; q[kSecReturnData as String] = true; q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?; let status = SecItemCopyMatching(q as CFDictionary, &item)
        if status == errSecItemNotFound { return "" }
        guard status == errSecSuccess, let bytes = item as? Data else { throw StoreError.keychain(status) }
        return String(data: bytes, encoding: .utf8) ?? ""
    }
    static func remove() throws { let result = SecItemDelete(query as CFDictionary); guard result == errSecSuccess || result == errSecItemNotFound else { throw StoreError.keychain(result) } }
}
extension Fugle {
    /// The ticker request for the trading currency is skipped when it is already known.
    static func quote(symbol: String, key: String, currency known: String? = nil) async throws -> Quote {
        guard symbol.range(of: "^[0-9A-Z]{4,8}$", options: .regularExpression) != nil else { throw StoreError.invalidQuote }
        let url = URL(string: "https://api.fugle.tw/marketdata/v1.0/stock/intraday/quote/\(symbol)")!
        let bytes = try await PublicHTTP.get(url, key: key)
        if let known, known != "UNKNOWN" { var quote = try decode(bytes, expectedSymbol: symbol); quote.currency = known; return quote }
        struct Ticker: Decodable { let symbol: String; let tradingCurrency: String? }
        let ticker = try JSONDecoder().decode(Ticker.self, from: await PublicHTTP.get(URL(string: "https://api.fugle.tw/marketdata/v1.0/stock/intraday/ticker/\(symbol)")!, key: key))
        guard ticker.symbol == symbol else { throw StoreError.invalidQuote }
        var quote = try decode(bytes, expectedSymbol: symbol)
        quote.currency = ticker.tradingCurrency ?? "UNKNOWN"
        return quote
    }
}
