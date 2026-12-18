import Foundation

/// A holding recorded before an ETF split, and what it becomes in the new unit. 集保 converts the units in the account
/// by itself and the total cost stays the same, so the shares multiply by the ratio and the cost per unit divides by it.
/// After a reverse split (`reverse`) units under one are paid out in cash, so the shares round down to whole units.
struct SplitQuestion {
    var holding: Holding
    var split: SplitEvent

    var reverse: Bool { split.ratio < 1 }
    /// The shares in the new unit.
    var shares: Double { SplitAdjust.convertedShares(holding.shares, ratio: split.ratio) }
    /// The cost per unit in the new unit.
    var unitCost: Double { holding.unitCost / split.ratio }
    /// What 「我記的已經是分割後的股數」 stores, so this holding is not asked about this split again on this phone.
    var dismissKey: String { SplitAdjust.dismissKey(holdingID: holding.id.uuidString, symbol: holding.symbol, resumeDate: split.resumeDate) }
    /// What 「幫我換算」 stores once the trades of this code at this broker are converted, so a second holding there does
    /// not convert them again.
    var tradesKey: String { SplitAdjust.tradesKey(symbol: holding.symbol, broker: holding.broker, resumeDate: split.resumeDate) }

    /// 「0053 分割」, 「00674R 反分割」.
    var title: String { "\(holding.symbol) \(reverse ? "反分割" : "分割")" }

    /// 「0053 在 12/8 分割（1 股變 8 股）。你記的 1,000 股要改成 8,000 股、每股成本 214.75 元改成 26.84 元嗎？總成本不變。」;
    /// after a reverse split it says that units under one come back in cash.
    var message: String {
        let day = SplitAdjust.monthDay(split.resumeDate)
        let head = reverse
            ? "\(holding.symbol) 在 \(day) 反分割（\(SplitAdjust.count(1 / split.ratio)) 股併成 1 股）。"
            : "\(holding.symbol) 在 \(day) 分割（1 股變 \(SplitAdjust.count(split.ratio)) 股）。"
        let ask = "你記的 \(decimal(holding.shares)) 股要改成 \(decimal(shares)) 股、每股成本 \(decimal(holding.unitCost)) 元改成 \(decimal(unitCost)) 元嗎？"
        let whole = holding.shares * split.ratio - shares < 1e-6
        let tail = !reverse ? "總成本不變。" : (whole ? "總成本不變。" : "") + "不足 1 股的部分會以現金退還。"
        return head + ask + tail
    }

    /// The button that converts.
    var convertTitle: String { "幫我換算" }
    /// The button that keeps the holding as it is.
    var keepTitle: String { reverse ? "我記的已經是反分割後的股數" : "我記的已經是分割後的股數" }
}

/// ETF splits (證交所 ETF 分割／反分割) for the person's own records and for per-unit figures over a year. Holdings
/// recorded before a split keep the old unit until they are converted (`question`, `apply`); distributions paid before
/// a split are per old unit, as the issuers and the exchange show them, so a yield over today's price divides them by
/// the ratios since (`units`).
enum SplitAdjust {
    /// How long after a split holdings recorded before it are still asked about.
    static let questionDays = 365

    private static func usable(_ split: SplitEvent) -> Bool { split.ratio > 0 && split.ratio.isFinite && split.ratio != 1 }

    /// The same split listed twice (two downloads put together) counts once.
    static func distinct(_ splits: [SplitEvent]) -> [SplitEvent] {
        var seen = Set<String>()
        return splits.filter { seen.insert($0.symbol + "|" + $0.resumeDate).inserted }
    }

    /// How many of today's units one unit of `symbol` held on `day` became: the product of the ratios of its splits after
    /// `day` and up to `today`. A split on `day` itself is not counted: an ex-date on the resume day is already in the new
    /// unit. 1 without such a split.
    static func units(_ symbol: String, after day: String, splits: [SplitEvent], today: String) -> Double {
        distinct(splits).filter { $0.symbol == symbol && usable($0) && $0.resumeDate > day && $0.resumeDate <= today }
            .reduce(1.0) { $0 * $1.ratio }
    }

    /// `symbol`'s latest split on or before `today` and at most `questionDays` days before it; nil when none.
    static func recent(_ symbol: String, splits: [SplitEvent], today: String) -> SplitEvent? {
        guard let now = DataChecks.date(today) else { return nil }
        let earliest = DataChecks.day(now.addingTimeInterval(-Double(questionDays) * 86_400))
        return distinct(splits).filter { $0.symbol == symbol && usable($0) && $0.resumeDate <= today && $0.resumeDate >= earliest }
            .max { $0.resumeDate < $1.resumeDate }
    }

    /// Whether a cost per unit `unitCost` against today's `price` is still in the unit before a split with `ratio`: it is
    /// on the far side of the geometric middle of the two units (above √ratio for a split, below it for a reverse one).
    /// A holding already converted, or recorded in the new unit, never is, whatever the price did in between, so asking
    /// again after a sync or on a second phone finds nothing.
    static func preSplit(_ unitCost: Double, price: Double, ratio: Double) -> Bool {
        guard unitCost > 0, price > 0, ratio > 0, ratio.isFinite, ratio != 1 else { return false }
        let x = unitCost / price
        return ratio > 1 ? x > ratio.squareRoot() : x < ratio.squareRoot()
    }

    /// Shares in the new unit: × ratio, rounded down to whole units after a reverse split (the rest is paid in cash).
    static func convertedShares(_ shares: Double, ratio: Double) -> Double {
        ratio >= 1 ? shares * ratio : (shares * ratio + 1e-9).rounded(.down)
    }

    /// The question for `holding`, or nil. It is asked when its code had a split in the past `questionDays` days
    /// (`recent`), the holding was bought before the resume day (or has no purchase date), `dismissed` does not hold its
    /// `SplitQuestion.dismissKey`, the latest `price` (dated `priceDay`, when known) is from the resume day on, and the
    /// holding's cost per unit is still in the old unit (`preSplit`). A reverse split that would leave no whole unit is not
    /// asked about.
    static func question(_ holding: Holding, splits: [SplitEvent], price: Double?, priceDay: String?, today: String,
                         dismissed: Set<String> = []) -> SplitQuestion? {
        guard let split = recent(holding.symbol, splits: splits, today: today) else { return nil }
        if let bought = holding.purchaseDate.map({ DataChecks.day($0) }), bought >= split.resumeDate { return nil }
        guard let price, price > 0, price.isFinite else { return nil }
        if let priceDay, priceDay < split.resumeDate { return nil }
        guard holding.shares > 0, preSplit(holding.unitCost, price: price, ratio: split.ratio) else { return nil }
        let question = SplitQuestion(holding: holding, split: split)
        guard !dismissed.contains(question.dismissKey), question.shares > 0 else { return nil }
        return question
    }

    /// The first holding, in the list's order, that has a question; `quote` gives a code's latest price and its day.
    static func first(_ holdings: [Holding], splits: [SplitEvent], today: String, dismissed: Set<String>,
                      quote: (String) -> (price: Double, day: String)?) -> SplitQuestion? {
        for holding in holdings where recent(holding.symbol, splits: splits, today: today) != nil {
            let latest = quote(holding.symbol)
            if let found = question(holding, splits: splits, price: latest?.price, priceDay: latest?.day, today: today, dismissed: dismissed) {
                return found
            }
        }
        return nil
    }

    /// 「幫我換算」: the holding in the new unit and, with `trades`, the trade log entries of the same code at the same
    /// broker dated (Taipei) before the resume day (shares × ratio, cost per unit ÷ ratio; the money paid or received and
    /// the realized gain stay). Dividend records are left as they are. Nothing changes when the holding is gone or its cost
    /// against `price` is no longer in the old unit (converted meanwhile, on this phone or another).
    static func apply(_ portfolio: Portfolio, _ question: SplitQuestion, price: Double, trades: Bool = true) -> Portfolio {
        let split = question.split, ratio = split.ratio
        guard let index = portfolio.holdings.firstIndex(where: { $0.id == question.holding.id }) else { return portfolio }
        let holding = portfolio.holdings[index]
        guard holding.symbol == split.symbol, usable(split), preSplit(holding.unitCost, price: price, ratio: ratio) else { return portfolio }
        let shares = convertedShares(holding.shares, ratio: ratio)
        guard shares > 0 else { return portfolio }
        var next = portfolio
        next.holdings[index].shares = shares
        next.holdings[index].unitCost = holding.unitCost / ratio
        // Another holding of the code at this broker, bought before the resume day, already in the new unit: 「幫我換算」
        // converted the trades with it (on this phone or another that did not keep the trades key). A trade's own cost says
        // nothing here: one bought years ago in the old unit can be near today's price.
        let converted = portfolio.holdings.contains { other in
            guard other.id != holding.id, other.symbol == holding.symbol, other.broker == holding.broker,
                  other.shares > 0, other.unitCost > 0 else { return false }
            if let bought = other.purchaseDate, DataChecks.day(bought) >= split.resumeDate { return false }
            return !preSplit(other.unitCost, price: price, ratio: ratio)
        }
        if trades, !converted, let log = next.trades {
            next.trades = log.map { trade in
                guard trade.symbol == holding.symbol, trade.broker == holding.broker, DataChecks.day(trade.date) < split.resumeDate else { return trade }
                var converted = trade
                converted.shares = trade.shares * ratio
                converted.unitCost = trade.unitCost / ratio
                return converted
            }
        }
        return next
    }

    /// Holding id (as `uuidString` writes it), code and resume day.
    static func dismissKey(holdingID: String, symbol: String, resumeDate: String) -> String { "\(holdingID)|\(symbol)|\(resumeDate)" }
    static func tradesKey(symbol: String, broker: String, resumeDate: String) -> String { "trades|\(symbol)|\(broker)|\(resumeDate)" }

    /// The kept keys from their stored text (one per line).
    static func keys(_ stored: String?) -> Set<String> {
        Set((stored ?? "").split(separator: "\n").map { String($0) }.filter { !$0.isEmpty })
    }
    /// `stored` with `added` (one key per line, in the order they were kept).
    static func adding(_ stored: String?, _ added: String...) -> String {
        var list = (stored ?? "").split(separator: "\n").map { String($0) }.filter { !$0.isEmpty }
        for key in added where !list.contains(key) { list.append(key) }
        return list.joined(separator: "\n")
    }

    /// "2026-12-08" → "12/8".
    static func monthDay(_ day: String) -> String {
        let parts = day.split(separator: "-").map { String($0) }
        guard parts.count == 3, let month = Int(parts[1]), let date = Int(parts[2]) else { return day }
        return "\(month)/\(date)"
    }

    /// A ratio as a whole count of units ("8").
    static func count(_ value: Double) -> String { String(Int(value.rounded())) }
}
