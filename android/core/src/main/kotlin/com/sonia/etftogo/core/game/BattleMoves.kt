package com.sonia.etftogo.core.game

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The card battle's moves and its random numbers (card-battle design 4.2, contract §A.5–A.6). Everything here is pure
// integer arithmetic on the card's code and the battle's seed, so two phones always compute the same battle. Nothing
// reads any ETF data.

/**
 * The twelve moves. `entries` order is the index `BattleMoves.primary` picks from: never reorder or insert a case, or
 * every card's move changes and phones on different builds would disagree on a battle (iPhone's `allCases`).
 */
@Serializable
enum class BattleMove(val rawValue: String, val label: String, val summary: String, val enhancedSummary: String) {
    @SerialName("first") FIRST("first", "先制",
        "這回合一定先出手（雙方都有就比速）；第 1 擊傷害 ×1.6。", "這回合一定先出手（雙方都有就比速）；第 1、2 擊傷害 ×1.6。"),
    @SerialName("ironWall") IRON_WALL("ironWall", "鐵壁", "這回合第一次受到的攻擊，傷害減半。", "這回合前兩次受到的攻擊，傷害減半。"),
    @SerialName("recover") RECOVER("recover", "回氣", "回合結束時還站著，回 3 體。", "回合結束時還站著，回 8 體。"),
    @SerialName("charge") CHARGE("charge", "蓄力", "第 3 擊傷害 ×1.6。", "第 3、5 擊傷害 ×1.6。"),
    @SerialName("counter") COUNTER("counter", "反擊",
        "被打中還站著，就回敬對手 1 點傷害（每回合最多 3 次）。", "被打中還站著，就回敬對手 2 點傷害（每回合最多 3 次）。"),
    @SerialName("pierce") PIERCE("pierce", "穿透", "攻擊時對手的守少算 1。", "攻擊時對手的守少算 3。"),
    @SerialName("combo") COMBO("combo", "連擊", "多打第 6 擊，傷害 ×0.6。", "多打第 6 擊，傷害 ×1.5。"),
    @SerialName("sturdy") STURDY("sturdy", "厚實", "體 +4。", "體 +10。"),
    @SerialName("lastStand") LAST_STAND("lastStand", "背水", "體剩一半以下時，攻擊傷害 ×1.25。", "體剩一半以下時，攻擊傷害 ×1.6。"),
    @SerialName("intimidate") INTIMIDATE("intimidate", "威嚇", "受到的攻擊傷害 ×0.9。", "受到的攻擊傷害 ×0.8。"),
    @SerialName("insight") INSIGHT("insight", "看破",
        "這回合對手的招式全部失效（對手的看破除外）。", "這回合對手的招式全部失效（對手的看破除外）；被剋時傷害不打折。"),
    @SerialName("steady") STEADY("steady", "穩定", "前 3 擊的亂數固定 1.1。", "每一擊的亂數固定 1.1；對手打你時亂數固定 0.9。");
}

/**
 * Which moves a card brings, fixed by its code like drawing lots: the same card always has the same move, and it has
 * nothing to do with the fund's data.
 */
object BattleMoves {
    /** FNV-1a, 64 bits, over the code's UTF-8 bytes. */
    fun fnv1a64(text: String): ULong {
        var hash: ULong = 0xcbf29ce484222325uL
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toUByte().toULong())
            hash *= 0x100000001b3uL
        }
        return hash
    }

    /** The card's move: `entries[fnv1a64(code) % 12]`. */
    fun primary(code: String): BattleMove = BattleMove.entries[(fnv1a64(code) % BattleMove.entries.size.toULong()).toInt()]

    /**
     * The second move a level-10 card can learn (`Lv10Choice.MOVE`): one of the other eleven, in `entries` order, picked
     * by `fnv1a64(code + "#2") % 11`.
     */
    fun second(code: String): BattleMove {
        val first = primary(code)
        val rest = BattleMove.entries.filter { it != first }
        return rest[(fnv1a64("$code#2") % rest.size.toULong()).toInt()]
    }

    /** The moves the card takes into battle: its own, and the second one at level 10 when it chose to learn it. */
    fun moves(card: DeckCard): List<BattleMove> {
        val moves = mutableListOf(primary(card.code))
        if (card.level == 10 && card.lv10 == Lv10Choice.MOVE) moves += second(card.code)
        return moves
    }
}

/**
 * SplitMix64: the battle's only source of chance. One generator runs through a whole battle from the server's seed,
 * drawn in the order the contract fixes (§A.6), so both phones draw exactly the same numbers.
 */
class SplitMix64(seed: ULong) {
    var state: ULong = seed
        private set

    fun next(): ULong {
        state += 0x9E3779B97F4A7C15uL
        var z = state
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return z xor (z shr 31)
    }
}
