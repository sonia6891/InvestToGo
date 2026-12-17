package com.sonia.etftogo.account

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.net.HttpAnswer
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.delay
import java.io.IOException

/** One request the code under test sent. */
class Sent(val method: String, val url: String, val headers: Map<String, String>, val body: String)

/** A network that answers from a script and remembers what was sent. */
class FakeTransport(var answer: (Sent) -> HttpAnswer) : HttpTransport {
    val sent = mutableListOf<Sent>()
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
        val request = Sent(method, url, headers, body?.let(::String) ?: "")
        sent += request
        return answer(request)
    }

    companion object {
        fun offline() = FakeTransport { throw IOException("no network") }
        fun json(status: Int, text: String) = HttpAnswer(status, text.toByteArray())
    }
}

/** Supabase Auth in memory: counts refreshes, can refuse them, can take its time. */
class FakeAuth(var now: () -> Long = { 0L }) : AuthApi {
    var refreshes = 0
    var signIns = mutableListOf<Pair<String, String>>()
    var refuseRefresh = false
    var refreshDelay = 0L
    var signedOut = 0

    override suspend fun signInWithGoogle(idToken: String, nonce: String): AuthSession {
        signIns += idToken to nonce
        return session("user-1", "a0")
    }

    override suspend fun refresh(current: AuthSession): AuthSession {
        refreshes += 1
        if (refreshDelay > 0) delay(refreshDelay)
        if (refuseRefresh) throw AuthError.Expired
        return current.copy(accessToken = "a$refreshes", refreshToken = "r$refreshes", expiresAt = now() + 3_600_000)
    }

    override suspend fun signOut(current: AuthSession) { signedOut += 1 }

    fun session(user: String, token: String, expiresAt: Long = now() + 3_600_000) =
        AuthSession(userID = user, email = "a@example.com", provider = "google", accessToken = token, refreshToken = "r0", expiresAt = expiresAt)
}

/** This phone's side of the sync in memory. */
class FakeLocal(var current: SyncPayload = empty()) : SyncLocal {
    override var readable = true
    val recoveries = mutableListOf<Pair<String, Portfolio>>()
    var writes = 0
    override fun payload(): SyncPayload = current
    override fun write(payload: SyncPayload) { writes += 1; current = payload }
    override fun saveRecoveryCopy(records: Portfolio, label: String) { recoveries += label to records }
    var clears = 0
    override fun clear() { clears += 1; current = empty() }

    companion object {
        fun empty() = SyncPayload.make(Portfolio(), emptyList(), emptyMap())
        fun holding(symbol: String) = Holding(symbol = symbol, name = symbol, shares = 1.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)
        fun with(vararg symbols: String) = SyncPayload.make(Portfolio(holdings = symbols.map(::holding)), emptyList(), emptyMap())
    }
}
