import SwiftUI

// 企劃 2（領息具現化＋連勝機制）的接線：把口袋裡的真實紀錄餵進 PocketCore 的 `DividendHarvest` 與
// `DCAStreak`，畫面只負責顯示。兩個模型都只用已記錄的數字，不預測、不推測。

extension PortfolioStore {
    /// 股息收成：只餵已入帳的配息，預估與已公告未入帳的不算收成（與怪獸成長的養分規則一致）。
    func dividendHarvest(now: Date = Date()) -> DividendHarvest.Report {
        let receipts = data.dividends.filter { $0.status == .paid }
            .map { DividendReceipt(symbol: $0.symbol, date: $0.date, amount: $0.amount) }
        return DividendHarvest.report(receipts: receipts, now: now)
    }

    /// 有買入紀錄的月份，三個來源取聯集：交易紀錄裡的買進、新增持有時填的買入日、遊戲層已記錄的
    /// 定投月份（交易紀錄被刪掉時，那個月不會跟著消失）。券商匯入只記 `.brokerImport`、持股也沒有
    /// 買入日，所以匯入不算買入月份：匯入是把部位移進來，不是「這個月有存」。
    var buyMonths: Set<YearMonth> {
        var months = (data.game ?? GameState()).dcaMonths
        for trade in data.trades ?? [] where trade.action == .buy { months.insert(YearMonth(trade.date)) }
        for holding in data.holdings { if let bought = holding.purchaseDate { months.insert(YearMonth(bought)) } }
        return months
    }

    /// 定期定額連勝與回補候選，全部由紀錄算出來（規則見 `DCAStreak`）。
    func dcaStreak(now: Date = Date()) -> DCAStreak.Report {
        DCAStreak.report(buyMonths: buyMonths, backfilledMonths: (data.game ?? GameState()).dcaBackfills, now: now)
    }

    /// 把一個漏掉的月份標記為回補：只改遊戲紀錄，不給經驗（`GameState.markBackfill`）。
    func markDCABackfill(_ month: YearMonth, now: Date = Date()) throws {
        var next = data
        var game = next.game ?? GameState()
        guard game.markBackfill(month, now: now) else { return }
        next.game = game
        try commit(next)
    }
}

/// 配息頁的「股息收成」區塊：累積收成、往下一個里程碑的進度、每檔收成多少。還沒有入帳配息時只給一句
/// 引導，不顯示 0 元假進度（與配息頁新來者的慣例一致）。
struct HarvestSection: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @AppStorage("hideAmounts") private var hidden = false

    var body: some View {
        let report = store.dividendHarvest()
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("股息收成").skinFont(.title(14)).skinForeground(\.ink)
                if report.hasHarvest {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("累積收成").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                        Text("NT$ \(shown(money(report.totalReceived), hidden: hidden))")
                            .skinFont(.big(28)).skinForeground(\.ink)
                            .lineLimit(1).minimumScaleFactor(0.5)
                    }
                    harvestBar(report.milestoneFraction)
                    Text("再領約 NT$ \(shown(money(report.milestoneShortfall), hidden: hidden)) 元配息，收成就到 NT$ \(money(report.nextMilestone)) 元。")
                        .skinFont(.body(12)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                    if !report.contributions.isEmpty {
                        Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
                        ForEach(report.contributions, id: \.symbol) { item in contributionRow(item) }
                    }
                } else {
                    Text("還沒有入帳的配息。配息入帳後，這裡會一點一點累積你的收成。")
                        .skinFont(.body(13)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("dividend-harvest")
    }

    /// 里程碑進度條，與圖鑑成長階段同一種畫法。
    private func harvestBar(_ fraction: Double) -> some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(skin.color(\.line))
                Capsule().fill(skin.color(\.accent))
                    .frame(width: fraction > 0 ? max(6, proxy.size.width * CGFloat(min(1, fraction))) : 0)
            }
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }

    private func contributionRow(_ item: DividendHarvest.Contribution) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(item.symbol).skinFont(.big(15)).skinForeground(\.ink).lineLimit(1)
                Text(store.name(for: item.symbol)).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 2) {
                Text("NT$ \(shown(money(item.amount), hidden: hidden))").skinFont(.mono(13)).skinForeground(\.ink)
                Text("\(Int((item.fraction * 100).rounded()))%").skinFont(.mono(11)).skinForeground(\.sub)
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(item.symbol)，累積收成 NT$ \(money(item.amount)) 元，比例 \(Int((item.fraction * 100).rounded()))%")
    }
}
