package com.sonia.etftogo.account

import com.sonia.etftogo.core.support.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The account on this phone (iPhone `AccountStore`, spec §3): signed out, signed in waiting for the first sync, or
 * ready. The app is used only when ready (使用者 2026-12-04: 必須登入才能用); the records stay on the phone in every state.
 *
 * Plain Kotlin (no Android types) so the gate's state machine and the token refresh are unit-tested. UI tests
 * (`--ui-testing`) never reach Google or Supabase: [simulated] starts signed in and ready with [testSession] unless
 * `--signed-out`, and the sign-in button signs that account in at once.
 */
class AccountStore(
    private val vault: SessionVault,
    private val auth: AuthApi,
    private val settings: KeyValueStore,
    val simulated: Boolean,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class Phase {
        SIGNED_OUT,
        /** Signed in on a phone that has not synced with this account yet: the first sync (and its question) next. */
        FIRST_SYNC,
        READY,
    }

    private val _session = MutableStateFlow(vault.read())
    val session: StateFlow<AuthSession?> = _session.asStateFlow()

    private val _phase = MutableStateFlow(
        if (simulated) (if (_session.value == null) Phase.SIGNED_OUT else Phase.READY)
        else phase(_session.value, settings.getString(syncedUserKey)),
    )
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    /** Shown on the sign-in screen: why it is there again (the sign-in expired, the account was deleted elsewhere). */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /**
     * What 登出 and 刪除帳號 do besides the account itself, set by the app: [forgetSync] makes the cloud sync forget where
     * it stood; [clearPhone] empties the records, the alerts and the synced settings (CLEAR-ON-SIGNOUT); [deleteCloud]
     * deletes the cloud copy (the same Edge Function the iPhone calls).
     */
    var forgetSync: () -> Unit = {}
    var clearPhone: () -> Unit = {}
    var deleteCloud: suspend () -> Unit = {}

    private val refreshLock = Mutex()

    // MARK: Signing in

    /**
     * Sign in with Google: [idToken] asks Google for an ID token whose nonce is the SHA-256 of a fresh raw nonce, and
     * Supabase exchanges it with the raw one (as the iPhone does). Simulated: the test account at once.
     */
    suspend fun signInWithGoogle(idToken: suspend (hashedNonce: String) -> String) {
        if (simulated) { signInSimulated(); return }
        val nonce = AuthCrypto.randomString(32)
        val token = idToken(AuthCrypto.sha256Hex(nonce))
        accept(auth.signInWithGoogle(token, nonce))
    }

    fun signInSimulated() = accept(testSession)

    private fun accept(next: AuthSession) {
        runCatching { vault.save(next) }
        _session.value = next
        _notice.value = null
        _phase.value = if (simulated) Phase.FIRST_SYNC else phase(next, settings.getString(syncedUserKey))
    }

    /** The first sync is done: the app opens. */
    fun firstSyncDone() {
        val session = _session.value ?: return
        settings.putString(syncedUserKey, session.userID)
        settings.remove(returningUserKey)
        _phase.value = Phase.READY
    }

    /** This account signed out here earlier and kept its records on this phone ([returningUserKey]). */
    val isReturning: Boolean get() = _session.value?.userID?.let { it == settings.getString(returningUserKey) } ?: false

    /** The records on this phone cannot be read (a damaged file): the app opens without syncing; asked again next launch. */
    fun openWithoutSync() {
        if (_session.value != null) _phase.value = Phase.READY
    }

    // MARK: The access token

    /**
     * A token good for at least a minute, refreshed when it is not (one refresh at a time: a caller that waited for
     * another's refresh gets its token). A refresh token that is refused signs this phone out, keeping its records.
     */
    suspend fun accessToken(refresh: Boolean = false): String {
        val current = _session.value ?: throw AuthError.Expired
        if (simulated) return current.accessToken
        if (!refresh && !current.expiring(now())) return current.accessToken
        return refreshLock.withLock {
            val latest = _session.value ?: throw AuthError.Expired
            // Refreshed by another caller while this one waited.
            if (latest.accessToken != current.accessToken && !latest.expiring(now())) return@withLock latest.accessToken
            val next = try {
                auth.refresh(latest)
            } catch (expired: AuthError.Expired) {
                if (_session.value?.userID == latest.userID) expire(AuthError.Expired.message)
                throw expired
            }
            // Signed out meanwhile: the refreshed session is not kept.
            if (_session.value?.userID != next.userID) throw AuthError.Cancelled
            runCatching { vault.save(next) }
            _session.value = next
            next.accessToken
        }
    }

    /** Back to the sign-in screen with the records kept; signing in with the same account carries on syncing. */
    private fun expire(message: String?) {
        vault.remove()
        _session.value = null
        _phase.value = Phase.SIGNED_OUT
        _notice.value = message
    }

    /** The cloud copy this phone knew was deleted on another phone (刪除帳號 there). */
    fun deletedElsewhere() {
        settings.remove(syncedUserKey)
        settings.remove(returningUserKey)
        forgetSync()
        expire(deletedElsewhereNotice)
    }

    // MARK: Signing out, deleting

    /** 登出: [clear] empties the records here too (asked, default no). */
    fun signOut(clear: Boolean) {
        val ending = _session.value
        if (clear) clearPhone()
        // The records kept here are this account's (it had synced): signing in with it again does not ask. Leaving from
        // the first-sync question keeps whatever was remembered before: the records are still that account's.
        if (clear) settings.remove(returningUserKey)
        else if (_phase.value == Phase.READY && ending != null) settings.putString(returningUserKey, ending.userID)
        settings.remove(syncedUserKey)
        forgetSync()
        // Emptied here: nothing on this phone is that account's any more, so whoever signs in next is not asked about it.
        if (clear) settings.remove(CloudSync.partedKey)
        vault.remove()
        _session.value = null
        _phase.value = Phase.SIGNED_OUT
        _notice.value = null
        if (ending != null && !simulated) scope.launch { auth.signOut(ending) }
    }

    /**
     * 刪除帳號與雲端資料: the cloud copy deleted, then this phone signs out, emptying its records when [clear]. Android
     * signs in with Google only, so there is no Apple confirmation (feature guide §8.4, §10); an account linked to Apple
     * on an iPhone is still deleted, its Apple revocation skipped and logged by the server.
     */
    suspend fun deleteAccount(clear: Boolean) {
        if (_session.value == null) return
        deleteCloud()
        signOut(clear)
        // Its cloud copy is gone: nothing to put back together with.
        settings.remove(returningUserKey)
    }

    companion object {
        /** The account this phone has finished its first sync with (iPhone `account.syncedUser`). */
        const val syncedUserKey = "account.syncedUser"
        /**
         * The account that signed out on this phone keeping its records here (登出 without 清除): signing in with it
         * again puts the two copies together without asking (iPhone `returningUserKey`; owner 2026-12-17).
         */
        const val returningUserKey = "account.returningUser"

        const val deletedElsewhereNotice = "這個帳號的雲端資料已在其他裝置刪除，所以這支手機已登出；手機上的資料都還在。"

        val testSession = AuthSession(
            userID = "00000000-0000-4000-8000-000000000001", email = "test@example.com", provider = "google",
            accessToken = "test", refreshToken = "test", expiresAt = Long.MAX_VALUE,
        )

        fun phase(session: AuthSession?, syncedUser: String?): Phase = when {
            session == null -> Phase.SIGNED_OUT
            session.userID == syncedUser -> Phase.READY
            else -> Phase.FIRST_SYNC
        }
    }
}
