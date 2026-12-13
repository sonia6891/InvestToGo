package com.sonia.etftogo.account

import com.sonia.etftogo.net.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/** Supabase Auth, as the account needs it (iPhone `AuthAPI`). Behind an interface so the tests need no network. */
interface AuthApi {
    /** Signs in with the ID token Google gave this phone and the raw nonce whose SHA-256 the Google request carried. */
    suspend fun signInWithGoogle(idToken: String, nonce: String): AuthSession
    /** A new access token and a new refresh token (Supabase rotates them). A refused refresh token is [AuthError.Expired]. */
    suspend fun refresh(current: AuthSession): AuthSession
    /** Ends the session on the server too. Best effort: never throws. */
    suspend fun signOut(current: AuthSession)
}

class SupabaseAuthApi(private val http: HttpTransport, private val now: () -> Long = System::currentTimeMillis) : AuthApi {
    override suspend fun signInWithGoogle(idToken: String, nonce: String): AuthSession =
        token("id_token", mapOf("provider" to "google", "id_token" to idToken, "nonce" to nonce), "google")

    override suspend fun refresh(current: AuthSession): AuthSession = try {
        val next = token("refresh_token", mapOf("refresh_token" to current.refreshToken), current.provider)
        next.copy(email = next.email ?: current.email, providers = next.providers ?: current.providers)
    } catch (_: AuthError.Refused) {
        throw AuthError.Expired
    }

    override suspend fun signOut(current: AuthSession) {
        try {
            http.send("POST", "${CloudConfig.base}/auth/v1/logout",
                mapOf("apikey" to CloudConfig.anonKey, "Authorization" to "Bearer ${current.accessToken}"), ByteArray(0))
        } catch (_: Exception) {
        }
    }

    private suspend fun token(grant: String, body: Map<String, String>, provider: String): AuthSession {
        val json = JsonObject(body.mapValues { JsonPrimitive(it.value) }).toString().toByteArray()
        val answer = try {
            http.send("POST", "${CloudConfig.base}/auth/v1/token?grant_type=$grant",
                mapOf("Content-Type" to "application/json", "apikey" to CloudConfig.anonKey), json)
        } catch (_: IOException) {
            throw AuthError.Offline
        }
        if (!answer.ok) {
            if (answer.status >= 500 || answer.status == 0) throw AuthError.Offline
            throw AuthError.Refused(said(answer.body) ?: "錯誤 ${answer.status}")
        }
        return parseSession(answer.body, provider, now()) ?: throw AuthError.Refused("伺服器回應無法讀取")
    }

    companion object {
        private val lenient = Json { ignoreUnknownKeys = true }

        /** What a refusal said: `error_description`, `msg`, `message` or `error`, as the iPhone reads it. */
        fun said(body: ByteArray): String? {
            val obj = runCatching { lenient.parseToJsonElement(String(body)) as? JsonObject }.getOrNull() ?: return null
            return listOf("error_description", "msg", "message", "error").firstNotNullOfOrNull { key ->
                (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            }
        }

        /** Supabase's token answer as a session; null when it cannot be read. */
        fun parseSession(body: ByteArray, provider: String, now: Long): AuthSession? = runCatching {
            val obj = lenient.parseToJsonElement(String(body)).jsonObject
            val user = obj.getValue("user").jsonObject
            val providers = ((user["app_metadata"] as? JsonObject)?.get("providers") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val expiresIn = (obj["expires_in"] as? JsonPrimitive)?.doubleOrNull ?: 3600.0
            AuthSession(
                userID = user.getValue("id").jsonPrimitive.content,
                email = (user["email"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() },
                provider = provider,
                accessToken = obj.getValue("access_token").jsonPrimitive.content,
                refreshToken = obj.getValue("refresh_token").jsonPrimitive.content,
                expiresAt = now + (expiresIn * 1000).toLong(),
                providers = providers,
            )
        }.getOrNull()
    }
}
