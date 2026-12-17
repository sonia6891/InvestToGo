package com.sonia.etftogo.account

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.sync.FirstSyncChoice
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.net.HttpAnswer
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The first sign-in's decision, the merge and the background sync (iPhone CloudSyncTests), against a cloud in memory. */
class CloudSyncTest {
    private var clock = 5_000_000L
    private val auth = FakeAuth { clock }
    private val settings = MemoryKeyValueStore()

    private class Rig(val account: AccountStore, val sync: CloudSync, val local: FakeLocal, val cloud: MemorySyncBackend)

    private fun TestScope.rig(local: FakeLocal = FakeLocal(), cloud: MemorySyncBackend = MemorySyncBackend(now = { clock }), signedIn: Boolean = true): Rig {
        val account = AccountStore(MemorySessionVault(if (signedIn) auth.session("u", "a0") else null), auth, settings, false, backgroundScope) { clock }
        val sync = CloudSync(cloud, account, local, settings, backgroundScope, "Pixel · Android 16") { clock }
        account.forgetSync = sync::forget
        account.deleteCloud = sync::deleteCloud
        return Rig(account, sync, local, cloud)
    }

    private fun symbols(payload: SyncPayload) = payload.records.holdings.map { it.symbol }.toSet()
    private fun cloudSymbols(cloud: MemorySyncBackend) = symbols(SyncPayload.decode(cloud.copy!!.second))

    // MARK: First sign-in

    @Test
    fun onlyThePhoneHasRecordsTheyAreUploadedWithoutAsking() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        assertEquals(FirstSyncStart.Done, r.sync.beginFirstSync())
        assertEquals(setOf("0050"), cloudSymbols(r.cloud))
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
        assertTrue(r.local.recoveries.isEmpty())
    }

    @Test
    fun onlyTheCloudHasRecordsTheyComeDownWithoutAsking() = runTest {
        val r = rig(cloud = MemorySyncBackend(FakeLocal.with("006208")) { clock })
        assertEquals(FirstSyncStart.Done, r.sync.beginFirstSync())
        assertEquals(setOf("006208"), symbols(r.local.current))
        assertEquals(0, r.cloud.saves)
        assertTrue(r.local.recoveries.isEmpty())
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
    }

    @Test
    fun bothHaveRecordsThePersonIsAsked() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")), MemorySyncBackend(FakeLocal.with("006208")) { clock })
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        assertEquals(setOf("0050"), symbols(ask.question.phone))
        assertEquals(setOf("006208"), symbols(ask.question.cloud!!.payload))
        assertEquals(false, ask.question.otherAccount)
        assertEquals(AccountStore.Phase.FIRST_SYNC, r.account.phase.value)
    }

    @Test
    fun mergingKeepsBothSidesAndAPhoneRecoveryCopy() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")), MemorySyncBackend(FakeLocal.with("006208")) { clock })
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        r.sync.finishFirstSync(FirstSyncChoice.MERGE, ask.question.cloud)
        assertEquals(setOf("0050", "006208"), symbols(r.local.current))
        assertEquals(setOf("0050", "006208"), cloudSymbols(r.cloud))
        assertEquals(2, r.cloud.copy!!.first)
        assertEquals(listOf("cloud-sync"), r.local.recoveries.map { it.first })
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
    }

    @Test
    fun replacingSavesTheReplacedSideFirst() = runTest {
        val phone = rig(FakeLocal(FakeLocal.with("0050")), MemorySyncBackend(FakeLocal.with("006208")) { clock })
        val ask = assertIs<FirstSyncStart.Ask>(phone.sync.beginFirstSync())
        phone.sync.finishFirstSync(FirstSyncChoice.KEEP_PHONE, ask.question.cloud)
        assertEquals(setOf("0050"), cloudSymbols(phone.cloud))
        assertEquals(listOf("cloud-copy"), phone.local.recoveries.map { it.first })
        assertEquals(setOf("006208"), phone.local.recoveries.single().second.holdings.map { it.symbol }.toSet())

        val cloud = rig(FakeLocal(FakeLocal.with("0050")), MemorySyncBackend(FakeLocal.with("006208")) { clock })
        val ask2 = assertIs<FirstSyncStart.Ask>(cloud.sync.beginFirstSync())
        cloud.sync.finishFirstSync(FirstSyncChoice.KEEP_CLOUD, ask2.question.cloud)
        assertEquals(setOf("006208"), symbols(cloud.local.current))
        assertEquals(listOf("cloud-sync"), cloud.local.recoveries.map { it.first })
        assertEquals(0, cloud.cloud.saves)
    }

    @Test
    fun anUnreadablePhoneIsNeverSynced() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")).also { it.readable = false })
        assertEquals(FirstSyncStart.Skipped, r.sync.beginFirstSync())
        assertEquals(0, r.cloud.fetches)
    }

    // MARK: After the first sync

    private suspend fun TestScope.ready(r: Rig) {
        r.sync.beginFirstSync()
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
    }

    @Test
    fun aChangeIsSentTwoSecondsLater() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        val saves = r.cloud.saves
        r.local.current = FakeLocal.with("0050", "00878")
        r.sync.changed()
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(saves, r.cloud.saves)
        r.sync.changed() // another change restarts the wait
        advanceTimeBy(2_100)
        runCurrent()
        assertEquals(saves + 1, r.cloud.saves)
        assertEquals(setOf("0050", "00878"), cloudSymbols(r.cloud))
        assertEquals(CloudSync.Status.Synced, r.sync.status.value)
        assertEquals(false, r.sync.pending.value)
        assertNotNull(r.sync.lastSynced.value)
    }

    @Test
    fun anotherPhonesChangeComesDownWhenThisOneHasNone() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        // Another phone uploads version 2.
        r.cloud.save("t", 1, FakeLocal.with("0050", "0056"), "iPhone")
        r.sync.sync(check = true)
        assertEquals(setOf("0050", "0056"), symbols(r.local.current))
    }

    @Test
    fun bothPhonesChangedAreMergedThenUploaded() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        r.cloud.save("t", 1, FakeLocal.with("0050", "0056"), "iPhone")
        r.local.current = FakeLocal.with("0050", "00878")
        r.sync.sync()
        assertEquals(setOf("0050", "0056", "00878"), symbols(r.local.current))
        assertEquals(setOf("0050", "0056", "00878"), cloudSymbols(r.cloud))
        assertEquals(3, r.cloud.copy!!.first)
    }

    private fun SyncPayload.adding(vararg symbols: String) =
        copy(records = records.copy(holdings = records.holdings + symbols.map(FakeLocal::holding)))

    @Test
    fun aChangeSavedDuringADownloadIsKept() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        val mine = r.local.current
        // Another phone uploads version 2; this one saves a holding while that copy is still downloading (slow network).
        r.cloud.save("t", 1, mine.adding("0056"), "iPhone")
        var during: (() -> Unit)? = { r.local.current = mine.adding("00919") }
        val slow = object : SyncBackend by r.cloud {
            override suspend fun fetch(token: String): CloudCopy? {
                val copy = r.cloud.fetch(token)
                during?.invoke()
                during = null
                return copy
            }
        }
        val sync = CloudSync(slow, r.account, r.local, settings, backgroundScope, "x") { clock }
        sync.sync(check = true)
        assertEquals(setOf("0050", "0056", "00919"), symbols(r.local.current), "the change saved during the download stays")
        assertEquals(setOf("0050", "0056", "00919"), cloudSymbols(r.cloud))
        assertEquals(3, r.cloud.copy!!.first)
        assertEquals(false, sync.pending.value)
    }

    @Test
    fun aHoldingSoldOffOnOnePhoneStaysGoneAfterAMerge() = runTest {
        val a = rig(FakeLocal(FakeLocal.with("0050", "00878")))
        ready(a)
        // Phone B, empty, signs in to the same account and takes the cloud's copy.
        val settingsB = MemoryKeyValueStore()
        val accountB = AccountStore(MemorySessionVault(auth.session("u", "b0")), auth, settingsB, false, backgroundScope) { clock }
        val localB = FakeLocal()
        val b = CloudSync(a.cloud, accountB, localB, settingsB, backgroundScope, "Pixel B") { clock }
        assertEquals(FirstSyncStart.Done, b.beginFirstSync())
        assertEquals(setOf("0050", "00878"), symbols(localB.current))

        // Phone A sells all of its 00878: the holding goes and a 賣出 is logged.
        val start = a.local.current
        val sale = Trade(date = Instant.ofEpochMilli(clock), action = TradeAction.SELL, symbol = "00878", name = "00878", shares = 1.0,
            unitCost = 10.0, broker = "", amount = 12.0)
        a.local.current = start.copy(records = start.records.copy(holdings = start.records.holdings.filter { it.symbol != "00878" },
            trades = listOf(sale)))
        a.sync.sync()
        // Phone B, not synced since, saves a holding of its own: the two copies are merged.
        localB.current = localB.current.adding("00919")
        b.sync()
        assertEquals(setOf("0050", "00919"), symbols(localB.current), "the sold holding does not come back next to its 賣出")
        assertEquals(listOf(sale.id), localB.current.records.trades?.map { it.id })
        assertEquals(setOf("0050", "00919"), cloudSymbols(a.cloud))
        // Phone A takes the merge, without the holding coming back there either.
        a.sync.sync(check = true)
        assertEquals(setOf("0050", "00919"), symbols(a.local.current))
    }

    @Test
    fun offlineChangesWaitAndGoWhenTheNetworkIsBack() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        val offline = object : SyncBackend by r.cloud {
            override suspend fun fetch(token: String): CloudCopy? = throw SyncTransportError.Offline
        }
        val waiting = CloudSync(offline, r.account, r.local, settings, backgroundScope, "x") { clock }
        waiting.sync() // a launch's first look sets what "changed" is measured against
        r.local.current = FakeLocal.with("0050", "00878")
        waiting.sync()
        assertEquals(CloudSync.Status.Waiting("沒有網路，資料先存在手機，連上網路後會自動同步。"), waiting.status.value)
        assertTrue(waiting.pending.value)
        assertTrue(CloudSync.retriesOnline(waiting.status.value, waiting.pending.value))
        // The same phone, online again (state kept in the settings).
        val online = CloudSync(r.cloud, r.account, r.local, settings, backgroundScope, "x") { clock }
        assertTrue(online.pending.value)
        online.cameOnline()
        runCurrent()
        assertEquals(setOf("0050", "00878"), cloudSymbols(r.cloud))
    }

    /**
     * A change saved before this launch's first sync (the app closed within the 2-second wait, or made while signed out
     * after the session ran out) is found against the kept fingerprint: merged with another phone's, never downloaded over.
     */
    @Test
    fun aChangeFromBeforeThisLaunchIsStillSentAndNeverDownloadedOver() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        r.local.current = FakeLocal.with("0050", "00878") // saved; the app closed before the 2-second wait ended
        r.cloud.save("t", 1, FakeLocal.with("0050", "0056"), "iPhone") // another phone uploads meanwhile
        val nextLaunch = CloudSync(r.cloud, r.account, r.local, settings, backgroundScope, "x") { clock }
        nextLaunch.sync(check = true)
        assertEquals(setOf("0050", "00878", "0056"), symbols(r.local.current), "this phone's change stays")
        assertEquals(setOf("0050", "00878", "0056"), cloudSymbols(r.cloud))
        assertEquals(false, nextLaunch.pending.value)
    }

    @Test
    fun aCopyDeletedOnAnotherPhoneSignsThisOneOut() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        r.cloud.deleteAccount("t")
        r.sync.sync(check = true)
        assertEquals(AccountStore.Phase.SIGNED_OUT, r.account.phase.value)
        assertEquals(AccountStore.deletedElsewhereNotice, r.account.notice.value)
        assertEquals(setOf("0050"), symbols(r.local.current))
        assertEquals(null, r.cloud.copy)
    }

    @Test
    fun aRefusedTokenIsRefreshedAndTheCallTriedAgain() = runTest {
        var refused = 1
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        val backend = object : SyncBackend by r.cloud {
            override suspend fun fetch(token: String): CloudCopy? {
                if (refused-- > 0) throw SyncTransportError.Unauthorized
                return r.cloud.fetch(token)
            }
        }
        val sync = CloudSync(backend, r.account, r.local, settings, backgroundScope, "x") { clock }
        assertEquals(FirstSyncStart.Done, sync.beginFirstSync())
        assertEquals(1, auth.refreshes)
    }

    @Test
    fun signingOutForgetsWhereThePhoneStood() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        assertNotNull(settings.getString(CloudSync.savedKey))
        r.account.signOut(clear = false)
        assertEquals(null, settings.getString(CloudSync.savedKey))
        assertEquals(CloudSync.Status.Idle, r.sync.status.value)
    }

    /** The same account signing in again after 登出: no question, and another device's newer copy is not overwritten. */
    @Test
    fun signingInAgainTakesTheNewerCloudCopyOverAnUnchangedPhone() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        val held = r.local.current.records.holdings.single()
        r.account.signOut(clear = false)
        // Signed out here; on the iPad the 0050 is half sold and 0056 bought.
        val newer = SyncPayload.make(Portfolio(holdings = listOf(held.copy(shares = 0.5), FakeLocal.holding("0056"))), emptyList(), emptyMap())
        r.cloud.save("t", 1, newer, "iPad")
        val again = rig(r.local, r.cloud)
        assertEquals(FirstSyncStart.Done, again.sync.beginFirstSync())
        assertEquals(AccountStore.Phase.READY, again.account.phase.value)
        assertEquals(setOf("0050", "0056"), symbols(r.local.current))
        assertEquals(0.5, r.local.current.records.holdings.single { it.symbol == "0050" }.shares, "the iPad's change, not the stale phone's")
        assertEquals(0.5, SyncPayload.decode(r.cloud.copy!!.second).records.holdings.single { it.symbol == "0050" }.shares)
        assertEquals(null, settings.getString(CloudSync.partedKey))
    }

    @Test
    fun signingInAgainPutsTogetherWhatChangedOnBothSidesKeepingDeletions() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050", "006208")))
        ready(r)
        val (a, b) = r.local.current.records.holdings
        r.account.signOut(clear = false)
        // While signed out: 006208 deleted and 00878 added here; 0056 added on another phone.
        r.local.current = SyncPayload.make(Portfolio(holdings = listOf(a, FakeLocal.holding("00878"))), emptyList(), emptyMap())
        r.cloud.save("t", 1, SyncPayload.make(Portfolio(holdings = listOf(a, b, FakeLocal.holding("0056"))), emptyList(), emptyMap()), "iPhone")
        val again = rig(r.local, r.cloud)
        assertEquals(FirstSyncStart.Done, again.sync.beginFirstSync())
        assertEquals(listOf("0050", "0056", "00878"), r.local.current.records.holdings.map { it.symbol }.sorted())
        assertEquals(setOf("0050", "0056", "00878"), cloudSymbols(r.cloud))
        assertEquals(false, again.sync.pending.value)
    }

    @Test
    fun anotherAccountAfterSigningOutIsStillAsked() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        r.account.signOut(clear = false)
        // user-1 (FakeAuth) is not the account that signed out ("u"): its own cloud copy is not mixed in unasked.
        val other = rig(r.local, MemorySyncBackend(FakeLocal.with("006208")) { clock }, signedIn = false)
        other.account.signInWithGoogle { "token" }
        assertTrue(assertIs<FirstSyncStart.Ask>(other.sync.beginFirstSync()).question.otherAccount)
        // 取消，換一個帳號登入: the first account still carries on unasked.
        other.account.signOut(clear = false)
        val again = rig(r.local, r.cloud)
        assertEquals(FirstSyncStart.Done, again.sync.beginFirstSync())
        assertEquals(setOf("0050"), symbols(r.local.current))
    }

    // MARK: Another account's records on this phone

    /** Account "u" signs out keeping its records; "user-1" (FakeAuth) signs in to a cloud of its own. */
    private suspend fun TestScope.anotherAccount(cloud: MemorySyncBackend = MemorySyncBackend(now = { clock })): Rig {
        val first = rig(FakeLocal(FakeLocal.with("0050")))
        ready(first)
        first.account.signOut(clear = false)
        val other = rig(first.local, cloud, signedIn = false)
        other.account.signInWithGoogle { "token" }
        assertEquals(AccountStore.Phase.FIRST_SYNC, other.account.phase.value)
        return other
    }

    @Test
    fun anotherAccountsRecordsAreNeverUploadedUnasked() = runTest {
        val r = anotherAccount()
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        assertTrue(ask.question.otherAccount)
        assertEquals(null, ask.question.cloud)
        assertEquals(setOf("0050"), symbols(ask.question.phone))
        assertEquals(0, r.cloud.saves, "nothing goes up before the answer")
        assertEquals(AccountStore.Phase.FIRST_SYNC, r.account.phase.value)
    }

    @Test
    fun takingThemInUploadsThem() = runTest {
        val r = anotherAccount()
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        r.sync.finishFirstSync(FirstSyncChoice.KEEP_PHONE, ask.question.cloud)
        assertEquals(setOf("0050"), cloudSymbols(r.cloud))
        assertEquals(setOf("0050"), symbols(r.local.current))
        assertTrue(r.local.recoveries.isEmpty())
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
    }

    @Test
    fun startingEmptyKeepsARecoveryCopyAndUploadsNothingOfTheirs() = runTest {
        val r = anotherAccount()
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        r.sync.finishFirstSync(FirstSyncChoice.FRESH, ask.question.cloud)
        assertEquals(listOf("cloud-sync"), r.local.recoveries.map { it.first })
        assertEquals(setOf("0050"), r.local.recoveries.single().second.holdings.map { it.symbol }.toSet())
        assertEquals(1, r.local.clears)
        assertEquals(false, r.local.current.hasContent)
        assertEquals(1, r.cloud.copy!!.first)
        assertEquals(false, SyncPayload.decode(r.cloud.copy!!.second).hasContent, "this account's cloud starts empty")
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
        // Synced from here on as usual.
        r.local.current = FakeLocal.with("00878")
        r.sync.sync()
        assertEquals(setOf("00878"), cloudSymbols(r.cloud))
    }

    @Test
    fun withACloudCopyOfItsOwnStartingEmptyTakesThatCopy() = runTest {
        val r = anotherAccount(MemorySyncBackend(FakeLocal.with("006208")) { clock })
        val ask = assertIs<FirstSyncStart.Ask>(r.sync.beginFirstSync())
        assertTrue(ask.question.otherAccount)
        assertEquals(setOf("006208"), symbols(ask.question.cloud!!.payload))
        r.sync.finishFirstSync(FirstSyncChoice.FRESH, ask.question.cloud)
        assertEquals(setOf("006208"), symbols(r.local.current))
        assertEquals(listOf("cloud-sync"), r.local.recoveries.map { it.first })
        assertEquals(0, r.cloud.saves, "the cloud's copy is taken as it is")
        assertEquals(AccountStore.Phase.READY, r.account.phase.value)
    }

    /** The same records on both sides would be merged without asking, but not when they are another account's. */
    @Test
    fun evenTheSameRecordsAreAsked() = runTest {
        val first = rig(FakeLocal(FakeLocal.with("0050")))
        ready(first)
        first.account.signOut(clear = false)
        val other = rig(first.local, MemorySyncBackend(first.local.current) { clock }, signedIn = false)
        other.account.signInWithGoogle { "token" }
        assertTrue(assertIs<FirstSyncStart.Ask>(other.sync.beginFirstSync()).question.otherAccount)
    }

    @Test
    fun aSignInThatRanOutLeavesItsRecordsToItsOwnAccount() = runTest {
        val first = rig(FakeLocal(FakeLocal.with("0050")))
        ready(first)
        // The sign-in ran out (refresh refused): the records and where the phone stood stay; then another account signs in.
        val other = rig(first.local, MemorySyncBackend(now = { clock }), signedIn = false)
        other.account.signInWithGoogle { "token" }
        assertEquals(AccountStore.Phase.FIRST_SYNC, other.account.phase.value)
        assertTrue(assertIs<FirstSyncStart.Ask>(other.sync.beginFirstSync()).question.otherAccount)
    }

    @Test
    fun aNewcomerIsStillNotAsked() = runTest {
        // Never synced with any account here: the records go up as before.
        val newcomer = rig(FakeLocal(FakeLocal.with("0050")), signedIn = false)
        newcomer.account.signInWithGoogle { "token" }
        assertEquals(FirstSyncStart.Done, newcomer.sync.beginFirstSync())
        assertEquals(setOf("0050"), cloudSymbols(newcomer.cloud))
    }

    @Test
    fun aPhoneClearedAtSignOutHasNothingOfThatAccountsLeft() = runTest {
        val first = rig(FakeLocal(FakeLocal.with("0056")))
        first.account.clearPhone = { first.local.clear() }
        ready(first)
        first.account.signOut(clear = true)
        assertEquals(null, settings.getString(CloudSync.partedKey))
        // Records made afterwards, signed out, are nobody's: the next account takes them as before.
        first.local.current = FakeLocal.with("00878")
        val other = rig(first.local, signedIn = false)
        other.account.signInWithGoogle { "token" }
        assertEquals(FirstSyncStart.Done, other.sync.beginFirstSync())
        assertEquals(setOf("00878"), cloudSymbols(other.cloud))
    }

    /**
     * A keeps its records at 登出; B starts empty, adds its own and keeps them at 登出; A comes back: asked about B's,
     * and starting empty brings back A's cloud copy without anything of B's.
     */
    @Test
    fun twoAccountsTakingTurnsNeverMix() = runTest {
        val cloudA = MemorySyncBackend(now = { clock })
        val a = rig(FakeLocal(FakeLocal.with("0050")), cloudA)
        ready(a)
        a.account.signOut(clear = false)

        val cloudB = MemorySyncBackend(now = { clock })
        val b = rig(a.local, cloudB, signedIn = false)
        b.account.signInWithGoogle { "token" }
        val askB = assertIs<FirstSyncStart.Ask>(b.sync.beginFirstSync())
        b.sync.finishFirstSync(FirstSyncChoice.FRESH, askB.question.cloud)
        assertEquals(false, a.local.current.hasContent)
        a.local.current = FakeLocal.with("00878")
        b.sync.sync()
        assertEquals(setOf("00878"), cloudSymbols(cloudB))
        b.account.signOut(clear = false)

        val again = rig(a.local, cloudA)
        val askA = assertIs<FirstSyncStart.Ask>(again.sync.beginFirstSync())
        assertTrue(askA.question.otherAccount)
        assertEquals(setOf("0050"), symbols(askA.question.cloud!!.payload))
        again.sync.finishFirstSync(FirstSyncChoice.FRESH, askA.question.cloud)
        assertEquals(setOf("0050"), symbols(a.local.current))
        assertEquals(setOf("0050"), cloudSymbols(cloudA))
        assertEquals(setOf("00878"), cloudSymbols(cloudB))
        assertEquals(setOf("0050"), a.local.recoveries.first().second.holdings.map { it.symbol }.toSet())
        assertEquals(setOf("00878"), a.local.recoveries.last().second.holdings.map { it.symbol }.toSet())
        assertEquals(AccountStore.Phase.READY, again.account.phase.value)
    }

    @Test
    fun deletingTheAccountEmptiesTheCloud() = runTest {
        val r = rig(FakeLocal(FakeLocal.with("0050")))
        ready(r)
        r.account.deleteAccount(clear = false)
        assertEquals(null, r.cloud.copy)
        assertEquals(AccountStore.Phase.SIGNED_OUT, r.account.phase.value)
    }

    // MARK: The REST calls (the iPhone's functions and bodies)

    @Test
    fun supabaseCallsAreTheIPhones() = runTest {
        val http = FakeTransport { request ->
            when {
                request.url.endsWith("etftogo_sync_get") -> FakeTransport.json(200,
                    """[{"version":4,"schema":1,"payload":${String(FakeLocal.with("0050").encoded())},"updated_at":"2026-12-12T03:04:05.123456+00:00"}]""")
                request.url.endsWith("etftogo_sync_put") -> FakeTransport.json(200, """[{"saved":true,"version":5}]""")
                else -> HttpAnswer(200, "{\"ok\":true}".toByteArray())
            }
        }
        val backend = SupabaseSyncBackend(http)
        val copy = assertNotNull(backend.fetch("tok"))
        assertEquals(4, copy.version)
        assertEquals(setOf("0050"), symbols(copy.payload))
        assertEquals(1_797_044_645_123L, copy.updatedAt)
        assertEquals(true to 5, backend.save("tok", 4, FakeLocal.with("0050"), "Pixel"))
        backend.deleteAccount("tok")
        val (get, put, delete) = http.sent
        assertEquals("https://bpovoxjdqdwhhlfwgpep.supabase.co/rest/v1/rpc/etftogo_sync_get", get.url)
        assertEquals("Bearer tok", get.headers["Authorization"])
        val body = Json.parseToJsonElement(put.body).jsonObject
        assertEquals(setOf("base_version", "new_payload", "new_schema", "device_name"), body.keys)
        assertEquals("4", body["base_version"]!!.jsonPrimitive.content)
        assertEquals("https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-delete-account", delete.url)
        assertEquals("{}", delete.body)

        val unauthorized = SupabaseSyncBackend(FakeTransport { FakeTransport.json(401, "{}") })
        kotlin.test.assertFailsWith<SyncTransportError.Unauthorized> { unauthorized.fetch("tok") }
        val none = SupabaseSyncBackend(FakeTransport { FakeTransport.json(200, "[]") })
        assertEquals(null, none.fetch("tok"))
    }
}
