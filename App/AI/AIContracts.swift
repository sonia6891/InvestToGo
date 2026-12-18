import Foundation

// The JSON the app and the Edge Function `etftogo-ai` exchange (Backend/supabase/functions/etftogo-ai/index.ts
// spells the same shapes next to each kind). Keys are camelCase on both sides. Every output decodes leniently: a
// field the server leaves out (an older or newer function) becomes empty instead of failing the whole answer.

// MARK: - How much is sent

/// Lengths as the Edge Function counts them: UTF-16 code units, as JavaScript does (a Chinese character is one, an
/// emoji two). Each request's limits there (`LIMITS` in Backend/supabase/functions/etftogo-ai/plans.ts) keep it far
/// from the size the model bills at five times the price; the app sends no more than they keep, so the server never
/// cuts what the screen listed under 「我只看這幾行喔」.
enum AIText {
    /// The longest start of `text` that is at most `limit` UTF-16 units, cut between characters.
    static func prefix(_ text: String, utf16 limit: Int) -> String {
        guard text.utf16.count > limit else { return text }
        var kept = ""
        var length = 0
        for character in text {
            let size = String(character).utf16.count
            if length + size > limit { break }
            kept.append(character)
            length += size
        }
        return kept
    }

    /// The length of a value's JSON in UTF-16 units; `Int.max` when it cannot be written. JSONEncoder writes `/` as
    /// `\/`, so this is never shorter than the server's own JSON.stringify of the same object, except where JavaScript
    /// writes out a number Swift gives an exponent (under 0.0001, or 10^16 and over): the send limits leave room for that.
    static func jsonLength<Value: Encodable>(_ value: Value) -> Int {
        guard let data = try? JSONEncoder().encode(value) else { return .max }
        return String(decoding: data, as: UTF8.self).utf16.count
    }

    /// The most of `count` items that can be kept with `length(kept)` at most `limit`, when keeping more never makes
    /// it shorter; 0 when even none fits.
    static func most(of count: Int, within limit: Int, length: (Int) -> Int) -> Int {
        var low = 0
        var high = count
        while low < high {
            let middle = (low + high + 1) / 2
            if length(middle) <= limit { low = middle } else { high = middle - 1 }
        }
        return low
    }

    /// The line 「我只看這幾行喔」 shows when `fitted` left funds out.
    static func leftOutLine(_ count: Int) -> String { "另有 \(count) 檔占比較小的持股沒有送出（資料太長）" }
}

// MARK: - Output decoding helpers

private extension KeyedDecodingContainer {
    func text(_ key: Key) -> String { ((try? decodeIfPresent(String.self, forKey: key)) ?? nil) ?? "" }
    func number(_ key: Key) -> Double { ((try? decodeIfPresent(Double.self, forKey: key)) ?? nil) ?? 0 }
    func texts(_ key: Key) -> [String] { ((try? decodeIfPresent([String].self, forKey: key)) ?? nil) ?? [] }
    func list<T: Decodable>(_ key: Key, of type: T.Type) -> [T] { ((try? decodeIfPresent([T].self, forKey: key)) ?? nil) ?? [] }
}

// MARK: - ask (問怪獸)

/// One line of a 問怪獸 conversation. Only `role` and `content` go to the server.
struct AIChatMessage: Codable, Equatable, Identifiable {
    enum Role: String, Codable { case user, assistant }
    var id = UUID()
    var role: Role
    var content: String
    enum CodingKeys: String, CodingKey { case role, content }
}

/// What 問怪獸 sends about the pocket: exactly what the screen lists under 「我只看這幾行喔」 before the person sends.
/// Without amounts (`amountsIncluded` false) no dollar figure is in it, only codes, names, shares and shares of the
/// whole.
struct AIPocketContext: Codable, Equatable {
    struct Fund: Codable, Equatable {
        var code: String
        var name: String
        /// 市值型、高股息、債券 or 主題 (`DexSeries`).
        var series: String
        var shares: Double
        /// NT$, whole dollars; nil without amounts.
        var cost: Double?
        /// NT$ at the latest price, whole dollars; nil without amounts or without a price.
        var value: Double?
        /// Share of the pocket, 0–1, on `weightBasis`.
        var weight: Double
    }
    struct Slice: Codable, Equatable {
        var series: String
        var weight: Double
    }
    struct Month: Codable, Equatable {
        /// 「2026-11」
        var month: String
        var amount: Double
    }
    /// 「2026-12-06」, Taiwan time.
    var asOf: String
    /// "value" when every fund has a price, else "cost".
    var weightBasis: String
    var funds: [Fund]
    var series: [Slice]
    /// Paid dividend records in the 12 months up to `asOf`.
    var dividendCount12Months: Int
    /// Their sum in NT$; nil without amounts.
    var dividends12Months: Double?
    /// The same by month; empty without amounts.
    var dividendsByMonth: [Month]
    var amountsIncluded: Bool
    /// The smallest funds `fitted` left out to keep the request within its limit; nil (and not sent) when none was.
    var fundsLeftOut: Int? = nil

    /// One code's lots added together.
    private struct Group {
        var code: String
        var name: String
        var series: String
        var shares: Double
        var cost: Double
        var value: Double
        /// Every lot of the code has a price.
        var priced: Bool
    }

    /// The pocket as 問怪獸 and 組合體檢 send it. Lots of one code (two brokers, 現股 and 融資) are added together.
    /// `value` is a lot's worth at the latest price (nil without one); `fund` names its code and series.
    static func make(holdings: [Holding], dividends: [Dividend], fund: (Holding) -> CatalogFund,
                     value: (Holding) -> Double?, amounts: Bool, now: Date) -> AIPocketContext {
        var groups: [Group] = []
        var index: [String: Int] = [:]
        for holding in holdings {
            let worth = value(holding)
            if let at = index[holding.symbol] {
                groups[at].shares += holding.shares
                groups[at].cost += holding.cost
                groups[at].value += worth ?? 0
                groups[at].priced = groups[at].priced && worth != nil
            } else {
                let info = fund(holding)
                index[holding.symbol] = groups.count
                groups.append(Group(code: holding.symbol, name: info.name, series: DexSeries.of(info).rawValue,
                                    shares: holding.shares, cost: holding.cost, value: worth ?? 0, priced: worth != nil))
            }
        }
        let valueTotal = groups.reduce(0.0) { $0 + $1.value }
        let byValue = !groups.isEmpty && groups.allSatisfy { $0.priced } && valueTotal > 0
        // Spelled out with types: a ternary around a generic reduce, or ternaries and arithmetic inside the Fund
        // initializer, are slow for the type checker.
        let costTotal: Double = groups.reduce(0.0) { (sum: Double, group: Group) -> Double in sum + group.cost }
        let total: Double = byValue ? valueTotal : costTotal
        var funds: [Fund] = groups.map { group -> Fund in
            let held: Double = byValue ? group.value : group.cost
            let part: Double = total > 0 ? held / total : 0
            let cost: Double? = amounts ? group.cost.rounded() : nil
            let marketValue: Double? = amounts && group.priced ? group.value.rounded() : nil
            let weight: Double = (part * 1000).rounded() / 1000
            return Fund(code: group.code, name: group.name, series: group.series, shares: group.shares,
                        cost: cost, value: marketValue, weight: weight)
        }
        funds.sort { $0.weight == $1.weight ? $0.code < $1.code : $0.weight > $1.weight }

        var slices: [String: Double] = [:]
        for fund in funds { slices[fund.series, default: 0] += fund.weight }
        // Spelled out with types: as one chained closure this is too slow for Xcode's type checker.
        let unsorted: [Slice] = slices.map { entry -> Slice in
            let weight: Double = (entry.value * 1000).rounded() / 1000
            return Slice(series: entry.key, weight: weight)
        }
        let series: [Slice] = unsorted.sorted { (a: Slice, b: Slice) -> Bool in
            if a.weight == b.weight { return a.series < b.series }
            return a.weight > b.weight
        }

        let yearAgo = GameRules.taipei.date(byAdding: .year, value: -1, to: now) ?? now
        let paid = dividends.filter { $0.status == .paid && $0.date > yearAgo && $0.date <= now }
        var months: [String: Double] = [:]
        for dividend in paid { months[YearMonth(dividend.date).key, default: 0] += dividend.amount }
        let paidTotal = paid.reduce(0.0) { $0 + $1.amount }
        // Built before the initializer: a ternary around a map whose closure has `??` is slow for the type checker.
        var byMonth: [Month] = []
        if amounts {
            byMonth = months.keys.sorted().map { (key: String) -> Month in
                let amount: Double = (months[key] ?? 0).rounded()
                return Month(month: key, amount: amount)
            }
        }
        let dividendsTotal: Double? = amounts ? paidTotal.rounded() : nil
        return AIPocketContext(
            asOf: DataChecks.day(now),
            weightBasis: byValue ? "value" : "cost",
            funds: funds,
            series: series,
            dividendCount12Months: paid.count,
            dividends12Months: dividendsTotal,
            dividendsByMonth: byMonth,
            amountsIncluded: amounts)
    }

    /// The lines 「我只看這幾行喔」 shows: one per fund, the series, the dividends. Nothing is sent that is not here.
    var lines: [String] {
        var out = funds.map { fund -> String in
            var line = "\(fund.code) \(fund.name)（\(fund.series)）\(AIFormat.shares(fund.shares)) 股，占 \(AIFormat.percent(fund.weight))"
            if let value = fund.value { line += "，市值約 NT$\(money(value))" } else if let cost = fund.cost { line += "，成本 NT$\(money(cost))" }
            return line
        }
        if let left = fundsLeftOut, left > 0 { out.append(AIText.leftOutLine(left)) }
        if !series.isEmpty {
            out.append("類型占比：" + series.map { "\($0.series) \(AIFormat.percent($0.weight))" }.joined(separator: "、"))
        }
        var dividendLine = "近 12 個月入帳配息 \(dividendCount12Months) 筆"
        if let sum = dividends12Months { dividendLine += "，共 NT$\(money(sum))" }
        out.append(dividendLine)
        out.append(weightBasis == "value" ? "占比用市值計算" : "占比用成本計算（有的持股還沒有價格）")
        return out
    }

    /// The most the app sends of the pocket, as JSON: the server's 5,000 (LIMITS.askPocket), less room for the
    /// numbers JavaScript may spell longer.
    static let sendLimit = 4_800

    /// The pocket as it is sent: whole when it fits `limit`; otherwise the smallest funds (the list runs largest first)
    /// are left out and counted in `fundsLeftOut`. The series and dividend lines still cover every fund.
    func fitted(limit: Int = AIPocketContext.sendLimit) -> AIPocketContext {
        guard AIText.jsonLength(self) > limit else { return self }
        return keeping(AIText.most(of: funds.count, within: limit) { AIText.jsonLength(keeping($0)) })
    }

    private func keeping(_ count: Int) -> AIPocketContext {
        var copy = self
        copy.funds = Array(funds.prefix(count))
        let left = (fundsLeftOut ?? 0) + funds.count - copy.funds.count
        copy.fundsLeftOut = left > 0 ? left : nil
        return copy
    }
}

/// The catalogue's fund: inside `AIPocketContext` and `AICheckupFacts` the name `Fund` is their own row.
typealias CatalogFund = Fund

/// The reply to 問怪獸.
struct AIAskReply: Decodable, Equatable {
    var reply: String
    init(reply: String) { self.reply = reply }
    enum CodingKeys: String, CodingKey { case reply }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        reply = c.text(.reply)
    }
}

struct AIAskInput: Encodable {
    var messages: [AIChatMessage]
    var pocket: AIPocketContext
}

// MARK: - checkup (組合體檢)

/// The figures 組合體檢 works out on the phone and sends: shares of the pocket, the published fee rates, how much the
/// held funds' published holdings overlap, and the months each fund went ex-dividend in the past year. No dollar
/// amount, no score.
struct AICheckupFacts: Codable, Equatable {
    struct Fund: Codable, Equatable {
        var code: String
        var name: String
        var series: String
        /// 0–1.
        var weight: Double
        /// The last full year's total expense ratio in percent (投信投顧公會), nil when not published.
        var annualFeePercent: Double?
        /// Months (1–12) with an ex-dividend date in the past year, from the exchanges' notices.
        var payMonths: [Int]
    }
    struct Pair: Codable, Equatable {
        var a: String
        var b: String
        var sharedStocks: Int
        /// Σ min(weight in a, weight in b) over the shared stocks, in percent (as 持股透視 shows it).
        var sharedWeightPercent: Double
    }
    struct MonthCount: Codable, Equatable {
        var month: Int
        var funds: Int
    }
    var weightBasis: String
    var funds: [Fund]
    var series: [AIPocketContext.Slice]
    var overlaps: [Pair]
    /// Weighted over the funds whose fee is published; `feeKnownWeight` says how much of the pocket that is.
    var weightedFeePercent: Double?
    var feeKnownWeight: Double
    var payMonths: [MonthCount]
    /// The smallest funds left out of `funds` to keep the request within its limit (`fitted`); nil (and not sent)
    /// when none was. `series`, the fee figures and `payMonths` still cover them.
    var fundsLeftOut: Int? = nil

    static func make(pocket: AIPocketContext, fee: (String) -> Double?, components: (String) -> ComponentSnapshot?,
                     distributions: (String) -> [OfficialDistribution], now: Date) -> AICheckupFacts {
        let today = DataChecks.day(now)
        let yearAgo = DataChecks.day(GameRules.taipei.date(byAdding: .year, value: -1, to: now) ?? now)
        let funds = pocket.funds.map { fund -> Fund in
            let inYear: [OfficialDistribution] = distributions(fund.code).filter { (item: OfficialDistribution) -> Bool in
                item.ex > yearAgo && item.ex <= today
            }
            let months: Set<Int> = Set(inYear.compactMap(Self.month))
            return Fund(code: fund.code, name: fund.name, series: fund.series, weight: fund.weight,
                        annualFeePercent: fee(fund.code), payMonths: months.sorted())
        }

        var pairs: [Pair] = []
        for i in funds.indices {
            for j in funds.indices where j > i {
                guard let a = components(funds[i].code), let b = components(funds[j].code) else { continue }
                let shared = ResearchMath.overlap(a, b)
                guard !shared.isEmpty else { continue }
                let weight: Double = shared.reduce(0.0) { (sum: Double, row: OverlapRow) -> Double in sum + min(row.left, row.right) }
                pairs.append(Pair(a: funds[i].code, b: funds[j].code, sharedStocks: shared.count,
                                  sharedWeightPercent: (weight * 10).rounded() / 10))
            }
        }
        pairs.sort { $0.sharedWeightPercent > $1.sharedWeightPercent }

        let known = funds.filter { $0.annualFeePercent != nil }
        // Spelled out step by step: one ternary around a generic reduce is slow for the type checker.
        let knownWeight = known.reduce(0.0) { $0 + $1.weight }
        let feeSum: Double = known.reduce(0.0) { (sum: Double, fund: Fund) -> Double in
            let rate: Double = fund.annualFeePercent ?? 0
            return sum + fund.weight * rate
        }
        let weighted: Double? = knownWeight > 0 ? feeSum / knownWeight : nil

        var counts: [Int: Int] = [:]
        for fund in funds { for month in fund.payMonths { counts[month, default: 0] += 1 } }
        // Worked out before the initializer, with types, so its arguments need no inference.
        let weightedRounded: Double? = weighted.map { (rate: Double) -> Double in (rate * 1000).rounded() / 1000 }
        let knownRounded: Double = (knownWeight * 1000).rounded() / 1000
        let monthCounts: [MonthCount] = counts.keys.sorted().map { (month: Int) -> MonthCount in
            let count: Int = counts[month] ?? 0
            return MonthCount(month: month, funds: count)
        }
        return AICheckupFacts(
            weightBasis: pocket.weightBasis,
            funds: funds,
            series: pocket.series,
            overlaps: Array(pairs.prefix(10)),
            weightedFeePercent: weightedRounded,
            feeKnownWeight: knownRounded,
            payMonths: monthCounts,
            fundsLeftOut: pocket.fundsLeftOut)
    }

    /// 「2026-10-21」 → 10.
    private static func month(_ day: OfficialDistribution) -> Int? {
        let parts = day.ex.split(separator: "-")
        guard parts.count == 3, let month = Int(parts[1]), (1...12).contains(month) else { return nil }
        return month
    }

    /// The lines 「我只看這幾行喔」 shows.
    var lines: [String] {
        var out = funds.map { fund -> String in
            var line = "\(fund.code) \(fund.name)（\(fund.series)）占 \(AIFormat.percent(fund.weight))"
            if let fee = fund.annualFeePercent { line += "，年度總費用率 \(AIFormat.decimal(fee))%" }
            if !fund.payMonths.isEmpty { line += "，除息月份 " + fund.payMonths.map { "\($0) 月" }.joined(separator: "、") }
            return line
        }
        if let left = fundsLeftOut, left > 0 { out.append(AIText.leftOutLine(left)) }
        for pair in overlaps.prefix(5) {
            out.append("\(pair.a) × \(pair.b)：共同持股 \(pair.sharedStocks) 檔，重疊權重約 \(AIFormat.decimal(pair.sharedWeightPercent))%")
        }
        if let fee = weightedFeePercent {
            out.append("有公布費用的部分（占 \(AIFormat.percent(feeKnownWeight))）加權費用率約 \(AIFormat.decimal(fee))%")
        }
        return out
    }

    /// The most the app sends of the facts, as JSON: the server's 8,000 (LIMITS.checkupFacts), less room for the
    /// numbers JavaScript may spell longer.
    static let sendLimit = 7_800

    /// The facts as they are sent: whole when they fit `limit`; otherwise the smallest funds (the list runs largest
    /// first) are left out with the overlaps that name them, and counted in `fundsLeftOut`.
    func fitted(limit: Int = AICheckupFacts.sendLimit) -> AICheckupFacts {
        guard AIText.jsonLength(self) > limit else { return self }
        return keeping(AIText.most(of: funds.count, within: limit) { AIText.jsonLength(keeping($0)) })
    }

    private func keeping(_ count: Int) -> AICheckupFacts {
        var copy = self
        copy.funds = Array(funds.prefix(count))
        let kept = Set(copy.funds.map(\.code))
        copy.overlaps = overlaps.filter { kept.contains($0.a) && kept.contains($0.b) }
        let left = (fundsLeftOut ?? 0) + funds.count - copy.funds.count
        copy.fundsLeftOut = left > 0 ? left : nil
        return copy
    }
}

/// 組合體檢's answer: observations by topic, never a score or a ranking.
struct AICheckupResult: Decodable, Equatable {
    enum Topic: String {
        case concentration, overlap, fees, dividendTiming, other
        var title: String {
            switch self {
            case .concentration: return "集中度"
            case .overlap: return "成分重疊"
            case .fees: return "費用"
            case .dividendTiming: return "配息時間"
            case .other: return "其他"
            }
        }
    }
    struct Observation: Decodable, Equatable, Hashable {
        var topic: String
        var title: String
        var body: String
        var kind: Topic { Topic(rawValue: topic) ?? .other }
        init(topic: String, title: String, body: String) { self.topic = topic; self.title = title; self.body = body }
        enum CodingKeys: String, CodingKey { case topic, title, body }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            topic = c.text(.topic); title = c.text(.title); body = c.text(.body)
        }
    }
    var summary: String
    var observations: [Observation]
    init(summary: String, observations: [Observation]) { self.summary = summary; self.observations = observations }
    enum CodingKeys: String, CodingKey { case summary, observations }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        summary = c.text(.summary)
        observations = c.list(.observations, of: Observation.self)
    }
}

struct AICheckupInput: Encodable {
    var facts: AICheckupFacts
}

// MARK: - explain_dividend (配息公告白話解讀)

/// A fund's official distribution notices as 白話解讀 sends them: newest first, at most 8.
struct AIDividendInput: Codable, Equatable {
    struct Notice: Codable, Equatable {
        var exDate: String
        /// "" when not announced yet.
        var payDate: String
        /// Cash per unit; 0 when not announced yet.
        var perShare: Double
    }
    var code: String
    var name: String
    /// 「季配」…, "" when not known.
    var frequency: String
    var announcements: [Notice]

    /// Nil when the fund has no notice to explain.
    static func make(code: String, name: String, frequency: String?, list: [OfficialDistribution]) -> AIDividendInput? {
        // In steps with types: one chain of shorthand closures with `??` inside an initializer is slow to type-check.
        let newest: [OfficialDistribution] = list.sorted { (a: OfficialDistribution, b: OfficialDistribution) -> Bool in a.ex > b.ex }
        let notices: [Notice] = newest.prefix(8).map { (item: OfficialDistribution) -> Notice in
            let perShare: Double = item.amount ?? 0
            return Notice(exDate: item.ex, payDate: item.pay, perShare: perShare)
        }
        guard !notices.isEmpty else { return nil }
        return AIDividendInput(code: code, name: name, frequency: frequency ?? "", announcements: Array(notices))
    }

    var lines: [String] {
        let cadence: String = frequency.isEmpty ? "" : "（\(frequency)）"
        var out: [String] = ["\(code) \(name)" + cadence]
        out += announcements.map { notice -> String in
            var line = "除息 \(notice.exDate)"
            if !notice.payDate.isEmpty { line += "、發放 \(notice.payDate)" }
            line += notice.perShare > 0 ? "，每股 \(AIFormat.decimal(notice.perShare)) 元" : "，金額未公告"
            return line
        }
        return out
    }
}

struct AIDividendExplanation: Decodable, Equatable {
    struct Term: Decodable, Equatable, Hashable {
        var term: String
        var meaning: String
        init(term: String, meaning: String) { self.term = term; self.meaning = meaning }
        enum CodingKeys: String, CodingKey { case term, meaning }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            term = c.text(.term); meaning = c.text(.meaning)
        }
    }
    var headline: String
    var points: [String]
    var terms: [Term]
    init(headline: String, points: [String], terms: [Term]) { self.headline = headline; self.points = points; self.terms = terms }
    enum CodingKeys: String, CodingKey { case headline, points, terms }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        headline = c.text(.headline); points = c.texts(.points); terms = c.list(.terms, of: Term.self)
    }
}

// MARK: - narrative (怪獸戰報)

/// A month's 怪獸月報 card as 怪獸戰報 sends it: what the person did, never what the pocket is worth.
struct AINarrativeInput: Codable, Equatable {
    struct Card: Codable, Equatable {
        /// NT$ received; nil when 顯示領息金額 is off.
        var dividends: Double?
        var dcaMonths: Int
        var reconciles: Int
        var newDexCards: Int
        var level: Int
        var xpEarned: Int?
        var feeSavings: Int?
        var notes: [String]
    }
    var period: String
    var card: Card

    static func make(_ report: ReportCard, showDividends: Bool) -> AINarrativeInput {
        AINarrativeInput(period: report.title, card: Card(
            dividends: showDividends ? report.dividends.rounded() : nil,
            dcaMonths: report.dcaMonths, reconciles: report.reconciles, newDexCards: report.newDexCards,
            // 費用比較 is never sent: it sets the held funds against another one, and the story must not.
            level: report.level, xpEarned: report.xpEarned, feeSavings: nil,
            notes: report.notes))
    }

    var lines: [String] {
        var out = [period]
        if let dividends = card.dividends { out.append("領息 NT$\(money(dividends))") }
        out.append("定期定額 \(card.dcaMonths) 個月・對帳 \(card.reconciles) 次・新圖鑑卡 \(card.newDexCards) 張")
        let earned: String = card.xpEarned.map { (xp: Int) -> String in "，這段時間獲得 \(xp) 經驗" } ?? ""
        out.append("等級 Lv.\(card.level)" + earned)
        if let saving = card.feeSavings { out.append("費用比較估計一年少付約 NT$\(money(Double(saving)))") }
        out += card.notes
        return out
    }
}

struct AINarrative: Decodable, Equatable {
    var title: String
    var story: String
    init(title: String, story: String) { self.title = title; self.story = story }
    enum CodingKeys: String, CodingKey { case title, story }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = c.text(.title); story = c.text(.story)
    }
}

// MARK: - prospectus (說明書重點, screen by package I2)

struct AIProspectusInput: Codable, Equatable {
    var code: String
    var name: String
    /// The prospectus text the person chose, at most 24,000 UTF-16 units (`ProspectusInput.textLimit`, the server's
    /// LIMITS.prospectusText).
    var text: String
}

struct AIProspectusSummary: Decodable, Equatable {
    struct Section: Decodable, Equatable, Hashable {
        var title: String
        var body: String
        init(title: String, body: String) { self.title = title; self.body = body }
        enum CodingKeys: String, CodingKey { case title, body }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            title = c.text(.title); body = c.text(.body)
        }
    }
    struct Fee: Decodable, Equatable, Hashable {
        var item: String
        var value: String
        init(item: String, value: String) { self.item = item; self.value = value }
        enum CodingKeys: String, CodingKey { case item, value }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            item = c.text(.item); value = c.text(.value)
        }
    }
    var summary: String
    var sections: [Section]
    var fees: [Fee]
    var risks: [String]
    init(summary: String, sections: [Section], fees: [Fee], risks: [String]) {
        self.summary = summary; self.sections = sections; self.fees = fees; self.risks = risks
    }
    enum CodingKeys: String, CodingKey { case summary, sections, fees, risks }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        summary = c.text(.summary); sections = c.list(.sections, of: Section.self)
        fees = c.list(.fees, of: Fee.self); risks = c.texts(.risks)
    }
}

// MARK: - pdf_holdings (截圖／PDF 匯入, screen by package I2)

struct AIHoldingsTextInput: Codable, Equatable {
    enum Source: String, Codable { case pdf, screenshot }
    /// Text read on the phone (PDFKit or Vision), at most 10,000 UTF-16 units (`PDFHoldings.textLimit`, the server's
    /// LIMITS.pdfText). The file or image never leaves it.
    var text: String
    var source: Source
}

struct AIHoldingLots: Decodable, Equatable {
    struct Lot: Decodable, Equatable, Hashable {
        var code: String
        var name: String
        var shares: Double
        /// 0 when the text has no cost.
        var unitCost: Double
        /// 「2026-11-02」, or "" when the text has no date.
        var date: String
        init(code: String, name: String, shares: Double, unitCost: Double, date: String) {
            self.code = code; self.name = name; self.shares = shares; self.unitCost = unitCost; self.date = date
        }
        enum CodingKeys: String, CodingKey { case code, name, shares, unitCost, date }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            code = c.text(.code); name = c.text(.name); shares = c.number(.shares)
            unitCost = c.number(.unitCost); date = c.text(.date)
        }
    }
    var lots: [Lot]
    var notes: [String]
    init(lots: [Lot], notes: [String]) { self.lots = lots; self.notes = notes }
    enum CodingKeys: String, CodingKey { case lots, notes }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        lots = c.list(.lots, of: Lot.self); notes = c.texts(.notes)
    }
}

// MARK: - voice_entry (語音記帳, screen by package I2)

struct AIVoiceInput: Codable, Equatable {
    struct FundRef: Codable, Equatable {
        var code: String
        var name: String
    }
    /// What the Speech framework heard on the phone, at most 300 UTF-16 units (`VoiceEntry.transcriptLimit`, the
    /// server's LIMITS.voiceTranscript). The audio never leaves it.
    var transcript: String
    /// 「2026-12-06」, Taiwan time, so 「昨天」 can become a date.
    var today: String
    /// The person's own funds (at most 50), to match a spoken name to a code.
    var funds: [FundRef]
}

struct AIVoiceEntry: Decodable, Equatable {
    enum Action: String { case buy, sell, dividend, unknown }
    /// "buy" | "sell" | "dividend" | "unknown"
    var action: String
    /// "" when not matched.
    var code: String
    var name: String
    /// 0 when not said.
    var shares: Double
    var price: Double
    var amount: Double
    /// 「2026-12-05」, or "" when not said.
    var date: String
    /// What to check before saving, or "".
    var note: String
    var kind: Action { Action(rawValue: action) ?? .unknown }
    init(action: String, code: String, name: String, shares: Double, price: Double, amount: Double, date: String, note: String) {
        self.action = action; self.code = code; self.name = name; self.shares = shares
        self.price = price; self.amount = amount; self.date = date; self.note = note
    }
    enum CodingKeys: String, CodingKey { case action, code, name, shares, price, amount, date, note }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        action = c.text(.action); code = c.text(.code); name = c.text(.name); shares = c.number(.shares)
        price = c.number(.price); amount = c.number(.amount); date = c.text(.date); note = c.text(.note)
    }
}

// MARK: - Usage

/// One kind's count this month.
struct AIUsageCount: Codable, Equatable {
    var month: String
    var used: Int
    var cap: Int
    var left: Int { max(0, cap - used) }
    /// The 7 days' 10 answers, not a month's count (the server sends "trial" as the month).
    static let trialMonth = "trial"
    var trial: Bool { month == Self.trialMonth }
}

/// Every kind's count this month (`AIClient.usage()`).
struct AIUsage: Decodable, Equatable {
    struct Count: Decodable, Equatable {
        var used: Int
        var cap: Int
    }
    var month: String
    var kinds: [String: Count]
    /// 前 7 天的 AI 試用 as the server has it; nil from a server without it.
    var trial: Count? = nil
    init(month: String, kinds: [String: Count]) { self.month = month; self.kinds = kinds }
    enum CodingKeys: String, CodingKey { case month, kinds, trial }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        month = c.text(.month)
        kinds = ((try? c.decodeIfPresent([String: Count].self, forKey: .kinds)) ?? nil) ?? [:]
        trial = (try? c.decodeIfPresent(Count.self, forKey: .trial)) ?? nil
    }
    func count(_ kind: AIKind) -> AIUsageCount? {
        kinds[kind.rawValue].map { AIUsageCount(month: month, used: $0.used, cap: $0.cap) }
    }
}

// MARK: - Formatting

enum AIFormat {
    /// 0.423 → 「42%」.
    static func percent(_ share: Double) -> String { "\(Int((share * 100).rounded()))%" }
    /// 1000 → 「1,000」, 12.5 → 「12.5」.
    static func shares(_ value: Double) -> String {
        value == value.rounded() ? money(value) : decimal(value)
    }
    /// Up to 3 decimals, no trailing zeros.
    static func decimal(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0...3))) }
}
