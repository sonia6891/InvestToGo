package com.sonia.etftogo.account

import com.sonia.etftogo.account.AccountStore.Phase
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.ui.shell.LaunchFlow
import com.sonia.etftogo.ui.shell.LaunchStage
import com.sonia.etftogo.ui.shell.FirstLaunchPage
import com.sonia.etftogo.ui.account.retriesSignIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gate's state machine and the access token (iPhone AccountStoreTests). */
class AccountStoreTest {
    private var clock = 1_000_000L
    private val auth = FakeAuth { clock }
    private val settings = MemoryKeyValueStore()

    private fun TestScope.store(session: AuthSession? = null, simulated: Boolean = false, vault: SessionVault = MemorySessionVault(session)) =
        AccountStore(vault, auth, settings, simulated, backgroundScope as CoroutineScope) { clock }

    @Test
    fun thePhaseFollowsTheSessionAndTheFirstSync() = runTest {
        assertEquals(Phase.SIGNED_OUT, AccountStore.phase(null, null))
        assertEquals(Phase.FIRST_SYNC, AccountStore.phase(auth.session("u", "a"), null))
        assertEquals(Phase.FIRST_SYNC, AccountStore.phase(auth.session("u", "a"), "someone-else"))
        assertEquals(Phase.READY, AccountStore.phase(auth.session("u", "a"), "u"))

        val account = store()
        assertEquals(Phase.SIGNED_OUT, account.phase.value)
        account.signInWithGoogle { "google-id-token" }
        assertEquals(Phase.FIRST_SYNC, account.phase.value)
        account.firstSyncDone()
        assertEquals(Phase.READY, account.phase.value)
        assertEquals("user-1", settings.getString(AccountStore.syncedUserKey))
        // The next launch with the same account opens at once.
        assertEquals(Phase.READY, store(account.session.value).phase.value)
    }

    @Test
    fun googleGetsTheHashedNonceAndSupabaseTheRawOne() = runTest {
        var hashed = ""
        store().signInWithGoogle { hashed = it; "id" }
        val (token, raw) = auth.signIns.single()
        assertEquals("id", token)
        assertEquals(AuthCrypto.sha256Hex(raw), hashed)
    }

    @Test
    fun theSignInIsKeptInTheVault() = runTest {
        val vault = MemorySessionVault()
        store(vault = vault).signInWithGoogle { "id" }
        assertEquals("user-1", vault.session?.userID)
    }

    @Test
    fun aFreshTokenIsUsedAsItIsAndAnExpiringOneIsRefreshedOnce() = runTest {
        val vault = MemorySessionVault(auth.session("u", "a0"))
        val account = store(vault = vault)
        assertEquals("a0", account.accessToken())
        assertEquals(0, auth.refreshes)
        // A minute before it runs out it is refreshed; two callers at once share the one refresh.
        clock += 3_600_000 - 30_000
        auth.refreshDelay = 100
        val tokens = listOf(async { account.accessToken() }, async { account.accessToken() }).awaitAll()
        assertEquals(listOf("a1", "a1"), tokens)
        assertEquals(1, auth.refreshes)
        assertEquals("a1", vault.session?.accessToken)
        // Forced (the server refused the token): refreshed again.
        assertEquals("a2", account.accessToken(refresh = true))
    }

    @Test
    fun aRefusedRefreshSignsOutKeepingTheRecords() = runTest {
        var cleared = false
        val account = store(auth.session("u", "a0", expiresAt = clock))
        account.clearPhone = { cleared = true }
        auth.refuseRefresh = true
        assertFailsWith<AuthError.Expired> { account.accessToken() }
        assertEquals(Phase.SIGNED_OUT, account.phase.value)
        assertEquals("登入已過期，請重新登入；手機上的資料都還在。", account.notice.value)
        assertFalse(cleared)
        assertFailsWith<AuthError.Expired> { account.accessToken() }
    }

    @Test
    fun signingOutForgetsTheSyncAndClearsOnlyWhenAsked() = runTest {
        settings.putString(AccountStore.syncedUserKey, "u")
        var forgot = 0
        var cleared = 0
        val account = store(auth.session("u", "a0"))
        account.forgetSync = { forgot += 1 }
        account.clearPhone = { cleared += 1 }
        assertEquals(Phase.READY, account.phase.value)
        account.signOut(clear = false)
        assertEquals(Phase.SIGNED_OUT, account.phase.value)
        assertNull(account.session.value)
        assertNull(settings.getString(AccountStore.syncedUserKey))
        assertEquals(1, forgot)
        assertEquals(0, cleared)
        testScheduler.runCurrent()
        assertEquals(1, auth.signedOut)

        val again = store(auth.session("u", "a0"))
        again.clearPhone = { cleared += 1 }
        again.signOut(clear = true)
        assertEquals(1, cleared)
    }

    @Test
    fun signingInAgainAfterSigningOutDoesNotAskAgain() = runTest {
        // Owner 2026-12-17: 「每一次登出都這樣子問」. The account that signed out keeping its records is remembered.
        settings.putString(AccountStore.syncedUserKey, "user-1")
        val account = store(auth.session("user-1", "a0"))
        account.signOut(clear = false)
        assertEquals("user-1", settings.getString(AccountStore.returningUserKey))
        account.signInWithGoogle { "id" }
        assertEquals(Phase.FIRST_SYNC, account.phase.value)
        assertTrue(account.isReturning, "the same account: merged without asking")
        account.firstSyncDone()
        assertNull(settings.getString(AccountStore.returningUserKey))

        // Leaving the question of an account that never synced here keeps the one remembered; clearing forgets it.
        settings.putString(AccountStore.returningUserKey, "user-1")
        val other = store(auth.session("someone-else", "a0"))
        assertEquals(Phase.FIRST_SYNC, other.phase.value)
        assertFalse(other.isReturning)
        other.signOut(clear = false)
        assertEquals("user-1", settings.getString(AccountStore.returningUserKey))
        settings.putString(AccountStore.syncedUserKey, "user-1")
        val clearing = store(auth.session("user-1", "a0"))
        clearing.clearPhone = {}
        clearing.signOut(clear = true)
        assertNull(settings.getString(AccountStore.returningUserKey))
    }

    @Test
    fun deletingTheAccountDeletesTheCloudThenSignsOut() = runTest {
        val steps = mutableListOf<String>()
        val account = store(auth.session("u", "a0"))
        account.deleteCloud = { steps += "cloud" }
        account.clearPhone = { steps += "clear" }
        account.forgetSync = { steps += "forget" }
        account.deleteAccount(clear = true)
        assertEquals(listOf("cloud", "clear", "forget"), steps)
        assertEquals(Phase.SIGNED_OUT, account.phase.value)

        // The cloud could not be deleted: still signed in, nothing cleared.
        val failing = store(auth.session("u", "a0"))
        failing.deleteCloud = { throw SyncTransportError.Offline }
        assertFailsWith<SyncTransportError.Offline> { failing.deleteAccount(clear = true) }
        assertEquals("u", failing.session.value?.userID)
    }

    @Test
    fun deletedOnAnotherPhoneSignsOutWithTheNotice() = runTest {
        settings.putString(AccountStore.syncedUserKey, "u")
        val account = store(auth.session("u", "a0"))
        account.deletedElsewhere()
        assertEquals(Phase.SIGNED_OUT, account.phase.value)
        assertEquals(AccountStore.deletedElsewhereNotice, account.notice.value)
        assertNull(settings.getString(AccountStore.syncedUserKey))
    }

    @Test
    fun uiTestsStartSignedInAndReadyUnlessSignedOut() = runTest {
        val ready = store(AccountStore.testSession, simulated = true)
        assertEquals(Phase.READY, ready.phase.value)
        assertEquals("test", ready.accessToken(refresh = true))
        assertEquals(0, auth.refreshes)
        val signedOut = store(null, simulated = true)
        assertEquals(Phase.SIGNED_OUT, signedOut.phase.value)
        signedOut.signInWithGoogle { error("Google is never asked in UI tests") }
        assertEquals(Phase.FIRST_SYNC, signedOut.phase.value)
        assertTrue(auth.signIns.isEmpty())
    }

    @Test
    fun theGateStandsAfterTheOpeningAndBeforeOnboarding() {
        // First launch: the opening, then the sign-in gate, then the onboarding pages.
        assertEquals(LaunchStage.FIRST_LAUNCH, LaunchFlow.stage(firstLaunch = true, openingDone = false, paywalled = false, accountReady = false))
        assertEquals(FirstLaunchPage.SPLASH, LaunchFlow.firstLaunchPage(pastSplash = false, accountReady = false))
        assertEquals(FirstLaunchPage.ACCOUNT, LaunchFlow.firstLaunchPage(pastSplash = true, accountReady = false))
        assertEquals(FirstLaunchPage.ONBOARDING, LaunchFlow.firstLaunchPage(pastSplash = true, accountReady = true))
        // Later launches: the opening, then the gate in place of the lobby (and of the paywall).
        assertEquals(LaunchStage.OPENING, LaunchFlow.stage(firstLaunch = false, openingDone = false, paywalled = false, accountReady = false))
        assertEquals(LaunchStage.ACCOUNT, LaunchFlow.stage(firstLaunch = false, openingDone = true, paywalled = true, accountReady = false))
        assertEquals(LaunchStage.PAYWALL, LaunchFlow.stage(firstLaunch = false, openingDone = true, paywalled = true, accountReady = true))
        assertEquals(LaunchStage.APP, LaunchFlow.stage(firstLaunch = false, openingDone = true, paywalled = false, accountReady = true))
    }

    @Test
    fun onlyAFailureForWantOfTheNetworkOffersRetry() {
        assertTrue(retriesSignIn(AuthError.Offline))
        assertFalse(retriesSignIn(AuthError.Cancelled))
        assertFalse(retriesSignIn(AuthError.Refused("x")))
    }
}
