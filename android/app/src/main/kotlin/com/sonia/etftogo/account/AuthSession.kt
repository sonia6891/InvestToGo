package com.sonia.etftogo.account

import com.sonia.etftogo.BuildConfig
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom

// 帳號登入 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §2, §3; iPhone App/Account/AuthClient.swift):
// Supabase Auth over plain HTTPS, no Supabase SDK. Android signs in with Google only: Credential Manager's Sign in with
// Google gives an ID token, and Supabase exchanges it (`grant_type=id_token`, the raw nonce) exactly as the iPhone does
// with the ID token its own Google page gives. Both phones end up with the same Supabase account for one Google account,
// so they share one cloud copy.

/** iPhone `CloudConfig`. */
object CloudConfig {
    const val base = "https://bpovoxjdqdwhhlfwgpep.supabase.co"

    /** The project's public key, read at build time from the iPhone's copy (app/build.gradle.kts). */
    val anonKey: String get() = BuildConfig.SUPABASE_ANON_KEY

    /**
     * The **Web** OAuth client the Google ID token is issued for (Credential Manager's `serverClientId`; the token's
     * `aud`). It must be a Web application client in the Google Cloud project `sonia-be15a` (the one whose consent screen
     * is 存股獸 and that holds the iPhone's client), and its id must be in Supabase's Google provider Client IDs, as the
     * iPhone's iOS client id is. Created 2026-12-12 with the Android clients for `com.sonia.etftogo.debug` (debug key)
     * and `com.sonia.etftogo` (Play's app-signing keys; the upload key is not registered, so a side-loaded release build
     * cannot sign in: install it from a Play testing track). A client id is public (it is in every ID token's `aud`).
     */
    const val googleWebClientId = "531486708440-r4nhfh8vi1jik2r23vruabqtrj7gaop2.apps.googleusercontent.com"
}

/** A signed-in account on this phone (iPhone `AuthSession`). Times are epoch milliseconds. */
@Serializable
data class AuthSession(
    val userID: String,
    val email: String? = null,
    /** The way this phone signed in: always "google" on Android. */
    val provider: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    /** Every way the account can sign in (`app_metadata.providers`), when the server said. */
    val providers: List<String>? = null,
) {
    /** The access token is used a minute before it runs out at the latest. */
    fun expiring(now: Long): Boolean = expiresAt - now < 60_000

    /** 「Apple」 or 「Google」, for the account page. */
    val providerName: String get() = if (provider == "google") "Google" else "Apple"

    /** Hide the tokens from logs and crash reports. */
    override fun toString(): String = "AuthSession(userID=$userID, provider=$provider, expiresAt=$expiresAt)"
}

/** iPhone `AuthError`, with the same words. */
sealed class AuthError(message: String?) : Exception(message) {
    /** No network, or the server did not answer. */
    data object Offline : AuthError("需要網路才能登入，請連上網路後重試。")
    /** The person closed the sign-in sheet: nothing is said. */
    data object Cancelled : AuthError(null)
    /** The refresh token was refused (revoked, signed out elsewhere, too old): sign in again. */
    data object Expired : AuthError("登入已過期，請重新登入；手機上的資料都還在。")
    /** Anything else the server refused, with what it said. */
    data class Refused(val text: String) : AuthError("登入沒有成功：$text")
}

/** iPhone `AuthCrypto`: the raw nonce and its SHA-256. */
object AuthCrypto {
    private const val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private val random = SecureRandom()

    fun randomString(length: Int = 32): String {
        val bytes = ByteArray(length).also(random::nextBytes)
        return String(CharArray(length) { alphabet[(bytes[it].toInt() and 0xff) % alphabet.length] })
    }

    /** SHA-256 as lowercase hex: what Supabase compares the ID token's nonce with. */
    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
