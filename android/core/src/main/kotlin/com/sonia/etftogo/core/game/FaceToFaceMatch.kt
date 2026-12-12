package com.sonia.etftogo.core.game

import java.time.Instant

/** Why a face-to-face battle ended without (another) result. Design 5.8 gives each its message. */
enum class FaceToFaceFailure { VERSION_MISMATCH, PROTOCOL_ERROR, DECK_MISMATCH, DISCONNECTED, OPPONENT_LEFT, BUSY }

/**
 * One phone's side of a face-to-face battle (design 5.4-5.6) as a pure state machine: no Bluetooth, no clock, no
 * randomness. The caller feeds it the player's taps and the opponent's messages and sends whatever it returns, in
 * order. iPhone implements the same rules (`FaceToFaceMatch`).
 *
 * - Both phones say `hello`; a different protocol version ends the match.
 * - Both must send `start` (press 開打) before either picks.
 * - Each sends `commit` (the sealed envelope) when ready. Nobody reveals before holding the other's envelope: once both
 *   envelopes are in, A reveals; B checks A's deck and only then reveals its own. Each phone that holds both decks
 *   simulates, records and sends `result`.
 * - A message that does not fit the phase ends the match as a protocol error; once failed, every input is ignored.
 */
class FaceToFaceMatch(
    private val side: BattleSide,
    private val nickname: String,
    private val kind: BattleKind,
    private val opponentName: (String) -> String,
) {
    sealed class Phase {
        /** Connected, waiting for the opponent's hello. */
        data object Greeting : Phase()
        /** The opponent's nickname is known; waiting for both to press 開打. */
        data object Confirming : Phase()
        /** Picking a deck. */
        data object Picking : Phase()
        /** This phone pressed 準備好了 and sent its envelope. */
        data object Committed : Phase()
        /** Both decks were opened and checked; `record` is set. */
        data object Finished : Phase()
        data class Failed(val failure: FaceToFaceFailure) : Phase()
    }

    var phase: Phase = Phase.Greeting
        private set
    /** The opponent's nickname, already passed through `opponentName`. */
    var opponentNickname: String? = null
        private set
    var opponentStarted = false
        private set
    /** The opponent's envelope (`commit`) for this game has arrived. */
    var opponentReady = false
        private set
    /** Set on finishing; kept (also through a disconnect or bye) until `tapAgain`. */
    var record: BattleRecord? = null
        private set
    /** The opponent's `result` differs from this phone's. */
    var resultMismatch = false
        private set

    private var helloSent = false
    private var started = false
    private var left = false
    private var myDeck: List<DeckCard>? = null
    private var myNonce: String? = null
    /** The opponent's envelope for this game. */
    private var opponentCommit: String? = null
    /** While finished: the opponent pressed 再打一場 (its `again` came in). */
    private var peerWantsAgain = false
    /** While finished, after the opponent's `again`: its envelope for the next game. */
    private var nextCommit: String? = null
    /** After this phone's `tapAgain`, until the opponent's `again` comes in. */
    private var awaitingPeerAgain = false
    /** While `awaitingPeerAgain`: the previous game's `result` from the opponent may still arrive once; it is ignored. */
    private var lateResultAllowed = false

    private val isOpen: Boolean get() = !left && phase !is Phase.Failed

    /** The link is up: say hello (once). */
    fun connected(): List<FaceToFaceMessage> {
        if (!isOpen || helloSent) return emptyList()
        helloSent = true
        return listOf(FaceToFaceMessage.Hello(FaceToFace.protocolVersion, nickname))
    }

    /** 開打. Picking starts once the opponent's `start` is in as well. */
    fun tapStart(): List<FaceToFaceMessage> {
        if (!isOpen || phase != Phase.Confirming || started) return emptyList()
        started = true
        if (opponentStarted) phase = Phase.Picking
        return listOf(FaceToFaceMessage.Start)
    }

    /**
     * 準備好了 with the picked deck and this game's nonce. Sends the envelope; A also reveals right away when B's envelope
     * is already in. A deck that is not valid, or a nonce of another shape, is refused (nothing is sent).
     */
    @Suppress("UNUSED_PARAMETER")
    fun ready(deck: List<DeckCard>, nonce: String, now: Instant): List<FaceToFaceMessage> {
        if (!isOpen || phase != Phase.Picking || !Battle.isValid(deck) || !FaceToFace.isNonce(nonce)) return emptyList()
        myDeck = deck
        myNonce = nonce
        phase = Phase.Committed
        val out = mutableListOf<FaceToFaceMessage>(FaceToFaceMessage.Commit(FaceToFace.commitment(deck, nonce)))
        if (side == BattleSide.A && opponentCommit != null) out += FaceToFaceMessage.Reveal(deck, nonce)
        return out
    }

    /** One message from the opponent. `now` is the time a battle finished by this message is recorded at. */
    fun receive(message: FaceToFaceMessage, now: Instant): List<FaceToFaceMessage> {
        if (!isOpen) return emptyList()
        val phase = phase
        if (message is FaceToFaceMessage.Busy) return fail(FaceToFaceFailure.BUSY)
        // A finished battle keeps its record.
        if (message is FaceToFaceMessage.Bye) return fail(FaceToFaceFailure.OPPONENT_LEFT)
        return when {
            phase == Phase.Greeting && message is FaceToFaceMessage.Hello -> {
                if (message.version != FaceToFace.protocolVersion) return fail(FaceToFaceFailure.VERSION_MISMATCH)
                opponentNickname = opponentName(message.nickname)
                this.phase = Phase.Confirming
                emptyList()
            }
            phase == Phase.Confirming && message is FaceToFaceMessage.Start -> {
                if (opponentStarted) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                opponentStarted = true
                if (started) this.phase = Phase.Picking
                emptyList()
            }
            (phase == Phase.Picking || phase == Phase.Committed) && message is FaceToFaceMessage.Commit -> {
                if (!FaceToFace.isNonce(message.hash) || opponentCommit != null || awaitingPeerAgain) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                opponentCommit = message.hash
                opponentReady = true
                // A reveals as soon as both envelopes are in; B waits for A's deck.
                val mine = myDeck
                val mineNonce = myNonce
                if (phase != Phase.Committed || side != BattleSide.A || mine == null || mineNonce == null) emptyList()
                else listOf(FaceToFaceMessage.Reveal(mine, mineNonce))
            }
            phase == Phase.Finished && message is FaceToFaceMessage.Commit -> {
                // The opponent pressed 再打一場 and 準備好了 before this phone left the result screen.
                if (!peerWantsAgain || nextCommit != null || !FaceToFace.isNonce(message.hash)) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                nextCommit = message.hash
                emptyList()
            }
            phase == Phase.Committed && message is FaceToFaceMessage.Reveal -> {
                val sealed = opponentCommit
                val mine = myDeck
                val mineNonce = myNonce
                if (sealed == null || mine == null || mineNonce == null) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                if (!FaceToFace.isNonce(message.nonce) || !Battle.isValid(message.deck) ||
                    FaceToFace.commitment(message.deck, message.nonce) != sealed) return fail(FaceToFaceFailure.DECK_MISMATCH)
                val result = finish(message.deck, message.nonce, mine, mineNonce, now)
                if (this.phase != Phase.Finished) return result
                // B reveals only now, after A's deck passed both checks.
                if (side == BattleSide.B) listOf(FaceToFaceMessage.Reveal(mine, mineNonce)) + result else result
            }
            // Sent twice: the battle is already recorded, nothing changes.
            phase == Phase.Finished && message is FaceToFaceMessage.Reveal -> emptyList()
            phase == Phase.Finished && message is FaceToFaceMessage.Result -> {
                val mine = record
                if (mine != null && (mine.winner != message.winner || mine.winsA != message.winsA || mine.winsB != message.winsB)) {
                    resultMismatch = true
                }
                emptyList()
            }
            phase == Phase.Finished && message is FaceToFaceMessage.Again -> {
                if (peerWantsAgain) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                peerWantsAgain = true
                emptyList()
            }
            (phase == Phase.Picking || phase == Phase.Committed) && message is FaceToFaceMessage.Again -> {
                // The opponent's 再打一場 crossing this phone's own.
                if (!awaitingPeerAgain) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                awaitingPeerAgain = false
                lateResultAllowed = false
                emptyList()
            }
            (phase == Phase.Picking || phase == Phase.Committed) && message is FaceToFaceMessage.Result -> {
                // The previous game's result, overtaken by this phone's 再打一場: ignored, once.
                if (!awaitingPeerAgain || !lateResultAllowed) return fail(FaceToFaceFailure.PROTOCOL_ERROR)
                lateResultAllowed = false
                emptyList()
            }
            else -> fail(FaceToFaceFailure.PROTOCOL_ERROR)
        }
    }

    /**
     * 再打一場: back to picking with this game's nonce, envelopes and record cleared. An envelope the opponent already sent
     * for the next game counts.
     */
    fun tapAgain(): List<FaceToFaceMessage> {
        if (!isOpen || phase != Phase.Finished) return emptyList()
        myDeck = null
        myNonce = null
        opponentCommit = nextCommit
        opponentReady = nextCommit != null
        nextCommit = null
        record = null
        resultMismatch = false
        awaitingPeerAgain = !peerWantsAgain
        lateResultAllowed = awaitingPeerAgain
        peerWantsAgain = false
        phase = Phase.Picking
        return listOf(FaceToFaceMessage.Again)
    }

    /** 離開. After this every input is ignored. */
    fun leave(): List<FaceToFaceMessage> {
        if (!isOpen) return emptyList()
        left = true
        return listOf(FaceToFaceMessage.Bye)
    }

    /** The link is gone. A finished battle stays finished; anything earlier does not count. */
    fun disconnected() {
        if (!isOpen || phase == Phase.Finished) return
        phase = Phase.Failed(FaceToFaceFailure.DISCONNECTED)
    }

    private fun fail(failure: FaceToFaceFailure): List<FaceToFaceMessage> {
        phase = Phase.Failed(failure)
        return emptyList()
    }

    /** Both decks are in and checked: simulate, record, and send the result. */
    private fun finish(theirDeck: List<DeckCard>, theirNonce: String, mine: List<DeckCard>, mineNonce: String, now: Instant): List<FaceToFaceMessage> {
        val deckA = if (side == BattleSide.A) mine else theirDeck
        val deckB = if (side == BattleSide.A) theirDeck else mine
        val nonceA = if (side == BattleSide.A) mineNonce else theirNonce
        val nonceB = if (side == BattleSide.A) theirNonce else mineNonce
        val seedHex = FaceToFace.seed(nonceA, nonceB)
        val seed = Battle.seed(seedHex) ?: return fail(FaceToFaceFailure.PROTOCOL_ERROR)
        val result = Battle.simulate(deckA, deckB, seed) ?: return fail(FaceToFaceFailure.PROTOCOL_ERROR)
        record = BattleRecord(FaceToFace.battleID(nonceA, nonceB), now, side, opponentNickname ?: opponentName(""), deckA, deckB,
            seedHex, result.winner, result.winsA, result.winsB, kind)
        phase = Phase.Finished
        return listOf(FaceToFaceMessage.Result(result.winner, result.winsA, result.winsB))
    }
}
