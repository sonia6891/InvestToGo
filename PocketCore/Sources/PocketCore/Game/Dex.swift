import Foundation

/// The four collection-book shelves. Raw values are the labels the dex screen shows.
enum DexSeries: String, CaseIterable {
    case marketCap = "市值型", highDividend = "高股息", bond = "債券", theme = "主題"

    /// Precedence: bond, then high dividend, then market cap; everything else (including leveraged / inverse /
    /// unclassified funds) is a theme.
    static func of(_ fund: Fund) -> DexSeries {
        if (fund.fundType ?? "").contains("債") || fund.name.contains("債") { return .bond }
        if fund.strategy == .income || ["高股息", "高息", "優息"].contains(where: { fund.name.contains($0) }) { return .highDividend }
        if fund.strategy == .saving || tracksBroadMarket(fund) { return .marketCap }
        return .theme
    }

    /// Index funds of a whole market's large companies (台灣50, 中型100, MSCI 台灣, S&P 500, 日經 225, NASDAQ-100, 滬深
    /// 300…), by the words their names carry. Not: leveraged or inverse, futures (期…), active funds, and the
    /// growth / tech / small-cap / property slices of those indexes.
    static let broadMarketWords = ["台灣50", "台50", "中型100", "摩台", "MSCI台灣", "臺灣加權", "台灣加權", "富櫃50", "公司治理",
                                   "台精彩50", "S&P500", "標普500", "日經225", "日本東證", "富邦日本", "歐洲50", "富邦歐洲", "道瓊",
                                   "NASDAQ", "上証", "上證50", "滬深", "深100", "中國A50", "MSCI中國", "恒生國企", "印度", "越南",
                                   "KOSPI", "世界股票", "全球藍籌", "美國50", "新興市場"]
    static let sliceWords = ["正2", "反1", "槓桿", "反向", "成長", "生技", "精選", "科技", "地產", "中小", "NASDAQxT"]

    static func tracksBroadMarket(_ fund: Fund) -> Bool {
        let name = fund.name.replacingOccurrences(of: " ", with: "")
        guard !name.hasPrefix("期"), !fund.id.hasSuffix("A"), !name.contains("主動") else { return false }
        return broadMarketWords.contains { name.contains($0) } && !sliceWords.contains { name.contains($0) }
    }

    /// The bundled catalogue's funds, one per code. Empty when the catalogue is not bundled (the widget).
    static let bundledFunds: [Fund] = {
        var seen = Set<String>()
        return (CatalogSnapshot.bundled()?.funds ?? []).filter { seen.insert($0.id).inserted }
    }()

    /// The bundled catalogue's codes per series: the series achievements' fixed `goal`, shown until the live
    /// catalogue is handed over (`useListing`). Empty when the catalogue is not bundled (the widget).
    static let bundledCodes: [DexSeries: Set<String>] = {
        Dictionary(grouping: DexSeries.bundledFunds, by: { DexSeries.of($0) }).mapValues { Set($0.map(\.id)) }
    }()

    /// The bundled catalogue's series by code: where a collected card that the live catalogue no longer lists sits.
    static let bundledSeries: [String: DexSeries] = DexSeries.codes(DexSeries.bundledFunds)

    /// Series by code for `funds`; a code listed twice keeps its first entry.
    static func codes(_ funds: [Fund]) -> [String: DexSeries] {
        var out: [String: DexSeries] = [:]
        for fund in funds where out[fund.id] == nil { out[fund.id] = DexSeries.of(fund) }
        return out
    }

    // One definition of what a series holds, shared by the dex book and the series achievements (DEX-SERIES-GOAL):
    // the funds listed now, plus every collected card the listing has dropped (the book keeps it, marked 已下市).
    // Counting the bundled catalogue instead made a delisted fund an impossible goal, and a new listing a slot that
    // never counted. The listing is the live catalogue the app shows, handed over with `useListing`; until then, and
    // where there is none (tests, the widget), the bundled one.
    private static let listingLock = NSLock()
    private static var liveListing: [String: DexSeries]? = nil

    /// The series of every fund listed now.
    static var listing: [String: DexSeries] {
        listingLock.lock()
        defer { listingLock.unlock() }
        return liveListing ?? DexSeries.bundledSeries
    }

    /// The codes listed now.
    static var listedCodes: Set<String> { Set(listing.keys) }

    /// The app hands over the catalogue its dex book shows, at launch and whenever the catalogue is replaced. An
    /// empty list is ignored: a catalogue that failed to load must not empty every series.
    static func useListing(_ funds: [Fund]) {
        guard !funds.isEmpty else { return }
        let next = codes(funds)
        listingLock.lock()
        liveListing = next
        listingLock.unlock()
    }

    /// The codes of series `s`: those `funds` lists, plus collected codes it no longer lists, placed by the bundled
    /// catalogue's series (a card neither the listing nor the bundled catalogue knows has no series to sit in).
    static func members(_ s: DexSeries, funds: [Fund], collected: [String: Date]) -> Set<String> {
        members(s, listing: codes(funds), collected: collected)
    }

    /// The same from a listing of series by code (`DexSeries.listing` for the current one).
    static func members(_ s: DexSeries, listing: [String: DexSeries], collected: [String: Date]) -> Set<String> {
        var out = Set(listing.filter { $0.value == s }.keys)
        for code in collected.keys where listing[code] == nil && DexSeries.bundledSeries[code] == s { out.insert(code) }
        return out
    }
}

/// The 規模, 殖利率 and 波動 facts of every ETF from one day's official open data (Scripts/build_dex_facts.py), so each
/// card ranks on the same footing whatever this phone has downloaded. 規模 is in 億元; 殖利率 is the last 365 days'
/// cash distributions over the latest close (funds listed a year or more); 波動 is the year's annualised volatility of
/// daily returns with distributions added back, in %.
struct DexSnapshot: Codable, Equatable {
    struct Row: Codable, Equatable {
        var aum: Double?
        var holders: Int?
        var yield: Double?
        var volatility: Double?
    }
    var asOf: String
    /// The month of the TPEx size report ("202611").
    var sizeMonth: String
    var tradingDays: Int
    var funds: [String: Row]

    var valid: Bool {
        guard DataChecks.date(asOf) != nil, !funds.isEmpty, tradingDays >= 200 else { return false }
        func within(_ value: Double?, _ limit: Double) -> Bool {
            guard let value else { return true }
            return value.isFinite && value >= 0 && value < limit
        }
        for (code, row) in funds {
            guard DataChecks.code(code), within(row.aum, 1_000_000), within(row.yield, 60), within(row.volatility, 400),
                  (row.holders ?? 0) >= 0 else { return false }
        }
        return true
    }

    static let bundled: DexSnapshot? = {
        guard let url = CoreBundle.bundle.url(forResource: "dex-facts", withExtension: "json"), let bytes = try? Data(contentsOf: url),
              let value = try? JSONDecoder().decode(Self.self, from: bytes), value.valid else { return nil }
        return value
    }()

    /// Puts the snapshot's 規模, 殖利率 and 波動 into `facts`.
    func apply(to facts: inout DexFacts) {
        for (code, row) in funds {
            if let aum = row.aum { facts.aum[code] = aum }
            if let holders = row.holders { facts.holders[code] = holders }
            if let yield = row.yield { facts.yield[code] = yield }
            if let volatility = row.volatility { facts.volatility[code] = volatility }
        }
    }
}

/// Five 1-10 bars, 0 when the fact is missing (the screen shows "—"). Facts only: no total, no recommendation.
struct DexStats: Equatable {
    var fee: Int
    var size: Int
    var yield: Int
    var volatility: Int
    var history: Int
}

/// The raw facts per fund id. Any of them may be missing for a fund.
struct DexFacts {
    var feeRate: [String: Double] = [:]
    var aum: [String: Double] = [:]
    var yield: [String: Double] = [:]
    var volatility: [String: Double] = [:]
    var listed: [String: Date] = [:]
    /// 受益人數 (listed ETFs only), shown beside 規模.
    var holders: [String: Int] = [:]
}

enum Dex {
    /// `band = ceil(rank / count * 10)` with `rank` = how many values are <= this fund's (so a tie shares the
    /// HIGHEST rank of its group: tied leaders all get 10 bars, and all-equal values all get 10).
    /// Non-finite values are treated as missing: 0 bars and left out of `count`.
    /// Fee is reversed (lower fee -> more bars) and history ranks by age (older -> more bars).
    /// Size and history rank across `among`; yield and volatility only within the fund's own series.
    static func stats(for fund: Fund, among: [Fund], facts: DexFacts) -> DexStats {
        var seen = Set<String>()
        let unique = (among + [fund]).filter { seen.insert($0.id).inserted }
        let all = unique
        let series = DexSeries.of(fund)
        let sameSeries = all.filter { DexSeries.of($0) == series }
        return DexStats(
            fee: band(of: fund, in: all, value: { facts.feeRate[$0.id].map { -$0 } }),
            size: band(of: fund, in: all, value: { facts.aum[$0.id] }),
            yield: band(of: fund, in: sameSeries, value: { facts.yield[$0.id] }),
            volatility: band(of: fund, in: sameSeries, value: { facts.volatility[$0.id] }),
            history: band(of: fund, in: all, value: { facts.listed[$0.id].map { -$0.timeIntervalSince1970 } }))
    }

    private static func band(of fund: Fund, in funds: [Fund], value: (Fund) -> Double?) -> Int {
        guard let mine = value(fund), mine.isFinite else { return 0 }
        let values = funds.compactMap(value).filter(\.isFinite)
        let rank = values.filter { $0 <= mine }.count
        return min(10, max(1, Int((Double(rank) / Double(values.count) * 10).rounded(.up))))
    }
}

extension GameState {
    /// Collects the card the first time it is viewed and returns the experience it earned: `[.firstDexCard]` for the
    /// first `GameRules.dexXPPerMonth` new cards of the Taipei calendar month, `[]` after that (the card is still
    /// collected) and for a card already held (ruling R34). Calls `award(.firstDexCard)` itself, so callers must not
    /// award again; whether the card was new is `collected[symbol] == nil` before the call.
    mutating func collect(_ symbol: String, now: Date) -> [XPEvent] {
        guard collected[symbol] == nil else { return [] }
        let month = YearMonth(now)
        let earlier = collected.values.filter { YearMonth($0) == month }.count
        collected[symbol] = now
        // The week's new-card training points, paid even when the month's card experience is used up (§A.11).
        earnTraining(Training.key(.newcard, Training.weekKey(now)), Training.Source.newcard.points)
        guard earlier < GameRules.dexXPPerMonth else { return [] }
        award(.firstDexCard, at: now)
        return [.firstDexCard]
    }

    /// Series `s` as the book `funds` shows it: its members (listed, plus collected cards no longer listed) and how
    /// many of them are collected. The same membership the series achievement counts.
    func seriesProgress(_ s: DexSeries, funds: [Fund]) -> (got: Int, total: Int) {
        let members = DexSeries.members(s, funds: funds, collected: collected)
        return (members.filter { collected[$0] != nil }.count, members.count)
    }

    /// The codes series `s` holds for this player now: listed in the current catalogue, plus collected cards it no
    /// longer lists. The series achievement's goal.
    func seriesMembers(_ s: DexSeries) -> Set<String> {
        DexSeries.members(s, listing: DexSeries.listing, collected: collected)
    }

    /// Members of series `s` collected: the series achievement's progress, always reachable.
    func seriesCollected(_ s: DexSeries) -> Int {
        seriesMembers(s).filter { collected[$0] != nil }.count
    }

    /// Cards of the bundled catalogue's series `s` collected (the series achievements count these).
    func collectedInBundled(_ s: DexSeries) -> Int {
        (DexSeries.bundledCodes[s] ?? []).filter { collected[$0] != nil }.count
    }
}

/// Every ETF's game character (Scripts/export_characters.py): its name by code; the art is the asset
/// "Characters/<code>". A fund listed after this bundle was built has none, and its card shows the series object.
enum DexCharacters {
    static let names: [String: String] = {
        guard let url = CoreBundle.bundle.url(forResource: "dex-characters", withExtension: "json"),
              let bytes = try? Data(contentsOf: url),
              let value = try? JSONDecoder().decode([String: String].self, from: bytes) else { return [:] }
        return value
    }()

    static func name(_ code: String) -> String? { names[code] }

    /// The asset name of `code`'s character, nil when it has none.
    static func asset(_ code: String) -> String? { names[code] == nil ? nil : "Characters/\(code)" }

    static let frames: [String: CharacterFrame] = {
        struct Measured: Decodable { let box: [Int]; let bg: [String] }
        guard let url = CoreBundle.bundle.url(forResource: "dex-character-frames", withExtension: "json"),
              let bytes = try? Data(contentsOf: url),
              let value = try? JSONDecoder().decode([String: Measured].self, from: bytes) else { return [:] }
        return value.compactMapValues { m in
            guard m.box.count == 4, m.bg.count == 2, let top = UInt32(m.bg[0], radix: 16),
                  let foot = UInt32(m.bg[1], radix: 16) else { return nil }
            let side = Double(CharacterFrame.side)
            return CharacterFrame(left: Double(m.box[0]) / side, top: Double(m.box[1]) / side,
                                  right: Double(m.box[2]) / side, bottom: Double(m.box[3]) / side,
                                  topColour: top, footColour: foot)
        }
    }()

    /// Where `code`'s character stands in its render; nil when it has none (or the bundle has no frame for it).
    static func frame(_ code: String) -> CharacterFrame? { frames[code] }

    /// Each character's story (dex-character-stories.json, 使用者 2026-12-07: say under the card why the character
    /// looks the way it does and what the fund is like): which of its looks come from which of the fund's facts, and
    /// three tags of those facts. Facts only, never advice; checked against the fund data when written.
    static let stories: [String: CharacterStory] = {
        guard let url = CoreBundle.bundle.url(forResource: "dex-character-stories", withExtension: "json"),
              let bytes = try? Data(contentsOf: url),
              let value = try? JSONDecoder().decode([String: CharacterStory].self, from: bytes) else { return [:] }
        return value
    }()

    /// `code`'s character's story; nil when it has none.
    static func story(_ code: String) -> CharacterStory? { stories[code] }
}

/// Why a character looks the way it does (`why`, one or two sentences) and three short tags of its fund's facts.
struct CharacterStory: Decodable, Equatable, Sendable {
    let why: String
    let traits: [String]
}

/// Where a character stands in its square render (dex-character-frames.json, measured by Scripts/export_characters.py):
/// the box around it and whatever it holds, in fractions of the square's side, and the render's backdrop at the
/// square's left and right edges near its top and at its foot.
struct CharacterFrame: Equatable, Sendable {
    /// The renders' side in pixels; the measured boxes are in these.
    static let side = 1024
    let left, top, right, bottom: Double
    /// 0xRRGGBB.
    let topColour, footColour: UInt32
}

/// Lays a square character render in a window of any shape so its head and as much of it as `Fit` asks show, at about
/// one size on every card (使用者 2026-12-07: filling a wide window cut heads and feet off, and the characters, drawn at
/// different sizes and places in their squares, came out big on one card and small on the next; then: the dex card
/// shows at least the upper body, big, and the whole body is for elsewhere).
///
/// The top `fit.upper` of the character's height, or 3/4 of its width when that is more (a stingray, a robot ball with
/// arms), takes `fill` of the window's height above `foot`, the strip a card keeps for its code plate; the character is
/// never wider than `wide` of the window, and a small one is not blown up past `fit.zoom` times that height. A character
/// that then fits whole stands in the middle of that space; a taller one keeps its head just under the window's top and
/// runs on behind the plate and out of the window. A square that covers the window is kept from showing its edges, as
/// far as the character stays in its space. Where it does not cover (most cards are wider than tall), the view paints
/// the render's backdrop colours and fades the square's edges into them.
enum CharacterFraming {
    static let fill = 0.9
    static let breadth = 0.75
    static let wide = 0.92
    /// The share of each side of the square that fades into the painted backdrop.
    static let fade = 0.14
    /// The share of a card's picture window its code plate covers at the foot.
    static let cardFoot = 0.2

    /// How much of the character a window shows.
    struct Fit: Equatable, Sendable {
        /// The share of the character's height, from its top, that shows above the foot.
        let upper: Double
        /// How far a small character may be blown up, in heights of the space above the foot.
        let zoom: Double

        /// The whole character: the battle tiles and the 收藏冊.
        static let whole = Fit(upper: 1, zoom: 1.6)
        /// Head to about the hips, big: the dex card.
        static let upperBody = Fit(upper: 0.6, zoom: 2.2)
    }

    /// The square's side and its top-left corner in the window, in the window's units.
    struct Placement: Equatable, Sendable {
        let side: Double
        let x: Double
        let y: Double
    }

    static func place(_ frame: CharacterFrame, width: Double, height: Double, foot: Double = 0,
                      fit: Fit = .whole) -> Placement {
        let room = max(height - foot, 1)
        let tallness = max(frame.bottom - frame.top, 0.01)
        let breadthNeeded = breadth * (frame.right - frame.left)
        let shown = max(fit.upper * tallness, breadthNeeded, 0.01)
        let side = min(fill * room / shown, wide * width / max(frame.right - frame.left, 0.01), fit.zoom * room)
        var x = width / 2 - (frame.left + frame.right) / 2 * side
        var y: Double
        if tallness * side <= fill * room + 0.000001 {
            y = room / 2 - (frame.top + frame.bottom) / 2 * side
        } else {
            y = (1 - fill) / 2 * room - frame.top * side
        }
        if side >= width { x = min(max(x, width - side), 0) }
        if side >= height { y = min(max(y, height - side), 0) }
        // Hiding the square's edges never pushes the character (its shown part) out of its space.
        let shownBottom = frame.top + fit.upper * tallness
        x = min(max(x, -frame.left * side), width - frame.right * side)
        y = min(max(y, -frame.top * side), room - shownBottom * side)
        return Placement(side: side, x: x, y: y)
    }
}
