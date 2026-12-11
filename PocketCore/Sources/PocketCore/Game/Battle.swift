import Foundation

// The card battle (card-battle design §4, contract §A.2–A.9, A.14). Battle numbers are game rules only: a card's
// strength comes from its code (its move), its series and its training, never from any ETF fact (fees, size, yield,
// volatility, listing date). `Battle.simulate` takes two decks and a seed and nothing else, so the result can not
// depend on fund data, the clock or the device, and both phones replay the same battle.

/// a = the player who issued the challenge, b = the one who accepted it.
enum BattleSide: String, Codable, Hashable {
    case a, b
    var other: BattleSide { self == .a ? .b : .a }
}

/// A card's four stats. Every card starts from the same base; each training point adds `perPoint` (design 4.2, 4.3).
enum BattleStat: String, Codable, CaseIterable, Hashable {
    case atk, def, hp, spd
    var label: String {
        switch self {
        case .atk: return "攻"
        case .def: return "守"
        case .hp: return "體"
        case .spd: return "速"
        }
    }
    var base: Int { self == .hp ? 30 : 10 }
    var perPoint: Int { self == .hp ? 6 : 2 }
}

/// The stat points a card has handed out. JSON keys atk, def, hp, spd, always all four.
struct StatAllocation: Codable, Equatable, Hashable {
    var atk = 0, def = 0, hp = 0, spd = 0

    /// The points handed out. Saturates instead of trapping, so a damaged file with huge numbers reads as "too many"
    /// (and is reset by the checks that use this) rather than crashing the app.
    var total: Int { Training.saturatingSum([atk, def, hp, spd]) }

    subscript(stat: BattleStat) -> Int {
        get {
            switch stat {
            case .atk: return atk
            case .def: return def
            case .hp: return hp
            case .spd: return spd
            }
        }
        set {
            switch stat {
            case .atk: atk = newValue
            case .def: def = newValue
            case .hp: hp = newValue
            case .spd: spd = newValue
            }
        }
    }

    /// The stat's value in battle: its base plus `perPoint` for each point. Saturates like `total`: a damaged saved deck
    /// (a battle history entry the screens draw) reads as a huge number rather than crashing the app.
    func value(_ stat: BattleStat) -> Int {
        let (scaled, overflow) = stat.perPoint.multipliedReportingOverflow(by: self[stat])
        if overflow { return self[stat] > 0 ? Int.max : Int.min }
        return Training.saturatingSum([stat.base, scaled])
    }

    /// No negative points, and no more than the `level − 1` a card of that level has earned. `level` is 1…10 at
    /// every caller, so the sum can not overflow.
    func fits(level: Int) -> Bool { atk >= 0 && def >= 0 && hp >= 0 && spd >= 0 && total <= level - 1 }
}

/// A missing key reads as 0 (in an extension, so the memberwise initializer stays).
extension StatAllocation {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        atk = try c.decodeIfPresent(Int.self, forKey: .atk) ?? 0
        def = try c.decodeIfPresent(Int.self, forKey: .def) ?? 0
        hp = try c.decodeIfPresent(Int.self, forKey: .hp) ?? 0
        spd = try c.decodeIfPresent(Int.self, forKey: .spd) ?? 0
    }
}

/// The level-10 milestone, one or the other: learn a second move, or raise the card's type bonus from ×1.5 to ×1.7.
enum Lv10Choice: String, Codable, Hashable { case move, boost }

/// The series' English keys (the battle's wire format and sync) and the type wheel.
extension DexSeries {
    var key: String {
        switch self {
        case .marketCap: return "marketCap"
        case .highDividend: return "highDividend"
        case .bond: return "bond"
        case .theme: return "theme"
        }
    }

    init?(key: String) {
        guard let found = DexSeries.allCases.first(where: { $0.key == key }) else { return nil }
        self = found
    }

    /// The series this one beats: 市值型 → 主題 → 高股息 → 債券 → 市值型. A game rule only: it says nothing about which
    /// kind of fund is better.
    var counters: DexSeries {
        switch self {
        case .marketCap: return .theme
        case .theme: return .highDividend
        case .highDividend: return .bond
        case .bond: return .marketCap
        }
    }
}

/// One card of a deck, as it is sent to the server and stored with a battle (§A.17).
struct DeckCard: Equatable, Hashable {
    var code: String
    /// Its place in the line-up, 1–5.
    var order: Int
    var series: DexSeries
    var level: Int
    var alloc: StatAllocation
    /// Only a level-10 card may have one.
    var lv10: Lv10Choice?

    init(code: String, order: Int, series: DexSeries, level: Int = 1, alloc: StatAllocation = StatAllocation(), lv10: Lv10Choice? = nil) {
        self.code = code; self.order = order; self.series = series; self.level = level; self.alloc = alloc; self.lv10 = lv10
    }
}

/// The wire format: keys code, order, series, level, alloc, lv10. The series is written as its `key`; `lv10` is left
/// out when nil and reads back as nil when missing or null. An unknown series or choice, or a missing level or
/// allocation, is a decoding error: the wire format always has them.
extension DeckCard: Codable {
    enum CodingKeys: String, CodingKey { case code, order, series, level, alloc, lv10 }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let seriesKey = try c.decode(String.self, forKey: .series)
        guard let series = DexSeries(key: seriesKey) else {
            throw DecodingError.dataCorruptedError(forKey: .series, in: c, debugDescription: "Unknown series \(seriesKey)")
        }
        var choice: Lv10Choice? = nil
        if let raw = try c.decodeIfPresent(String.self, forKey: .lv10) {
            guard let known = Lv10Choice(rawValue: raw) else {
                throw DecodingError.dataCorruptedError(forKey: .lv10, in: c, debugDescription: "Unknown level-10 choice \(raw)")
            }
            choice = known
        }
        let code = try c.decode(String.self, forKey: .code)
        let order = try c.decode(Int.self, forKey: .order)
        let level = try c.decode(Int.self, forKey: .level)
        let alloc = try c.decode(StatAllocation.self, forKey: .alloc)
        self.init(code: code, order: order, series: series, level: level, alloc: alloc, lv10: choice)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(code, forKey: .code)
        try c.encode(order, forKey: .order)
        try c.encode(series.key, forKey: .series)
        try c.encode(level, forKey: .level)
        try c.encode(alloc, forKey: .alloc)
        try c.encodeIfPresent(lv10, forKey: .lv10)
    }
}

/// One side of one round, with 看破 already applied.
struct BattleFighter: Equatable {
    let side: BattleSide
    let card: DeckCard
    /// The moves in effect this round (those the opponent's 看破 cancelled are gone).
    let moves: [BattleMove]
    /// The card's own moves that the opponent's 看破 cancelled this round.
    let cancelled: [BattleMove]
    let enhanced: Bool
    let boost: Bool
    let atk: Int
    let def: Int
    let maxHP: Int
    let spd: Int

    func has(_ move: BattleMove) -> Bool { moves.contains(move) }

    /// `opponent` is the card it meets this round: when that card's own moves (before any cancelling) include 看破,
    /// every move of this one but 看破 stops working. 看破 is settled before the stats, so a cancelled 厚實 adds no 體.
    static func make(_ card: DeckCard, side: BattleSide, opponent: DeckCard) -> BattleFighter {
        let own = BattleMoves.moves(for: card)
        let seen = BattleMoves.moves(for: opponent).contains(.insight)
        let moves = seen ? own.filter { $0 == .insight } : own
        let cancelled = seen ? own.filter { $0 != .insight } : []
        let enhanced = card.level >= Training.enhanceLevel
        var maxHP = card.alloc.value(.hp)
        if moves.contains(.sturdy) { maxHP += enhanced ? 10 : 4 }
        return BattleFighter(side: side, card: card, moves: moves, cancelled: cancelled, enhanced: enhanced,
                             boost: card.level == Training.maxLevel && card.lv10 == .boost,
                             atk: card.alloc.value(.atk), def: card.alloc.value(.def), maxHP: maxHP, spd: card.alloc.value(.spd))
    }
}

/// What happened, in order, for the replay to play. Each case carries what the screen shows at that moment.
enum BattleEvent: Equatable {
    case roundStart(round: Int, a: BattleFighter, b: BattleFighter, first: BattleSide, bySeed: Bool)
    /// `attackerMoves` / `defenderMoves`: the moves that actually did something on this hit, in `BattleMove.allCases`
    /// order. Attacker: 先制, 蓄力, 連擊 (hit 6), 背水 (when it applies), 穿透 (always), 穩定 (when its own 穩定 set the roll
    /// to 110), 看破 (when an enhanced 看破 turned 75 into 100). Defender: 鐵壁 (when it halved this hit), 威嚇 (always),
    /// 穩定 (when its 穩定 set the roll to 90). `typePercent` and `roll` are the values used; hpA / hpB are after the hit.
    case hit(round: Int, attacker: BattleSide, number: Int, damage: Int, typePercent: Int, roll: Int,
             attackerMoves: [BattleMove], defenderMoves: [BattleMove], hpA: Int, hpB: Int)
    case reflect(round: Int, by: BattleSide, damage: Int, hpA: Int, hpB: Int)
    case heal(round: Int, side: BattleSide, amount: Int, hpA: Int, hpB: Int)
    case knockout(round: Int, side: BattleSide)
    case roundEnd(round: Int, winner: BattleSide, hpA: Int, hpB: Int, winsA: Int, winsB: Int, bySeed: Bool)
    case battleEnd(winner: BattleSide, winsA: Int, winsB: Int)
}

struct BattleResult: Equatable {
    let winner: BattleSide
    /// Each round's winner in order (3 to 5 of them).
    let rounds: [BattleSide]
    let winsA: Int
    let winsB: Int
    let events: [BattleEvent]
}

/// A value for each side, read and written by side.
private struct BattleSides<Value> {
    var a: Value
    var b: Value
    subscript(side: BattleSide) -> Value {
        get { side == .a ? a : b }
        set { if side == .a { a = newValue } else { b = newValue } }
    }
}

enum Battle {
    /// Shown on every battle screen.
    static let disclaimer = "對戰數值是遊戲規則，跟 ETF 的表現無關，不是評分或推薦。"
    static let deckSize = 5
    static let winsNeeded = 3
    /// Battles kept in `GameState.battleHistory`.
    static let historyLimit = 50
    /// Coins for a win; at most `paidWinsPerDay` wins a Taipei day are paid. A loss pays no coins (design 4.6).
    static let winCoins = 10
    static let paidWinsPerDay = 5
    /// The first battles of a Taipei day that earn a training point, won or lost.
    static let trainedBattlesPerDay = 3

    /// Five cards with different valid codes, orders exactly 1…5, levels 1…10, stat points that are not negative and
    /// add up to no more than `level − 1`, and a level-10 choice only on a level-10 card.
    static func isValid(_ deck: [DeckCard]) -> Bool {
        guard deck.count == deckSize,
              Set(deck.map(\.code)).count == deckSize,
              Set(deck.map(\.order)) == Set(1...deckSize) else { return false }
        return deck.allSatisfy { card in
            DataChecks.code(card.code)
                && (1...Training.maxLevel).contains(card.level)
                && card.alloc.fits(level: card.level)
                && (card.lv10 == nil || card.level == Training.maxLevel)
        }
    }

    /// The server's seed: exactly 16 lowercase hexadecimal characters, otherwise nil.
    static func seed(hex: String) -> UInt64? {
        let bytes = Array(hex.utf8)
        guard bytes.count == 16, bytes.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }) else { return nil }
        return UInt64(hex, radix: 16)
    }

    /// The seed as 16 lowercase hexadecimal characters, zero-padded on the left.
    static func hex(_ seed: UInt64) -> String {
        let digits = String(seed, radix: 16)
        return String(repeating: "0", count: max(0, 16 - digits.count)) + digits
    }

    /// The type bonus of one hit, in percent: 150 when the attacker's series beats the defender's (170 with the level-10
    /// boost), 75 when it is beaten, 100 across the wheel. An enhanced 看破 in effect turns the 75 into 100.
    static func typePercent(attacker: BattleFighter, defender: BattleFighter) -> Int {
        let mine = attacker.card.series, theirs = defender.card.series
        if mine.counters == theirs { return attacker.boost ? 170 : 150 }
        if theirs.counters == mine { return attacker.has(.insight) && attacker.enhanced ? 100 : 75 }
        return 100
    }

    /// The whole battle, best of five, or nil when either deck is invalid. The result depends on the two decks and the
    /// seed only: no ETF data, no clock, no device. The steps and the order the generator is drawn in follow the
    /// contract's reference model exactly (§A.7, appendix 2), integer arithmetic throughout.
    static func simulate(deckA: [DeckCard], deckB: [DeckCard], seed: UInt64) -> BattleResult? {
        guard isValid(deckA), isValid(deckB) else { return nil }
        let lineA = deckA.sorted { $0.order < $1.order }, lineB = deckB.sorted { $0.order < $1.order }
        var rng = SplitMix64(seed: seed)
        var wins = BattleSides(a: 0, b: 0)
        var rounds: [BattleSide] = []
        var events: [BattleEvent] = []
        for round in 1...deckSize {
            let fighters = BattleSides(a: BattleFighter.make(lineA[round - 1], side: .a, opponent: lineB[round - 1]),
                                       b: BattleFighter.make(lineB[round - 1], side: .b, opponent: lineA[round - 1]))
            let roundWinner = play(round: round, fighters: fighters, rng: &rng, wins: &wins, events: &events)
            rounds.append(roundWinner)
            if wins[roundWinner] == winsNeeded { break }
        }
        let winner: BattleSide = wins.a == winsNeeded ? .a : .b
        events.append(.battleEnd(winner: winner, winsA: wins.a, winsB: wins.b))
        return BattleResult(winner: winner, rounds: rounds, winsA: wins.a, winsB: wins.b, events: events)
    }

    /// One round: who goes first, the exchange of hits, 回氣, and who won it. Returns the round's winner.
    private static func play(round: Int, fighters: BattleSides<BattleFighter>, rng: inout SplitMix64,
                             wins: inout BattleSides<Int>, events: inout [BattleEvent]) -> BattleSide {
        let fa = fighters.a, fb = fighters.b
        var hp = BattleSides(a: fa.maxHP, b: fb.maxHP)
        var taken = BattleSides(a: 0, b: 0)
        var reflects = BattleSides(a: 0, b: 0)

        // 先制 first; otherwise the faster card; a draw only when both or neither have 先制 and the speeds are equal.
        let first: BattleSide
        var startBySeed = false
        if fa.has(.first) != fb.has(.first) {
            first = fa.has(.first) ? .a : .b
        } else if fa.spd != fb.spd {
            first = fa.spd > fb.spd ? .a : .b
        } else {
            first = rng.next() % 2 == 0 ? .a : .b
            startBySeed = true
        }
        events.append(.roundStart(round: round, a: fa, b: fb, first: first, bySeed: startBySeed))

        let limit = BattleSides(a: fa.has(.combo) ? 6 : 5, b: fb.has(.combo) ? 6 : 5)
        for turn in 0..<(2 * max(limit.a, limit.b)) {
            let attacker = turn % 2 == 0 ? first : first.other
            let target = attacker.other
            let number = turn / 2 + 1
            // A hit past this side's limit is skipped and draws nothing.
            if number > limit[attacker] { continue }
            let x = fighters[attacker], y = fighters[target]

            // Always drawn, even when 穩定 replaces it, so the numbers after it do not shift.
            var roll = 90 + Int(rng.next() % 21)
            var steadyAttacker = false, steadyDefender = false
            if x.has(.steady) && (x.enhanced || number <= 3) {
                roll = 110; steadyAttacker = true
            } else if y.has(.steady) && y.enhanced {
                roll = 90; steadyDefender = true
            }

            var defense = y.def
            if x.has(.pierce) { defense = max(0, defense - (x.enhanced ? 3 : 1)) }
            let base2 = max(0, 2 * x.atk - defense)   // (攻 − 守 ÷ 2) × 2, kept whole
            let percent = typePercent(attacker: x, defender: y)
            let countered = y.card.series.counters == x.card.series

            // Every multiplier goes into the numerator and the denominator; one division at the end.
            var numerator = base2 * percent * roll
            var denominator = 20_000
            var used: Set<BattleMove> = []
            var guarded: Set<BattleMove> = []
            if x.has(.first) && (number == 1 || (x.enhanced && number == 2)) {
                numerator *= 160; denominator *= 100; used.insert(.first)
            }
            if x.has(.charge) && (number == 3 || (x.enhanced && number == 5)) {
                numerator *= 160; denominator *= 100; used.insert(.charge)
            }
            if x.has(.combo) && number == 6 {
                numerator *= x.enhanced ? 150 : 60; denominator *= 100; used.insert(.combo)
            }
            if x.has(.lastStand) && hp[attacker] * 2 <= x.maxHP {
                numerator *= x.enhanced ? 160 : 125; denominator *= 100; used.insert(.lastStand)
            }
            if y.has(.ironWall) && taken[target] < (y.enhanced ? 2 : 1) {
                numerator *= 50; denominator *= 100; guarded.insert(.ironWall)
            }
            if y.has(.intimidate) {
                numerator *= y.enhanced ? 80 : 90; denominator *= 100; guarded.insert(.intimidate)
            }
            if x.has(.pierce) { used.insert(.pierce) }
            if steadyAttacker { used.insert(.steady) }
            if countered && x.has(.insight) && x.enhanced { used.insert(.insight) }
            if steadyDefender { guarded.insert(.steady) }

            // Rounded half up, never less than 1.
            let damage = max(1, (numerator + denominator / 2) / denominator)
            hp[target] = max(0, hp[target] - damage)
            taken[target] += 1
            events.append(.hit(round: round, attacker: attacker, number: number, damage: damage, typePercent: percent, roll: roll,
                               attackerMoves: BattleMove.allCases.filter { used.contains($0) },
                               defenderMoves: BattleMove.allCases.filter { guarded.contains($0) },
                               hpA: hp.a, hpB: hp.b))
            if hp[target] == 0 {
                events.append(.knockout(round: round, side: target))
                break
            }
            // 反擊 is not an attack: no moves, type or roll, and it does not count toward 鐵壁.
            if y.has(.counter) && reflects[target] < 3 {
                let back = y.enhanced ? 2 : 1
                hp[attacker] = max(0, hp[attacker] - back)
                reflects[target] += 1
                events.append(.reflect(round: round, by: target, damage: back, hpA: hp.a, hpB: hp.b))
                if hp[attacker] == 0 {
                    events.append(.knockout(round: round, side: attacker))
                    break
                }
            }
        }

        // 回氣 at the end of the round, a before b; a knocked-out card does not recover.
        for side in [BattleSide.a, BattleSide.b] {
            let f = fighters[side]
            guard f.has(.recover), hp[side] > 0 else { continue }
            let amount = min(f.enhanced ? 8 : 3, f.maxHP - hp[side])
            if amount > 0 {
                hp[side] += amount
                events.append(.heal(round: round, side: side, amount: amount, hpA: hp.a, hpB: hp.b))
            }
        }

        // The higher share of 體 left wins; then the more 體 left; then a draw.
        let left = hp.a * fb.maxHP, right = hp.b * fa.maxHP
        let winner: BattleSide
        var endBySeed = false
        if left != right {
            winner = left > right ? .a : .b
        } else if hp.a != hp.b {
            winner = hp.a > hp.b ? .a : .b
        } else {
            winner = rng.next() % 2 == 0 ? .a : .b
            endBySeed = true
        }
        wins[winner] += 1
        events.append(.roundEnd(round: round, winner: winner, hpA: hp.a, hpB: hp.b, winsA: wins.a, winsB: wins.b, bySeed: endBySeed))
        return winner
    }
}

/// How a battle was played. Records saved before face-to-face battles, or with a kind this build does not know, are
/// `cloud`. `practice` is never kept in the history (the face-to-face session sees to that).
enum BattleKind: String, Codable {
    case cloud, faceToFace, practice
}

/// A finished battle, kept in `GameState.battleHistory` (newest first, at most `Battle.historyLimit`). JSON keys are
/// the property names. The decks and seed are stored, so the replay is computed again rather than saved.
struct BattleRecord: Codable, Equatable, Identifiable {
    /// The server's uuid in lowercase; the demo battle is "demo-battle".
    var id: String
    /// When it was accepted.
    var playedAt: Date
    var mySide: BattleSide
    /// The opponent's nickname.
    var opponent: String
    var deckA: [DeckCard]
    var deckB: [DeckCard]
    /// 16 lowercase hexadecimal characters.
    var seed: String
    var winner: BattleSide
    var winsA: Int
    var winsB: Int
    var kind: BattleKind = .cloud
    var seen = false

    var won: Bool { winner == mySide }
    var myDeck: [DeckCard] { mySide == .a ? deckA : deckB }
}

/// `seen` falls back to false and `kind` to cloud; everything else must be there (in an extension to keep the memberwise initializer).
extension BattleRecord {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        playedAt = try c.decode(Date.self, forKey: .playedAt)
        mySide = try c.decode(BattleSide.self, forKey: .mySide)
        opponent = try c.decode(String.self, forKey: .opponent)
        deckA = try c.decode([DeckCard].self, forKey: .deckA)
        deckB = try c.decode([DeckCard].self, forKey: .deckB)
        seed = try c.decode(String.self, forKey: .seed)
        winner = try c.decode(BattleSide.self, forKey: .winner)
        winsA = try c.decode(Int.self, forKey: .winsA)
        winsB = try c.decode(Int.self, forKey: .winsB)
        kind = (try? c.decodeIfPresent(BattleKind.self, forKey: .kind)) ?? .cloud
        seen = try c.decodeIfPresent(Bool.self, forKey: .seen) ?? false
    }
}

/// What recording a battle paid. `new` is false for a battle already recorded (nothing was paid again).
struct BattleReward: Equatable {
    var new: Bool
    var coins: Int
    var training: Int
}

extension Battle {
    /// Reference battle 1 (§A.9): its decks and seed are the demo battle and the UI tests' challenge.
    static let demoSeed = "0123456789abcdef"
    static let demoDeckA: [DeckCard] = [
        DeckCard(code: "0050", order: 1, series: .marketCap),
        DeckCard(code: "00878", order: 2, series: .highDividend),
        DeckCard(code: "006208", order: 3, series: .marketCap),
        DeckCard(code: "00679B", order: 4, series: .bond),
        DeckCard(code: "00713", order: 5, series: .highDividend),
    ]
    static let demoDeckB: [DeckCard] = [
        DeckCard(code: "0056", order: 1, series: .highDividend),
        DeckCard(code: "00919", order: 2, series: .highDividend),
        DeckCard(code: "00720B", order: 3, series: .bond),
        DeckCard(code: "00881", order: 4, series: .theme),
        DeckCard(code: "00692", order: 5, series: .marketCap),
    ]

    /// The demo battle against 「小存」, played on our side (a) at `now` and not yet seen; the result is simulated.
    static func demoRecord(now: Date) -> BattleRecord {
        let result = seed(hex: demoSeed).flatMap { simulate(deckA: demoDeckA, deckB: demoDeckB, seed: $0) }
        return BattleRecord(id: "demo-battle", playedAt: now, mySide: .a, opponent: "小存", deckA: demoDeckA, deckB: demoDeckB,
                            seed: demoSeed, winner: result?.winner ?? .a, winsA: result?.winsA ?? 0, winsB: result?.winsB ?? 0)
    }
}

extension GameState {
    /// Records a finished battle and pays for it (design 4.6, contract §A.14), once per battle id:
    /// - every battle is kept (newest first, at most 50) and counted;
    /// - the first `Battle.trainedBattlesPerDay` battles of the Taipei day `now` earn a training point, won or lost;
    /// - a win pays `Battle.winCoins` coins for the first `Battle.paidWinsPerDay` wins of the day, straight into the
    ///   coins: no experience, no `award`, no `xpByMonth`, so battling is never a shortcut to levels;
    /// - a win with three or more cards of one series records that series for 「四個系列都贏過」.
    /// The day is the day it is recorded, not the day it was played.
    @discardableResult mutating func recordBattle(_ record: BattleRecord, now: Date) -> BattleReward {
        guard rewardKeys.insert("battle|\(record.id)").inserted else { return BattleReward(new: false, coins: 0, training: 0) }
        battleHistory.append(record)
        battleHistory.sort { $0.playedAt != $1.playedAt ? $0.playedAt > $1.playedAt : $0.id > $1.id }
        if battleHistory.count > Battle.historyLimit { battleHistory.removeLast(battleHistory.count - Battle.historyLimit) }
        count(.battlePlayed)

        let today = Self.day(now)
        let trainedPrefix = "train|battle|\(today)|"
        var training = 0
        if trainingLedger.keys.filter({ $0.hasPrefix(trainedPrefix) }).count < Battle.trainedBattlesPerDay {
            training = earnTraining(trainedPrefix + record.id, Training.Source.battle.points)
        }

        var paid = 0
        if record.won {
            count(.battleWon)
            let paidPrefix = "battleWin|\(today)|"
            if rewardKeys.filter({ $0.hasPrefix(paidPrefix) }).count < Battle.paidWinsPerDay,
               rewardKeys.insert(paidPrefix + record.id).inserted {
                coins += Battle.winCoins
                paid = Battle.winCoins
            }
            let deck = record.myDeck
            for series in DexSeries.allCases where deck.filter({ $0.series == series }).count >= 3 {
                battleWonSeries.insert(series.key)
            }
        }
        return BattleReward(new: true, coins: paid, training: training)
    }

    /// The replay of `id` was opened: its red dot goes.
    mutating func markBattleSeen(_ id: String) {
        for index in battleHistory.indices where battleHistory[index].id == id && !battleHistory[index].seen {
            battleHistory[index].seen = true
        }
    }

    /// Battles whose replay has not been opened yet (the lobby's red dot).
    var unseenBattles: Int { battleHistory.filter { !$0.seen }.count }
}
