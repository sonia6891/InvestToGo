import Foundation

/// The fund, amount and broker the quick-DCA sheet starts from.
struct QuickDCAPreset: Codable, Equatable {
    var symbol: String
    var amount: Int
    var broker: String
    var isValid: Bool { DataChecks.code(symbol) && (1...1_000_000_000_000).contains(amount) && broker.count <= 120 }
}

struct QuickDCADefaults: Equatable {
    var symbol: String?
    var amount: Int?
    var broker: String
}

enum QuickDCAProblem: Equatable {
    case unknownFund, invalidAmount, invalidShares, invalidDebit
    var message: String? { self == .unknownFund ? "找不到這檔 ETF" : nil }
}

enum QuickDCA {
    static func defaults(preset: QuickDCAPreset?, onboardingSymbol: String?, onboardingMonthly: Int?, portfolio: Portfolio) -> QuickDCADefaults {
        let held = Set(portfolio.holdings.map(\.symbol))
        let latestHeldBuy = (portfolio.trades ?? []).filter { $0.action == .buy && held.contains($0.symbol) }.max { $0.date < $1.date }?.symbol
        let amount: Int? = preset?.amount ?? ((onboardingMonthly ?? 0) > 0 ? onboardingMonthly : nil)
        let symbol = preset?.symbol ?? onboardingSymbol ?? latestHeldBuy
        // The last quick DCA's own broker first; otherwise where this code was bought, so an empty broker never opens a
        // third holding of a code held at two brokers (QUICKDCA M9).
        let presetBroker = preset.map { $0.broker.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
        let broker = presetBroker.isEmpty ? (symbol.flatMap { Self.broker(for: $0, portfolio: portfolio) } ?? "") : presetBroker
        return QuickDCADefaults(symbol: symbol, amount: amount, broker: broker)
    }

    /// The broker a quick DCA of `symbol` should go to: the broker of that code's latest buy that named one, else the
    /// only broker the code is held at; nil when neither says (no buys with a broker, and held nowhere or at several).
    static func broker(for symbol: String, portfolio: Portfolio) -> String? {
        let named = (portfolio.trades ?? []).filter {
            $0.action == .buy && $0.symbol == symbol && !$0.broker.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
        if let latest = named.max(by: { $0.date < $1.date }) { return latest.broker.trimmingCharacters(in: .whitespacesAndNewlines) }
        let held = Set(portfolio.holdings.filter { $0.symbol == symbol }.map { $0.broker.trimmingCharacters(in: .whitespacesAndNewlines) })
        guard held.count == 1, let only = held.first, !only.isEmpty else { return nil }
        return only
    }

    /// Whole shares the monthly budget `amount` buys at `close` once the broker's fee is paid out of it: the largest n
    /// with n × close + fee(n × close) ≤ budget. A Taiwan broker's 定期定額 debit includes the fee (成交金額＋手續費 stays
    /// within the amount set: KGI and Chang Hwa Bank securities FAQs), so the budget does not all go into shares. The fee
    /// is `SellCosts.fee` at the person's rate for the broker (0.1425% × their discount, at least their minimum).
    static func estimatedShares(amount: Int?, close: Double?, rate: FeeRate) -> Int? {
        guard let amount, let close, close.isFinite, close > 0 else { return nil }
        let budget = Double(amount), rate = rate.valid
        // What n shares cost with the fee only grows with n, so the most the budget covers is found by halving. Past
        // 1e10 shares there is no estimate, so the search stops there and stays in exact whole numbers.
        var low = 0.0, high = min((budget / close).rounded(.down), 1e10 + 1)
        guard high >= 1 else { return nil }
        while low < high {
            let mid = ((low + high + 1) / 2).rounded(.down)
            if cost(shares: mid, close: close, rate: rate) <= budget + 1e-6 { low = mid } else { high = mid - 1 }
        }
        guard low >= 1, low <= 1e10 else { return nil }
        return Int(low)
    }

    /// 實際扣款（含手續費） for `shares` at `close`: the price plus the broker's fee at `rate`, to the dollar. The sheet
    /// starts from it; the person changes it to what the broker's statement says, and the buy's cost is what they keep.
    static func debit(shares: Int?, close: Double?, rate: FeeRate) -> Int? {
        guard let shares, shares >= 1, let close, close.isFinite, close > 0 else { return nil }
        let total = cost(shares: Double(shares), close: close, rate: rate.valid).rounded()
        guard total.isFinite, total >= 1, total <= 1e12 else { return nil }
        return Int(total)
    }

    /// The price of `shares` at `close` plus the broker's fee on it.
    private static func cost(shares: Double, close: Double, rate: FeeRate) -> Double {
        shares * close + SellCosts.fee(shares * close, rate: rate)
    }

    static func closeNote(day: String) -> String? {
        guard DataChecks.date(day) != nil else { return nil }
        let parts = day.split(separator: "-")
        guard parts.count == 3, let month = Int(parts[1]), let d = Int(parts[2]) else { return nil }
        return "以 \(month)/\(d) 收盤價估算，可改成實際成交股數"
    }

    /// What stops 「記好了」: an unknown code, then the budget (`amount`, kept for next time), the share count, and the
    /// debit (the buy's cost), each a whole number above 0.
    static func problem(known: Bool, shares: Int?, amount: Int?, debit: Int?) -> QuickDCAProblem? {
        if !known { return .unknownFund }
        guard let amount, (1...1_000_000_000_000).contains(amount) else { return .invalidAmount }
        guard let shares, (1...10_000_000_000).contains(shares) else { return .invalidShares }
        guard let debit, (1...1_000_000_000_000).contains(debit) else { return .invalidDebit }
        return nil
    }

    static func amountText(_ amount: Int) -> String {
        let formatter = NumberFormatter()
        formatter.locale = Locale(identifier: "zh_Hant_TW")
        formatter.numberStyle = .decimal
        formatter.usesGroupingSeparator = true
        return formatter.string(from: NSNumber(value: amount)) ?? String(amount)
    }
}

extension Portfolio {
    func hasBuy(in month: YearMonth) -> Bool {
        (trades ?? []).contains { $0.action == .buy && YearMonth($0.date) == month }
    }
    /// 本月已記到定投, derived from the records: the streak month is set and a buy still stands.
    func dcaLogged(in month: YearMonth) -> Bool {
        (game?.dcaMonths.contains(month) ?? false) && hasBuy(in: month)
    }
}

extension GameState {
    func isDone(_ quest: Quest, in month: YearMonth, records: Portfolio) -> Bool {
        guard isDone(quest, in: month) else { return false }
        return quest.trigger == .dcaLogged ? records.hasBuy(in: month) : true
    }
}
