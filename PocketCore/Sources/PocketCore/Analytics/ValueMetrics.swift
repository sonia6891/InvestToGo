import Foundation

/// One listed stock's figures from the exchanges' daily 本益比、殖利率及股價淨值比 tables; nil where the table shows
/// none (a company with a loss has no 本益比).
struct StockValuation: Codable, Equatable {
    var pe: Double?
    var pb: Double?
    /// Percent.
    var yield: Double?
}

/// A holdings-weighted figure and how much of the fund it stands on.
struct WeightedFigure: Equatable {
    var value: Double
    /// Disclosed weight (percent of the fund) of the holdings that had the figure.
    var covered: Double
    /// How many holdings had it.
    var count: Int
}

/// 價值 for one ETF from its disclosed stock holdings. 本益比 and 股價淨值比 are weighted harmonic means (the fund's
/// share of price over its share of earnings or book value), 殖利率 a weighted mean. Each is nil when the holdings
/// that have it cover less than `ValueMetrics.minimumCoverage` of the disclosed weight.
struct FundValuation: Equatable {
    var pe: WeightedFigure?
    var pb: WeightedFigure?
    var yield: WeightedFigure?
    /// Sum of the disclosed holding weights (percent of the fund).
    var disclosed: Double
    /// The part of it found in the tables at all.
    var matched: Double
}

/// The fund's own 近 12 個月殖利率 at one month's last close.
struct MonthYield: Equatable {
    var month: String
    var day: String
    /// Percent.
    var yield: Double
}

enum ValueMetrics {
    /// Below half of the disclosed weight a weighted figure says more about the gaps than the fund: not shown.
    static let minimumCoverage = 0.5
    /// 殖利率歷史位置 needs at least two years of month-end figures.
    static let minimumSamples = 24

    /// The exchange code inside a holding's symbol ("2330", "2330 TT", "2330.TW" → "2330"); nil for anything that
    /// is not a Taiwan listing code (foreign tickers, bonds, futures).
    static func key(_ symbol: String) -> String? {
        let trimmed = symbol.trimmingCharacters(in: .whitespacesAndNewlines)
        let first = trimmed.split(whereSeparator: { $0 == " " || $0 == "." }).first.map(String.init) ?? ""
        let upper = first.uppercased()
        guard (4...6).contains(upper.count), let lead = upper.first, lead.isASCII, lead.isNumber,
              upper.allSatisfy({ $0.isASCII && ($0.isNumber || $0.isLetter) }) else { return nil }
        return upper
    }

    /// The fund's weighted figures from `table` (stock code → figures, see `key`).
    static func fund(_ snapshot: ComponentSnapshot, table: [String: StockValuation]) -> FundValuation {
        let disclosed = snapshot.components.reduce(0.0) { $0 + max($1.weight, 0) }
        var matched = 0.0
        var pe: [(Double, Double)] = [], pb: [(Double, Double)] = [], dividendYield: [(Double, Double)] = []
        for holding in snapshot.components where holding.weight > 0 && holding.weight.isFinite {
            guard let code = key(holding.symbol), let row = table[code] else { continue }
            matched += holding.weight
            if let value = row.pe, value > 0, value.isFinite { pe.append((holding.weight, value)) }
            if let value = row.pb, value > 0, value.isFinite { pb.append((holding.weight, value)) }
            // 0% is a real yield (no dividend paid), unlike a 0 本益比.
            if let value = row.yield, value >= 0, value.isFinite { dividendYield.append((holding.weight, value)) }
        }
        return FundValuation(pe: harmonic(pe, disclosed: disclosed), pb: harmonic(pb, disclosed: disclosed),
                             yield: mean(dividendYield, disclosed: disclosed), disclosed: disclosed, matched: matched)
    }

    private static func enough(_ covered: Double, _ disclosed: Double) -> Bool {
        disclosed > 0 && covered / disclosed >= minimumCoverage
    }

    /// Σw ÷ Σ(w ÷ x) over (weight, value) pairs.
    static func harmonic(_ pairs: [(Double, Double)], disclosed: Double) -> WeightedFigure? {
        let covered = pairs.reduce(0.0) { $0 + $1.0 }
        let inverse = pairs.reduce(0.0) { $0 + $1.0 / $1.1 }
        guard enough(covered, disclosed), inverse > 0 else { return nil }
        return WeightedFigure(value: covered / inverse, covered: covered, count: pairs.count)
    }

    /// Σ(w × x) ÷ Σw over (weight, value) pairs.
    static func mean(_ pairs: [(Double, Double)], disclosed: Double) -> WeightedFigure? {
        let covered = pairs.reduce(0.0) { $0 + $1.0 }
        guard enough(covered, disclosed), covered > 0 else { return nil }
        let total = pairs.reduce(0.0) { $0 + $1.0 * $1.1 }
        return WeightedFigure(value: total / covered, covered: covered, count: pairs.count)
    }

    /// Where `value` sits among `history`: the share (0…100) of past values at or below it. nil with fewer than
    /// `minimum` past values, so a short record is never ranked.
    static func percentile(_ value: Double, among history: [Double], minimum: Int = minimumSamples) -> Double? {
        let past = history.filter { $0.isFinite }
        guard value.isFinite, past.count >= minimum, !past.isEmpty else { return nil }
        return Double(past.filter { $0 <= value }.count) / Double(past.count) * 100
    }

    /// The fund's 近 12 個月殖利率 at each month's last close: the cash distributions with an ex-date in the year up
    /// to that close, over that close (plain closes, as the yield was then). Months whose year starts before the
    /// first bar, or has a split in it (two units mixed), are left out.
    static func monthlyYields(bars: [DailyBar], dividends: [DividendEvent], splits: [SplitEvent] = []) -> [MonthYield] {
        let days = bars.sorted { $0.date < $1.date }
        guard let first = days.first else { return [] }
        var lastOfMonth: [String: DailyBar] = [:]
        for bar in days where bar.close > 0 && bar.close.isFinite { lastOfMonth[String(bar.date.prefix(7))] = bar }
        var cash: [String: Double] = [:]
        for event in dividends where event.cash > 0 && event.cash.isFinite { cash[event.exDate] = event.cash }
        var out: [MonthYield] = []
        for month in lastOfMonth.keys.sorted() {
            guard let bar = lastOfMonth[month], let start = DividendMetrics.yearBefore(bar.date), first.date <= start else { continue }
            if splits.contains(where: { $0.resumeDate > start && $0.resumeDate <= bar.date }) { continue }
            let total = cash.filter { $0.key > start && $0.key <= bar.date }.reduce(0.0) { $0 + $1.value }
            out.append(MonthYield(month: month, day: bar.date, yield: total / bar.close * 100))
        }
        return out
    }
}
