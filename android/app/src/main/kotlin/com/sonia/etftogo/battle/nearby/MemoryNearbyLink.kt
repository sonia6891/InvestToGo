package com.sonia.etftogo.battle.nearby

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import java.lang.ref.WeakReference

/**
 * Two ends of a pretend connection inside one process (design 2026-12-08 §7, iPhone `MemoryNearbyLink`): the unit
 * tests, 跟小存練習 and `--demo-nearby` all use it. Each event reaches the other end later, one per hop and in order.
 * Either end can host or browse; a browsing end sees the other end's room, and joining it connects both. Messages go
 * whole. The two ends hold each other weakly.
 */
class MemoryNearbyLink(private val scope: CoroutineScope = MainScope()) : NearbyLink {
    override var onEvent: ((NearbyEvent) -> Unit)? = null
    /** Every message sent from now on is lost. */
    var dropOutgoing = false
    /** Kept alive for as long as this end: the practice opponent playing on the other end. */
    var companion: Any? = null

    private sealed class Role {
        data object Idle : Role()
        data class Hosting(val code: String) : Role()
        data object Browsing : Role()
    }

    private var peerRef: WeakReference<MemoryNearbyLink>? = null
    private val peer: MemoryNearbyLink? get() = peerRef?.get()
    private var role: Role = Role.Idle
    private var connected = false
    private var closed = false
    private val inbox = EventInbox(scope) { onEvent?.invoke(it) }

    companion object {
        fun pair(scope: CoroutineScope = MainScope()): Pair<MemoryNearbyLink, MemoryNearbyLink> {
            val host = MemoryNearbyLink(scope)
            val guest = MemoryNearbyLink(scope)
            host.peerRef = WeakReference(guest)
            guest.peerRef = WeakReference(host)
            return host to guest
        }

        fun room(code: String): NearbyRoom = NearbyRoom("memory-$code", code, -40)
    }

    override fun host(roomCode: String) {
        if (closed || connected) return
        role = Role.Hosting(roomCode)
        post(NearbyEvent.Radio(NearbyRadio.ON))
        val p = peer
        if (p != null && !p.closed && p.role == Role.Browsing) p.post(NearbyEvent.Rooms(listOf(room(roomCode))))
    }

    override fun browse() {
        if (closed || connected) return
        role = Role.Browsing
        post(NearbyEvent.Radio(NearbyRadio.ON))
        val p = peer
        val hosting = p?.role as? Role.Hosting
        if (p != null && !p.closed && !p.connected && hosting != null) post(NearbyEvent.Rooms(listOf(room(hosting.code))))
        else post(NearbyEvent.Rooms(emptyList()))
    }

    override fun join(room: NearbyRoom) {
        if (closed || connected) return
        val p = peer
        val hosting = p?.role as? Role.Hosting
        if (p == null || p.closed || p.connected || hosting == null || hosting.code != room.code) {
            post(NearbyEvent.Disconnected)
            return
        }
        connected = true
        p.connected = true
        p.post(NearbyEvent.Connected)
        post(NearbyEvent.Connected)
    }

    override fun send(message: ByteArray) {
        val p = peer ?: return
        if (!connected || closed || dropOutgoing || !p.connected || p.closed) return
        p.post(NearbyEvent.Received(message))
    }

    override fun close() {
        if (closed) return
        val wasConnected = connected
        val wasHosting = role is Role.Hosting
        closed = true
        connected = false
        role = Role.Idle
        inbox.close()
        val p = peer ?: return
        if (p.closed) return
        if (wasConnected) {
            p.connected = false
            p.post(NearbyEvent.Disconnected)
        } else if (wasHosting && p.role == Role.Browsing) {
            p.post(NearbyEvent.Rooms(emptyList()))
        }
    }

    /** The connection drops: both ends get `Disconnected`. */
    fun cut() {
        if (closed) return
        connected = false
        post(NearbyEvent.Disconnected)
        val p = peer
        if (p != null && !p.closed) { p.connected = false; p.post(NearbyEvent.Disconnected) }
    }

    /** The other end receives these bytes as a message, whatever they are. */
    fun inject(data: ByteArray) {
        val p = peer ?: return
        if (!p.closed) p.post(NearbyEvent.Received(data))
    }

    private fun post(event: NearbyEvent) { if (!closed) inbox.post(event) }
}
