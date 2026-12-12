package com.sonia.etftogo.account

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Supabase Auth calls (the iPhone's endpoint and body) and the encrypted session file. */
class AuthTest {
    private val tokenAnswer = """{"access_token":"acc","refresh_token":"ref","expires_in":3600,"token_type":"bearer",
        "user":{"id":"u-1","email":"a@example.com","app_metadata":{"provider":"google","providers":["google","apple"]}}}"""

    @Test
    fun googleSignInExchangesTheIdTokenWithTheRawNonceAsTheIPhoneDoes() = runTest {
        val http = FakeTransport { FakeTransport.json(200, tokenAnswer) }
        val session = SupabaseAuthApi(http) { 1_000L }.signInWithGoogle("id-token", "raw-nonce")
        val sent = http.sent.single()
        assertEquals("https://bpovoxjdqdwhhlfwgpep.supabase.co/auth/v1/token?grant_type=id_token", sent.url)
        assertEquals(CloudConfig.anonKey, sent.headers["apikey"])
        val body = Json.parseToJsonElement(sent.body).jsonObject
        assertEquals("google", body["provider"]!!.jsonPrimitive.content)
        assertEquals("id-token", body["id_token"]!!.jsonPrimitive.content)
        assertEquals("raw-nonce", body["nonce"]!!.jsonPrimitive.content)
        assertEquals("u-1", session.userID)
        assertEquals("google", session.provider)
        assertEquals(listOf("google", "apple"), session.providers)
        assertEquals(1_000L + 3_600_000L, session.expiresAt)
    }

    @Test
    fun theAnonKeyIsTheIPhonesOwn() {
        val swift = File("../../App/Telemetry/UsageStats.swift").readText()
        assertTrue(CloudConfig.anonKey.isNotEmpty() && swift.contains("static let anonKey = \"${CloudConfig.anonKey}\""))
    }

    @Test
    fun refusalsOfflineAndServerErrorsAreTold() = runTest {
        val refused = FakeTransport { FakeTransport.json(400, """{"error":"invalid_grant","error_description":"Bad ID token"}""") }
        val error = assertFailsWith<AuthError.Refused> { SupabaseAuthApi(refused).signInWithGoogle("t", "n") }
        assertEquals("登入沒有成功：Bad ID token", error.message)
        assertFailsWith<AuthError.Offline> { SupabaseAuthApi(FakeTransport.offline()).signInWithGoogle("t", "n") }
        assertFailsWith<AuthError.Offline> { SupabaseAuthApi(FakeTransport { FakeTransport.json(503, "") }).signInWithGoogle("t", "n") }
    }

    @Test
    fun aRefusedRefreshTokenMeansExpiredAndKeepsTheEmail() = runTest {
        val current = AuthSession("u-1", "kept@example.com", "google", "a", "r", 0, null)
        assertFailsWith<AuthError.Expired> {
            SupabaseAuthApi(FakeTransport { FakeTransport.json(400, """{"error":"invalid_grant"}""") }).refresh(current)
        }
        val http = FakeTransport { FakeTransport.json(200, """{"access_token":"a2","refresh_token":"r2","user":{"id":"u-1"}}""") }
        val next = SupabaseAuthApi(http).refresh(current)
        assertEquals("kept@example.com", next.email)
        assertEquals("a2", next.accessToken)
        assertTrue(http.sent.single().url.endsWith("grant_type=refresh_token"))
        assertTrue(http.sent.single().body.contains("\"refresh_token\":\"r\""))
    }

    @Test
    fun theNonceGoesToGoogleHashedAsSupabaseComparesIt() {
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", AuthCrypto.sha256Hex("hello"))
        val raw = AuthCrypto.randomString(32)
        assertEquals(32, raw.length)
        assertTrue(raw != AuthCrypto.randomString(32))
    }

    private fun vault(dir: File, key: javax.crypto.SecretKey) = FileSessionVault(File(dir, "account/session.bin"), AesGcmCipher { key })

    @Test
    fun theSessionFileIsSealedAndReadBack() {
        val dir = Files.createTempDirectory("vault").toFile()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val session = AuthSession("u-1", "a@example.com", "google", "secret-access", "secret-refresh", 123L, listOf("google"))
        vault(dir, key).save(session)
        val bytes = File(dir, "account/session.bin").readBytes()
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("secret-access"))
        assertEquals(session, vault(dir, key).read())
        vault(dir, key).remove()
        assertNull(vault(dir, key).read())
    }

    @Test
    fun aSessionThatCannotBeOpenedReadsAsSignedOutAndIsRemoved() {
        val dir = Files.createTempDirectory("vault").toFile()
        val gen = KeyGenerator.getInstance("AES").apply { init(256) }
        vault(dir, gen.generateKey()).save(AuthSession("u", null, "google", "a", "r", 0))
        // Another key (the Keystore key is gone after a restore): signed out, the file dropped.
        assertNull(vault(dir, gen.generateKey()).read())
        assertFalse(File(dir, "account/session.bin").exists())
    }

    @Test
    fun theSessionNeverPrintsItsTokens() {
        assertFalse(AuthSession("u", null, "google", "secret-a", "secret-r", 0).toString().contains("secret"))
    }
}
