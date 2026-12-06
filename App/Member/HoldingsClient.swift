import Foundation

/// The network behind `HoldingsClient`; tests inject a fake.
protocol HoldingsTransport: Sendable {
    func get(_ url: URL) async throws -> Data
    /// POST with a JSON body, or with no body at all (`json` nil).
    func post(_ url: URL, json: Data?) async throws -> Data
}

struct PublicHoldingsTransport: HoldingsTransport {
    func get(_ url: URL) async throws -> Data { try await PublicHTTP.get(url, accept: "*/*") }
    func post(_ url: URL, json: Data?) async throws -> Data { try await PublicHTTP.post(url, json: json) }
}

/// A request that did not get an answer (no connection, an HTTP status other than 200, a refused address).
private struct RequestFailed: Error { let cause: Error }

/// What is reported when a fund company's page fails: which company and what kind of failure, with the HTTP status
/// or the URLError code. It holds nothing from the request or the answer, so no ETF code can ride along.
struct HoldingsFailure: Error, CustomNSError, LocalizedError, Equatable {
    enum Kind: String { case http, network, request, parse }
    let issuer: Issuer
    let kind: Kind
    /// The HTTP status (`http`) or the URLError code (`network`); 0 otherwise.
    let code: Int

    init(issuer: Issuer, kind: Kind, code: Int = 0) { self.issuer = issuer; self.kind = kind; self.code = code }

    /// `error` as the client met it: a failed request, or anything else, which is an answer that did not parse.
    fileprivate init(issuer: Issuer, error: Error) {
        guard let failed = error as? RequestFailed else { self.init(issuer: issuer, kind: .parse); return }
        if case .http(let status)? = failed.cause as? StoreError {
            self.init(issuer: issuer, kind: .http, code: status)
        } else if let url = failed.cause as? URLError {
            self.init(issuer: issuer, kind: .network, code: url.code.rawValue)
        } else {
            self.init(issuer: issuer, kind: .request)
        }
    }

    static var errorDomain: String { "ETFToGo.Holdings" }
    var errorCode: Int { code }
    var errorUserInfo: [String: Any] { [:] }
    var errorDescription: String? { "holdings \(issuer.rawValue) \(kind.rawValue) \(code)" }
}

/// An ETF's holdings (成分股與權重). The fund company's own public page comes first (元大, 國泰, 富邦, 群益, 復華, 中信,
/// told apart by the fund's name); 富果 when a key is saved and the company is not one of the six or its page fails.
/// Requests carry only the ETF code, the company's own id for it and a date. One download per ETF per Taipei day:
/// after that the copy on the phone is returned.
actor HoldingsClient {
    static let shared = HoldingsClient()

    /// Thrown when the fund is not from one of the six companies and no 富果 key is saved (`unsupportedMessage` adds
    /// the company's name, when known, and the way around it).
    static let unsupported = "這家投信暫不支援"

    /// 「統一投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。」: which company, and that a 富果 key
    /// fills the gap (ACTIVE-ISSUERS). A name that names no known company gets the plain message with the same hint.
    static func unsupportedMessage(fundName: String) -> String {
        let hint = "；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。"
        guard let company = IssuerDirectory.companyName(forFundName: fundName) else { return unsupported + hint }
        return "\(company)暫不支援" + hint
    }

    /// The bundled ETF list by code, for `isSupported(symbol:)` when no name is given.
    /// Built in typed steps: `?? []` and a tuple-making map inside the generic Dictionary initializer are slow for the
    /// type checker.
    private static let bundledByCode: [String: Fund] = {
        let funds: [Fund] = CatalogSnapshot.bundled()?.funds ?? []
        let pairs: [(String, Fund)] = funds.map { (fund: Fund) -> (String, Fund) in (fund.id, fund) }
        return Dictionary(pairs, uniquingKeysWith: { (first: Fund, _: Fund) -> Fund in first })
    }()

    /// Whether this ETF's holdings can be read from its fund company's own page, with no 富果 key: a stock ETF from one
    /// of the six companies. `fundName` and `fundType` default to the bundled ETF list's; an ETF missing from it is
    /// not supported. A bond ETF is not (it has no stock holdings). With a 富果 key saved any ETF may still be read.
    static func isSupported(symbol: String, fundName: String? = nil, fundType: String? = nil) -> Bool {
        guard DataChecks.code(symbol) else { return false }
        let listed = bundledByCode[symbol]
        guard let name = fundName ?? listed?.name else { return false }
        if IssuerDirectory.isBondFund(symbol: symbol, fundType: fundType ?? listed?.fundType) { return false }
        return IssuerDirectory.issuer(forFundName: name) != nil
    }
    /// Thrown when the company's page could not be read (and 富果 could not step in).
    static let unavailable = "暫時取不到，稍後再試"

    /// What was downloaded, and on which Taipei day.
    private struct Kept: Codable { var day: String; var snapshot: ComponentSnapshot }

    private static let lookupLife: TimeInterval = 30 * 86_400
    /// After a company's page fails for an ETF, that ETF is not asked for again for this long.
    static let cooldown: TimeInterval = 30 * 60

    private let transport: HoldingsTransport
    private let root: URL
    private let defaults: UserDefaults
    private let minInterval: TimeInterval
    private let clock: @Sendable () -> Date
    private let fugleKeySaved: @Sendable () -> Bool
    private let fugle: @Sendable (String) async throws -> ComponentSnapshot
    private let report: @Sendable (Error, Issuer) async -> Void
    private let deviceOffline: @Sendable () async -> Bool
    /// Downloads under way, by ETF code: a second caller waits for the first one's answer.
    private var running: [String: Task<ComponentSnapshot, Error>] = [:]
    /// When the next request may start.
    private var nextSlot = Date.distantPast

    /// `report` gets a fund company's failure as a `HoldingsFailure` (the company and the kind of failure; never the
    /// ETF, the address asked or anything from the answer); the default sends it to the load-failure reporter.
    /// `deviceOffline`: whether the phone has no network right now (the app's own 離線中).
    init(transport: HoldingsTransport = PublicHoldingsTransport(), root: URL? = nil, defaults: UserDefaults = .standard,
         minInterval: TimeInterval = 0.5, clock: @escaping @Sendable () -> Date = { Date() },
         fugleKeySaved: @escaping @Sendable () -> Bool = { !((try? SecureKey.read()) ?? "").isEmpty },
         fugle: @escaping @Sendable (String) async throws -> ComponentSnapshot = { try await Fugle.components(symbol: $0) },
         report: @escaping @Sendable (Error, Issuer) async -> Void = { error, issuer in
             let offline = await MainActor.run { Connectivity.shared.offline }
             CrashReporting.capture(error, context: "holdings:\(issuer.rawValue)", offline: offline)
         },
         deviceOffline: @escaping @Sendable () async -> Bool = { await MainActor.run { Connectivity.shared.offline } }) {
        self.transport = transport
        self.root = root ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("holdings", isDirectory: true)
        self.defaults = defaults
        self.minInterval = minInterval
        self.clock = clock
        self.fugleKeySaved = fugleKeySaved
        self.fugle = fugle
        self.report = report
        self.deviceOffline = deviceOffline
    }

    /// The holdings of `symbol`. `fundName` is the fund's short name from the ETF list (「元大台灣50」,
    /// 「主動群益台灣強棒」): it tells which company to ask. `fundType` is the catalogue's type for it, when it has one.
    /// A bond ETF has no stock holdings to show: that is said at once (`IssuerDirectory.bondFund`), with no request,
    /// no report and no pause.
    func components(symbol: String, fundName: String, fundType: String? = nil) async throws -> ComponentSnapshot {
        guard DataChecks.code(symbol) else { throw AppDataError("ETF 代號格式不符。") }
        guard !IssuerDirectory.isBondFund(symbol: symbol, fundType: fundType) else { throw AppDataError(IssuerDirectory.bondFund) }
        let today = DataChecks.day(clock())
        if let kept = kept(symbol), kept.day == today { return kept.snapshot }
        if let task = running[symbol] { return try await task.value }
        // A company's page failed for this ETF in the last half hour: nobody is asked again yet, nothing is reported.
        if let failed = defaults.object(forKey: Self.failedKey(symbol)) as? Double,
           (0..<Self.cooldown).contains(clock().timeIntervalSinceReferenceDate - failed) {
            throw AppDataError(Self.unavailable)
        }
        let task = Task { try await self.load(symbol: symbol, fundName: fundName, today: today) }
        running[symbol] = task
        defer { running[symbol] = nil }
        // The caller that started the download can cancel it; the requests stop with it.
        return try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
    }

    private func load(symbol: String, fundName: String, today: String) async throws -> ComponentSnapshot {
        let snapshot: ComponentSnapshot
        if let issuer = IssuerDirectory.issuer(forFundName: fundName) {
            snapshot = try await fromCompany(issuer, symbol)
        } else if fugleKeySaved() {
            // 富果's own messages (金鑰無效, 方案沒有權限…) say more than 暫時取不到, so they pass through.
            snapshot = try await fugle(symbol)
        } else {
            throw AppDataError(Self.unsupportedMessage(fundName: fundName))
        }
        guard snapshot.symbol == symbol else { throw AppDataError(Self.unavailable) }
        defaults.removeObject(forKey: Self.failedKey(symbol))
        keep(Kept(day: today, snapshot: snapshot), symbol: symbol)
        return snapshot
    }

    /// The company's own page, then 富果 when it fails and a key is saved. A failure is reported once (the company and
    /// the kind of failure only; never a phone that could not reach it) and starts the half-hour pause. A cancelled
    /// download does neither, and a phone with no network (`isOffline`) starts no pause: the next call, with the
    /// network back, asks again at once. A timeout, a failed DNS lookup or a refused connection is not that: the
    /// company's site may be down, so the pause starts like after any other failure.
    private func fromCompany(_ issuer: Issuer, _ symbol: String) async throws -> ComponentSnapshot {
        do {
            return try await chain(issuer, symbol)
        } catch {
            if Self.isCancellation(error) { throw error }
            if Task.isCancelled { throw CancellationError() }
            let cause = (error as? RequestFailed)?.cause ?? error
            // No network is the phone's trouble, not the company's: it neither drops the saved id nor starts the pause.
            let offline = await isOffline(cause)
            // The saved id may have gone stale; the next try (after the pause) asks the company for it again.
            if !offline { defaults.removeObject(forKey: Self.lookupKey(issuer, symbol)) }
            // Reported as everywhere else: not when the phone could not reach the server.
            if CrashReportGate.isReportable(cause) { await report(HoldingsFailure(issuer: issuer, error: error), issuer) }
            if fugleKeySaved(), let rescued = try? await fugle(symbol) { return rescued }
            if Task.isCancelled { throw CancellationError() }
            if !offline { defaults.set(clock().timeIntervalSinceReferenceDate, forKey: Self.failedKey(symbol)) }
            throw AppDataError(Self.unavailable)
        }
    }

    /// The phone itself has no network: the request says so (no connection, or mobile data switched off for the
    /// app), or the app already knows it is offline.
    private func isOffline(_ cause: Error) async -> Bool {
        if let code = (cause as? URLError)?.code, code == .notConnectedToInternet || code == .dataNotAllowed { return true }
        return await deviceOffline()
    }

    /// The download was called off (the task, or the request under it): not a failure of anybody's page.
    private static func isCancellation(_ error: Error) -> Bool {
        error is CancellationError || (error as? URLError)?.code == .cancelled
    }

    private static func failedKey(_ symbol: String) -> String { "holdings.failed.\(symbol)" }

    // MARK: The six companies

    /// One company's requests, in the order its own site makes them.
    private func chain(_ issuer: Issuer, _ symbol: String) async throws -> ComponentSnapshot {
        switch issuer {
        case .yuanta:
            let body = try await get("https://etfapi.yuantaetfs.com/ectranslation/api/bridge?APIType=ETFAPI&FuncId=PCF/Daily&ticker=\(symbol)")
            return try IssuerHoldings.yuanta(body, symbol: symbol)

        case .cathay:
            let api = "https://cwapi.cathaysite.com.tw/api/ETF/"
            let code = try await lookup(issuer, symbol) {
                IssuerHoldings.cathayFundCode(try await self.get(api + "GetETFList?Keyword=\(symbol)"), symbol: symbol)
            }
            let fund = Self.escaped(code)
            // The holdings list has no date of its own: the fund's latest day is asked for first.
            guard let day = IssuerHoldings.cathayAssetsDate(try await get(api + "GetETFAssets?FundCode=\(fund)")) else {
                throw AppDataError("國泰投信持股資料格式不符（缺少資料日期）")
            }
            let body = try await get(api + "GetETFDetailStockList?FundCode=\(fund)&SearchDate=\(day)")
            return try IssuerHoldings.cathay(body, symbol: symbol, date: day)

        case .fubon:
            let body = try await get("https://websys.fsit.com.tw/FubonETF/Fund/Assets.aspx?stkId=\(symbol)")
            return try IssuerHoldings.fubon(Self.page(body), symbol: symbol)

        case .capital:
            let api = "https://www.capitalfund.com.tw/CFWeb/api/etf/"
            let fundNo = try await lookup(issuer, symbol) {
                IssuerHoldings.capitalFundNo(try await self.post(api + "items", nil), symbol: symbol)
            }
            let body = try await post(api + "buyback", ["fundId": fundNo, "date": NSNull()])
            return try IssuerHoldings.capital(body, symbol: symbol)

        case .fhtrust:
            let id = try await lookup(issuer, symbol) {
                IssuerHoldings.fhtrustFundID(Self.page(try await self.get("https://www.fhtrust.com.tw/ETF/etf_list")), symbol: symbol)
            }
            let fund = Self.escaped(id)
            // The date keeps its slashes: qDate=2026/11/13.
            return try await newestDay({ day in try await self.get("https://www.fhtrust.com.tw/api/assets?fundID=\(fund)&qDate=\(day)") },
                                       parse: { try IssuerHoldings.fhtrust($0, symbol: symbol) })

        case .ctbc:
            let api = "https://www.ctbcinvestments.com.tw/API/"
            let site = "www.ctbcinvestments.com"
            let hello = try await post(api + "home/AuthToken?token=" + Self.escaped(site), ["token": site])
            guard let token = IssuerHoldings.ctbcToken(hello) else { throw AppDataError("中國信託投信持股資料格式不符（缺少連線代碼）") }
            // In the address the token is percent-encoded (it can hold + / =); in the body it goes as it came.
            let query = "?token=" + Self.escaped(token)
            let fid = try await lookup(issuer, symbol) {
                IssuerHoldings.ctbcFID(try await self.post(api + "etf/ETFList" + query, ["token": token, "IsWithETF": "Y"]), symbol: symbol)
            }
            return try await newestDay({ day in
                try await self.post(api + "etf/ETFHoldingWeight" + query, ["token": token, "FID": fid, "StartDate": day])
            }, parse: { try IssuerHoldings.ctbc($0, symbol: symbol) })
        }
    }

    /// How far back `newestDay` looks: 農曆年 closes the market for six days or more in a row, a weekend on each side.
    static let daysBack = 12

    /// 復華 and 中信 answer for one day at a time and have nothing on a day without trading: today first, then up to
    /// `daysBack` days back ("yyyy/MM/dd", Taipei). Only an answer that does not parse moves on to the day before; a
    /// request that fails ends the search.
    private func newestDay(_ fetch: (String) async throws -> Data,
                           parse: (Data) throws -> ComponentSnapshot) async throws -> ComponentSnapshot {
        let now = clock()
        var last: Error = AppDataError(Self.unavailable)
        for back in 0...Self.daysBack {
            let date = GameRules.taipei.date(byAdding: .day, value: -back, to: now) ?? now
            let body = try await fetch(DataChecks.day(date).replacingOccurrences(of: "-", with: "/"))
            do { return try parse(body) } catch { last = error }
        }
        throw last
    }

    // MARK: Fund ids

    private static func lookupKey(_ issuer: Issuer, _ symbol: String) -> String { "holdings.lookup.\(issuer.rawValue).\(symbol)" }

    /// The company's own id for the ETF: the saved one while it is under 30 days old, else `find` asks for it.
    private func lookup(_ issuer: Issuer, _ symbol: String, find: () async throws -> String?) async throws -> String {
        let key = Self.lookupKey(issuer, symbol)
        let now = clock().timeIntervalSinceReferenceDate
        if let saved = defaults.dictionary(forKey: key), let id = saved["id"] as? String, !id.isEmpty,
           let at = saved["at"] as? Double, (0..<Self.lookupLife).contains(now - at) {
            return id
        }
        guard let id = try await find(), !id.isEmpty else { throw AppDataError("\(issuer.displayName)的 ETF 清單裡沒有這檔") }
        defaults.set(["id": id, "at": now] as [String: Any], forKey: key)
        return id
    }

    // MARK: Requests

    private func get(_ address: String) async throws -> Data {
        guard let url = URL(string: address) else { throw AppDataError(Self.unavailable) }
        return try await send { try await self.transport.get(url) }
    }

    private func post(_ address: String, _ body: [String: Any]?) async throws -> Data {
        guard let url = URL(string: address) else { throw AppDataError(Self.unavailable) }
        let json = try body.map { try JSONSerialization.data(withJSONObject: $0) }
        return try await send { try await self.transport.post(url, json: json) }
    }

    /// A request that fails is marked as such (`RequestFailed`), so it is told apart from an answer that does not
    /// parse; a cancelled one passes through as it is.
    private func send(_ request: () async throws -> Data) async throws -> Data {
        try await pace()
        do {
            return try await request()
        } catch {
            if Self.isCancellation(error) { throw error }
            throw RequestFailed(cause: error)
        }
    }

    /// At least `minInterval` between the starts of two requests, whichever company they go to.
    private func pace() async throws {
        let now = Date()
        let slot = max(now, nextSlot)
        nextSlot = slot.addingTimeInterval(minInterval)
        let wait = slot.timeIntervalSince(now)
        if wait > 0 { try await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000)) }
    }

    /// A value for a query string: everything but letters, digits and - . _ ~ is percent-encoded.
    static func escaped(_ value: String) -> String {
        let plain = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        return value.addingPercentEncoding(withAllowedCharacters: plain) ?? ""
    }

    /// A page's text: UTF-8, or Big5 when the bytes are not UTF-8 (older 投信 pages).
    static func page(_ bytes: Data) -> String {
        if let text = String(data: bytes, encoding: .utf8) { return text }
        let big5 = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.big5.rawValue)))
        return String(data: bytes, encoding: big5) ?? String(decoding: bytes, as: UTF8.self)
    }

    // MARK: Today's copy

    private func file(_ symbol: String) -> URL { root.appendingPathComponent("\(symbol).json") }

    private func kept(_ symbol: String) -> Kept? {
        guard let bytes = try? Data(contentsOf: file(symbol)), let value = try? JSONDecoder().decode(Kept.self, from: bytes),
              value.snapshot.symbol == symbol, (try? value.snapshot.validate()) != nil else { return nil }
        return value
    }

    /// Best effort: a failed write only means the next call downloads again.
    private func keep(_ value: Kept, symbol: String) {
        guard let bytes = try? JSONEncoder().encode(value) else { return }
        let manager = FileManager.default
        if !manager.fileExists(atPath: root.path) {
            try? manager.createDirectory(at: root, withIntermediateDirectories: true)
            // It can be downloaded again, so it stays out of iCloud and device backups.
            var folder = root
            var values = URLResourceValues(); values.isExcludedFromBackup = true
            try? folder.setResourceValues(values)
        }
        try? bytes.write(to: file(symbol), options: .atomic)
    }
}

extension PortfolioStore {
    /// Downloads an ETF's holdings (`HoldingsClient`) and saves them with their history. A failure throws and leaves
    /// what is saved as it was.
    func refreshComponents(_ symbol: String, client: HoldingsClient = .shared) async throws {
        // Before the offline check: a bond ETF has nothing to download with or without a network.
        if isBondFund(symbol) { throw AppDataError(IssuerDirectory.bondFund) }
        if Connectivity.forcedOffline { throw AppDataError("目前沒有網路，先顯示上次的成分股。") }
        try saveComponents(await client.components(symbol: symbol, fundName: name(for: symbol), fundType: funds.first { $0.id == symbol }?.fundType))
    }

    /// A bond ETF: it has no stock holdings, so it is neither asked for nor counted as one still to fetch.
    func isBondFund(_ symbol: String) -> Bool {
        IssuerDirectory.isBondFund(symbol: symbol, fundType: funds.first { $0.id == symbol }?.fundType)
    }

    /// `HoldingsClient.isSupported` with this store's own ETF list: the name and type the app has for `symbol` now.
    func holdingsSupported(_ symbol: String) -> Bool {
        let fund = funds.first { $0.id == symbol }
        return HoldingsClient.isSupported(symbol: symbol, fundName: name(for: symbol), fundType: fund?.fundType)
    }

    /// The held ETFs whose holdings 持股透視 can still fetch: none saved yet, and not a bond ETF.
    var holdingsToFetch: [String] {
        Array(Set(data.holdings.map(\.symbol))).sorted().filter { data.components?[$0] == nil && isETF($0) && !isBondFund($0) }
    }
}
