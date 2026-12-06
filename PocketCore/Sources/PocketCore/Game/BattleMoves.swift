import Foundation

// The card battle's moves and its random numbers (card-battle design 4.2, contract §A.5–A.6). Everything here is pure
// integer arithmetic on the card's code and the battle's seed, so two phones always compute the same battle. Nothing
// reads any ETF data.

/// The twelve moves. `allCases` order is the index `BattleMoves.primary` picks from: never reorder or insert a case,
/// or every card's move changes and phones on different builds would disagree on a battle.
enum BattleMove: String, CaseIterable, Codable, Hashable {
    case first, ironWall, recover, charge, counter, pierce, combo, sturdy, lastStand, intimidate, insight, steady

    var name: String {
        switch self {
        case .first: return "先制"
        case .ironWall: return "鐵壁"
        case .recover: return "回氣"
        case .charge: return "蓄力"
        case .counter: return "反擊"
        case .pierce: return "穿透"
        case .combo: return "連擊"
        case .sturdy: return "厚實"
        case .lastStand: return "背水"
        case .intimidate: return "威嚇"
        case .insight: return "看破"
        case .steady: return "穩定"
        }
    }

    /// What the move does at levels 1–4.
    var summary: String {
        switch self {
        case .first: return "這回合一定先出手（雙方都有就比速）；第 1 擊傷害 ×1.6。"
        case .ironWall: return "這回合第一次受到的攻擊，傷害減半。"
        case .recover: return "回合結束時還站著，回 3 體。"
        case .charge: return "第 3 擊傷害 ×1.6。"
        case .counter: return "被打中還站著，就回敬對手 1 點傷害（每回合最多 3 次）。"
        case .pierce: return "攻擊時對手的守少算 1。"
        case .combo: return "多打第 6 擊，傷害 ×0.6。"
        case .sturdy: return "體 +4。"
        case .lastStand: return "體剩一半以下時，攻擊傷害 ×1.25。"
        case .intimidate: return "受到的攻擊傷害 ×0.9。"
        case .insight: return "這回合對手的招式全部失效（對手的看破除外）。"
        case .steady: return "前 3 擊的亂數固定 1.1。"
        }
    }

    /// The whole of what the move does from level 5 (`Training.enhanceLevel`), not only what changed.
    var enhancedSummary: String {
        switch self {
        case .first: return "這回合一定先出手（雙方都有就比速）；第 1、2 擊傷害 ×1.6。"
        case .ironWall: return "這回合前兩次受到的攻擊，傷害減半。"
        case .recover: return "回合結束時還站著，回 8 體。"
        case .charge: return "第 3、5 擊傷害 ×1.6。"
        case .counter: return "被打中還站著，就回敬對手 2 點傷害（每回合最多 3 次）。"
        case .pierce: return "攻擊時對手的守少算 3。"
        case .combo: return "多打第 6 擊，傷害 ×1.5。"
        case .sturdy: return "體 +10。"
        case .lastStand: return "體剩一半以下時，攻擊傷害 ×1.6。"
        case .intimidate: return "受到的攻擊傷害 ×0.8。"
        case .insight: return "這回合對手的招式全部失效（對手的看破除外）；被剋時傷害不打折。"
        case .steady: return "每一擊的亂數固定 1.1；對手打你時亂數固定 0.9。"
        }
    }
}

/// Which moves a card brings, fixed by its code like drawing lots: the same card always has the same move, and it has
/// nothing to do with the fund's data. Swift's `hashValue` is never used: it changes every launch.
enum BattleMoves {
    /// FNV-1a, 64 bits, over the code's UTF-8 bytes.
    static func fnv1a64(_ text: String) -> UInt64 {
        var hash: UInt64 = 0xcbf29ce484222325
        for byte in text.utf8 {
            hash ^= UInt64(byte)
            hash = hash &* 0x100000001b3
        }
        return hash
    }

    /// The card's move: `allCases[fnv1a64(code) % 12]`.
    static func primary(for code: String) -> BattleMove {
        BattleMove.allCases[Int(fnv1a64(code) % UInt64(BattleMove.allCases.count))]
    }

    /// The second move a level-10 card can learn (`Lv10Choice.move`): one of the other eleven, in `allCases` order,
    /// picked by `fnv1a64(code + "#2") % 11`.
    static func second(for code: String) -> BattleMove {
        let first = primary(for: code)
        let rest = BattleMove.allCases.filter { $0 != first }
        return rest[Int(fnv1a64(code + "#2") % UInt64(rest.count))]
    }

    /// The moves the card takes into battle: its own, and the second one at level 10 when it chose to learn it.
    static func moves(for card: DeckCard) -> [BattleMove] {
        var moves = [primary(for: card.code)]
        if card.level == 10, card.lv10 == .move { moves.append(second(for: card.code)) }
        return moves
    }
}

/// SplitMix64: the battle's only source of chance. One generator runs through a whole battle from the server's seed,
/// drawn in the order the contract fixes (§A.6), so both phones draw exactly the same numbers.
struct SplitMix64 {
    private(set) var state: UInt64

    init(seed: UInt64) { state = seed }

    mutating func next() -> UInt64 {
        state = state &+ 0x9E3779B97F4A7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
        z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
        return z ^ (z >> 31)
    }
}
