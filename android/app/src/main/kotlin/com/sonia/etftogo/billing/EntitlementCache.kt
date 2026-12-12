package com.sonia.etftogo.billing

import com.sonia.etftogo.core.support.KeyValueStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant

/**
 * The last membership Google Play confirmed on this phone (擁有者 2026-12-12, 照喵的 App 的做法): only a confirmed
 * purchase makes a member, and the app remembers the last confirmed answer so that being offline, or Play not answering
 * for a while, never locks a paying member out.
 *
 * - Every answer from Play is kept: plans held → kept with the time; none → forgotten (Play's "none" is final).
 * - At launch the kept plans count until Play answers again ([restore]), and keep counting while Play cannot be asked.
 * - They are trusted for [trust] after the last confirmation, or to the end of the paid period when the server has
 *   said when it ends ([paidUntil], from etftogo-member "renewal"), whichever is later; after that, without a new
 *   answer from Play, the phone is no longer a member.
 */
class EntitlementCache(private val settings: KeyValueStore, private val now: () -> Instant = Instant::now) {
    @Serializable
    private data class Kept(val owned: List<String>, val confirmed: Long, val paidUntil: Long? = null)

    private val json = Json { ignoreUnknownKeys = true }

    private fun read(): Kept? = settings.getString(key)?.let { runCatching { json.decodeFromString(Kept.serializer(), it) }.getOrNull() }

    /** The kept plans as an entitlement Play has not answered yet, or null when none is kept or it is too old. */
    fun restore(demo: Boolean = false): Entitlement? {
        val kept = read() ?: return null
        val owned = kept.owned.filter { it in MembershipProducts.all }.toSet()
        if (owned.isEmpty()) return null
        if (!now().isBefore(validUntil(Instant.ofEpochMilli(kept.confirmed), kept.paidUntil?.let(Instant::ofEpochMilli)))) return null
        return Entitlement(owned, answered = false, demo = demo, cached = true)
    }

    /** Play answered: keep what it said (only answered entitlements are kept). */
    fun remember(entitlement: Entitlement) {
        if (!entitlement.answered || entitlement.cached) return
        if (entitlement.owned.isEmpty()) { settings.remove(key); return }
        val before = read()
        val paidUntil = before?.paidUntil?.takeIf { it > now().toEpochMilli() }
        settings.putString(key, json.encodeToString(Kept.serializer(),
            Kept(entitlement.owned.sorted(), now().toEpochMilli(), paidUntil)))
    }

    /** The server said the plan is paid up to [until]. */
    fun paidUntil(until: Instant) {
        val kept = read() ?: return
        if (kept.paidUntil != null && kept.paidUntil >= until.toEpochMilli()) return
        settings.putString(key, json.encodeToString(Kept.serializer(), kept.copy(paidUntil = until.toEpochMilli())))
    }

    companion object {
        const val key = "member.confirmed"
        /** Longer than a month plus Play's grace period, so a monthly member offline for a while is never locked out. */
        val trust: Duration = Duration.ofDays(35)

        fun validUntil(confirmed: Instant, paidUntil: Instant?): Instant {
            val trusted = confirmed.plus(trust)
            return if (paidUntil != null && paidUntil.isAfter(trusted)) paidUntil else trusted
        }
    }
}
