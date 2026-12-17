package com.sonia.etftogo.account

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.SwiftUUID
import com.sonia.etftogo.core.sync.FirstSyncChoice
import com.sonia.etftogo.core.sync.SyncDeletion
import com.sonia.etftogo.core.sync.SyncError
import com.sonia.etftogo.core.sync.SyncMerge
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.core.sync.SyncState
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

// 雲端同步 (spec 2026-12-04 §3–§6; iPhone App/Account/CloudSync.swift): one copy per account in Supabase
// (`etftogo.user_data`), reached only through the functions in Backend/supabase/20261204_etftogo_cloud_sync.sql and the
// `etftogo-delete-account` Edge Function — the same calls and the same payload JSON as the iPhone, so an iPhone and an
// Android phone signed in with one Google account share one copy. What goes in it, how two copies are put together and
// which step comes next are core's (`SyncPayload`, `SyncMerge`, `SyncState`); this file moves the copy.

/** The cloud's copy of the account's data. `updatedAt` is epoch milliseconds. */
class CloudCopy(val version: Int, val payload: SyncPayload, val updatedAt: Long?)

/** iPhone `SyncTransportError`, with the same words. */
sealed class SyncTransportError(message: String) : Exception(message) {
    /** The access token was refused: refreshed once and tried again. */
    data object Unauthorized : SyncTransportError("登入已過期，請重新登入。")
    data object Offline : SyncTransportError("沒有網路，資料先存在手機，連上網路後會自動同步。")
    data class Server(val text: String) : SyncTransportError("雲端暫時無法使用（$text），資料先存在手機，稍後會自動再試。")
}

interface SyncBackend {
    /** The account's copy, or null when it has none. */
    suspend fun fetch(token: String): CloudCopy?
    /** Saves [payload] if the cloud is still at [base] (0: no copy yet); otherwise `saved` is false with the cloud's version. */
    suspend fun save(token: String, base: Int, payload: SyncPayload, device: String): Pair<Boolean, Int>
    /** 刪除帳號: the cloud copy deleted (Android sends no Apple code). */
    suspend fun deleteAccount(token: String)
}

/** The project's REST endpoints, called with the account's own access token (iPhone `SupabaseSyncBackend`). */
class SupabaseSyncBackend(private val http: HttpTransport) : SyncBackend {
    override suspend fun fetch(token: String): CloudCopy? {
        val rows = parse(post("rest/v1/rpc/etftogo_sync_get", "{}", token)) as? JsonArray ?: throw SyncError.Unreadable
        val row = rows.firstOrNull()?.jsonObject ?: return null
        val version = (row["version"] as? JsonPrimitive)?.intOrNull ?: throw SyncError.Unreadable
        val payload = row["payload"] as? JsonObject ?: throw SyncError.Unreadable
        return CloudCopy(version, SyncPayload.decode(payload.toString().toByteArray()),
            (row["updated_at"] as? JsonPrimitive)?.contentOrNull?.let(::timestamp))
    }

    override suspend fun save(token: String, base: Int, payload: SyncPayload, device: String): Pair<Boolean, Int> {
        val body = JsonObject(mapOf(
            "base_version" to JsonPrimitive(base),
            "new_payload" to parse(payload.encoded()),
            "new_schema" to JsonPrimitive(payload.schema),
            "device_name" to JsonPrimitive(device),
        ))
        val row = (parse(post("rest/v1/rpc/etftogo_sync_put", body.toString(), token)) as? JsonArray)?.firstOrNull() as? JsonObject
        val saved = (row?.get("saved") as? JsonPrimitive)?.booleanOrNull
        val version = (row?.get("version") as? JsonPrimitive)?.intOrNull
        if (saved == null || version == null) throw SyncTransportError.Server("回應無法讀取")
        return saved to version
    }

    override suspend fun deleteAccount(token: String) {
        post("functions/v1/etftogo-delete-account", "{}", token)
    }

    private fun parse(bytes: ByteArray) = try { CoreJson.json.parseToJsonElement(String(bytes)) } catch (_: Exception) { throw SyncError.Unreadable }

    private suspend fun post(path: String, body: String, token: String): ByteArray {
        val answer = try {
            http.send("POST", "${CloudConfig.base}/$path", mapOf(
                "Content-Type" to "application/json",
                "apikey" to CloudConfig.anonKey,
                "Authorization" to "Bearer $token",
            ), body.toByteArray())
        } catch (_: IOException) {
            throw SyncTransportError.Offline
        }
        if (answer.status == 401) throw SyncTransportError.Unauthorized
        if (!answer.ok) {
            val obj = runCatching { CoreJson.json.parseToJsonElement(String(answer.body)) as? JsonObject }.getOrNull()
            val said = listOf("message", "error").firstNotNullOfOrNull { (obj?.get(it) as? JsonPrimitive)?.contentOrNull }
            throw SyncTransportError.Server(said ?: "錯誤 ${answer.status}")
        }
        return answer.body
    }

    companion object {
        /** Postgres `timestamptz` text ("2026-12-12T03:04:05.123456+00:00"). */
        fun timestamp(text: String): Long? = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    }
}

/** UI tests and unit tests: a cloud in memory (iPhone `MemorySyncBackend`). */
class MemorySyncBackend(prefilled: SyncPayload? = null, private val now: () -> Long = System::currentTimeMillis) : SyncBackend {
    var copy: Triple<Int, ByteArray, Long>? = prefilled?.let { Triple(1, it.encoded(), now()) }
    var fetches = 0
    var saves = 0

    override suspend fun fetch(token: String): CloudCopy? {
        fetches += 1
        val c = copy ?: return null
        return CloudCopy(c.first, SyncPayload.decode(c.second), c.third)
    }

    override suspend fun save(token: String, base: Int, payload: SyncPayload, device: String): Pair<Boolean, Int> {
        saves += 1
        val current = copy?.first
        if (current != null && current != base) return false to current
        val next = (current ?: 0) + 1
        copy = Triple(next, payload.encoded(), now())
        return true to next
    }

    override suspend fun deleteAccount(token: String) { copy = null }
}

/** This phone's side: what it would send, and writing a copy back into the records, the alerts and the settings. */
interface SyncLocal {
    /** False while the records cannot be trusted (a records file that could not be read): nothing is read or sent. */
    val readable: Boolean
    /** The payload this phone would send now, caches out. */
    fun payload(): SyncPayload
    /** The records, alerts and settings become [payload]'s; the caches on this phone stay. */
    fun write(payload: SyncPayload)
    /** The copy about to be replaced, kept in the recovery folder (`before-<label>-<uuid>.json`). */
    fun saveRecoveryCopy(records: Portfolio, label: String)
    /** 從空白開始: the records, the alerts and the synced settings emptied (onboarding stays done), as 清除這支手機的資料. */
    fun clear()
}

/**
 * What the first sign-in asks (§3): when the phone and the cloud both have records, and always when the records on this
 * phone are another account's ([otherAccount]: it signed out keeping them, or its sign-in ran out): they are never put
 * into this account, nor replaced, without asking. [cloud] is null when this account has no copy yet.
 */
class FirstSyncQuestion(val phone: SyncPayload, val cloud: CloudCopy?, val otherAccount: Boolean = false)

sealed class FirstSyncStart {
    /** Done without asking (one side was empty). */
    data object Done : FirstSyncStart()
    /** Both sides have records, or the phone's are another account's: the person chooses. */
    class Ask(val question: FirstSyncQuestion) : FirstSyncStart()
    /** The records on this phone could not be read: nothing is synced, so nothing is lost. */
    data object Skipped : FirstSyncStart()
}

class CloudSync(
    private val backend: SyncBackend,
    private val account: AccountStore,
    private val local: SyncLocal,
    private val settings: KeyValueStore,
    private val scope: CoroutineScope,
    private val device: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed class Status {
        data object Idle : Status()
        data object Syncing : Status()
        data object Synced : Status()
        /** Changes wait on the phone (offline, or the cloud did not answer), with what happened. */
        data class Waiting(val text: String) : Status()
        data class Failed(val text: String) : Status()
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()
    private val _lastSynced = MutableStateFlow<Long?>(null)
    val lastSynced: StateFlow<Long?> = _lastSynced.asStateFlow()
    /** Changes on this phone the cloud does not have yet. */
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    /**
     * Where this phone stands, for the account it was last synced with. [known]: the ids of the holdings, dividends and
     * trades in the copy last synced (one the records no longer have was deleted on this phone, `SyncMerge.deletions`);
     * null until the first sync with a version that keeps them. [deleted]: that copy's deletions, sent again next time.
     * [baseline]: the SHA-256 of that copy (canonical JSON, see `fingerprint`), so a change made before this launch's
     * first sync (signed out after the session ran out, or the app closed within the 2-second wait) is still found
     * and sent; null until the first sync with a version that keeps it.
     */
    @Serializable
    data class Saved(
        val user: String,
        val state: SyncState,
        val lastSynced: Long? = null,
        val known: Set<SwiftUUID>? = null,
        val deleted: List<SyncDeletion>? = null,
        val baseline: String? = null,
    ) {
        /** [payload] is now the copy this phone and the cloud share. */
        fun remembering(payload: SyncPayload) = copy(known = SyncMerge.recordIDs(payload.records), deleted = payload.deleted)
    }

    private var saved: Saved? = settings.getString(savedKey)?.let { runCatching { CoreJson.json.decodeFromString(Saved.serializer(), it) }.getOrNull() }
    /** The payload as last sent or written back ([fingerprint]): a change is anything that differs from it. Kept in [Saved]. */
    private var baseline: String? = null
    private var debounce: Job? = null
    private var running = false
    private var runAgain = false
    private var applying = false
    private var lastCheck: Long? = null

    init {
        _lastSynced.value = saved?.lastSynced
        _pending.value = saved?.state?.pending ?: false
    }

    private val current: Saved? get() = saved?.takeIf { it.user == account.session.value?.userID }

    private fun parted(): Saved? =
        settings.getString(partedKey)?.let { runCatching { CoreJson.json.decodeFromString(Saved.serializer(), it) }.getOrNull() }

    private fun persist(next: Saved?) {
        @Suppress("NAME_SHADOWING") val next = next?.copy(baseline = baseline ?: next.baseline)
        saved = next
        if (next != null) settings.putString(savedKey, CoreJson.json.encodeToString(Saved.serializer(), next)) else settings.remove(savedKey)
        _lastSynced.value = next?.lastSynced
        _pending.value = next?.state?.pending ?: false
    }

    /** The deletions are left out: they are not a change of this phone's records, only a record of earlier ones. */
    private fun canonical(payload: SyncPayload): String = CoreJson.json.encodeToString(SyncPayload.serializer(), payload.copy(deleted = null))

    /** The canonical JSON's SHA-256: what [baseline] holds, small enough to keep in the settings. */
    private fun fingerprint(payload: SyncPayload): String = AuthCrypto.sha256Hex(canonical(payload))

    // MARK: Following the phone's changes

    /** Every save of the records, the alerts or a synced setting starts the 2-second wait (iPhone `changed`). */
    fun changed() {
        if (applying || account.phase.value != AccountStore.Phase.READY) return
        debounce?.cancel()
        debounce = scope.launch {
            delay(debounceMillis)
            sync()
        }
    }

    /** The network is back: changes that waited are sent, and after a round that stopped short the cloud is asked again. */
    fun cameOnline() {
        if (account.phase.value != AccountStore.Phase.READY || !retriesOnline(_status.value, _pending.value)) return
        val check = _status.value is Status.Waiting
        scope.launch { sync(check) }
    }

    /** Back in front: the cloud is asked at most every 30 seconds. */
    fun returned() {
        lastCheck?.let { if (now() - it < 30_000) return }
        scope.launch { sync(check = true) }
    }

    /** Going to the background: a change still in its 2-second wait is sent now. */
    fun leaving() {
        if ((debounce == null && !_pending.value) || account.phase.value != AccountStore.Phase.READY) return
        debounce?.cancel()
        debounce = null
        scope.launch { sync() }
    }

    // MARK: Syncing

    /** Sends what changed. [check] (back in front, 立即同步) also asks the cloud for another phone's changes. */
    suspend fun sync(check: Boolean = false) {
        if (account.phase.value != AccountStore.Phase.READY || !local.readable) return
        var state = current ?: return
        val bytes = fingerprint(local.payload())
        // This launch's first round: the copy last synced, as kept; else the records as they are now.
        if (baseline == null) baseline = state.baseline ?: bytes
        if (bytes != baseline && !state.state.pending) {
            state = state.copy(state = state.state.copy(pending = true))
            persist(state)
        }
        if (!check && !state.state.pending) return
        if (running) { runAgain = true; return }
        running = true
        _status.value = Status.Syncing
        _status.value = try {
            exchange()
            Status.Synced
        } catch (error: AuthError) {
            if (error == AuthError.Expired || error == AuthError.Cancelled) Status.Idle else Status.Waiting(error.message ?: "")
        } catch (error: SyncTransportError) {
            Status.Waiting(error.message ?: "")
        } catch (error: Exception) {
            Status.Failed(error.message ?: "同步失敗")
        }
        running = false
        lastCheck = now()
        if (runAgain) { runAgain = false; sync() }
    }

    /** One round with the cloud: download, upload or merge, as `SyncState` says; again when another phone wrote between. */
    private suspend fun exchange() {
        repeat(3) {
            if (!local.readable || current == null) return
            val cloud = authorized { backend.fetch(it) }
            // Read again once the cloud has answered: on a slow network the person may have saved a change meanwhile.
            if (!local.readable) return
            var state = current ?: return
            // The copy this phone knew is gone: deleted on another phone. Signed out, records kept, nothing uploaded.
            if (cloud == null && state.state.version > 0) {
                account.deletedElsewhere()
                return
            }
            // A cloud copy older than the one this phone knew was started again elsewhere: always merged.
            if (cloud != null && cloud.version < state.state.version) {
                state = state.copy(state = SyncState(0, true))
                persist(state)
            }
            val here = local.payload()
            // A change not sent yet (saved while the cloud's copy was on its way, still in its 2-second wait) makes this a
            // merge: the cloud's copy is never written over it.
            // Saved at once, as sync() does: if this round's upload loses to another phone, the next round must still merge
            // rather than download over the change.
            if (baseline != null && fingerprint(here) != baseline && !state.state.pending) {
                state = state.copy(state = state.state.copy(pending = true))
                persist(state)
            }
            val mine = here.copy(deleted = SyncMerge.deletions(state.deleted, state.known, here.records, Instant.ofEpochMilli(now())))
            when (state.state.step(cloud?.version)) {
                SyncState.Step.NONE -> { persist(state.copy(lastSynced = now()).remembering(mine)); return }
                SyncState.Step.DOWNLOAD -> {
                    cloud ?: return
                    write(cloud.payload)
                    persist(state.copy(state = SyncState(cloud.version, false), lastSynced = now()).remembering(cloud.payload))
                    return
                }
                SyncState.Step.UPLOAD -> if (upload(mine, cloud?.version ?: 0, state)) return
                SyncState.Step.MERGE_THEN_UPLOAD -> {
                    cloud ?: return
                    // The cloud's copy is newer than this phone's last one: its deletion list is carried forward, and
                    // from this phone only what it deleted since (as on the iPhone): re-sending the older list would
                    // delete again a record another phone has brought back (restored from a backup, same id).
                    val fresh = here.copy(deleted = SyncMerge.deletions(null, state.known, here.records, Instant.ofEpochMilli(now())))
                    // Added or brought back here since the last sync: kept even if the cloud lists it as deleted.
                    val revived = state.known?.let { SyncMerge.recordIDs(here.records) - it } ?: emptySet()
                    val merged = SyncMerge.merge(fresh, cloud.payload, Instant.ofEpochMilli(now()), revived)
                    write(merged)
                    if (upload(merged, cloud.version, state)) return
                }
            }
        }
        throw SyncTransportError.Server("另一支手機正在同步")
    }

    /** True when the cloud took it; false when another phone wrote first. */
    private suspend fun upload(payload: SyncPayload, base: Int, state: Saved): Boolean {
        val (ok, version) = authorized { backend.save(it, base, payload, device) }
        if (!ok) return false
        baseline = fingerprint(payload)
        persist(state.copy(state = SyncState(version, false), lastSynced = now()).remembering(payload))
        return true
    }

    /** A call with the access token, refreshed and tried once more when the server refuses it. */
    private suspend fun <T> authorized(call: suspend (String) -> T): T {
        val token = account.accessToken()
        return try {
            call(token)
        } catch (_: SyncTransportError.Unauthorized) {
            call(account.accessToken(refresh = true))
        }
    }

    private fun write(payload: SyncPayload) {
        applying = true
        try {
            local.write(payload)
            baseline = fingerprint(local.payload())
        } finally {
            applying = false
        }
    }

    private fun clear() {
        applying = true
        try {
            local.clear()
        } finally {
            applying = false
        }
    }

    // MARK: First sign-in

    /** Right after signing in, on a phone that has not synced with this account (§3 第一次登入). */
    suspend fun beginFirstSync(): FirstSyncStart {
        if (!local.readable) return FirstSyncStart.Skipped
        // The account that signed out here and kept its records signs in again (owner 2026-12-17: not asked every time):
        // this phone carries on from where it stood at 登出, as if it had only been offline. The usual sync then takes
        // the cloud's newer copy, sends what changed here meanwhile, or puts both together keeping what was deleted
        // deleted; a stale phone's copy never wins over what another device changed meanwhile.
        val user = account.session.value?.userID
        if (account.isReturning) parted()?.takeIf { it.user == user }?.let { kept ->
            baseline = kept.baseline
            // Kept by a version without the fingerprint: anything here may be new, so it is put together, never replaced.
            persist(if (kept.baseline == null) kept.copy(state = kept.state.copy(pending = true)) else kept)
            settings.remove(partedKey)
            account.firstSyncDone()
            sync(check = true)
            return FirstSyncStart.Done
        }
        val cloud = authorized { backend.fetch(it) }
        val phone = local.payload()
        // The records here are another account's (the one this phone last synced with: it signed out keeping them, or
        // its sign-in ran out): never put into this account, nor replaced, without asking, whatever the cloud holds.
        val owner = saved?.user ?: parted()?.user
        val otherAccount = phone.hasContent && owner != null && owner != user
        if (!otherAccount) SyncMerge.automaticChoice(phone, cloud?.payload)?.let { choice ->
            finishFirstSync(choice, cloud)
            return FirstSyncStart.Done
        }
        return FirstSyncStart.Ask(FirstSyncQuestion(phone, cloud, otherAccount))
    }

    /** Carries out the first sign-in's answer. What is replaced is saved first in the recovery folder (§3). */
    suspend fun finishFirstSync(choice: FirstSyncChoice, cloud: CloudCopy?) {
        if (!local.readable) return
        val user = account.session.value?.userID ?: return
        val phone = local.payload()
        if (choice != FirstSyncChoice.KEEP_PHONE && phone.hasContent) local.saveRecoveryCopy(phone.records, "cloud-sync")
        if (choice == FirstSyncChoice.KEEP_PHONE && cloud != null && cloud.payload.hasContent) local.saveRecoveryCopy(cloud.payload.records, "cloud-copy")
        val result = when (choice) {
            FirstSyncChoice.KEEP_PHONE -> phone
            // 從空白開始: nothing of the other account's stays (its records, alerts and settings), then this account's
            // own copy is written in; without one, the emptied phone is what goes up.
            FirstSyncChoice.FRESH -> {
                clear()
                cloud?.payload?.also(::write) ?: local.payload()
            }
            else -> SyncMerge.resolve(choice, phone, cloud?.payload).also(::write)
        }
        val fresh = Saved(user, SyncState())
        if ((choice == FirstSyncChoice.KEEP_CLOUD || choice == FirstSyncChoice.FRESH) && cloud != null) {
            baseline = fingerprint(local.payload())
            persist(fresh.copy(state = SyncState(cloud.version, false), lastSynced = now()).remembering(cloud.payload))
        } else if (!upload(result, cloud?.version ?: 0, fresh)) {
            throw SyncTransportError.Server("另一支手機剛剛同步過，請再試一次")
        }
        _status.value = Status.Synced
        account.firstSyncDone()
    }

    // MARK: Leaving

    /**
     * 登出: this phone stops syncing. Where it stood is put aside ([partedKey]): the same account signing in again
     * carries on from it ([beginFirstSync]); any other account starts afresh.
     */
    fun forget() {
        debounce?.cancel()
        debounce = null
        // Leaving from the first-sync question (nothing synced yet) keeps what was put aside before, as
        // [AccountStore.signOut] keeps the returning account.
        saved?.let { last ->
            val kept = last.copy(baseline = baseline ?: last.baseline)
            settings.putString(partedKey, CoreJson.json.encodeToString(Saved.serializer(), kept))
        }
        baseline = null
        persist(null)
        _status.value = Status.Idle
    }

    /** 刪除帳號: the cloud copy removed. */
    suspend fun deleteCloud() {
        authorized { backend.deleteAccount(it) }
    }

    companion object {
        const val savedKey = "cloudSync.saved"
        /** Where this phone stood with the account that signed out last, kept for that account signing in again. */
        const val partedKey = "cloudSync.parted"
        const val debounceMillis = 2_000L

        /** Whether coming back online starts a sync: something waits. */
        fun retriesOnline(status: Status, pending: Boolean): Boolean = status is Status.Waiting || pending
    }
}
