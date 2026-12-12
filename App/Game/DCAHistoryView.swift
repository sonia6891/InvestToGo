import SwiftUI

/// 定投紀錄 (spec 4.1, opened from the lobby's numeral): every month from the first recorded buy (or this year's
/// January) to now as a check, by year, newest first, with the current run and the best run. While this month has no
/// DCA yet, 「記一筆」 goes back to the lobby and opens 記一筆 there. A ticked month opens that month's trades once the
/// trade log can show one month (`tradesRoute`).
/// 企劃 2 起，連勝改由買入紀錄計算（`DCAStreak`，接線見 `PortfolioStore.dcaStreak`）：交易紀錄的買進、
/// 新增持有的買入日與遊戲層的定投月份取聯集；回補的月份打勾並標「補」，連勝如實標示含回補次數。
struct DCAHistoryView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin

    var body: some View {
        let now = Date()
        let report = store.dcaStreak(now: now)
        let months = report.coveredMonths
        let years = Self.years(months, now: now)
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("DCA×\(String(format: "%03d", months.count))").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                    Text("定投紀錄").skinFont(.title(30)).skinForeground(\.ink)
                        .accessibilityAddTraits(.isHeader)
                }
                HStack(spacing: 10) {
                    SkinTag("目前連續 \(report.currentStreak) 個月")
                    SkinTag("最長紀錄 \(report.longestStreak) 個月")
                }
                HStack(spacing: 10) {
                    SkinTag(report.investedThisMonth ? "本月已投入" : "本月還沒投入")
                    if report.currentStreakBackfills > 0 { SkinTag("含回補 \(report.currentStreakBackfills) 次") }
                }
                if Self.canLog(store.data, now: now, locked: store.recordsLocked || store.readFailed) {
                    logPrompt
                }
                if let candidate = report.backfillCandidate {
                    backfillCard(candidate)
                }
                ForEach(years, id: \.self) { year in
                    yearCard(year, months: months, backfilled: report.backfilledMonths, now: now)
                }
                if !report.hasHistory {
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

    /// 回補提示卡：只有 `DCAStreak` 算出候選月份時才出現。按下就是把那個月標記為回補，
    /// 畫面隨紀錄更新，卡片自然消失（或換成下一個符合條件的缺口）。
    private func backfillCard(_ month: YearMonth) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                Text("回補漏掉的月份").skinFont(.title(14)).skinForeground(\.ink)
                Text("\(String(month.year)) 年 \(month.month) 月沒有買入紀錄，連勝從那裡斷開。若那個月其實有買、只是忘了記，可以把之後的一筆買入記為回補那個月，連勝就會接回來。")
                    .skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                SkinButton("記為回補") { try? store.markDCABackfill(month) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityIdentifier("dca-backfill")
    }

    private func yearCard(_ year: Int, months: Set<YearMonth>, backfilled: Set<YearMonth>, now: Date) -> some View {
        let current = YearMonth(now)
        return SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(String(year)).skinFont(.big(22))
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 6), spacing: 12) {
                    ForEach(1...12, id: \.self) { month in
                        let ym = YearMonth(year: year, month: month)
                        monthCell(ym, done: months.contains(ym), backfilled: backfilled.contains(ym), future: ym > current)
                    }
                }
            }
        }
    }

    /// A month's check (「補」 on a backfilled one); a ticked one opens that month's trades when the trade log can
    /// show a single month.
    @ViewBuilder private func monthCell(_ ym: YearMonth, done: Bool, backfilled: Bool, future: Bool) -> some View {
        let cell = VStack(spacing: 4) {
            ZStack(alignment: .topTrailing) {
                SkinCheck(done: done, size: 24)
                if done && backfilled {
                    Text("補").skinFont(.mono(9)).skinForeground(\.accent)
                        .offset(x: 7, y: -5).accessibilityHidden(true)
                }
            }
            Text("\(ym.month)月").skinFont(.mono(11)).skinForeground(\.sub)
        }
        .frame(maxWidth: .infinity, minHeight: 44)
        .opacity(future ? 0.35 : 1)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(String(ym.year)) 年 \(ym.month) 月，\(done ? (backfilled ? "已回補" : "已定投") : "未定投")")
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

    /// Years from the first covered month (or this year) to this year, newest first.
    static func years(_ months: Set<YearMonth>, now: Date) -> [Int] {
        let this = YearMonth(now).year
        let first = min(months.map(\.year).min() ?? this, this)
        return Array((first...this).reversed())
    }

    /// Years from the game's first recorded month (or this year) to this year, newest first.
    static func years(_ game: GameState, now: Date) -> [Int] { years(game.dcaMonths, now: now) }
}
