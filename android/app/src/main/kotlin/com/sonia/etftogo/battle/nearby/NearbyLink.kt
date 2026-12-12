package com.sonia.etftogo.battle.nearby

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 面對面對戰 (design 2026-12-08 §5.3, iPhone NearbyLink.swift): the connection between two phones, whatever carries it.
// The Bluetooth link and the in-memory one (tests, 跟小存練習, `--demo-nearby`) both speak this; `FaceToFaceSession`
// only sees these events.

/** The phone's Bluetooth, as far as the link can tell. */
enum class NearbyRadio { UNKNOWN, ON, OFF, UNAUTHORIZED, UNSUPPORTED }

/** A room found while browsing: [code] is the 4-digit room number, [signal] the strength (RSSI, rounded down to 10 dB). */
data class NearbyRoom(val id: String, val code: String, val signal: Int)

sealed class NearbyEvent {
    data class Radio(val state: NearbyRadio) : NearbyEvent()
    /** Every room in reach while browsing, in the order to show them (stronger first, kept steady). */
    data class Rooms(val rooms: List<NearbyRoom>) : NearbyEvent()
    /** This phone can only join (it can not be a Bluetooth LE peripheral). */
    data object CannotHost : NearbyEvent()
    data object Connected : NearbyEvent()
    /** One whole message from the other phone. */
    class Received(val data: ByteArray) : NearbyEvent() {
        override fun equals(other: Any?): Boolean = other is Received && other.data.contentEquals(data)
        override fun hashCode(): Int = data.contentHashCode()
    }
    /** The connection is gone, or a join did not succeed. */
    data object Disconnected : NearbyEvent()
}

interface NearbyLink {
    /** Called on the main thread, one event at a time, in the order they happened. */
    var onEvent: ((NearbyEvent) -> Unit)?
    /** Opens a room under this 4-digit number and waits for one guest. */
    fun host(roomCode: String)
    /** Looks for rooms; `Rooms` follows whenever the list changes. */
    fun browse()
    fun join(room: NearbyRoom)
    /** One whole message; cutting it into pieces is the link's job. */
    fun send(message: ByteArray)
    /** Ends everything (room, search, connection). Nothing more is reported after this. */
    fun close()
    /** The app went to the background: a connection (or a join) ends, as on iPhone (§5.3). */
    fun enteredBackground() {}
}

/**
 * Events waiting to reach `onEvent`, delivered on [scope] one per hop (as iPhone's links do with a main-actor Task per
 * event), so nothing arrives synchronously inside the call that caused it.
 */
internal class EventInbox(private val scope: CoroutineScope, private val deliver: (NearbyEvent) -> Unit) {
    private val queue = ArrayDeque<NearbyEvent>()
    private var delivering = false
    var closed = false
        private set

    fun post(event: NearbyEvent) {
        if (closed) return
        queue.addLast(event)
        if (delivering) return
        delivering = true
        scope.launch { next() }
    }

    private fun next() {
        if (closed || queue.isEmpty()) { delivering = false; return }
        deliver(queue.removeFirst())
        if (closed || queue.isEmpty()) { delivering = false; return }
        scope.launch { next() }
    }

    fun close() { closed = true; queue.clear() }
}
