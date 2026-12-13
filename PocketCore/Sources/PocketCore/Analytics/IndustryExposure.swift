import Foundation

/// One industry's part of the look-through holdings.
struct IndustryShare: Identifiable, Equatable {
    var name: String
    /// TWD held through ETFs (and directly) in the industry's stocks.
    var value: Double
    var stocks: Int
    var id: String { name }
}

/// 產業分布 in 持股透視: the look-through rows grouped by the exchanges' industry of each stock.
enum IndustryExposure {
    /// Stocks with no industry in the company lists: foreign listings, bonds, futures, or a list not loaded yet.
    static let unknown = "未分類"

    /// `industry` names the industry for a Taiwan listing code (`ValueMetrics.key`); nil puts the row in `unknown`.
    static func breakdown(_ rows: [ExposureRow], industry: (String) -> String?) -> [IndustryShare] {
        var groups: [String: IndustryShare] = [:]
        for row in rows where row.value > 0 && row.value.isFinite {
            let name = ValueMetrics.key(row.symbol).flatMap { industry($0) } ?? unknown
            var share = groups[name] ?? IndustryShare(name: name, value: 0, stocks: 0)
            share.value += row.value
            share.stocks += 1
            groups[name] = share
        }
        return groups.values.sorted { $0.value == $1.value ? $0.name < $1.name : $0.value > $1.value }
    }
}

/// One ETF holding the stock that was looked up.
struct StockHolder: Identifiable, Equatable {
    var fund: String
    /// Percent of the fund.
    var weight: Double
    /// The holdings' disclosure day.
    var date: String
    var id: String { fund }
}

/// A stock and the ETFs (among those with holdings on the phone) that hold it.
struct StockMatch: Identifiable, Equatable {
    var symbol: String
    var name: String
    var holders: [StockHolder]
    var id: String { symbol }
}

/// 反查股票: 「這檔股票被哪些 ETF 持有」, by turning the saved holdings inside out. It only knows the ETFs whose holdings
/// were downloaded on this phone, so a screen must say how many those are.
enum StockLookup {
    /// Stocks whose code is `query` (or starts with it, from two characters) or whose name contains it, with their
    /// holders by weight. The exact code comes first, then the stocks held by the most ETFs.
    static func search(_ query: String, in components: [String: ComponentSnapshot], limit: Int = 20) -> [StockMatch] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return [] }
        let upper = text.uppercased()
        var found: [String: StockMatch] = [:]
        for (fund, snapshot) in components {
            for holding in snapshot.components where holding.weight.isFinite {
                let code = ValueMetrics.key(holding.symbol) ?? holding.symbol.uppercased()
                let name = holding.name ?? ""
                let byCode = code == upper || (upper.count >= 2 && code.hasPrefix(upper))
                let byName = !name.isEmpty && name.range(of: text, options: .caseInsensitive) != nil
                guard byCode || byName else { continue }
                var match = found[code] ?? StockMatch(symbol: code, name: name.isEmpty ? code : name, holders: [])
                if match.name == code, !name.isEmpty { match.name = name }
                // A fund listing the stock on two lines counts once, with the weights summed.
                if let i = match.holders.firstIndex(where: { $0.fund == fund }) {
                    match.holders[i].weight += holding.weight
                } else {
                    match.holders.append(StockHolder(fund: fund, weight: holding.weight, date: snapshot.date))
                }
                found[code] = match
            }
        }
        let ordered = found.values.map { match -> StockMatch in
            var match = match
            match.holders.sort { $0.weight == $1.weight ? $0.fund < $1.fund : $0.weight > $1.weight }
            return match
        }.sorted { a, b in
            let exactA = a.symbol == upper, exactB = b.symbol == upper
            if exactA != exactB { return exactA }
            if a.holders.count != b.holders.count { return a.holders.count > b.holders.count }
            return a.symbol < b.symbol
        }
        return Array(ordered.prefix(limit))
    }
}
