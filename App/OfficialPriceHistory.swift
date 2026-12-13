import Foundation

/// 走勢、歷史績效 and 三檔比較 without a 富果 key: the exchanges' daily closes, cash dividends and ETF splits
/// (`OfficialHistoryClient`, cached on the phone and paced at one request every 2 s) turned into an adjusted
/// `PriceHistory` (`OfficialHistory.adjustedCloses`). With a key saved the client asks 富果 first and falls back to
/// the exchanges when 富果 does not answer, so a key is never a prerequisite.
enum OfficialPriceHistory {
    /// The history's source when it was built from the exchanges' data.
    static let source = "證交所／櫃買中心日收盤，依官方除息與分割資料還原"
    static let fugleSource = "富果還原日收盤價"
    /// Added to the source when a close jumps in a way no dividend or known split explains.
    static let suspectNote = "有一段價格跳動無法用除息或分割解釋，可能少了分割資料"
    /// The spans 歷史績效 offers: the exchanges' data is read a month at a time, so the longest wait stays bearable.
    static let officialYears = [1, 3, 5, 10]
    static let fugleYears = [1, 3, 5, 10, 16]
    /// Whether a screen may start a download by itself (走勢's year, 配息's record, a fund's holdings). Not under UI
    /// tests, which never wait on the network, like the catalogue's own automatic refresh.
    static let automatic = !ProcessInfo.processInfo.arguments.contains("--ui-testing")

    /// The history from what the client returned. 富果's bars are adjusted already; the exchanges' are adjusted here.
    static func make(symbol: String, from history: SymbolHistory, today: String = DataChecks.day()) throws -> PriceHistory {
        let points = history.fromFugle
            ? OfficialHistory.adjustedCloses(history.bars, dividends: [], splits: [])
            : OfficialHistory.adjustedCloses(history.bars, dividends: history.dividends, splits: history.splits)
        var source = history.fromFugle ? fugleSource : Self.source
        if history.suspect && !history.fromFugle { source += "（\(suspectNote)）" }
        let value = PriceHistory(symbol: symbol, adjusted: true, points: points.filter { $0.date <= today },
                                 fetchedDay: today, source: source)
        try value.validate()
        return value
    }

    /// From the same month `years` back to the current Taipei month.
    static func window(years: Int, now: Date = Date()) -> (from: YearMonth, to: YearMonth) {
        let to = YearMonth(now)
        var from = to
        for _ in 0..<(max(years, 1) * 12) { from = from.previous() }
        return (from, to)
    }

    /// The listing month from the catalogue, so months before it are not asked for.
    static func listed(_ fund: Fund?) -> YearMonth? {
        guard let date = fund?.listingDate.flatMap({ DataChecks.date($0) }) else { return nil }
        return YearMonth(date)
    }

    /// Downloads what is not on the phone yet and builds the history; 三檔比較 and the loader below use it.
    static func load(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient = .shared,
                     progress: @escaping @Sendable (Double) -> Void = { _ in }) async throws -> PriceHistory {
        let span = window(years: years)
        let raw = try await client.history(symbol: symbol, market: fund?.market, listed: listed(fund),
                                           from: span.from, to: span.to, progress: progress)
        return try make(symbol: symbol, from: raw)
    }

    /// The plain closes, cash dividends and splits (never 富果's adjusted bars), for 填息 and 殖利率歷史位置.
    static func record(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient = .shared,
                       progress: @escaping @Sendable (Double) -> Void = { _ in }) async throws -> SymbolHistory {
        let span = window(years: years)
        return try await client.history(symbol: symbol, market: fund?.market, listed: listed(fund),
                                        from: span.from, to: span.to, fugle: false, progress: progress)
    }

    /// The wait before a download, from `OfficialHistoryClient.estimatedSeconds`.
    static func waitText(_ seconds: Int?) -> String? {
        guard let seconds else { return nil }
        if seconds <= 0 { return "資料已經在手機裡。" }
        if seconds < 60 { return "第一次下載不到 1 分鐘。" }
        return "第一次下載大約 \(Int((Double(seconds) / 60).rounded(.up))) 分鐘，之後會快很多。"
    }

    /// What went wrong, in the app's words.
    static func message(_ error: Error) -> String {
        if let known = error as? AppDataError, known.text == OfficialHistoryClient.notFound { return "找不到這檔的歷史資料。" }
        if error is URLError { return "目前取不到官方資料，稍後再試。" }
        return error.localizedDescription
    }
}

/// One screen's download of a fund's history: progress, the expected wait, and the result. A result is kept for the
/// rest of the app's run (`cached`), but saved with the records only when `save` is asked for (「更新歷史績效」), so
/// browsing funds does not fill the backup with price series.
@MainActor final class PriceHistoryLoader: ObservableObject {
    private static var kept: [String: PriceHistory] = [:]
    /// The adjusted history built on this run for a code, if any.
    static func cached(_ symbol: String) -> PriceHistory? { kept[symbol] }

    @Published private(set) var history: PriceHistory?
    @Published private(set) var running = false
    @Published private(set) var progress = 0.0
    @Published private(set) var error: String?
    /// Seconds still to download for the last span asked about; nil until worked out.
    @Published private(set) var estimate: Int?
    private var task: Task<Void, Never>?
    private var runID = 0

    /// Reads the cache only (no network) to see how long `years` would take.
    func refreshEstimate(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient = .shared) async {
        let span = OfficialPriceHistory.window(years: years)
        let seconds = await client.estimatedSeconds(symbol: symbol, market: fund?.market, listed: OfficialPriceHistory.listed(fund),
                                                    from: span.from, to: span.to)
        estimate = seconds
    }

    /// Starts a download, replacing one under way. `save`: put the result in the records as well.
    func start(symbol: String, fund: Fund?, years: Int, save: Bool, store: PortfolioStore, client: OfficialHistoryClient = .shared) {
        task?.cancel()
        runID += 1
        let id = runID
        running = true; progress = 0; error = nil
        task = Task {
            do {
                let value = try await OfficialPriceHistory.load(symbol: symbol, fund: fund, years: years, client: client) { part in
                    Task { @MainActor in self.report(id, part) }
                }
                guard id == self.runID else { return }
                Self.kept[symbol] = value
                self.history = value
                if save { try store.saveHistory(value) }
                self.running = false
            } catch {
                guard id == self.runID else { return }
                self.running = false
                if Task.isCancelled || error is CancellationError { return }
                self.error = OfficialPriceHistory.message(error)
            }
        }
    }

    /// Stops a download (leaving the page): what finished is cached on the phone for the next try.
    func cancel() {
        task?.cancel(); task = nil
        runID += 1
        running = false
    }

    private func report(_ id: Int, _ value: Double) {
        guard id == runID, running else { return }
        progress = max(progress, min(1, value))
    }
}

/// The plain closes and dividends behind 填息天數, 近 12 個月配息率 (a year) and 殖利率歷史位置 (three years), for one
/// screen. Like `PriceHistoryLoader` it keeps the result for the app's run and saves nothing with the records.
@MainActor final class DividendRecordLoader: ObservableObject {
    private static var kept: [String: SymbolHistory] = [:]

    @Published private(set) var record: SymbolHistory?
    @Published private(set) var running = false
    @Published private(set) var progress = 0.0
    @Published private(set) var error: String?
    /// Seconds still to download for the last span asked about; nil until worked out.
    @Published private(set) var estimate: Int?
    private var task: Task<Void, Never>?
    private var runID = 0

    private static func key(_ symbol: String, _ years: Int) -> String { "\(symbol)#\(years)" }

    /// The record read on this run for `years`, without starting anything.
    func show(symbol: String, years: Int) {
        if let kept = Self.kept[Self.key(symbol, years)] { record = kept }
    }

    /// Reads the cache only (no network) to see how long `years` would take. The exchanges' record is read even
    /// with a 富果 key, so the estimate is worked out as if there were none.
    func refreshEstimate(symbol: String, fund: Fund?, years: Int) async {
        let span = OfficialPriceHistory.window(years: years)
        let probe = OfficialHistoryClient(fugleKeySaved: { false })
        estimate = await probe.estimatedSeconds(symbol: symbol, market: fund?.market, listed: OfficialPriceHistory.listed(fund),
                                                from: span.from, to: span.to)
    }

    /// Starts reading `years` of the fund's official record (a year of it is usually on the phone after 走勢).
    func start(symbol: String, fund: Fund?, years: Int = 1, client: OfficialHistoryClient = .shared) {
        if let kept = Self.kept[Self.key(symbol, years)] { record = kept; return }
        task?.cancel()
        runID += 1
        let id = runID
        running = true; progress = 0; error = nil
        task = Task {
            do {
                let value = try await OfficialPriceHistory.record(symbol: symbol, fund: fund, years: years, client: client) { part in
                    Task { @MainActor in self.report(id, part) }
                }
                guard id == self.runID else { return }
                Self.kept[Self.key(symbol, years)] = value
                self.record = value
                self.running = false
            } catch {
                guard id == self.runID else { return }
                self.running = false
                if Task.isCancelled || error is CancellationError { return }
                self.error = OfficialPriceHistory.message(error)
            }
        }
    }

    func cancel() {
        task?.cancel(); task = nil
        runID += 1
        running = false
    }

    private func report(_ id: Int, _ value: Double) {
        guard id == runID, running else { return }
        progress = max(progress, min(1, value))
    }
}

extension PortfolioStore {
    /// A year of adjusted closes for each held ETF that has none saved, so 資產總覽's chart can be drawn without a
    /// 富果 key. One at a time; a fund that fails is skipped (the chart leaves it out, as before).
    func fillHeldHistories(years: Int = 1, client: OfficialHistoryClient = .shared) async {
        guard OfficialPriceHistory.automatic else { return }
        let held = Array(Set(data.holdings.map(\.symbol))).sorted().filter { isETF($0) && data.histories?[$0] == nil }
        for symbol in held {
            if Task.isCancelled { return }
            let fund = funds.first { $0.id == symbol }
            guard let value = try? await OfficialPriceHistory.load(symbol: symbol, fund: fund, years: years, client: client) else { continue }
            try? saveHistory(value)
        }
    }
}
