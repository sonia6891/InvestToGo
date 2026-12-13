package com.sonia.etftogo.core.game

/** What the replay's stage shows after one event of the battle, and how long it stays (iPhone `ReplayFrame`). */
data class ReplayFrame(
    /** The event's place in the battle; a new popup per event. */
    val index: Int = 0,
    val round: Int = 0,
    val a: BattleFighter? = null,
    val b: BattleFighter? = null,
    val hpA: Int = 0,
    val hpB: Int = 0,
    val winsA: Int = 0,
    val winsB: Int = 0,
    /** The card that just hit (it steps forward). */
    val attacker: BattleSide? = null,
    val popup: Popup? = null,
    /** 「剋！」 or 「被剋」. */
    val hint: String? = null,
    /** The moves that did something on this event, each once. */
    val moves: List<String> = emptyList(),
    val knockedOut: BattleSide? = null,
    val finished: Boolean = false,
    val caption: String = "",
    /** Seconds before the next event. */
    val duration: Double = 0.0,
) {
    /** [side]: the card that took the damage or got 體力 back; [text]: 「-12」 or 「+3」. */
    data class Popup(val side: BattleSide, val text: String)

    fun fighter(side: BattleSide): BattleFighter? = if (side == BattleSide.A) a else b
    fun hp(side: BattleSide): Int = if (side == BattleSide.A) hpA else hpB
    fun wins(side: BattleSide): Int = if (side == BattleSide.A) winsA else winsB
}

/** The replay of a recorded battle, computed again from its decks and seed: one frame per event, told from [mySide]. */
class BattleReplayScript private constructor(val mySide: BattleSide, val result: BattleResult, val frames: List<ReplayFrame>) {
    companion object {
        fun of(record: BattleRecord): BattleReplayScript? {
            val seed = Battle.seed(record.seed) ?: return null
            val result = Battle.simulate(record.deckA, record.deckB, seed) ?: return null
            return of(result, record.mySide)
        }

        fun of(result: BattleResult, mySide: BattleSide): BattleReplayScript? {
            val frames = makeFrames(result.events, mySide)
            if (frames.isEmpty()) return null
            return BattleReplayScript(mySide, result, frames)
        }

        /** About 0.45 s a hit (contract §C.5). */
        fun duration(event: BattleEvent): Double = when (event) {
            is BattleEvent.RoundStart -> 1.0
            is BattleEvent.Hit -> 0.45
            is BattleEvent.Reflect -> 0.35
            is BattleEvent.Heal -> 0.45
            is BattleEvent.Knockout -> 0.6
            is BattleEvent.RoundEnd -> 0.9
            is BattleEvent.BattleEnd -> 0.0
        }

        fun hint(typePercent: Int): String? = when (typePercent) {
            150, 170 -> "剋！"
            75 -> "被剋"
            else -> null
        }

        fun makeFrames(events: List<BattleEvent>, mySide: BattleSide): List<ReplayFrame> {
            val frames = ArrayList<ReplayFrame>()
            var state = ReplayFrame()
            events.forEachIndexed { index, event ->
                state = state.copy(index = index, attacker = null, popup = null, hint = null, moves = emptyList(), duration = duration(event))
                state = apply(event, state, mySide)
                frames += state
            }
            return frames
        }

        private fun code(state: ReplayFrame, side: BattleSide): String = state.fighter(side)?.card?.code ?: ""

        private fun apply(event: BattleEvent, s: ReplayFrame, mySide: BattleSide): ReplayFrame = when (event) {
            is BattleEvent.RoundStart -> {
                val mine = if (mySide == BattleSide.A) event.a else event.b
                val theirs = if (mySide == BattleSide.A) event.b else event.a
                val starter = if (event.first == BattleSide.A) event.a else event.b
                s.copy(round = event.round, a = event.a, b = event.b, hpA = event.a.maxHP, hpB = event.b.maxHP, knockedOut = null,
                    caption = "第 ${event.round} 回合：你的 ${mine.card.code} 對上對手的 ${theirs.card.code}，${starter.card.code} 先出手" +
                        if (event.bySeed) "（速度一樣，看運氣）" else "")
            }
            is BattleEvent.Hit -> {
                val names = ArrayList<String>()
                for (move in event.attackerMoves + event.defenderMoves) if (move.label !in names) names += move.label
                val hint = hint(event.typePercent)
                val next = s.copy(hpA = event.hpA, hpB = event.hpB, attacker = event.attacker,
                    popup = ReplayFrame.Popup(event.attacker.other, "-${event.damage}"), hint = hint, moves = names)
                var line = "${code(next, event.attacker)} 第 ${event.number} 擊，造成 ${event.damage} 點傷害"
                if (hint != null) line += "，$hint"
                if (names.isNotEmpty()) line += "（${names.joinToString("、")}）"
                next.copy(caption = line)
            }
            is BattleEvent.Reflect -> s.copy(hpA = event.hpA, hpB = event.hpB, popup = ReplayFrame.Popup(event.by.other, "-${event.damage}"),
                moves = listOf(BattleMove.COUNTER.label)).let { it.copy(caption = "${code(it, event.by)} 反擊，造成 ${event.damage} 點傷害") }
            is BattleEvent.Heal -> s.copy(hpA = event.hpA, hpB = event.hpB, popup = ReplayFrame.Popup(event.side, "+${event.amount}"),
                moves = listOf(BattleMove.RECOVER.label)).let { it.copy(caption = "${code(it, event.side)} 回氣，體力回復 ${event.amount}") }
            is BattleEvent.Knockout -> s.copy(knockedOut = event.side, caption = "${code(s, event.side)} 倒下了！")
            is BattleEvent.RoundEnd -> {
                val mine = if (mySide == BattleSide.A) event.winsA else event.winsB
                val theirs = if (mySide == BattleSide.A) event.winsB else event.winsA
                s.copy(hpA = event.hpA, hpB = event.hpB, winsA = event.winsA, winsB = event.winsB,
                    caption = "第 ${event.round} 回合${if (event.winner == mySide) "你" else "對手"}拿下，比數 $mine:$theirs" +
                        if (event.bySeed) "（體力一樣，看運氣）" else "")
            }
            is BattleEvent.BattleEnd -> s.copy(winsA = event.winsA, winsB = event.winsB, finished = true,
                caption = if (event.winner == mySide) "對戰結束：你贏了！" else "對戰結束：這次輸了，再接再厲")
        }
    }
}
