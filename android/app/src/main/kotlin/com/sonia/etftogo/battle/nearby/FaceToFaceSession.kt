package com.sonia.etftogo.battle.nearby

import com.sonia.etftogo.core.game.BattleKind
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.FaceToFace
import com.sonia.etftogo.core.game.FaceToFaceFailure
import com.sonia.etftogo.core.game.FaceToFaceMatch
import com.sonia.etftogo.core.game.FaceToFaceMessage
import com.sonia.etftogo.core.game.NicknameRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.SecureRandom
import java.time.Instant

/**
 * One phone's 面對面對戰 (design 2026-12-08 §5, iPhone `FaceToFaceSession`): drives the pure `FaceToFaceMatch` over a
 * [NearbyLink], and adds what the state machine leaves to the app: the screen to show, the reveal timeout, the screen
 * staying on, the nickname cache, and recording a finished battle.
 *
 * - The host (and 跟小存練習) is side A, the guest side B.
 * - Every failure closes the link and shows its §5.8 text. A failure after the battle was recorded keeps the replay on
 *   screen; the text is shown when 再打一場 is tapped.
 * - After [leave] nothing more happens.
 */
class FaceToFaceSession(
    val mode: Mode,
    private val link: NearbyLink,
    nickname: String,
    /** A finished face-to-face battle: recorded and paid (`BattleService.keep`) and marked seen. Never a practice one. */
    private val keep: (BattleRecord) -> Unit,
    /** The cloud nickname, kept on the phone so it is there offline too (§5.7). */
    private val cloudNickname: () -> String? = { null },
    private val saveNickname: (String) -> Unit = {},
    /** Turns the screen's staying on on and off. */
    private val awake: (Boolean) -> Unit = {},
    private val now: () -> Instant = Instant::now,
    private val nonce: () -> String = ::randomNonce,
    private val revealTimeoutMs: Long = (FaceToFace.revealTimeout * 1000).toLong(),
    private val roomCode: () -> String = ::randomRoomCode,
    private val scope: CoroutineScope = MainScope(),
) {
    enum class Mode { HOST, GUEST, PRACTICE }

    sealed class Screen {
        data object Idle : Screen()
        data class Hosting(val code: String) : Screen()
        data object Browsing : Screen()
        data object Confirming : Screen()
        data object Picking : Screen()
        data object Waiting : Screen()
        data class Replay(val record: BattleRecord) : Screen()
        data class Failed(val text: String) : Screen()
    }

    private val _screen = MutableStateFlow<Screen>(Screen.Idle)
    val screen: StateFlow<Screen> = _screen.asStateFlow()
    private val _radio = MutableStateFlow(NearbyRadio.UNKNOWN)
    val radio: StateFlow<NearbyRadio> = _radio.asStateFlow()
    private val _rooms = MutableStateFlow<List<NearbyRoom>>(emptyList())
    val rooms: StateFlow<List<NearbyRoom>> = _rooms.asStateFlow()
    private val _opponent = MutableStateFlow<String?>(null)
    val opponent: StateFlow<String?> = _opponent.asStateFlow()
    private val _opponentReady = MutableStateFlow(false)
    val opponentReady: StateFlow<Boolean> = _opponentReady.asStateFlow()
    private val _resultMismatch = MutableStateFlow(false)
    val resultMismatch: StateFlow<Boolean> = _resultMismatch.asStateFlow()
    private val _canHost = MutableStateFlow(true)
    val canHost: StateFlow<Boolean> = _canHost.asStateFlow()

    private val name = nickname.ifEmpty { fallbackNickname }
    private val match = FaceToFaceMatch(if (mode == Mode.GUEST) BattleSide.B else BattleSide.A, name,
        if (mode == Mode.PRACTICE) BattleKind.PRACTICE else BattleKind.FACE_TO_FACE, ::opponentName)

    private var begun = false
    private var left = false
    private var over = false
    private var lateFailure: String? = null
    private var recorded = false
    private var timeout: Job? = null
    private var holdingAwake = false

    private val isLive: Boolean get() = begun && !left && !over

    // MARK: Taps

    /** host and practice: open a room (in practice 小存 joins it); guest: look for rooms. The screen stays on until [leave]. */
    fun begin() {
        if (begun || left) return
        begun = true
        cloudNickname()?.let(saveNickname)
        holdingAwake = true
        awake(true)
        link.onEvent = { handle(it) }
        when (mode) {
            Mode.HOST, Mode.PRACTICE -> {
                val code = roomCode()
                _screen.value = Screen.Hosting(code)
                link.host(code)
            }
            Mode.GUEST -> {
                _screen.value = Screen.Browsing
                link.browse()
            }
        }
    }

    fun join(room: NearbyRoom) {
        if (!isLive || mode != Mode.GUEST || _screen.value != Screen.Browsing) return
        link.join(room)
    }

    /** 開打. */
    fun start() {
        if (!isLive) return
        send(match.tapStart())
        sync()
    }

    /** 準備好了 with the picked deck. A deck that is not valid is refused (nothing happens). */
    fun ready(deck: List<DeckCard>) {
        if (!isLive) return
        send(match.ready(deck, nonce(), now()))
        sync()
    }

    /** 再打一場 (再練一場). After the opponent left or the link dropped, shows that instead. */
    fun again() {
        if (left) return
        lateFailure?.let { _screen.value = Screen.Failed(it); return }
        if (!isLive) return
        val out = match.tapAgain()
        if (out.isEmpty()) return
        recorded = false
        send(out)
        sync()
    }

    /** 離開: says bye, closes the link and lets the screen turn off again. */
    fun leave() {
        if (left) return
        left = true
        send(match.leave())
        cancelTimeout()
        link.close()
        link.onEvent = null
        if (holdingAwake) { holdingAwake = false; awake(false) }
    }

    /** The app went to the background: the link decides (a connection ends, a waiting room stays open). */
    fun enteredBackground() { if (isLive) link.enteredBackground() }

    // MARK: Events

    private fun handle(event: NearbyEvent) {
        if (left || over) return
        when (event) {
            is NearbyEvent.Radio -> {
                _radio.value = event.state
                when (event.state) {
                    NearbyRadio.OFF -> end(BattleText.f2fBluetoothOff)
                    NearbyRadio.UNAUTHORIZED -> end(BattleText.f2fUnauthorized)
                    NearbyRadio.UNSUPPORTED -> end(BattleText.f2fUnsupported)
                    NearbyRadio.UNKNOWN, NearbyRadio.ON -> {}
                }
            }
            is NearbyEvent.Rooms -> _rooms.value = event.rooms
            NearbyEvent.CannotHost -> {
                _canHost.value = false
                if (mode == Mode.HOST && _screen.value is Screen.Hosting) end(BattleText.f2fCannotHost)
            }
            NearbyEvent.Connected -> { send(match.connected()); sync() }
            is NearbyEvent.Received -> {
                val message = FaceToFaceMessage.decode(event.data)
                if (message == null) { end(BattleText.f2fBroken); return }
                send(match.receive(message, now()))
                sync()
            }
            NearbyEvent.Disconnected -> {
                match.disconnected()
                sync()
                end(BattleText.f2fDisconnected)
            }
        }
    }

    /** Brings the published state and the screen in line with the match, and does what a new phase asks for. */
    private fun sync() {
        _opponent.value = match.opponentNickname
        _opponentReady.value = match.opponentReady
        // iPhone also reports a mismatch's protocol version to Sentry; this app has no crash reporting.
        _resultMismatch.value = match.resultMismatch
        when (val phase = match.phase) {
            FaceToFaceMatch.Phase.Greeting -> {}
            FaceToFaceMatch.Phase.Confirming -> show(Screen.Confirming)
            FaceToFaceMatch.Phase.Picking -> { cancelTimeout(); show(Screen.Picking) }
            FaceToFaceMatch.Phase.Committed -> {
                show(Screen.Waiting)
                if (match.opponentReady) armTimeout()
            }
            FaceToFaceMatch.Phase.Finished -> {
                cancelTimeout()
                val record = match.record ?: return
                if (!recorded) {
                    recorded = true
                    if (record.kind == BattleKind.FACE_TO_FACE) keep(record)
                }
                show(Screen.Replay(record))
            }
            is FaceToFaceMatch.Phase.Failed -> end(text(phase.failure))
        }
    }

    private fun show(next: Screen) { if (_screen.value != next) _screen.value = next }

    private fun end(text: String) {
        if (over) return
        over = true
        cancelTimeout()
        link.close()
        if (_screen.value is Screen.Replay) lateFailure = text else show(Screen.Failed(text))
    }

    private fun send(messages: List<FaceToFaceMessage>) { for (m in messages) link.send(m.encoded()) }

    private fun armTimeout() {
        if (timeout != null) return
        timeout = scope.launch {
            delay(revealTimeoutMs.coerceAtLeast(0))
            timeout = null
            if (left || over || match.phase != FaceToFaceMatch.Phase.Committed) return@launch
            match.disconnected()
            sync()
        }
    }

    private fun cancelTimeout() { timeout?.cancel(); timeout = null }

    companion object {
        const val fallbackNickname = "玩家"
        val simulatedNonceA = "0".repeat(64)
        val simulatedNonceB = "f".repeat(64)
        const val demoJoinDelayMs = 1_000L

        private val random = SecureRandom()

        /** 32 bytes from the system's secure random generator, as 64 lowercase hexadecimal characters (§5.5). */
        fun randomNonce(): String = FaceToFace.hex(ByteArray(32).also { random.nextBytes(it) })

        /** "0000" to "9999". */
        fun randomRoomCode(): String = random.nextInt(10_000).toString().padStart(4, '0')

        /** The opponent's nickname as shown and recorded: checked with our own rules; one that breaks them is 「對手」. */
        fun opponentName(raw: String): String = if (NicknameRules.problem(raw) == null) NicknameRules.fold(raw) else "對手"

        /** The §5.8 text for each way a match can fail. */
        fun text(failure: FaceToFaceFailure): String = when (failure) {
            FaceToFaceFailure.VERSION_MISMATCH -> BattleText.f2fVersion
            FaceToFaceFailure.PROTOCOL_ERROR -> BattleText.f2fBroken
            FaceToFaceFailure.DECK_MISMATCH -> BattleText.f2fDeckMismatch
            FaceToFaceFailure.DISCONNECTED -> BattleText.f2fDisconnected
            FaceToFaceFailure.OPPONENT_LEFT -> BattleText.f2fOpponentLeft
            FaceToFaceFailure.BUSY -> BattleText.f2fBusy
        }

        /**
         * 跟小存練習, or a `--ui-testing` launch with `--demo-nearby`: an in-memory link with 小存 on the other end (as B
         * joining the player's room a second later, or as A in room 4821 when the player looks for rooms). Otherwise
         * [bluetooth].
         */
        fun link(mode: Mode, simulated: Boolean, demo: Boolean, bluetooth: () -> NearbyLink, scope: CoroutineScope = MainScope()): NearbyLink {
            fun practice(opponentSide: BattleSide, joinDelayMs: Long): NearbyLink {
                val (mine, theirs) = MemoryNearbyLink.pair(scope)
                val fixed = if (opponentSide == BattleSide.A) simulatedNonceA else simulatedNonceB
                val opponentNonce: () -> String = if (simulated) ({ fixed }) else ::randomNonce
                mine.companion = PracticeOpponent(theirs, opponentSide, opponentNonce, joinDelayMs, scope)
                return mine
            }
            return when {
                mode == Mode.PRACTICE -> practice(BattleSide.B, 0)
                mode == Mode.HOST && simulated && demo -> practice(BattleSide.B, demoJoinDelayMs)
                mode == Mode.GUEST && simulated && demo -> practice(BattleSide.A, 0)
                else -> bluetooth()
            }
        }

        /** Fixed in a simulated launch (A all `0`, B all `f`), random otherwise. */
        fun nonceSource(mode: Mode, simulated: Boolean): () -> String =
            if (!simulated) ::randomNonce else { val fixed = if (mode == Mode.GUEST) simulatedNonceB else simulatedNonceA; { fixed } }

        /** Fixed (4821) in a simulated launch so screenshots of the room are always the same; random otherwise. */
        fun roomCodeSource(simulated: Boolean): () -> String = if (simulated) ({ PracticeOpponent.roomCode }) else ::randomRoomCode
    }
}
