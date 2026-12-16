package com.sonia.etftogo.billing

import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenInfo
import com.sonia.etftogo.core.models.MemberOpenRecord
import com.sonia.etftogo.core.models.MemoryMemberOpenVault
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 前 7 天 on the server, the kept membership and the yearly reminder (擁有者 2026-12-12). */
class MemberServerTest {
    private val t0: Instant = Instant.parse("2026-12-01T00:00:00Z")
    private val day = 86_400L

    private class FakeServer(var open: OpenAnswer? = null, val renewals: Map<String, RenewalAnswer?> = emptyMap()) : MemberServerApi {
        val opened = mutableListOf<String?>()
        val since = mutableListOf<Instant?>()
        override suspend fun open(token: String, device: String?, since: Instant?): OpenAnswer {
            opened += device; this.since += since
            return open ?: throw IOException("offline")
        }
        override suspend fun renewal(token: String, productId: String, purchaseToken: String): RenewalAnswer? =
            if (productId in renewals) renewals[productId] else throw IOException("offline")
    }

    @Test
    fun deviceKeyIsTheHashNeverTheId() {
        val key = MemberOpenServer.deviceKey("abc123", "com.sonia.etftogo")!!
        assertEquals(64, key.length)
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertFalse(key.contains("abc123"))
        assertEquals(key, MemberOpenServer.deviceKey("abc123", "com.sonia.etftogo"))
        assertTrue(key != MemberOpenServer.deviceKey("abc123", "com.sonia.etftogo.debug"))
        assertNull(MemberOpenServer.deviceKey("", "com.sonia.etftogo"))
    }

    @Test
    fun theEarlierStartWinsAndTheServerClockMovesLatestOn() {
        val record = MemberOpenRecord(start = t0.plusSeconds(5 * day), latest = t0.plusSeconds(5 * day))
        val merged = MemberOpenServer.merged(record, OpenAnswer(t0, t0.plusSeconds(6 * day)))!!
        assertEquals(t0, merged.start)
        assertEquals(t0.plusSeconds(6 * day), merged.latest)
        // A later server start never moves the phone's start on; an older server clock changes nothing.
        val same = MemoryMemberOpenVault(MemberOpenRecord(start = t0, latest = t0.plusSeconds(day)))
        assertNull(MemberOpenServer.merged(same.record!!, OpenAnswer(t0.plusSeconds(day), t0)))
    }

    @Test
    fun aReinstallWithBackupOffGetsTheServersStartAndIsLocked() = runBlocking {
        // Deleted and installed again: the phone starts a new record "today", the server remembers 9 days ago.
        var now = t0.plusSeconds(9 * day)
        val vault = MemoryMemberOpenVault()
        var days = MemberOpenDays(vault, now = { now })
        assertTrue(days.info().active, "a fresh start before the server answers")
        val server = FakeServer(OpenAnswer(t0, now))
        val sync = MemberOpenServerSync(server, vault, "d".repeat(64), reattach = { days = it }, days = { MemberOpenDays(vault, now = { now }) })
        assertTrue(sync.sync({ "token" }))
        assertEquals(listOf<String?>("d".repeat(64)), server.opened)
        assertEquals(listOf<Instant?>(t0.plusSeconds(9 * day)), server.since, "the phone's own start goes with it")
        assertEquals(t0, vault.record!!.start)
        val info = days.info()
        assertTrue(info.ended, "the 7 days ended 2 days ago")
        assertTrue(MemberAccess(Entitlement(answered = true), info, days.date).paywalled)
    }

    @Test
    fun aClockPutBackStillCountsTheServersTime() = runBlocking {
        var now = t0.plusSeconds(day)
        val vault = MemoryMemberOpenVault(MemberOpenRecord(start = t0, latest = t0))
        var days = MemberOpenDays(vault, now = { now })
        val sync = MemberOpenServerSync(FakeServer(OpenAnswer(t0, t0.plusSeconds(8 * day))), vault, null, { days = it }, { MemberOpenDays(vault, now = { now }) })
        sync.sync({ "token" })
        assertTrue(days.info().ended, "judged at the server's clock, 8 days in")
    }

    @Test
    fun noAnswerKeepsThePhonesOwnRecordAndAsksAgainLater() = runBlocking {
        var ms = 0L
        val vault = MemoryMemberOpenVault(MemberOpenRecord(start = t0, latest = t0))
        val server = FakeServer()
        val sync = MemberOpenServerSync(server, vault, null, {}, { MemberOpenDays(vault) }, nowMs = { ms })
        assertFalse(sync.sync({ "token" }))
        assertEquals(t0, vault.record!!.start)
        server.open = OpenAnswer(t0, t0)
        assertTrue(sync.sync({ "token" }))
        ms += 60_000
        assertFalse(sync.sync({ "token" }), "not again within 6 hours")
        assertTrue(sync.sync({ "token" }, force = true), "a new sign-in asks at once")
    }

    // --- kept membership --------------------------------------------------------------------------------------------

    @Test
    fun aConfirmedPlanIsKeptAndCountsWhilePlayCannotBeAsked() {
        var now = t0
        val settings = MemoryKeyValueStore()
        val cache = EntitlementCache(settings) { now }
        cache.remember(Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.pocketMonthly), true, true, "t"))))
        now = t0.plusSeconds(10 * day)
        val kept = assertNotNull(cache.restore())
        assertTrue(kept.isMember)
        assertFalse(kept.answered)
        assertTrue(kept.cached)
        // Play cannot be asked, the 7 days long over: still a member, never locked.
        val open = MemberOpenInfo.of(t0.minusSeconds(30 * day), now)
        val access = MemberAccess(kept, open, now, playGaveUp = true)
        assertFalse(access.paywalled)
        assertTrue(access.isMember)
    }

    @Test
    fun theKeptPlanRunsOutAfter35DaysUnlessThePaidPeriodIsLonger() {
        var now = t0
        val cache = EntitlementCache(MemoryKeyValueStore()) { now }
        cache.remember(Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.pocketYearly), true, true, "t"))))
        now = t0.plusSeconds(36 * day)
        assertNull(cache.restore(), "35 days without Play's word")
        now = t0
        cache.paidUntil(t0.plusSeconds(300 * day))
        now = t0.plusSeconds(200 * day)
        assertNotNull(cache.restore(), "paid up for the year")
    }

    @Test
    fun playsNoneIsFinal() {
        val cache = EntitlementCache(MemoryKeyValueStore()) { t0 }
        cache.remember(Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.aiMonthly), true, true, "t"))))
        cache.remember(Entitlement(answered = true))
        assertNull(cache.restore())
    }

    @Test
    fun withoutPlayAndWithoutAConfirmedPlanTheEndOfThe7DaysLocks() {
        val now = t0.plusSeconds(8 * day)
        val open = MemberOpenInfo.of(t0, now)
        assertFalse(MemberAccess(Entitlement(), open, now).paywalled, "waiting for Play's first answer")
        assertTrue(MemberAccess(Entitlement(), open, now, playGaveUp = true).paywalled, "no Google Play services")
        val during = MemberOpenInfo.of(t0, t0.plusSeconds(day))
        assertFalse(MemberAccess(Entitlement(), during, t0.plusSeconds(day), playGaveUp = true).paywalled, "the 7 days still open")
    }

    // --- yearly reminder --------------------------------------------------------------------------------------------

    private val taipei = ZoneId.of("Asia/Taipei")

    @Test
    fun reminderIs9amSevenDaysBefore() {
        val renews = Instant.parse("2027-12-12T03:04:05Z") // 2027-12-12 11:04 in Taipei
        val r = YearlyRenewalReminder.plan(YearlyRenewalReminder.Renewal(MembershipProducts.pocketYearly, renews), t0, taipei)!!
        assertEquals(Instant.parse("2027-12-05T01:00:00Z"), r.fire) // 09:00 Taipei
        assertEquals("年繳方案 7 天後自動續訂", r.title)
        assertEquals("你的怪獸會員年繳會在 12/12 自動續訂一年。不想續訂的話，請在 12/11 前到「會員」按「管理訂閱」取消；要繼續用就不用做任何事。", r.body)
        val ai = YearlyRenewalReminder.plan(YearlyRenewalReminder.Renewal(MembershipProducts.aiYearly, renews), t0, taipei)!!
        assertTrue(ai.body.startsWith("你的會員＋AI年繳"))
    }

    @Test
    fun noReminderForMonthlyOrWhenTooLate() {
        val renews = t0.plusSeconds(3 * day)
        assertNull(YearlyRenewalReminder.plan(YearlyRenewalReminder.Renewal(MembershipProducts.pocketYearly, renews), t0, taipei))
        assertNull(YearlyRenewalReminder.plan(YearlyRenewalReminder.Renewal(MembershipProducts.pocketMonthly, t0.plusSeconds(60 * day)), t0, taipei))
        assertNull(YearlyRenewalReminder.plan(null, t0, taipei))
    }

    @Test
    fun renewalSyncAsksForYearlyPlansOnly() = runBlocking {
        val renews = t0.plusSeconds(300 * day)
        val settings = MemoryKeyValueStore()
        val cache = EntitlementCache(settings) { t0 }
        val held = Entitlement.from(listOf(
            OwnedPurchase(listOf(MembershipProducts.pocketYearly), true, true, "yearly-token"),
        ))
        cache.remember(held)
        var applied: YearlyRenewalReminder.Request? = YearlyRenewalReminder.Request(t0, "old", "old")
        val server = FakeServer(renewals = mapOf(MembershipProducts.pocketYearly to RenewalAnswer(MembershipProducts.pocketYearly, "ACTIVE", renews, true)))
        RenewalSync(server, cache, { applied = it }, now = { t0 }).sync(held) { "token" }
        assertNotNull(applied)
        assertEquals(renews.minusSeconds(7 * day).atZone(java.time.ZoneId.systemDefault()).toLocalDate(),
            applied!!.fire.atZone(java.time.ZoneId.systemDefault()).toLocalDate())

        // Cancelled: the reminder goes; still paid up, so the kept plan trusts the paid period.
        val cancelled = FakeServer(renewals = mapOf(MembershipProducts.pocketYearly to RenewalAnswer(MembershipProducts.pocketYearly, "CANCELED", renews, false)))
        RenewalSync(cancelled, cache, { applied = it }, now = { t0 }).sync(held) { "token" }
        assertNull(applied)

        // A monthly plan only: the reminder goes without asking.
        applied = YearlyRenewalReminder.Request(t0, "x", "x")
        val monthly = Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.pocketMonthly), true, true, "m")))
        RenewalSync(FakeServer(), cache, { applied = it }).sync(monthly) { "token" }
        assertNull(applied)

        // Offline: left as it was.
        applied = YearlyRenewalReminder.Request(t0, "kept", "kept")
        RenewalSync(FakeServer(), cache, { applied = it }).sync(held) { "token" }
        assertEquals("kept", applied!!.title)
    }
}
