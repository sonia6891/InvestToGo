package com.sonia.etftogo.account

import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.Json
import java.io.IOException

/** `etftogo_is_developer()` for the account of a token: true or false; throws when there is no answer. */
fun interface DeveloperApi {
    suspend fun isDeveloper(token: String): Boolean
}

class SupabaseDeveloperApi(private val http: HttpTransport) : DeveloperApi {
    override suspend fun isDeveloper(token: String): Boolean {
        val answer = http.send("POST", "${CloudConfig.base}/rest/v1/rpc/etftogo_is_developer", mapOf(
            "Content-Type" to "application/json",
            "apikey" to CloudConfig.anonKey,
            "Authorization" to "Bearer $token",
        ), "{}".toByteArray())
        if (!answer.ok) throw IOException("HTTP ${answer.status}")
        return DeveloperAccess.answer(answer.body)
    }
}

/**
 * 開發者帳號 (iPhone `DeveloperAccess`; 使用者 2026-12-08): an account on the server's list `etftogo.developers`
 * (Backend/supabase/20261211_etftogo_developers.sql) sees the app as a member does — every member tool and skin, never
 * the paywall, the AI tools too (the server checks the same list) — while its own switch 「全部功能打開」 on the account
 * page is on. Off, it sees the app as anyone else, the paywall included, to test it.
 *
 * The list is asked through `etftogo_is_developer()` with the account's own token, so no email or account id is in the
 * app. The answer is kept per account id, so a launch without network is the same as the last one; another account,
 * a sign-out or a "no" drops it. Never asked under `--ui-testing`.
 *
 * Membership and paywall code read [developer].
 */
class DeveloperAccess(private val settings: KeyValueStore, private val api: DeveloperApi, private val enabled: Boolean) {
    private val _listed = MutableStateFlow(false)
    /** The signed-in account is on the list (as last answered for it). */
    val listed: StateFlow<Boolean> = _listed.asStateFlow()

    private val _on = MutableStateFlow(settings.getString(onKey)?.let { it == "true" } ?: true)
    /** The developer's own switch (default on). */
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private val _developer = MutableStateFlow(false)
    /** [listed] and [on]: the app treats this phone as a member (iPhone `MembershipStore.developer`). */
    val developer: StateFlow<Boolean> = _developer.asStateFlow()

    private var asks = 0

    fun setOn(value: Boolean) {
        settings.putBool(onKey, value)
        _on.value = value
        apply()
    }

    /** The kept answer for the account signed in now, at once (no paywall flash for a developer at launch). */
    fun load(user: String?) {
        _listed.value = enabled && listed(user, settings.getString(listedKey))
        apply()
    }

    /** Asks the server for the signed-in account, then keeps the answer; left as it was when there is no answer. */
    suspend fun refresh(account: AccountStore) {
        val user = account.session.value?.userID
        load(user)
        if (!enabled || account.simulated || user == null) return
        val ask = ++asks
        val answer = try {
            api.isDeveloper(account.accessToken())
        } catch (_: Exception) {
            return
        }
        if (ask != asks || account.session.value?.userID != user) return
        if (answer) settings.putString(listedKey, user) else if (settings.getString(listedKey) == user) settings.remove(listedKey)
        _listed.value = answer
        apply()
    }

    private fun apply() {
        _developer.value = _listed.value && _on.value
    }

    companion object {
        const val listedKey = "developer.listedUser"
        const val onKey = "developer.on"

        fun listed(user: String?, kept: String?): Boolean = !user.isNullOrEmpty() && user == kept

        /** PostgREST answers a function returning boolean with a bare `true` or `false`. */
        fun answer(bytes: ByteArray): Boolean =
            (Json.parseToJsonElement(String(bytes)) as? JsonPrimitive)?.booleanOrNull ?: throw IOException("unreadable")
    }
}
