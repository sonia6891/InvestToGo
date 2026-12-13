package com.sonia.etftogo.data

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppDataTest {
    private val dir: File = Files.createTempDirectory("appdata").toFile()
    private val now = Instant.parse("2026-12-11T04:00:00Z")
    private val settings = MemoryKeyValueStore()
    private fun data() = AppData(dir, settings) { now }
    private fun holding() = Holding(symbol = "0050", name = "元大台灣50", shares = 10.0, unitCost = 180.0, broker = "", strategy = Strategy.SAVING, purchaseDate = now)

    @Test
    fun aSaveIsPublishedAndKept() {
        val app = data()
        assertNull(app.saveHolding(holding(), logBuy = true))
        assertEquals(listOf("0050"), app.portfolio.value.holdings.map { it.symbol })
        assertEquals(listOf("0050"), data().portfolio.value.holdings.map { it.symbol })
    }

    @Test
    fun aRefusedSaveReturnsItsTextAndChangesNothing() {
        val app = data()
        assertNotNull(app.saveHolding(holding().copy(shares = 0.0)))
        assertTrue(app.portfolio.value.holdings.isEmpty())
    }

    @Test
    fun watchlistAndComparison() {
        val app = data()
        app.toggleFavorite("0056")
        assertEquals(setOf("0056"), app.portfolio.value.favorites)
        app.toggleFavorite("0056")
        assertTrue(app.portfolio.value.favorites.isEmpty())
        // iPhone DexStore.appendToComparison: already there → no change; full (3) → the oldest goes.
        listOf("0050", "0056", "0050", "00878", "006208").forEach { app.addToComparison(it) }
        assertEquals(listOf("0056", "00878", "006208"), app.portfolio.value.comparison)
    }

    @Test
    fun alertsLiveInTheirOwnFile() {
        val app = data()
        val alert = PriceAlert(symbol = "0050", above = true, price = 200.0)
        assertNull(app.saveAlerts(listOf(alert)))
        assertTrue(File(dir, "ETFToGo/portfolio.json.alerts").exists())
        assertEquals(listOf(alert), data().alerts.value)
        assertNull(data().portfolio.value.alerts)
    }

    @Test
    fun theSkinIsASettingWithTheIPhoneKey() {
        val app = data()
        app.selectSkin("stitch")
        assertEquals("stitch", settings.getString("pocket.skin"))
        assertEquals("stitch", data().skin.value.id)
        app.selectSkin("nope")
        assertEquals("blackgold", app.skin.value.id)
    }

    @Test
    fun theGameIsSavedWithTheRecords() {
        val app = data()
        assertNull(app.updateGame { it.copy(coins = it.coins + 5) })
        assertEquals(5, data().portfolio.value.game?.coins)
    }
}
