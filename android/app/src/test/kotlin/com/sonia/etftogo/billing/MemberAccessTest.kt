package com.sonia.etftogo.billing

import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.MemberOpenDays
import com.sonia.etftogo.core.models.MemberOpenInfo
import com.sonia.etftogo.core.models.MemoryMemberOpenVault
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The paywall decision (iPhone `MembershipStore.paywalled`/`has`), run on the real 7 days with a fixed clock. */
class MemberAccessTest {
    private val start: Instant = Instant.parse("2026-12-01T06:30:00Z")
    private val day = MemberOpenInfo.dayLength.toLong()
    private var now = start
    private val vault = MemoryMemberOpenVault()
    private val days = MemberOpenDays(vault, now = { now })
    private val nobody = Entitlement(answered = true)

    private fun access(e: Entitlement = nobody, skipsAnswer: Boolean = false): MemberAccess =
        MemberAccess(e, days.info(), days.date, skipsAnswer = skipsAnswer)

    private fun held(vararg ids: String) = Entitlement.from(ids.map { OwnedPurchase(listOf(it), true, true, "t-$it") })

    @Test
    fun days1To7AreOpenAndNotLocked() {
        for (d in 0 until 7) {
            now = start.plusSeconds(d * day + 3_600)
            val a = access()
            assertEquals(d + 1, a.open.day)
            assertTrue(a.openNow, "day ${d + 1}")
            assertTrue(a.has(MemberFeature.BACKTEST))
            assertFalse(a.paywalled)
            assertTrue(a.opensBanner)
            assertFalse(a.hasAI, "the 7 days never open the AI tools")
        }
    }

    @Test
    fun day8IsLockedAndTheFeaturesClosed() {
        days.info() // starts the 7 days at `start`
        now = start.plusSeconds(7 * day + 1)
        val a = access()
        assertTrue(a.paywalled)
        assertFalse(a.openNow)
        assertFalse(a.has(MemberFeature.REPORT))
        assertFalse(a.opensBanner)
    }

    @Test
    fun theEndItselfLocksEvenBetweenTwoRefreshes() {
        days.info()
        now = start.plusSeconds(7 * day - 10)
        val before = days.info()
        assertTrue(before.active)
        now = start.plusSeconds(7 * day)
        // The info read 10 s earlier still says active; judged at the end, the gate is shut and the paywall is up.
        val a = MemberAccess(nobody, before, days.date)
        assertFalse(a.openNow); assertTrue(a.paywalled)
    }

    @Test
    fun aMemberIsNeverLockedAndSeesNoBanner() {
        days.info()
        now = start.plusSeconds(10 * day)
        for (e in listOf(held(MembershipProducts.pocketMonthly), held(MembershipProducts.aiYearly), Entitlement(answered = true, demo = true))) {
            val a = access(e)
            assertFalse(a.paywalled); assertTrue(a.has(MemberFeature.INDUSTRY)); assertFalse(a.opensBanner)
        }
        assertTrue(access(held(MembershipProducts.aiYearly)).hasAI)
        assertFalse(access(held(MembershipProducts.pocketYearly)).hasAI)
    }

    @Test
    fun aSuspendedPlanIsNoPlan() {
        days.info()
        now = start.plusSeconds(8 * day)
        val e = Entitlement.from(listOf(OwnedPurchase(listOf(MembershipProducts.pocketMonthly), true, true, "t", suspended = true)))
        assertFalse(e.isMember)
        assertTrue(access(e).paywalled)
    }

    @Test
    fun nothingLocksBeforePlayHasAnswered() {
        days.info()
        now = start.plusSeconds(8 * day)
        assertFalse(access(Entitlement(answered = false)).paywalled)
        assertTrue(access(Entitlement(answered = false), skipsAnswer = true).paywalled, "UI tests do not wait for Play")
        // During the 7 days the banner also waits for Play, so a member never sees it flash.
        now = start.plusSeconds(3_600)
        assertFalse(access(Entitlement(answered = false)).opensBanner)
    }

    @Test
    fun theClockPutBackNeverReopensTheDays() {
        days.info()
        now = start.plusSeconds(8 * day)
        assertTrue(access().paywalled)
        // Back to day 2: the latest moment the clock has shown wins.
        now = start.plusSeconds(day + 60)
        val a = access()
        assertFalse(a.openNow); assertTrue(a.paywalled)
    }

    @Test
    fun aClockFarBehindTheStartKeepsEverythingShutButNotLocked() {
        val record = com.sonia.etftogo.core.models.MemberOpenRecord(start = start)
        val far = MemberOpenDays(MemoryMemberOpenVault(record), now = { start.minusSeconds(2 * day) })
        val a = MemberAccess(nobody, far.info(), far.date)
        assertTrue(a.open.clockBehind)
        assertFalse(a.openNow); assertFalse(a.paywalled); assertFalse(a.has(MemberFeature.BACKTEST))
    }

    @Test
    fun theDaysOffNeverLock() {
        val off = MemberOpenDays(MemoryMemberOpenVault(), now = { now }, starts = false)
        val a = MemberAccess(nobody, off.info(), off.date)
        assertFalse(a.paywalled); assertFalse(a.openNow); assertFalse(a.has(MemberFeature.BACKTEST))
    }

    @Test
    fun aReinstallReadsTheSameStart() {
        days.info()
        now = start.plusSeconds(8 * day)
        // A new MemberOpenDays on the same vault stands for a reinstall that found the kept record.
        val again = MemberOpenDays(vault, now = { now })
        assertEquals(start, again.info().start)
        assertTrue(MemberAccess(nobody, again.info(), again.date).paywalled)
    }

    @Test
    fun theDueNotes() {
        now = start.plusSeconds(60)
        assertNotNull(days.due(member = false))
        assertNull(days.due(member = true))
    }
}
