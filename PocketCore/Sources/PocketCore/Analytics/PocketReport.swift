import Foundation

/// The stretch of time one 怪獸月報／年報 covers (spec 5.5), in Taipei months like the rest of the game layer.
enum ReportPeriod: Equatable {
    /// One calendar month.
    case month(YearMonth)
    /// One calendar year, January to December.
    case year(Int)
    /// 今年到目前: the year from January up to `now`.
    case yearToDate(Int)
}

extension ReportPeriod {
    /// Whether a Taipei month is part of the period. 今年到目前 stops at the month `now` is in.
    func contains(_ month: YearMonth, now: Date) -> Bool {
        switch self {
        case .month(let own): return month == own
        case .year(let year): return month.year == year
        case .yearToDate(let year): return month.year == year && month <= YearMonth(now)
        }
    }

    /// Whether a moment is part of the period. 今年到目前 leaves out anything dated after `now`.
    func contains(_ date: Date, now: Date) -> Bool {
        if case .yearToDate = self, date > now { return false }
        return contains(YearMonth(date), now: now)
    }

    /// 「2026 年 10 月」, 「2026 年」 or 「2026 年 1 月 1 日至 11 月 14 日」.
    func title(now: Date) -> String {
        switch self {
        case .month(let month): return "\(month.year) 年 \(month.month) 月"
        case .year(let year): return "\(year) 年"
        case .yearToDate(let year):
            let today = GameRules.taipei.dateComponents([.year, .month, .day], from: now)
            // A year that is over (or has not begun) has no "so far": it is named as the year.
            guard today.year == year, let month = today.month, let day = today.day else { return "\(year) 年" }
            return "\(year) 年 1 月 1 日至 \(month) 月 \(day) 日"
        }
    }
}

/// What one report card says. Only what the person did and received: never what the holdings are worth, what they
/// cost or what they gained, so the card can be shared (spec 5.5).
struct ReportCard: Equatable {
    /// The period, in words (`ReportPeriod.title`).
    var title: String
    /// Dividends received in the period, after deductions.
    var dividends: Double
    /// Months of the period with a 定期定額.
    var dcaMonths: Int
    /// 對帳 done in the period (once a month at most, as it is rewarded).
    var reconciles: Int
    /// 圖鑑 cards collected in the period.
    var newDexCards: Int
    /// The level held now.
    var level: Int
    /// Experience earned in the period; nil when no month of it was recorded (before `GameState.xpByMonth` existed),
    /// and the card then leaves the line out.
    var xpEarned: Int?
    /// One-line remarks under the figures.
    var notes: [String]
    /// 費用比較 (spec 11-13 §5.5): about how many dollars a year the held funds' fees came to less than the
    /// lowest-fee other fund compared, an estimate (`FeeSavings`). Nil when no comparison in the period gave one, or
    /// with amounts hidden; the card then leaves the line out.
    var feeSavings: Int? = nil
}

enum PocketReport {
    /// The card for `period`, from the records and the game progress as they are at `now`. With `showDividends`
    /// off (顯示領息金額 switched off) the note that counts the payments is left out too: someone hiding what they
    /// received does not have how many payments there were on a card they share.
    /// `feeSavings` are the 三檔比較 estimates kept on this phone (`FeeSavings.key`); the line shows only with the
    /// amounts.
    static func make(_ period: ReportPeriod, portfolio: Portfolio, now: Date, showDividends: Bool = true,
                     feeSavings: [FeeSaving] = []) -> ReportCard {
        let game = portfolio.game ?? GameState()
        let paid = portfolio.dividends.filter { $0.status == .paid && period.contains($0.date, now: now) }
        let dividends = paid.reduce(0) { $0 + $1.amount }
        let dcaMonths = game.dcaMonths.filter { period.contains($0, now: now) }.count
        let reconciles = reconciledMonths(game).filter { period.contains($0, now: now) }.count
        let newDexCards = game.collected.values.filter { period.contains($0, now: now) }.count
        let logged = xpMonths(game).filter { period.contains($0.month, now: now) }
        let xpEarned: Int? = logged.isEmpty ? nil : logged.reduce(0) { $0 + $1.xp }

        var notes: [String] = []
        if showDividends, !paid.isEmpty { notes.append("領息 \(paid.count) 筆，來自 \(Set(paid.map(\.symbol)).count) 檔。") }
        if paid.isEmpty, dcaMonths == 0, reconciles == 0, newDexCards == 0, (xpEarned ?? 0) == 0 {
            notes.append("這段時間還沒有紀錄。記一筆配息或定期定額，下一張就有內容。")
        }
        return ReportCard(title: period.title(now: now), dividends: dividends, dcaMonths: dcaMonths, reconciles: reconciles,
                          newDexCards: newDexCards, level: GameRules.level(xp: game.xp), xpEarned: xpEarned, notes: notes,
                          feeSavings: showDividends ? FeeSavings.total(feeSavings, in: period, now: now) : nil)
    }

    /// The months whose 對帳 was rewarded: the 「reconciled|yyyy-MM」 reward keys.
    private static func reconciledMonths(_ game: GameState) -> [YearMonth] {
        game.rewardKeys.compactMap { key -> YearMonth? in
            guard key.hasPrefix(GameState.reconciledKey) else { return nil }
            return YearMonth(key: String(key.dropFirst(GameState.reconciledKey.count)))
        }
    }

    /// `GameState.xpByMonth` with its keys read back as months; a key that is not a month is left out.
    private static func xpMonths(_ game: GameState) -> [(month: YearMonth, xp: Int)] {
        game.xpByMonth.compactMap { entry -> (month: YearMonth, xp: Int)? in
            guard let month = YearMonth(key: entry.key) else { return nil }
            return (month: month, xp: entry.value)
        }
    }

    /// The first month anything a report counts happened in, never after `now`'s month; nil when nothing has. The
    /// screen does not step back past it.
    static func earliestMonth(_ portfolio: Portfolio, now: Date) -> YearMonth? {
        let game = portfolio.game ?? GameState()
        var months: [YearMonth] = portfolio.dividends.filter { $0.status == .paid }.map { YearMonth($0.date) }
        months += game.dcaMonths
        months += reconciledMonths(game)
        months += game.collected.values.map { YearMonth($0) }
        months += xpMonths(game).map { $0.month }
        let current = YearMonth(now)
        return months.filter { $0 <= current }.min()
    }

    /// Whether the lobby says 「上個月的怪獸月報出爐了」 now: to a member, once for each month that has ended, and
    /// only when the records reach back to that month (someone who started this month has no report of the last).
    /// `seen` is the month (「2026-10」) whose report was last announced, empty when none was.
    static func noticeDue(now: Date, seen: String, isMember: Bool, portfolio: Portfolio) -> Bool {
        let month = noticeMonth(now: now)
        guard isMember, seen != month.key, let earliest = earliestMonth(portfolio, now: now) else { return false }
        return earliest <= month
    }

    /// The month the lobby's notice is about: the one before `now`'s.
    static func noticeMonth(now: Date) -> YearMonth { YearMonth(now).previous() }
}

/// One 三檔比較 estimate for 怪獸月報 (spec 11-13 §5.5 「費用比較省下的金額」). On `day` the held `symbol`'s yearly fees
/// came to about `amount` dollars less than they would at `against`'s fee rate, `against` being the lowest-fee other
/// fund in the same comparison: the yearly 內扣費用率 difference times what was held then. An estimate, and labelled
/// so; it says nothing about which fund is better, only what the published fee rates differ by.
struct FeeSaving: Codable, Equatable {
    /// 「2026-11-12」, Taipei.
    var day: String
    var symbol: String
    var against: String
    /// Dollars a year, rounded; always above 0.
    var amount: Int
}

enum FeeSavings {
    /// The UserDefaults key the app keeps the estimates under (synced: `SyncSettings.all`).
    static let key = "report.feeSavings"
    /// The most kept: the newest first; enough for well over a year of comparisons.
    static let limit = 120
    /// Over this an amount is taken for a damaged value and dropped (no one holds a fund worth a trillion).
    static let amountCeiling = 1_000_000_000

    /// The estimates for one comparison: for each held fund among `compared` (`held`: its value in dollars, `fees`:
    /// 內扣費用率 in percent), the lowest-fee other fund compared, when that one's rate is higher. Funds without a
    /// published rate are left out; fewer than two funds with one give nothing.
    static func estimate(compared: [String], held: [String: Double], fees: [String: Double], day: String) -> [FeeSaving] {
        var codes: [String] = []
        for code in compared where !codes.contains(code) {
            guard let fee = fees[code], fee.isFinite, fee >= 0 else { continue }
            codes.append(code)
        }
        guard codes.count >= 2 else { return [] }
        var found: [FeeSaving] = []
        for code in codes {
            guard let value = held[code], value.isFinite, value > 0, let own = fees[code] else { continue }
            // The lowest rate among the others; on a tie the one compared first.
            var cheapest: String?
            var cheapestFee = Double.infinity
            for other in codes where other != code {
                guard let fee = fees[other], fee < cheapestFee else { continue }
                cheapest = other
                cheapestFee = fee
            }
            guard let against = cheapest, cheapestFee > own else { continue }
            let amount = (value * (cheapestFee - own) / 100).rounded()
            guard amount >= 1, amount < Double(amountCeiling) else { continue }
            found.append(FeeSaving(day: day, symbol: code, against: against, amount: Int(amount)))
        }
        return found
    }

    /// `list` with `new` added: a fund's earlier estimate from the same day is replaced; the newest `limit` are kept.
    static func adding(_ new: [FeeSaving], to list: [FeeSaving]) -> [FeeSaving] {
        var kept = list.filter { old in !new.contains { $0.day == old.day && $0.symbol == old.symbol } }
        kept.append(contentsOf: new)
        // Stable by day: what was added later stays after what was added earlier on the same day.
        let ordered = kept.enumerated().sorted { $0.element.day != $1.element.day ? $0.element.day < $1.element.day : $0.offset < $1.offset }
        return Array(ordered.map(\.element).suffix(limit))
    }

    /// The figure for a report: each fund's latest estimate dated in `period`, added up; nil when there is none.
    static func total(_ list: [FeeSaving], in period: ReportPeriod, now: Date) -> Int? {
        var latest: [String: FeeSaving] = [:]
        for item in list {
            guard let month = YearMonth(key: String(item.day.prefix(7))), period.contains(month, now: now),
                  item.amount > 0, item.amount < amountCeiling else { continue }
            if let seen = latest[item.symbol], seen.day > item.day { continue }
            latest[item.symbol] = item
        }
        guard !latest.isEmpty else { return nil }
        return Training.saturatingSum(latest.values.map(\.amount))
    }

    /// The estimates kept under `key`; anything unreadable reads as none.
    static func decode(_ data: Data?) -> [FeeSaving] {
        guard let data, let list = try? JSONDecoder().decode([FeeSaving].self, from: data) else { return [] }
        return list
    }

    static func encode(_ list: [FeeSaving]) -> Data? { try? JSONEncoder().encode(list) }
}
