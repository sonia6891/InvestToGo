import Foundation

/// 符合資格股數: the shares held at the close of the trading day before an ex-dividend date, the ones the distribution
/// is paid on. Buying on the ex-date or later gives no right to it (the last day to buy is the trading day before);
/// selling on the ex-date or later still keeps it (T+2 settlement: the seller is still in the register on the record
/// date).
enum EligibleShares {
    /// Today's holdings of `symbol` brought back to the close before `exDate`: a 買進 dated (Taipei day) on or after
    /// `exDate` is taken off, a 賣出 on or after it put back, each in the units before the ex-date. A split resuming on or
    /// after `exDate` (and already by `today`) changed the units since, so every record is divided by the ratios it has
    /// been through. A holding is in today's units, and a trade in the units of its own day (one on a split's resume day
    /// is in the new units), unless today's `price` (dated `priceDay`, when known) says otherwise: a holding still in the
    /// old unit (never converted), or a trade before a split already converted by 「幫我換算」 (`SplitAdjust.preSplit` on
    /// its cost per unit). With `holding` only that holding and its broker's trades count (trades follow holdings by code
    /// and broker, as `applyTrade` files them); without it, or when it is gone, every holding of the code. Never below 0.
    static func beforeExDate(_ portfolio: Portfolio, symbol: String, exDate: String, today: String,
                             holding: UUID? = nil, splits: [SplitEvent] = [],
                             price: Double? = nil, priceDay: String? = nil) -> Double {
        let window = SplitAdjust.distinct(splits).filter {
            $0.symbol == symbol && $0.resumeDate >= exDate && $0.resumeDate <= today && $0.ratio > 0 && $0.ratio.isFinite
        }
        let total: Double = window.reduce(1.0) { $0 * $1.ratio }
        // A price from before the latest split is still in the old unit and tells nothing.
        let latest: String? = window.map(\.resumeDate).max()
        var known: Double? = nil
        if let price, price > 0, price.isFinite {
            if let latest, let priceDay, priceDay < latest { known = nil } else { known = price }
        }
        func same(_ a: Double, _ b: Double) -> Bool { abs(a - b) < 1e-9 }
        // The ratios a holding's shares have been through: all of them, or none while its cost is still in the old unit.
        func holdingDivisor(_ unitCost: Double) -> Double {
            if let known, unitCost > 0, !same(total, 1), SplitAdjust.preSplit(unitCost, price: known, ratio: total) { return 1 }
            return total
        }
        // The ratios a trade dated `day` has been through: those by its day, or all of them once it was converted.
        func tradeDivisor(_ day: String, _ unitCost: Double) -> Double {
            let own: Double = window.filter { $0.resumeDate <= day }.reduce(1.0) { $0 * $1.ratio }
            let rest = total / own
            guard !same(rest, 1), let known, unitCost > 0 else { return own }
            return SplitAdjust.preSplit(unitCost, price: known, ratio: rest) ? own : total
        }
        let chosen: Holding? = holding.flatMap { id in portfolio.holdings.first(where: { $0.id == id && $0.symbol == symbol }) }
        let held: [Holding] = chosen.map { [$0] } ?? portfolio.holdings.filter { $0.symbol == symbol }
        var shares: Double = held.reduce(0.0) { $0 + $1.shares / holdingDivisor($1.unitCost) }
        for trade in portfolio.trades ?? [] {
            guard trade.symbol == symbol, trade.action == .buy || trade.action == .sell else { continue }
            if let chosen, trade.broker != chosen.broker { continue }
            guard trade.shares.isFinite, trade.shares >= 0 else { continue }
            let day = DataChecks.day(trade.date)
            guard day >= exDate else { continue }
            let before = trade.shares / tradeDivisor(day, trade.unitCost)
            shares += trade.action == .buy ? -before : before
        }
        // A split's ratio such as 1/7 leaves a hair off a whole number of shares.
        let whole = shares.rounded()
        if abs(shares - whole) < 1e-6 { shares = whole }
        return max(shares, 0)
    }
}
