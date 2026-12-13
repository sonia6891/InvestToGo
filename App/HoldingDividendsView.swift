import SwiftUI

/// 配息紀錄 of one holding (持有明細's 「查看全部」): every record of it, newest first, by year with the year's received
/// total, each row opening 配息明細. Records filed against another holding of the same code (another broker, or 融資
/// beside 現股) are that holding's and stay out; records filed against no holding belong to every holding of the code.
struct HoldingDividendsView: View {
    @EnvironmentObject var store: PortfolioStore
    let id: UUID
    @AppStorage("hideAmounts") private var hidden = false

    /// One year of records, newest first.
    struct Year: Identifiable {
        let year: Int
        let items: [Dividend]
        var id: Int { year }
        /// Only received (paid) records count, as on 配息.
        var received: Double { items.filter { $0.status == .paid }.reduce(0) { $0 + $1.amount } }
    }

    /// The holding's records, newest first: its code's records filed against it or against no holding.
    static func records(for holding: Holding, in dividends: [Dividend]) -> [Dividend] {
        dividends
            .filter { $0.symbol == holding.symbol && ($0.holdingID == nil || $0.holdingID == holding.id) }
            .sorted { $0.date > $1.date }
    }

    /// `records` by year of the payment date, newest year first, each year's records newest first.
    static func byYear(_ records: [Dividend], calendar: Calendar = .current) -> [Year] {
        let grouped = Dictionary(grouping: records) { calendar.component(.year, from: $0.date) }
        return grouped.keys.sorted(by: >).map { year in
            Year(year: year, items: (grouped[year] ?? []).sorted { $0.date > $1.date })
        }
    }

    var body: some View {
        Page {
            if let holding = store.data.holdings.first(where: { $0.id == id }) {
                let records = Self.records(for: holding, in: store.data.dividends)
                header(holding, records: records)
                if records.isEmpty {
                    PocketEmptyCard(title: "還沒有這檔的配息紀錄", detail: "領到配息時記一筆，就會依年份整理在這裡。")
                }
                ForEach(Self.byYear(records)) { group in yearSection(group) }
                NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: holding.symbol, officialEx: nil, holding: holding.id)) {
                    Text("＋ 記錄這檔配息")
                }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("記錄這檔配息"), stretch: true))
                .accessibilityIdentifier("holding-dividends-add")
            } else {
                PocketEmptyCard(title: "找不到這筆持有", detail: "可能已被刪除。")
            }
        }
        .navigationTitle("配息紀錄").navigationBarTitleDisplayMode(.inline)
    }

    private func header(_ holding: Holding, records: [Dividend]) -> some View {
        let received = records.filter { $0.status == .paid }.reduce(0) { $0 + $1.amount }
        return SkinCard {
            HStack(spacing: 12) {
                SkinImage(.dividends).frame(width: 44, height: 44).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text("\(holding.symbol) \(holding.name)").skinFont(.title(15)).skinForeground(\.ink).lineLimit(1)
                    Text(holding.broker.isEmpty ? "未填券商" : holding.broker).skinFont(.body(11)).skinForeground(\.sub)
                }
                Spacer(minLength: 8)
                VStack(alignment: .trailing, spacing: 2) {
                    Text("累計已領").skinFont(.body(11)).skinForeground(\.sub)
                    Text("\(shown(money(received), hidden: hidden)) 元").skinFont(.mono(14)).skinForeground(\.ink).lineLimit(1)
                }
            }
            .accessibilityElement(children: .combine)
        }
    }

    private func yearSection(_ group: Year) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeading(title: "\(String(group.year)) 年",
                           subtitle: "\(group.items.count) 筆 · 已入帳 \(shown(money(group.received), hidden: hidden)) 元")
            VStack(spacing: 10) {
                ForEach(group.items) { item in
                    NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendAccentRow(item: item, hidden: hidden) }
                        .buttonStyle(.plain)
                }
            }
        }
    }
}
