package com.sonia.etftogo.billing

import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenRead
import com.sonia.etftogo.core.models.MemberOpenRecord
import com.sonia.etftogo.core.models.MemberOpenVault
import com.sonia.etftogo.net.HttpTransport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant

// The Edge Function etftogo-member (Backend/supabase/functions/etftogo-member/member.ts; 擁有者 2026-12-12「OK，全做。」):
//   "open"     when the 前 3 天全開 started, as the server keeps it for this account and this phone, and the server's clock;
//   "renewal"  Google's own word on a yearly plan (its renewal date and whether it still renews), for the 7-day reminder.
// Both are asked with the signed-in account's own token. "open" sends one value about the phone: SHA-256 of
// ANDROID_ID + ":" + packageName, never ANDROID_ID itself; the server hashes it again with a key only the database
// holds (20261212_etftogo_member_open.sql). The privacy policy and Play's Data safety form say so (裝置識別碼（雜湊），
// 用於防止濫用免費期).

/** The server's answer to "open". */
data class OpenAnswer(val startedAt: Instant, val serverNow: Instant)

/** The server's answer to "renewal" (Google Play `purchases.subscriptionsv2.get`, one line item). */
data class RenewalAnswer(
    val productId: String,
    /** ACTIVE, IN_GRACE_PERIOD, CANCELED, ON_HOLD, PAUSED, EXPIRED… */
    val state: String,
    /** When the plan renews (or ends, when it does not renew). */
    val expiryTime: Instant,
    val autoRenewEnabled: Boolean,
) {
    /** Paid up to [expiryTime]: what the kept membership may trust while Play cannot be asked ([EntitlementCache]). */
    val paidUp: Boolean get() = state in setOf("ACTIVE", "IN_GRACE_PERIOD", "CANCELED")
    /** It will renew at [expiryTime]: what the yearly reminder is about. */
    val renews: Boolean get() = autoRenewEnabled && state in setOf("ACTIVE", "IN_GRACE_PERIOD")
}

interface MemberServerApi {
    /**
     * Throws when there is no answer (offline, server error, not set up). [since]: this phone's own kept start, which
     * can only move the server's dates earlier (20261212b_etftogo_member_open_earliest.sql).
     */
    suspend fun open(token: String, device: String?, since: Instant? = null): OpenAnswer
    /** Null when Google does not know the purchase; throws when there is no answer. */
    suspend fun renewal(token: String, productId: String, purchaseToken: String): RenewalAnswer?
}

class SupabaseMemberServer(private val http: HttpTransport) : MemberServerApi {
    private val url = "${CloudConfig.base}/functions/v1/etftogo-member"
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class OpenBody(val kind: String, val platform: String, val device: String? = null, val since: String? = null)
    @Serializable private data class OpenReply(val startedAt: String, val serverNow: String)
    @Serializable private data class RenewalBody(val kind: String, val productId: String, val purchaseToken: String)
    @Serializable private data class RenewalReply(val productId: String, val state: String, val expiryTime: String, val autoRenewEnabled: Boolean)

    private fun headers(token: String) = mapOf(
        "Content-Type" to "application/json",
        "apikey" to CloudConfig.anonKey,
        "Authorization" to "Bearer $token",
    )

    override suspend fun open(token: String, device: String?, since: Instant?): OpenAnswer {
        val body = json.encodeToString(OpenBody.serializer(), OpenBody("open", "android", device, since?.toString())).toByteArray()
        val answer = http.send("POST", url, headers(token), body)
        if (!answer.ok) throw IOException("HTTP ${answer.status}")
        val reply = json.decodeFromString(OpenReply.serializer(), answer.body.decodeToString())
        return OpenAnswer(Instant.parse(reply.startedAt), Instant.parse(reply.serverNow))
    }

    override suspend fun renewal(token: String, productId: String, purchaseToken: String): RenewalAnswer? {
        val body = json.encodeToString(RenewalBody.serializer(), RenewalBody("renewal", productId, purchaseToken)).toByteArray()
        val answer = http.send("POST", url, headers(token), body)
        if (answer.status == 404) return null
        if (!answer.ok) throw IOException("HTTP ${answer.status}")
        val reply = json.decodeFromString(RenewalReply.serializer(), answer.body.decodeToString())
        return RenewalAnswer(reply.productId, reply.state, Instant.parse(reply.expiryTime), reply.autoRenewEnabled)
    }
}

object MemberOpenServer {
    /** What "open" sends about this phone: SHA-256 of ANDROID_ID:packageName in hex; null without an ANDROID_ID. */
    fun deviceKey(androidId: String, packageName: String): String? {
        if (androidId.isBlank()) return null
        return MessageDigest.getInstance("SHA-256").digest("$androidId:$packageName".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * The kept record with the server's answer in it, or null when nothing changes: the earlier start of the two
     * (so deleting the app, or another account on this phone, never starts the days again), and `latest` moved on to
     * the server's clock (the days are judged at max(phone clock, latest), so a phone clock put back opens nothing).
     */
    fun merged(record: MemberOpenRecord, answer: OpenAnswer): MemberOpenRecord? {
        var next = record
        if (answer.startedAt < record.start) next = next.copy(start = answer.startedAt)
        val latest = next.latest ?: next.start
        if (answer.serverNow > latest) next = next.copy(latest = answer.serverNow)
        return next.takeIf { it != record }
    }
}

/**
 * Asks the server for the 3 days' start once an account is signed in (at launch and on the way back to the front, at
 * most every [every] ms), keeps the merged record in the phone's own vault and re-reads the days. No answer (offline,
 * not deployed yet) leaves the phone's own record as it is.
 */
class MemberOpenServerSync(
    private val api: MemberServerApi,
    private val vault: MemberOpenVault,
    private val device: String?,
    private val reattach: (MemberOpenDays) -> Unit,
    private val days: () -> MemberOpenDays,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val every: Long = 6 * 60 * 60 * 1000L,
) {
    private var lastAsked: Long? = null

    /** True when the server answered. [force]: ask even if it answered a moment ago (a new sign-in). */
    suspend fun sync(token: suspend () -> String, force: Boolean = false): Boolean {
        val now = nowMs()
        val last = lastAsked
        if (!force && last != null && now - last < every) return false
        val kept = (vault.read() as? MemberOpenRead.Found)?.record
        val answer = try { api.open(token(), device, kept?.start) } catch (_: Exception) { return false }
        lastAsked = now
        val record = (vault.read() as? MemberOpenRead.Found)?.record ?: return true
        val next = MemberOpenServer.merged(record, answer) ?: return true
        try { vault.save(next) } catch (_: Exception) { return true }
        reattach(days())
        return true
    }
}
