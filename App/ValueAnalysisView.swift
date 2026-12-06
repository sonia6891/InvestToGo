import SwiftUI

/// The exchanges' daily 個股本益比、殖利率及股價淨值比 tables and listed-company industries (`ValuationCore`), cached on
/// the phone: the tables for a few hours (they change once a trading day), the industries for a month. Requests carry
/// nothing about the person.
actor ValuationClient {
    static let shared = ValuationClient()

    /// Both exchanges' tables as last fetched. `missing` names an exchange that did not answer that time: its stocks
    /// are simply not in `stocks`, never guessed.
    struct Tables: Codable, Equatable {
        var fetched: Date
        var twseDate: String?
        var tpexDate: String?
        var stocks: [String: StockValuation]
        var missing: [String]
    }

    private struct Companies: Codable {
        var fetched: Date
        var industries: [String: String]
    }

    private let root: URL
    private let fetch: @Sendable (URL) async throws -> Data
    private let clock: @Sendable () -> Date

    init(root: URL? = nil, fetch: @escaping @Sendable (URL) async throws -> Data = { try await PublicHTTP.get($0) },
         clock: @escaping @Sendable () -> Date = { Date() }) {
        self.root = root ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("valuation", isDirectory: true)
        self.fetch = fetch
        self.clock = clock
    }

    /// The latest tables. A copy younger than six hours is used as it is (one hour when an exchange was missing).
    /// When neither exchange answers, the last copy is returned with its own dates; without one, it throws.
    func tables() async throws -> Tables {
        let file = root.appendingPathComponent("tables.json")
        let old: Tables? = read(file)
        let now = clock()
        let life: TimeInterval = old?.missing.isEmpty == false ? 3600 : 6 * 3600
        if let old, now.timeIntervalSince(old.fetched) < life { return old }
        var stocks: [String: StockValuation] = [:]
        var missing: [String] = []
        var twseDate: String?
        var tpexDate: String?
        do {
            let table = try ValuationCore.decodeTWSE(try await fetch(ValuationCore.twseURL))
            twseDate = table.date
            stocks.merge(table.stocks) { first, _ in first }
        } catch {
            if error is CancellationError || Task.isCancelled { throw error }
            missing.append("上市")
        }
        do {
            let table = try ValuationCore.decodeTPEx(try await fetch(ValuationCore.tpexURL))
            tpexDate = table.date
            stocks.merge(table.stocks) { first, _ in first }
        } catch {
            if error is CancellationError || Task.isCancelled { throw error }
            missing.append("上櫃")
        }
        if stocks.isEmpty {
            if let old { return old }
            throw AppDataError("暫時取不到證交所、櫃買中心的個股資料，稍後再試。")
        }
        let value = Tables(fetched: now, twseDate: twseDate, tpexDate: tpexDate, stocks: stocks, missing: missing)
        write(value, to: file)
        return value
    }

    /// Stock code → industry code, from both exchanges' company lists, refreshed once a month.
    func industries() async throws -> [String: String] {
        let file = root.appendingPathComponent("industries.json")
        let old: Companies? = read(file)
        let now = clock()
        if let old, now.timeIntervalSince(old.fetched) < 30 * 86_400 { return old.industries }
        do {
            var codes = try ValuationCore.decodeCompanies(try await fetch(ValuationCore.twseCompaniesURL), market: "TWSE")
            let otc = try ValuationCore.decodeCompanies(try await fetch(ValuationCore.tpexCompaniesURL), market: "TPEx")
            codes.merge(otc) { first, _ in first }
            write(Companies(fetched: now, industries: codes), to: file)
            return codes
        } catch {
            if error is CancellationError || Task.isCancelled { throw error }
            if let old { return old.industries }
            throw error
        }
    }

    private func read<T: Decodable>(_ file: URL) -> T? {
        guard let bytes = try? Data(contentsOf: file) else { return nil }
        return try? JSONDecoder().decode(T.self, from: bytes)
    }

    /// Best effort, like the history cache: a failed write only means the next visit downloads again. Everything
    /// here can be downloaded again, so it stays out of iCloud and device backups.
    private func write<T: Encodable>(_ value: T, to file: URL) {
        guard let bytes = try? JSONEncoder().encode(value) else { return }
        let manager = FileManager.default
        if !manager.fileExists(atPath: root.path) {
            try? manager.createDirectory(at: root, withIntermediateDirectories: true)
            var folder = root
            var values = URLResourceValues(); values.isExcludedFromBackup = true
            try? folder.setResourceValues(values)
        }
        try? bytes.write(to: file, options: .atomic)
    }
}

/// 價值 on a fund's 詳情 (口袋會員): its holdings-weighted 本益比、股價淨值比、殖利率 from the exchanges' tables, and
/// where its own 近 12 個月殖利率 sits in its past. It describes this one fund; it never ranks funds.
struct FundValueSection: View {
    let fund: Fund
    var body: some View {
        MemberLock(.valueAnalysis) {
            FundValueContent(fund: fund)
        } preview: {
            ValuePreview()
        }
    }
}

/// What a non-member sees under the lock: a fixed sample, never a real fund's figures.
private struct ValuePreview: View {
    var body: some View {
        SkinSection("成分股加權", subtitle: "示意") {
            SkinFormRow("本益比") { Text("18.6 倍").skinFont(.title(18)).skinForeground(\.ink) }
            SkinDivider(seed: 1)
            SkinFormRow("股價淨值比") { Text("2.4 倍").skinFont(.title(18)).skinForeground(\.ink) }
            SkinDivider(seed: 2)
            SkinFormRow("殖利率") { Text("3.2%").skinFont(.title(18)).skinForeground(\.ink) }
        }
    }
}

private struct FundValueContent: View {
    @EnvironmentObject var store: PortfolioStore
    @StateObject private var record = DividendRecordLoader()
    let fund: Fund
    @State private var tables: ValuationClient.Tables?
    @State private var loading = false
    @State private var error: String?
    @State private var fetchingHoldings = false
    /// 殖利率歷史位置 compares against three years of the fund's own record.
    private static let historyYears = 3

    private var snapshot: ComponentSnapshot? { store.data.components?[fund.id] }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if let snapshot { weighted(snapshot) } else { needsHoldings }
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
            yieldPosition
            notShown
        }
        .task(id: fund.id) {
            record.show(symbol: fund.id, years: Self.historyYears)
            await record.refreshEstimate(symbol: fund.id, fund: fund, years: Self.historyYears)
            await loadTables()
        }
        .onDisappear { record.cancel() }
    }

    private func loadTables() async {
        guard tables == nil, !loading else { return }
        loading = true
        defer { loading = false }
        do { tables = try await ValuationClient.shared.tables() } catch {
            if !(error is CancellationError) { self.error = error.localizedDescription }
        }
    }

    // MARK: Weighted figures

    private func weighted(_ snapshot: ComponentSnapshot) -> some View {
        let value = tables.map { ValueMetrics.fund(snapshot, table: $0.stocks) }
        let disclosed = max(snapshot.totalWeight, 0.000001)
        return SkinSection("成分股加權", subtitle: "依 \(snapshot.date) 揭露的持股權重", footer: footnote(snapshot)) {
            figureRow("本益比", value?.pe, unit: " 倍", disclosed: disclosed)
            SkinDivider(seed: 1)
            figureRow("股價淨值比", value?.pb, unit: " 倍", disclosed: disclosed)
            SkinDivider(seed: 2)
            figureRow("殖利率", value?.yield, unit: "%", disclosed: disclosed)
        }
    }

    private func figureRow(_ title: String, _ figure: WeightedFigure?, unit: String, disclosed: Double) -> some View {
        let note: String
        if let figure {
            note = "涵蓋揭露權重 \(decimal(figure.covered / disclosed * 100))%・\(figure.count) 檔"
        } else if tables == nil {
            note = loading ? "讀取證交所、櫃買中心資料中…" : "還沒有個股資料"
        } else {
            note = "資料不足：有數字的上市櫃個股不到揭露權重的一半"
        }
        return SkinFormRow(title, subtitle: note) {
            Text(figure.map { "\(decimal($0.value))\(unit)" } ?? "—").skinFont(.title(18)).skinForeground(\.ink)
        }
    }

    private func footnote(_ snapshot: ComponentSnapshot) -> String {
        var parts: [String] = []
        if let tables {
            let twse = tables.twseDate.map { "證交所 \($0)" } ?? "證交所"
            let tpex = tables.tpexDate.map { "櫃買中心 \($0)" } ?? "櫃買中心"
            parts.append("個股本益比、淨值比、殖利率：\(twse)、\(tpex)。")
            if !tables.missing.isEmpty { parts.append("\(tables.missing.joined(separator: "、"))資料這次沒取到，那部分不列入。") }
        }
        parts.append("成分股：\(snapshot.source ?? "投信揭露") \(snapshot.date)。")
        parts.append("本益比與淨值比用加權調和平均，殖利率用加權平均；虧損公司沒有本益比，不列入。海外股票、債券、現金與期貨不列入。")
        return parts.joined()
    }

    @ViewBuilder private var needsHoldings: some View {
        let supported = IssuerDirectory.issuer(forFundName: store.name(for: fund.id)) != nil || OfficialHistoryClient.shared.usesFugle
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("價值分析要用這檔的成分股").skinFont(.title(16)).skinForeground(\.ink)
                if store.isBondFund(fund.id) {
                    Text(IssuerDirectory.bondFund + "，所以沒有本益比與淨值比。").skinFont(.body(13)).skinForeground(\.sub)
                } else if supported {
                    Text("先取得投信公開的持股，再用證交所、櫃買中心的個股資料加權。").skinFont(.body(13)).skinForeground(\.sub)
                    Button(fetchingHoldings ? "取得中…" : "取得成分股") { Task { await fetchHoldings() } }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("取得成分股"))).disabled(fetchingHoldings)
                } else {
                    Text("這家投信的持股要用富果金鑰取得。").skinFont(.body(13)).skinForeground(\.sub)
                    NavigationLink(value: AppRoute.connection) { Text("前往行情連線") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("前往行情連線")))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func fetchHoldings() async {
        fetchingHoldings = true; error = nil
        defer { fetchingHoldings = false }
        do { try await store.refreshComponents(fund.id) } catch {
            if !(error is CancellationError) { self.error = error.localizedDescription }
        }
    }

    // MARK: 殖利率歷史位置

    private var yieldPosition: some View {
        SkinSection("殖利率歷史位置", subtitle: "這檔自己的近 12 個月殖利率，和它過去每個月比") {
            VStack(alignment: .leading, spacing: 10) { positionBody }
                .padding(.vertical, 6)
        }
    }

    @ViewBuilder private var positionBody: some View {
        if let current = record.record {
            positionResult(current)
        } else if record.running {
            SkinBar(value: record.progress, height: 10, label: "下載進度")
            Text("讀取官方日收盤與除權息資料…").skinFont(.body(12)).skinForeground(\.sub)
        } else {
            Text("用證交所、櫃買中心近三年的日收盤與除權息結果計算。").skinFont(.body(13)).skinForeground(\.sub)
            if let wait = OfficialPriceHistory.waitText(record.estimate) { Text(wait).skinFont(.body(11)).skinForeground(\.sub) }
            Button("計算殖利率歷史位置") { record.start(symbol: fund.id, fund: fund, years: Self.historyYears) }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("殖利率歷史位置")))
            if let error = record.error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
        }
    }

    @ViewBuilder private func positionResult(_ history: SymbolHistory) -> some View {
        let yields = ValueMetrics.monthlyYields(bars: history.bars, dividends: history.dividends, splits: history.splits)
        let past = yields.dropLast().map(\.yield)
        if let current = yields.last, let rank = ValueMetrics.percentile(current.yield, among: past), let first = yields.first {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text("\(decimal(current.yield))%").skinFont(.big(30)).skinForeground(\.ink)
                Text("近 12 個月殖利率（\(current.day)）").skinFont(.body(12)).skinForeground(\.sub)
            }
            SkinBar(value: rank / 100, height: 10, label: "殖利率歷史位置")
            Text("高於或等於自己過去 \(past.count) 個月中 \(decimal(rank))% 的月份。").skinFont(.body(13)).skinForeground(\.ink)
            Text("每月以月底收盤與前 12 個月實際配息計算（\(first.month)～\(current.month)）；資料：證交所／櫃買中心日收盤與除權息結果。位置高只代表殖利率比自己過去高，可能是配息變多，也可能是價格下跌。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        } else {
            Text("資料還不到兩年份的月底殖利率（上市未滿三年或期間缺資料），先不比較。").skinFont(.body(13)).skinForeground(\.sub)
        }
    }

    // MARK: What is left out

    private var notShown: some View {
        SkinSection("沒有顯示的項目") {
            VStack(alignment: .leading, spacing: 8) {
                Text("折溢價：交易所的開放資料沒有可以核對的每日淨值，暫不顯示，不用估計值代替。")
                Text("配息來源（股利、收益平準金、資本利得）：各投信公告的格式不一，還沒有可核對的官方資料，暫不顯示。")
            }
            .skinFont(.body(12)).skinForeground(\.sub)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.vertical, 6)
        }
    }
}

/// 價值分析 as 會員's tool list opens it (`AppRoute.valueAnalysis`): the analysis lives on each fund's 詳情, so this page
/// lists the funds held and in 自選, by code, and 「找其他 ETF」 opens the whole list; each opens the fund's 詳情 on its
/// 價值 tab (`AppRoute.fundValue`). No fund is put forward over another.
struct ValueAnalysisPicker: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.lobbyNavigation) private var navigation
    @State private var picking = false
    /// The fund chosen in the sheet: its 詳情 is pushed once the sheet has gone, never under it.
    @State private var picked: String?

    var body: some View {
        let codes = Set(store.data.holdings.map(\.symbol)).union(store.data.favorites).sorted()
        Page {
            Text("選一檔 ETF，看它成分股加權的本益比、股價淨值比與殖利率。")
                .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            if !codes.isEmpty { list(codes) }
            Button("找其他 ETF") { picking = true }
                .buttonStyle(SkinButtonStyle(primary: codes.isEmpty, seed: SkinSeed.of("找其他 ETF"), stretch: true))
                .accessibilityIdentifier("value-pick-other")
        }
        .navigationTitle("價值分析").navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $picking, onDismiss: openPicked) {
            FundPickerSheet(title: "選一檔 ETF") { picked = $0 }.silencesScrollTop()
        }
    }

    private func list(_ codes: [String]) -> some View {
        SkinSection("持有與自選") {
            ForEach(Array(codes.enumerated()), id: \.element) { index, code in
                if index > 0 { SkinDivider(seed: UInt64(40 + index)) }
                NavigationLink(value: AppRoute.fundValue(code)) { FundRow(fund: store.dexFund(code)) }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("value-pick-\(code)")
            }
        }
    }

    private func openPicked() {
        guard let code = picked else { return }
        picked = nil
        navigation.push(.fundValue(code))
    }
}
