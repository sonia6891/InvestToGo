import SwiftUI

/// 產業分布 in 持股透視 (口袋會員): what the look-through holdings add up to per industry, by the exchanges' own
/// industry of each listed company (`ValuationClient.industries`). Stocks the lists do not have (foreign listings,
/// bonds, futures) are shown together as 未分類, never spread over the others.
struct IndustryBreakdown: View {
    var body: some View {
        MemberLock(.industry) {
            IndustryBreakdownContent()
        } preview: {
            IndustryPreview()
        }
    }
}

/// What a non-member sees under the lock: a fixed sample, not the person's holdings.
private struct IndustryPreview: View {
    var body: some View {
        SkinSection("產業分布", subtitle: "示意") {
            ForEach([("半導體業", 0.42), ("金融保險", 0.18), ("電子零組件業", 0.09)], id: \.0) { row in
                IndustryRow(name: row.0, share: row.1, stocks: nil)
            }
        }
    }
}

private struct IndustryBreakdownContent: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var industries: [String: String]?
    @State private var loading = false
    @State private var error: String?

    var body: some View {
        let rows = store.exposures
        VStack(alignment: .leading, spacing: 14) {
            if rows.isEmpty {
                SkinCard {
                    Text("取得持有 ETF 的成分股後，會依證交所、櫃買中心的產業別加總背後的股票。")
                        .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            } else {
                breakdown(rows)
            }
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
        }
        .task { await load() }
    }

    private func load() async {
        guard industries == nil, !loading else { return }
        loading = true
        defer { loading = false }
        do { industries = try await ValuationClient.shared.industries() } catch {
            if !(error is CancellationError) { self.error = "產業別這次沒取到：\(error.localizedDescription)" }
        }
    }

    private func breakdown(_ rows: [ExposureRow]) -> some View {
        let known = industries ?? [:]
        let shares = IndustryExposure.breakdown(rows) { code in known[code].map { ValuationCore.industryName($0) } }
        // Typed steps: a generic `max` around a `reduce` whose closure holds `??` is slow to type-check.
        let held: Double = store.data.holdings.reduce(0.0) { (sum: Double, holding: Holding) -> Double in
            sum + (store.marketValue(of: holding) ?? 0)
        }
        let total: Double = max(held, 0.000001)
        return VStack(alignment: .leading, spacing: 8) {
            SkinSection("產業分布", subtitle: industries == nil ? (loading ? "讀取產業別中…" : "產業別還沒取得") : "依你的台幣持有市值") {
                ForEach(shares) { share in
                    IndustryRow(name: share.name, share: share.value / total, stocks: share.stocks)
                }
            }
            Text("比重＝透過 ETF 間接持有的金額 ÷ 你的台幣持有市值；只含已揭露的股票部位，現金與未取得成分股的 ETF 不列入，所以加總可能不到 100%。產業別：證交所、櫃買中心上市櫃公司基本資料。\(IndustryExposure.unknown)是名單上沒有的股票，例如海外股票。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// One industry: its name, how many stocks, its share as a percentage and a bar.
private struct IndustryRow: View {
    let name: String
    let share: Double
    let stocks: Int?
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(name).skinFont(.body(14)).skinForeground(\.ink).lineLimit(1)
                if let stocks { Text("\(stocks) 檔").skinFont(.mono(10)).skinForeground(\.sub) }
                Spacer(minLength: 8)
                Text("\(decimal(share * 100))%").skinFont(.mono(14)).skinForeground(\.ink)
            }
            SkinBar(value: share, height: 8, label: name)
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
}
