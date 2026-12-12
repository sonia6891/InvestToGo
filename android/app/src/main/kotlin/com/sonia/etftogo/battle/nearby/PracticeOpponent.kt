package com.sonia.etftogo.battle.nearby

import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleKind
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.FaceToFaceMatch
import com.sonia.etftogo.core.game.FaceToFaceMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * 小存, the opponent on the far end of a [MemoryNearbyLink] (design 2026-12-08 §5.9 跟小存練習, and `--demo-nearby`;
 * iPhone `PracticeOpponent`). It plays the same `FaceToFaceMatch` as a real phone: as B it joins the first room it sees
 * (after [joinDelayMs]); as A it opens room 4821. It says hello when connected, answers `start` with its own, seals
 * `Battle.demoDeckB` the moment the player's envelope arrives, and plays again after 再打一場. It never records anything.
 */
class PracticeOpponent(
    private val link: MemoryNearbyLink,
    private val side: BattleSide,
    private val nonce: () -> String,
    private val joinDelayMs: Long = 0,
    private val scope: CoroutineScope = MainScope(),
) {
    companion object {
        const val nickname = "小存"
        const val roomCode = "4821"
    }

    private val match = FaceToFaceMatch(side, nickname, BattleKind.PRACTICE, FaceToFaceSession::opponentName)
    private var joining = false

    init {
        link.onEvent = { handle(it) }
        if (side == BattleSide.A) link.host(roomCode) else link.browse()
    }

    private fun handle(event: NearbyEvent) {
        when (event) {
            is NearbyEvent.Rooms -> {
                val room = event.rooms.firstOrNull() ?: return
                if (side != BattleSide.B || joining) return
                joining = true
                if (joinDelayMs <= 0) link.join(room) else scope.launch { delay(joinDelayMs); link.join(room) }
            }
            NearbyEvent.Connected -> send(match.connected())
            is NearbyEvent.Received -> {
                val message = FaceToFaceMessage.decode(event.data)
                if (message == null) { link.close(); return }
                send(match.receive(message, Instant.now()))
                when (message) {
                    FaceToFaceMessage.Start -> send(match.tapStart())
                    is FaceToFaceMessage.Commit -> if (match.phase == FaceToFaceMatch.Phase.Picking) {
                        send(match.ready(Battle.demoDeckB, nonce(), Instant.now()))
                    }
                    FaceToFaceMessage.Again -> if (match.phase == FaceToFaceMatch.Phase.Finished) send(match.tapAgain())
                    else -> {}
                }
                if (match.phase is FaceToFaceMatch.Phase.Failed) link.close()
            }
            NearbyEvent.Disconnected -> { match.disconnected(); link.close() }
            is NearbyEvent.Radio, NearbyEvent.CannotHost -> {}
        }
    }

    private fun send(messages: List<FaceToFaceMessage>) { for (m in messages) link.send(m.encoded()) }
}
