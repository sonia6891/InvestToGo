import Foundation

/// 近 12 個月配息率: the cash distributions per unit with an ex-date in the year up to `to`, over the latest close.
/// Every figure keeps the dates it stands on, so a screen can say where it comes from and how old it is.
struct PayoutRate: Equatable {
    /// Cash per unit over the year.
    var total: Double
    /// How many ex-dates the year had.
    var count: Int
    var price: Double
    var priceDate: String
    /// The year is after `from` and up to `to` (yyyy-MM-dd).
    var from: String
    var to: String
    /// Percent.
    var rate: Double { total / price * 100 }
}

/// 填息: whether, and on which trading day after the ex-date, the close came back to the close before it.
enum FillGap: Equatable {
    /// Back at or above the close before the ex-date on the `days`th trading day (day 1 is the ex-date itself).
    case filled(days: Int, on: String)
    /// Not back yet after `days` trading days with a close (0: no close since the ex-date yet).
    case notYet(days: Int)
    /// No close before the ex-date in the data, so there is nothing to compare with.
    case noData
}

/// Dividend figures worked out from the exchanges' own data (除權除息結果, 每日收盤), never estimated.
enum DividendMetrics {
    /// The same day a year earlier, in Taipei; nil for a malformed day.
    static func yearBefore(_ day: String) -> String? {
        guard let date = DataChecks.date(day), let back = GameRules.taipei.date(byAdding: .year, value: -1, to: date) else { return nil }
        return DataChecks.day(back)
    }

    /// The year's distributions over `price`. A fund listed less than a year before `today` (`listed`) has no whole
    /// year yet and gets nil, like one with no distribution in the year or no price. Two lists may carry the same
    /// ex-date (an announcement and the result): each day counts once. An amount paid before a split is per old unit, so
    /// it is divided by the ratios of the fund's `splits` after its ex-date and up to `today` (`SplitAdjust.units`).
    static func payoutRate(_ events: [DividendEvent], price: Double, priceDate: String, today: String,
                           listed: String? = nil, splits: [SplitEvent] = []) -> PayoutRate? {
        guard price > 0, price.isFinite, let start = yearBefore(today) else { return nil }
        if let listed, listed > start { return nil }
        var byDay: [String: Double] = [:]
        for event in events where event.exDate > start && event.exDate <= today && event.cash > 0 && event.cash.isFinite {
            byDay[event.exDate] = event.cash / SplitAdjust.units(event.symbol, after: event.exDate, splits: splits, today: today)
        }
        guard !byDay.isEmpty else { return nil }
        let total = byDay.values.reduce(0, +)
        return PayoutRate(total: total, count: byDay.count, price: price, priceDate: priceDate, from: start, to: today)
    }

    /// The same labels as `OfficialDividends.frequency(of:)`, from the number of ex-dates in a year.
    static func frequency(count: Int) -> String? {
        switch count {
        case 9...: return "月配"
        case 5...8: return "雙月配"
        case 3...4: return "季配"
        case 2: return "半年配"
        case 1: return "年配"
        default: return nil
        }
    }

    /// 填息天數 for the distribution with ex-date `exDate`, from plain daily closes (not adjusted ones: an adjusted
    /// series has no gap to fill). The close before the ex-date is the target; counting starts on the ex-date. A split
    /// after that close changes the unit, so later closes are put back in the old unit before comparing.
    static func fillGap(exDate: String, bars: [DailyBar], splits: [SplitEvent] = []) -> FillGap {
        let days = bars.sorted { $0.date < $1.date }
        guard let before = days.last(where: { $0.date < exDate }), before.close > 0 else { return .noData }
        let after = days.filter { $0.date >= exDate }
        let later = splits.filter { $0.resumeDate > before.date && $0.ratio > 0 && $0.ratio.isFinite }
        for (offset, bar) in after.enumerated() {
            let scale = later.filter { $0.resumeDate <= bar.date }.reduce(1.0) { $0 * $1.ratio }
            // A hair of tolerance: closes are two-decimal prices, a product with the split ratio is not.
            if bar.close * scale >= before.close * (1 - 1e-9) { return .filled(days: offset + 1, on: bar.date) }
        }
        return .notYet(days: after.count)
    }
}

extension FillGap {
    /// The 填息 column's words: 「填 3 天」, 「尚未填息」, or "—" when there is nothing to compare with.
    var text: String {
        switch self {
        case .filled(let days, _): return "填 \(days) 天"
        case .notYet: return "尚未填息"
        case .noData: return "—"
        }
    }
}

/// One row of a fund's 除息紀錄: an ex-date with its payment day ("" when not announced) and cash per unit (nil
/// until announced).
struct DividendLine: Identifiable, Equatable {
    var ex: String
    var pay: String
    var amount: Double?
    var id: String { ex }

    /// The exchanges' notices (預告表, with a payment day when known) and results (除權除息結果) as one list, one row
    /// per ex-date, newest first. A notice keeps its own amount; a result fills it in where the notice had none, and a
    /// result with no notice (older than the notices on the phone) gets a row of its own.
    static func merge(_ notices: [OfficialDistribution], _ results: [DividendEvent]) -> [DividendLine] {
        var byDay: [String: DividendLine] = [:]
        for notice in notices { byDay[notice.ex] = DividendLine(ex: notice.ex, pay: notice.pay, amount: notice.amount) }
        for result in results where result.cash > 0 && result.cash.isFinite {
            if var line = byDay[result.exDate] {
                if line.amount == nil { line.amount = result.cash; byDay[result.exDate] = line }
            } else {
                byDay[result.exDate] = DividendLine(ex: result.exDate, pay: "", amount: result.cash)
            }
        }
        return byDay.values.sorted { $0.ex > $1.ex }
    }
}
