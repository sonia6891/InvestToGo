package com.sonia.etftogo.data

import com.sonia.etftogo.account.AppDataSyncLocal
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.sync.SettingValue
import com.sonia.etftogo.core.sync.SyncPayload
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Writing a cloud copy into this phone, the recovery copy and 「清除這支手機的資料」 (iPhone CloudSync.write, clearAll). */
class AppDataSyncTest {
    private val dir: File = Files.createTempDirectory("appsync").toFile()
    private val settings = MemoryKeyValueStore()
    private val now = Instant.parse("2026-12-12T04:00:00Z")
    private fun data() = AppData(dir, settings) { now }
    private fun holding(symbol: String) = Holding(symbol = symbol, name = symbol, shares = 1.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)

    @Test
    fun aCloudCopyReplacesRecordsAlertsAndSettings() {
        val app = data()
        val local = AppDataSyncLocal(app)
        app.saveHolding(holding("0050"))
        val alert = PriceAlert(symbol = "0056", above = true, price = 40.0)
        val cloud = SyncPayload.make(Portfolio(holdings = listOf(holding("006208"))), listOf(alert),
            mapOf("pocket.skin" to SettingValue.Str("stitch"), "onboarded" to SettingValue.Bool(true)))
        local.write(cloud)
        assertEquals(listOf("006208"), app.portfolio.value.holdings.map { it.symbol })
        assertEquals(listOf(alert), app.alerts.value)
        assertEquals("stitch", app.skin.value.id)
        assertEquals("true", settings.getString(AppSettings.Keys.onboarded))
        // What this phone would send now is what came down.
        assertEquals(cloud.records.holdings, local.payload().records.holdings)
        assertEquals(listOf(alert), local.payload().records.alerts)
        // Kept on disk.
        assertEquals(listOf("006208"), data().portfolio.value.holdings.map { it.symbol })
    }

    @Test
    fun theRecoveryCopyIsABackupFile() {
        val app = data()
        app.saveRecoveryCopy(Portfolio(holdings = listOf(holding("0050"))), "cloud-sync")
        val file = File(dir, "ETFToGo/Recovery").listFiles()!!.single()
        assertTrue(file.name.startsWith("before-cloud-sync-") && file.name.endsWith(".json"))
        assertEquals(listOf("0050"), Portfolio.decodeBackup(file.readBytes()).holdings.map { it.symbol })
    }

    @Test
    fun clearingThePhoneKeepsOnboardingDone() {
        val app = data()
        app.saveHolding(holding("0050"))
        app.saveAlerts(listOf(PriceAlert(symbol = "0056", above = true, price = 40.0)))
        settings.putBool(AppSettings.Keys.onboarded, true)
        settings.putBool(AppSettings.Keys.hideAmounts, true)
        app.selectSkin("stitch")
        AppDataSyncLocal(app).clearPhone()
        assertTrue(app.portfolio.value.holdings.isEmpty())
        assertTrue(app.alerts.value.isEmpty())
        assertNull(settings.getString(AppSettings.Keys.hideAmounts))
        assertNull(settings.getString(AppSettings.Keys.skin))
        assertEquals("true", settings.getString(AppSettings.Keys.onboarded))
        assertEquals(AppSkinsDefault.id, app.skin.value.id)
    }
}

private val AppSkinsDefault get() = com.sonia.etftogo.ui.design.AppSkins.named(null)
