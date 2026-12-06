import SwiftUI

/// 定投紀錄 (spec 4.1, opened from the lobby's numeral): every month from the first recorded DCA (or this year's
/// January) to now as a check, by year, newest first, with the current run and the best run. The ticks and the run
/// follow the records as they stand (`standingMonths`), as the lobby does. While this month has no DCA yet, 「記一筆」
/// goes back to the lobby and opens 記一筆 there. A ticked month opens that month's trades once the trade log can show
/// one month (`tradesRoute`).
struct DCAHistoryView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin

    var body: some View {
        let game = store.data.game ?? GameState(), now = Date()
        let months = game.standingMonths(records: store.data, now: now)
        let years = Self.years(game, now: now)
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("DCA×\(String(format: "%03d", months.count))").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                    Text("定投紀錄").skinFont(.title(30)).skinForeground(\.ink)
                        .accessibilityAddTraits(.isHeader)
                }
                HStack(spacing: 10) {
                    SkinTag("目前連續 \(game.streak(now: now, records: store.data)) 個月")
                    SkinTag("最長紀錄 \(game.longestStreak) 個月")
                }
                if Self.canLog(store.data, now: now, locked: store.recordsLocked || store.readFailed) {
                    logPrompt
                }
                ForEach(years, id: \.self) { year in yearCard(year, months: months, now: now) }
                if game.isNewbie {
                    Text("記下第一筆定期定額，這裡就會打上第一個勾。").skinFont(.body(13)).skinForeground(\.sub)
                }
            }
            .padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 24)
        }
        .background(skin.color(\.page).ignoresSafeArea())
        // The page draws its own title; the bar keeps only the way back (this page is pushed straight from the lobby,
        // where there is no bottom bar), on the page's own colour.
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    /// 「這個月還沒記到」 and 「記一筆」, which goes back to the lobby and opens 記一筆 there.
    private var logPrompt: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("這個月還沒記到定期定額。").skinFont(.body(13)).skinForeground(\.sub)
            SkinButton("記一筆") { AppRouter.shared.quickDCARequested = true }
                .accessibilityHint("回到大廳記下這個月的定期定額")
                .accessibilityIdentifier("dca-history-log")
        }
    }

    private func yearCard(_ year: Int, months: Set<YearMonth>, now: Date) -> some View {
        let current = YearMonth(now)
        return SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(String(year)).skinFont(.big(22))
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 6), spacing: 12) {
                    ForEach(1...12, id: \.self) { month in
                        let ym = YearMonth(year: year, month: month)
                        monthCell(ym, done: months.contains(ym), future: ym > current)
                    }
                }
            }
        }
    }

    /// A month's check; a ticked one opens that month's trades when the trade log can show a single month.
    @ViewBuilder private func monthCell(_ ym: YearMonth, done: Bool, future: Bool) -> some View {
        let cell = VStack(spacing: 4) {
            SkinCheck(done: done, size: 24)
            Text("\(ym.month)月").skinFont(.mono(11)).skinForeground(\.sub)
        }
        .frame(maxWidth: .infinity, minHeight: 44)
        .opacity(future ? 0.35 : 1)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(String(ym.year)) 年 \(ym.month) 月，\(done ? "已定投" : "未定投")")
        if done, let route = Self.tradesRoute(for: ym) {
            NavigationLink(value: route) { cell }
                .buttonStyle(.plain)
                .accessibilityHint("看這個月的交易")
                .accessibilityIdentifier("dca-month-\(ym.key)")
        } else {
            cell
        }
    }

    /// 「記一筆」 shows while this Taipei month has no DCA standing in the records, and the records can be written.
    nonisolated static func canLog(_ records: Portfolio, now: Date, locked: Bool) -> Bool {
        !locked && !records.dcaLogged(in: YearMonth(now))
    }

    /// Where a ticked month leads: that month's trades.
    static func tradesRoute(for month: YearMonth) -> AppRoute? { .tradesMonth(month) }

    /// Years from the first recorded month (or this year) to this year, newest first.
    static func years(_ game: GameState, now: Date) -> [Int] {
        let this = YearMonth(now).year
        let first = min(game.dcaMonths.map(\.year).min() ?? this, this)
        return Array((first...this).reversed())
    }
}
