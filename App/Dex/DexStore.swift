import Foundation

// Wires the dex (PocketCore `Dex`, spec 6.4 and G5) to its facts: the published annual fees, the listing dates, and
// 規模 / 殖利率 / 波動 from the bundled official snapshot (`DexSnapshot`, Scripts/build_dex_facts.py). The snapshot is
// used even when this phone has fresher quotes or histories for a few funds: every card ranks on the same day's data.

extension PortfolioStore {
    /// The catalogue without duplicate codes: `Dex.stats` ranks unique funds.
    var dexFunds: [Fund] {
        var seen = Set<String>()
        return funds.filter { seen.insert($0.id).inserted }
    }

    /// The catalogue entry, or a bare fund when the code is not in it.
    func dexFund(_ symbol: String) -> Fund {
        funds.first { $0.id == symbol } ?? Fund(id: symbol, name: name(for: symbol), strategy: .unclassified)
    }

    /// Every fact the five bars rank on, for the whole catalogue (bands are relative, so all funds take part).
    func dexFacts(snapshot: DexSnapshot? = DexSnapshot.bundled) -> DexFacts {
        var facts = DexFacts()
        if let fees = AnnualFeeCatalog.bundled?.records { facts.feeRate = fees.mapValues(\.total) }
        for fund in dexFunds {
            if let date = fund.listingDate.flatMap(DataChecks.date) { facts.listed[fund.id] = date }
        }
        snapshot?.apply(to: &facts)
        return facts
    }

    /// 這支 ETF 的怪獸成長進度（企劃 1：怪獸與真實持股連動）。股數、市值與歷來入帳配息餵進 PocketCore 的
    /// `MonsterGrowth`；市值缺報價時依成本計（口袋總覽則把沒報價的持股略過不算），配息只計已入帳的，預估與已公告不算養分。
    func monsterGrowth(for symbol: String) -> MonsterGrowth.Progress {
        let mine = data.holdings.filter { $0.symbol == symbol }
        let summary = MonsterHoldingSummary(
            shares: mine.reduce(0) { $0 + $1.shares },
            marketValue: mine.reduce(0) { $0 + (marketValue(of: $1) ?? $1.cost) },
            totalDividendsReceived: data.dividends.filter { $0.symbol == symbol && $0.status == .paid }.reduce(0) { $0 + $1.amount })
        return MonsterGrowth.progress(for: summary)
    }

    /// The collected cards in code order, plus the card that was opened and the one on screen, even when collecting
    /// them was not saved: what the dex card swipes through.
    func dexDeck(opened: String, showing: String) -> [String] {
        var codes = Set((data.game ?? GameState()).collected.keys)
        codes.insert(opened); codes.insert(showing)
        return codes.sorted()
    }

    /// Collects the card on the first visit to its ETF page (spec 6.4) and finishes the visit's quests
    /// (`GameState.visitFund`). A failed save leaves the card uncollected and is not reported: the page still works.
    func collectDexCard(_ symbol: String, now: Date = Date()) -> FundVisit {
        var visit = FundVisit()
        do { try updateGame { visit = $0.visitFund(symbol, now: now) } } catch { return FundVisit() }
        return visit
    }

    /// The card's stage for this player (`DexStage`): nil while it is not in the book, else shadow, lit or foil.
    func dexStage(_ symbol: String, now: Date = Date()) -> DexCardStage? {
        DexStage.stage(symbol, collected: (data.game ?? GameState()).collected, portfolio: data, now: now)
    }

    /// How the card is drawn: its stage, or for a card not in the book yet the stage it will have once it is.
    func dexLook(_ symbol: String, now: Date = Date()) -> DexCardStage {
        DexStage.stage(symbol, collected: [symbol: now], portfolio: data, now: now) ?? .shadow
    }

    /// The reveal to play on opening this fund's page or card, if any: the first visit (which collects the card and
    /// pays its experience, `collectDexCard`) at the stage the card has, or a card already in the book that has
    /// grown since its last reveal. Records the stage as shown.
    func dexRevealOnOpen(_ symbol: String, now: Date = Date()) -> DexRevealItem? {
        let visit = collectDexCard(symbol, now: now)
        if visit.new {
            let stage = dexLook(symbol, now: now)
            markDexShown(symbol, stage)
            return DexRevealItem(symbol: symbol, visit: visit, stage: stage)
        }
        guard let grown = pendingDexReveal(symbol, now: now) else { return nil }
        markDexShown(symbol, grown)
        return DexRevealItem(symbol: symbol, visit: FundVisit(), stage: grown, upgrade: true)
    }

    /// The stage whose reveal is still to be shown for this card, or nil (`DexStage.pendingReveal`).
    func pendingDexReveal(_ symbol: String, now: Date = Date()) -> DexCardStage? {
        DexStage.pendingReveal(symbol, stage: dexStage(symbol, now: now), shown: (data.game ?? GameState()).dexShown)
    }

    /// Records that `stage`'s reveal of the card was shown, so it plays once. A failed save only means it may play
    /// again; nothing else depends on it.
    func markDexShown(_ symbol: String, _ stage: DexCardStage) {
        try? updateGame { game in
            if (game.dexShown[symbol] ?? 0) < stage.rawValue { game.dexShown[symbol] = stage.rawValue }
        }
    }

    /// Puts the fund in the three-fund comparison, dropping the oldest when it is full; nothing when it is already
    /// there. 「PK 比一比」 calls it directly, 「加入比較」 through `addToComparison`, which also reports the result.
    func appendToComparison(_ symbol: String) throws {
        var list = data.comparison ?? []
        guard !list.contains(symbol) else { return }
        if list.count >= 3 { list.removeFirst() }
        list.append(symbol)
        var next = data
        next.comparison = list
        try commit(next)
    }
}

/// One of the card's five bars: 1–10 blocks, 0 when the fact is missing.
struct DexBar: Identifiable, Equatable {
    /// "fee", "size", "yield", "volatility", "history"; the UI identifier is "dex-bar-<id>".
    let id: String
    let title: String
    let blocks: Int
    /// The fact itself, or "—".
    let value: String
}

/// One line of the 「特技」 tab: a fact's name and the fact.
struct DexFactRow: Identifiable, Equatable {
    /// "style", "asset", "region", "structure", "fee", "holders", "listed", "issuer", "risk"; the UI identifier is
    /// "dex-skill-<id>".
    let id: String
    let title: String
    let value: String
}

/// The card's words. Facts only: no total score, no recommendation (spec G5 and the copy rule).
enum DexText {
    /// The fee and history bars are named for what more blocks means (lower fee, longer listed), so a long bar reads
    /// as a fact and not as advice.
    static func bars(_ stats: DexStats, fund: Fund, facts: DexFacts, now: Date = Date()) -> [DexBar] {
        func shown(_ blocks: Int, _ text: String?) -> String { blocks > 0 ? (text ?? "—") : "—" }
        let listed = facts.listed[fund.id].map { date -> String in
            let years = GameRules.taipei.dateComponents([.year], from: date, to: now).year ?? 0
            return years >= 1 ? "\(years) 年" : "未滿 1 年"
        }
        // A fund listed under a year has no year of distributions or prices yet: say so instead of a bare "—".
        let young = facts.listed[fund.id].map { (GameRules.taipei.dateComponents([.day], from: $0, to: now).day ?? 0) < 365 } ?? false
        func yearly(_ blocks: Int, _ text: String?) -> String { blocks == 0 && young ? "未滿 1 年" : shown(blocks, text) }
        return [
            DexBar(id: "fee", title: "低費用", blocks: stats.fee, value: shown(stats.fee, facts.feeRate[fund.id].map { "\(decimal($0))%" })),
            DexBar(id: "size", title: "規模", blocks: stats.size, value: shown(stats.size, facts.aum[fund.id].map(size))),
            DexBar(id: "yield", title: "殖利率", blocks: stats.yield, value: yearly(stats.yield, facts.yield[fund.id].map { "\(decimal($0))%" })),
            DexBar(id: "volatility", title: "波動", blocks: stats.volatility, value: yearly(stats.volatility, facts.volatility[fund.id].map { "\(decimal($0))%" })),
            DexBar(id: "history", title: "上市時間", blocks: stats.history, value: shown(stats.history, listed)),
        ]
    }

    /// 規模 in 億元 as the card shows it: 2.63 兆, 7,703 億, 44 億, 0.5 億.
    static func size(_ yi: Double) -> String {
        if yi >= 10_000 { return String(format: "%.2f 兆", yi / 10_000) }
        if yi >= 10 { return "\(Int(yi.rounded()).formatted(.number.grouping(.automatic))) 億" }
        return "\(decimal((yi * 10).rounded() / 10)) 億"
    }

    /// 特技: one plain line from the fund's type and its published fee. It says what the fund holds, never who should
    /// buy it.
    static func skill(_ fund: Fund, fee: AnnualExpense?) -> String {
        var kind: String
        switch (fund.structure, DexSeries.of(fund)) {
        case ("槓桿型", _): kind = "每天追蹤指數漲跌的倍數，漲跌都會放大"
        case ("反向型", _): kind = "每天追蹤指數的反向漲跌，和指數走反方向"
        case (_, .bond): kind = "以債券為主，價格主要跟著利率變動"
        case (_, .highDividend): kind = "挑選配息較高的股票，一次買進一籃"
        case (_, .marketCap): kind = "依市值挑選大型公司，一次買進一籃股票"
        case (_, .theme): kind = fund.assetKind == "商品" ? "追蹤商品或期貨價格，不是一籃股票" : "集中買進同一主題的一籃股票"
        }
        if fund.isActive { kind = "由經理人主動挑選持股；" + kind }
        let cost = fee.map { "\(String($0.year)) 年總費用率 \(decimal($0.total))%" } ?? "年度費用尚未公布"
        return "\(kind)；\(cost)。"
    }

    /// The 「特技」 tab under the card (使用者 2026-12-07: the fund's skill in plain words): what the 特技 line says,
    /// spelled out as facts. How it is run and what it buys, what and where it holds, leveraged or inverse, the
    /// published fee in its parts, 受益人數 with the day it was counted (`asOf`, the bundled snapshot's), the listing
    /// day, the fund house and the rough risk by asset type. A fact this phone does not have is left out, except the
    /// fee, which says it is not published yet. Never who should buy it.
    static func skillFacts(_ fund: Fund, fee: AnnualExpense?, holders: Int?, asOf: String?) -> [DexFactRow] {
        let noun = holdingNoun(fund)
        var rows = [
            DexFactRow(id: "style", title: "操作方式", value: fund.isActive ? "主動式：由經理人挑選\(noun)" : "被動式：照指數的規則配置\(noun)"),
            DexFactRow(id: "asset", title: "投資標的", value: fund.assetClass),
            DexFactRow(id: "region", title: "投資地區", value: fund.region),
        ]
        if fund.structure != "一般型" { rows.append(DexFactRow(id: "structure", title: "結構", value: fund.structure)) }
        rows.append(DexFactRow(id: "fee", title: "年度費用", value: fee.map(feeParts) ?? "年度費用尚未公布"))
        if let holders, holders > 0 {
            let day = asOf.map { "（截至 \($0)）" } ?? ""
            rows.append(DexFactRow(id: "holders", title: "受益人數", value: "\(holders.formatted(.number.grouping(.automatic))) 人" + day))
        }
        if let listed = fund.listingDate, DataChecks.date(listed) != nil {
            rows.append(DexFactRow(id: "listed", title: "上市日期", value: listed.replacingOccurrences(of: "-", with: "/")))
        }
        if let issuer = fund.issuer { rows.append(DexFactRow(id: "issuer", title: "發行投信", value: issuer)) }
        rows.append(DexFactRow(id: "risk", title: "風險", value: "依資產類型粗估，" + fund.riskSentence))
        return rows
    }

    /// What the fund buys, for the 操作方式 row: a bond or futures fund holds no stocks (its 特技 line says so too), and
    /// a leveraged or inverse one holds futures or swaps beside or instead of them.
    static func holdingNoun(_ fund: Fund) -> String {
        if fund.structure != "一般型" { return "投資部位" }
        switch fund.assetKind {
        case "債券": return "債券"
        case "商品": return "期貨部位"
        default: return "持股"
        }
    }

    /// 「2025 年總費用率 0.22%（經理費 0.11%、保管費 0.03%、交易成本與其他 0.08%）」: the published total and its parts,
    /// the rest (trading commission, tax and other costs) as one part so the brackets add up to the total. The rest is
    /// left out when it rounds to nothing.
    static func feeParts(_ fee: AnnualExpense) -> String {
        var parts = ["經理費 \(decimal(fee.management))%", "保管費 \(decimal(fee.custody))%"]
        let rest = fee.total - fee.management - fee.custody
        if rest >= 0.005 { parts.append("交易成本與其他 \(decimal(rest))%") }
        return "\(String(fee.year)) 年總費用率 \(decimal(fee.total))%（" + parts.joined(separator: "、") + "）"
    }

    /// 星等 as a labelled fact: the rough risk level by asset type (`Fund.riskLevel`), out of five.
    static func riskStars(_ fund: Fund) -> Int {
        switch fund.riskLevel {
        case "高": return 5
        case "中高": return 4
        case "中": return 3
        default: return 0
        }
    }
}
