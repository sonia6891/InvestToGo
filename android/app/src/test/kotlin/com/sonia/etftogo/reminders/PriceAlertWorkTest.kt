package com.sonia.etftogo.reminders

import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.ui.member.PriceAlertText
import java.io.File
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 到價提醒's background check (iPhone `PriceAlertMonitor.scheduleNext`, `interval`, BGAppRefreshTask). */
class PriceAlertWorkTest {
    private val on = PriceAlert(symbol = "0050", above = true, price = 200.0)
    private val off = on.copy(enabled = false)

    /** iPhone `scheduleNext`: asked for while a member has an alert switched on; otherwise taken back. */
    @Test fun scheduledOnlyForAMemberWithAnAlertOn() {
        assertTrue(PriceAlertWork.wanted(listOf(on), isMember = true))
        assertTrue(PriceAlertWork.wanted(listOf(off, on), isMember = true))
        assertFalse(PriceAlertWork.wanted(emptyList(), isMember = true), "No alerts: taken back")
        assertFalse(PriceAlertWork.wanted(listOf(off), isMember = true), "Every alert fired or switched off: taken back")
        assertFalse(PriceAlertWork.wanted(listOf(on), isMember = false), "A lapsed member: taken back, the alerts kept")
    }

    /** iPhone `PriceAlertMonitor.interval` = 3600: about every hour, the system deciding the real time. */
    @Test fun aboutEveryHour() {
        assertEquals(Duration.ofHours(1), PriceAlertWork.interval)
        assertTrue(PriceAlertWork.interval >= Duration.ofMinutes(15), "WorkManager's shortest periodic interval is 15 minutes")
        assertEquals("price-alerts", PriceAlertWork.name)
    }

    /** The request runs hourly and only with a network. */
    @Test fun theRequestNeedsANetwork() {
        val spec = PriceAlertWork.request().workSpec
        assertEquals(Duration.ofHours(1).toMillis(), spec.intervalDuration)
        assertEquals(androidx.work.NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertEquals(PriceAlertWorker::class.java.name, spec.workerClassName)
    }

    /** The page's note is the iPhone's, with 「iPhone」 said as 「手機」. */
    @Test fun noteIsTheIPhonesSentence() {
        val swift = File("../../App/Member/PriceAlertsView.swift").readText()
        assertTrue(swift.contains(PriceAlertText.note.replace("手機會在背景", "iPhone 會在背景")))
    }

    /** The version is a stable release (no alpha, beta or rc). */
    @Test fun workManagerIsAStableRelease() {
        val toml = File("../gradle/libs.versions.toml").readText()
        val version = Regex("(?m)^work = \"([^\"]+)\"").find(toml)!!.groupValues[1]
        assertTrue(Regex("^\\d+\\.\\d+\\.\\d+$").matches(version), version)
    }
}
