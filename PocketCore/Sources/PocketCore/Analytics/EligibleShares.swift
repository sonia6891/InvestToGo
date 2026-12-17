import Foundation

/// 符合資格股數: the shares held at the close of the trading day before an ex-dividend date, the ones the distribution
/// is paid on. Buying on the ex-date or later gives no right to it (the last day to buy is the trading day before);
/// selling on the ex-date or later still keeps it (T+2 settlement: the seller is still in the register on the record
/// date).
enum EligibleShares {
    /// Walks back from today's holdings of `symbol`: a 買進 dated (Taipei day) on or after `exDate` is taken off, a 賣出
    /// on or after it put back, and a split resuming on or after `exDate` (and already by `today`) undone by dividing by
    /// its ratio, newest first: the close before the ex-date was in the old units. A trade on a split's resume day is in
    /// the new units, so it is undone before the split. With `holding` only that holding's broker counts (trades follow
    /// holdings by code and broker, as `applyTrade` files them); without it, or when it is gone, every holding of the
    /// code. Never below 0.
    static func beforeExDate(_ portfolio: Portfolio, symbol: String, exDate: String, today: String,
                             holding: UUID? = nil, splits: [SplitEvent] = []) -> Double {
        let chosen: Holding? = holding.flatMap { id in portfolio.holdings.first(where: { $0.id == id && $0.symbol == symbol }) }
        let everyHolding: Double = portfolio.holdings.filter { $0.symbol == symbol }.reduce(0.0) { $0 + $1.shares }
        var shares: Double = chosen?.shares ?? everyHolding
        // rank 1: a trade to undo (value: the shares to add back, negative for a 買進); rank 0: a split (value: its
        // ratio). Newest day first; within a day the trades, which came after the split, go first.
        var steps: [(day: String, rank: Int, value: Double)] = []
        for trade in portfolio.trades ?? [] {
            guard trade.symbol == symbol, trade.action == .buy || trade.action == .sell else { continue }
            if let chosen, trade.broker != chosen.broker { continue }
            guard trade.shares.isFinite, trade.shares >= 0 else { continue }
            let day = DataChecks.day(trade.date)
            guard day >= exDate else { continue }
            steps.append((day, 1, trade.action == .buy ? -trade.shares : trade.shares))
        }
        for split in splits where split.symbol == symbol && split.resumeDate >= exDate && split.resumeDate <= today {
            guard split.ratio > 0, split.ratio.isFinite else { continue }
            steps.append((split.resumeDate, 0, split.ratio))
        }
        steps.sort { $0.day != $1.day ? $0.day > $1.day : $0.rank > $1.rank }
        for step in steps {
            if step.rank == 1 { shares += step.value } else { shares /= step.value }
        }
        // A split's ratio such as 1/7 leaves a hair off a whole number of shares.
        let whole = shares.rounded()
        if abs(shares - whole) < 1e-6 { shares = whole }
        return max(shares, 0)
    }
}
