import Foundation

/// 已實現損益 over the trade log: what the 賣出 brought in against the cost of the shares sold. `realized` adds up
/// their results, `soldCost` the cost of the shares sold (what 累計投入成本 adds to today's holdings), `sells` how many
/// there were.
struct RealizedGains: Equatable {
    var realized: Double = 0
    var soldCost: Double = 0
    var sells: Int = 0

    static func of(holdings: [Holding], trades: [Trade]) -> RealizedGains {
        var result = RealizedGains()
        for trade in trades where trade.action == .sell {
            let cost = basis(of: trade, holdings: holdings)
            result.realized += trade.realized ?? (trade.total - cost)
            result.soldCost += cost
            result.sells += 1
        }
        return result
    }

    /// The cost of the shares a 賣出 sold, as undoing it puts them back (`applyTrade`'s undo): its proceeds less its
    /// result; an older one without a result at the average cost of its holding (same code and broker) as it stands
    /// now, else at the price sold (nothing made). Never below 0.
    static func basis(of trade: Trade, holdings: [Holding]) -> Double {
        let raw: Double
        if let stored = trade.realized {
            raw = trade.total - stored
        } else {
            let same = holdings.filter { $0.symbol == trade.symbol }
            let holding = same.first(where: { $0.broker == trade.broker }) ?? (trade.broker.isEmpty && same.count == 1 ? same.first : nil)
            raw = holding.map { $0.unitCost * trade.shares } ?? trade.total
        }
        return max(raw, 0)
    }
}
