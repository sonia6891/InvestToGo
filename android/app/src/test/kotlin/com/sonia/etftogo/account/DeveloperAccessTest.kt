package com.sonia.etftogo.account

import com.sonia.etftogo.core.support.MemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 開發者帳號 (iPhone DeveloperAccessTests): the server's answer, kept per account, and the switch. */
class DeveloperAccessTest {
    private val settings = MemoryKeyValueStore()
    private val auth = FakeAuth()

    private fun account(user: String?) = AccountStore(MemorySessionVault(user?.let { auth.session(it, "tok") }), auth, settings, false,
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) { 0L }

    @Test
    fun theServerSaysYesAndTheAnswerIsKeptForThatAccount() = runTest {
        var asked = ""
        val access = DeveloperAccess(settings, { token -> asked = token; true }, enabled = true)
        access.refresh(account("owner"))
        assertEquals("tok", asked)
        assertTrue(access.listed.value)
        assertTrue(access.developer.value)
        assertEquals("owner", settings.getString(DeveloperAccess.listedKey))
        // The next launch, before the server answers (or offline): the same at once.
        val offline = DeveloperAccess(settings, { throw IOException() }, enabled = true)
        offline.load("owner")
        assertTrue(offline.developer.value)
        offline.load("someone-else")
        assertFalse(offline.developer.value)
    }

    @Test
    fun noDropsTheKeptAnswerAndTheSwitchTurnsItOff() = runTest {
        settings.putString(DeveloperAccess.listedKey, "owner")
        val access = DeveloperAccess(settings, { false }, enabled = true)
        access.refresh(account("owner"))
        assertFalse(access.developer.value)
        assertNull(settings.getString(DeveloperAccess.listedKey))

        val listed = DeveloperAccess(settings, { true }, enabled = true)
        listed.refresh(account("owner"))
        listed.setOn(false)
        assertTrue(listed.listed.value)
        assertFalse(listed.developer.value)
        assertFalse(DeveloperAccess(settings, { true }, enabled = true).on.value)
        listed.setOn(true)
        assertTrue(listed.developer.value)
    }

    @Test
    fun neverInUiTestsOrSignedOut() = runTest {
        settings.putString(DeveloperAccess.listedKey, "owner")
        val testing = DeveloperAccess(settings, { error("not asked") }, enabled = false)
        testing.refresh(account("owner"))
        assertFalse(testing.developer.value)
        val signedOut = DeveloperAccess(settings, { error("not asked") }, enabled = true)
        signedOut.refresh(account(null))
        assertFalse(signedOut.developer.value)
    }

    @Test
    fun postgrestAnswersABareBoolean() {
        assertTrue(DeveloperAccess.answer("true".toByteArray()))
        assertFalse(DeveloperAccess.answer("false".toByteArray()))
        assertFailsWith<IOException> { DeveloperAccess.answer("{}".toByteArray()) }
    }
}
