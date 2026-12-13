package com.sonia.etftogo.account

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
        assertEquals(setOf("006208"), symbols(ask.question.cloud.payload))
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
