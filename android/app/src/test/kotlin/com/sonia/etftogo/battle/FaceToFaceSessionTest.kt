package com.sonia.etftogo.battle

import com.sonia.etftogo.battle.nearby.BluetoothNearbyLink
import com.sonia.etftogo.battle.nearby.FaceToFaceSession
import com.sonia.etftogo.battle.nearby.FaceToFaceSession.Mode
import com.sonia.etftogo.battle.nearby.FaceToFaceSession.Screen
import com.sonia.etftogo.battle.nearby.MemoryNearbyLink
import com.sonia.etftogo.battle.nearby.NearbyEvent
import com.sonia.etftogo.battle.nearby.NearbyRadio
import com.sonia.etftogo.battle.nearby.PracticeOpponent
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleKind
import com.sonia.etftogo.core.game.BattleRecord
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.FaceToFaceMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 面對面對戰 on Android (iPhone FaceToFaceSessionTests): two sessions over the in-memory link, 跟小存練習, and the ways a
 * room fails. Bluetooth itself is not in here: [MemoryNearbyLink] stands in for it, as on iPhone.
 */
class FaceToFaceSessionTest {
    private val nonceA = "0".repeat(64)
    private val nonceB = "f".repeat(64)

    private class Kept { val records = mutableListOf<BattleRecord>() }

    private fun TestScope.session(mode: Mode, link: com.sonia.etftogo.battle.nearby.NearbyLink, name: String, kept: Kept = Kept(),
                                  nonce: String = if (mode == Mode.GUEST) nonceB else nonceA, awake: MutableList<Boolean> = mutableListOf()) =
        FaceToFaceSession(mode, link, name, keep = { kept.records += it }, awake = { awake += it }, nonce = { nonce },
            roomCode = { "4821" }, scope = this as CoroutineScope)

    @Test
    fun twoPhonesPlayAndBothRecordTheSameBattle() = runTest {
        val (hostLink, guestLink) = MemoryNearbyLink.pair(this)
        val hostKept = Kept()
        val guestKept = Kept()
        val awake = mutableListOf<Boolean>()
        val host = session(Mode.HOST, hostLink, "小明", hostKept, awake = awake)
        val guest = session(Mode.GUEST, guestLink, "阿股", guestKept)
        host.begin()
        guest.begin()
        advanceUntilIdle()
        assertEquals(Screen.Hosting("4821"), host.screen.value)
        assertEquals(listOf("4821"), guest.rooms.value.map { it.code })
        guest.join(guest.rooms.value.single())
        advanceUntilIdle()
        assertEquals(Screen.Confirming, host.screen.value)
        assertEquals(Screen.Confirming, guest.screen.value)
        assertEquals("阿股", host.opponent.value)
        assertEquals("小明", guest.opponent.value)
        host.start(); guest.start()
        advanceUntilIdle()
        assertEquals(Screen.Picking, host.screen.value)
        host.ready(Battle.demoDeckA)
        advanceUntilIdle()
        assertEquals(Screen.Waiting, host.screen.value)
        assertTrue(guest.opponentReady.value)
        guest.ready(Battle.demoDeckB)
        advanceUntilIdle()
        val mine = assertIs<Screen.Replay>(host.screen.value).record
        val theirs = assertIs<Screen.Replay>(guest.screen.value).record
        assertEquals(BattleKind.FACE_TO_FACE, mine.kind)
        assertEquals(BattleSide.A, mine.mySide)
        assertEquals(BattleSide.B, theirs.mySide)
        assertEquals(mine.winner, theirs.winner)
        assertEquals("阿股", mine.opponent)
        assertEquals(1, hostKept.records.size)
        assertEquals(1, guestKept.records.size)
        assertFalse(host.resultMismatch.value)
        assertEquals(listOf(true), awake, "The screen stays on while the room is open")
        host.leave()
        assertEquals(listOf(true, false), awake)
        advanceUntilIdle()
        assertIs<Screen.Replay>(guest.screen.value, "The replay stays; 再打一場 then says the opponent left")
        guest.again()
        assertEquals(Screen.Failed(BattleText.f2fOpponentLeft), guest.screen.value)
    }

    @Test
    fun practiceWithXiaoCunNeedsNoBluetoothAndRecordsNothing() = runTest {
        val link = FaceToFaceSession.link(Mode.PRACTICE, simulated = true, demo = false, bluetooth = { error("no Bluetooth in practice") }, scope = this)
        val kept = Kept()
        val practice = session(Mode.PRACTICE, link, "小明", kept)
        practice.begin()
        advanceUntilIdle()
        assertEquals(Screen.Confirming, practice.screen.value)
        assertEquals(PracticeOpponent.nickname, practice.opponent.value)
        practice.start()
        advanceUntilIdle()
        assertEquals(Screen.Picking, practice.screen.value)
        practice.ready(Battle.demoDeckA)
        advanceUntilIdle()
        val record = assertIs<Screen.Replay>(practice.screen.value).record
        assertEquals(BattleKind.PRACTICE, record.kind)
        assertTrue(kept.records.isEmpty(), "A practice battle pays nothing and is not kept")
        practice.again()
        advanceUntilIdle()
        assertEquals(Screen.Picking, practice.screen.value, "再練一場: 小存 plays again")
        practice.leave()
    }

    @Test
    fun aDroppedConnectionEndsTheRoom() = runTest {
        val (hostLink, guestLink) = MemoryNearbyLink.pair(this)
        val host = session(Mode.HOST, hostLink, "小明")
        val guest = session(Mode.GUEST, guestLink, "阿股")
        host.begin(); guest.begin()
        advanceUntilIdle()
        guest.join(guest.rooms.value.single())
        advanceUntilIdle()
        hostLink.cut()
        advanceUntilIdle()
        assertEquals(Screen.Failed(BattleText.f2fDisconnected), host.screen.value)
        assertEquals(Screen.Failed(BattleText.f2fDisconnected), guest.screen.value)
    }

    @Test
    fun anUnreadableMessageEndsTheRoom() = runTest {
        val (hostLink, guestLink) = MemoryNearbyLink.pair(this)
        val host = session(Mode.HOST, hostLink, "小明")
        val guest = session(Mode.GUEST, guestLink, "阿股")
        host.begin(); guest.begin()
        advanceUntilIdle()
        guest.join(guest.rooms.value.single())
        advanceUntilIdle()
        guestLink.inject("not json".toByteArray())
        advanceUntilIdle()
        assertEquals(Screen.Failed(BattleText.f2fBroken), host.screen.value)
    }

    @Test
    fun anOpponentWhoNeverRevealsLosesTheRoomAfterThirtySeconds() = runTest {
        val (hostLink, guestLink) = MemoryNearbyLink.pair(this)
        val host = session(Mode.HOST, hostLink, "小明")
        val guest = session(Mode.GUEST, guestLink, "阿股")
        host.begin(); guest.begin()
        advanceUntilIdle()
        guest.join(guest.rooms.value.single())
        advanceUntilIdle()
        host.start(); guest.start()
        advanceUntilIdle()
        // The guest seals first; its reveal (sent once the host's envelope arrives) never gets through.
        guest.ready(Battle.demoDeckB)
        advanceUntilIdle()
        guestLink.dropOutgoing = true
        host.ready(Battle.demoDeckA)
        runCurrent()
        assertEquals(Screen.Waiting, host.screen.value)
        advanceTimeBy(29_000)
        runCurrent()
        assertEquals(Screen.Waiting, host.screen.value)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(Screen.Failed(BattleText.f2fDisconnected), host.screen.value)
    }

    @Test
    fun aRadioThatCanNotPlaySaysWhy() = runTest {
        val link = object : com.sonia.etftogo.battle.nearby.NearbyLink {
            override var onEvent: ((NearbyEvent) -> Unit)? = null
            override fun host(roomCode: String) { onEvent?.invoke(NearbyEvent.Radio(NearbyRadio.UNAUTHORIZED)) }
            override fun browse() { onEvent?.invoke(NearbyEvent.Radio(NearbyRadio.OFF)) }
            override fun join(room: com.sonia.etftogo.battle.nearby.NearbyRoom) {}
            override fun send(message: ByteArray) {}
            override fun close() {}
        }
        val host = session(Mode.HOST, link, "小明")
        host.begin()
        assertEquals(Screen.Failed(BattleText.f2fUnauthorized), host.screen.value)
        assertEquals(NearbyRadio.UNAUTHORIZED, host.radio.value)
        val guest = session(Mode.GUEST, link, "阿股")
        guest.begin()
        assertEquals(Screen.Failed(BattleText.f2fBluetoothOff), guest.screen.value)
    }

    @Test
    fun aPhoneThatCanNotHostSaysSo() = runTest {
        val link = object : com.sonia.etftogo.battle.nearby.NearbyLink {
            override var onEvent: ((NearbyEvent) -> Unit)? = null
            override fun host(roomCode: String) { onEvent?.invoke(NearbyEvent.CannotHost) }
            override fun browse() {}
            override fun join(room: com.sonia.etftogo.battle.nearby.NearbyRoom) {}
            override fun send(message: ByteArray) {}
            override fun close() {}
        }
        val host = session(Mode.HOST, link, "小明")
        host.begin()
        assertFalse(host.canHost.value)
        assertEquals(Screen.Failed(BattleText.f2fCannotHost), host.screen.value)
    }

    @Test
    fun opponentNamesFollowOurOwnRules() {
        com.sonia.etftogo.core.game.NicknameRules.load(java.io.File("../../App/Battle/nickname-blocklist.json").takeIf { it.exists() }?.readBytes())
        assertEquals("小存", FaceToFaceSession.opponentName("　小存　"))
        assertEquals("對手", FaceToFaceSession.opponentName("a"))
        assertEquals(64, FaceToFaceSession.randomNonce().length)
        assertTrue(FaceToFaceSession.randomNonce().all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(Regex("\\d{4}").matches(FaceToFaceSession.randomRoomCode()))
        assertEquals("4821", FaceToFaceSession.roomCodeSource(simulated = true)())
        assertEquals(nonceB, FaceToFaceSession.nonceSource(Mode.GUEST, simulated = true)())
        assertEquals(-50, BluetoothNearbyLink.bucket(-47))
        assertEquals(-40, BluetoothNearbyLink.bucket(-40))
    }
}
