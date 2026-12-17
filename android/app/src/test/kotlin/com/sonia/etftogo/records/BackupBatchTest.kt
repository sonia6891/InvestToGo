package com.sonia.etftogo.records

import com.sonia.etftogo.core.importing.BrokerMapping
import com.sonia.etftogo.core.importing.BrokerPreview
import com.sonia.etftogo.core.importing.CSVTable
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.Backups
import com.sonia.etftogo.data.RecoveryCopies
import com.sonia.etftogo.data.RecoveryCopy
import com.sonia.etftogo.data.exportBackup
import com.sonia.etftogo.data.importBackup
import com.sonia.etftogo.data.importBroker
import com.sonia.etftogo.data.recoveryCopies
import com.sonia.etftogo.data.restoreRecovery
import com.sonia.etftogo.ui.backup.BrokerText
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 備份與雲端 and 券商持有資料: ports of iPhone RecoveryCopiesTests, FinalReviewFixTests (import) and RestoredFeaturesTests (broker). */
class BackupBatchTest {
    private val dir: File = Files.createTempDirectory("backup").toFile()
    private val now = Instant.parse("2026-12-11T04:00:00Z")
    private fun data(folder: File = dir) = AppData(folder, MemoryKeyValueStore()) { now }
    private fun holding(symbol: String) = Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 50.0, broker = "", strategy = Strategy.SAVING)

    @Test fun rowWords() {
        assertEquals("持有 3 筆・配息 12 筆・交易 5 筆", RecoveryCopies.summary(RecoveryCopy.Counts(3, 12, 5)))
        val taipei = ZoneId.of("Asia/Taipei")
        assertEquals("2026/12/06 21:30", RecoveryCopies.dateText(LocalDateTime.of(2026, 12, 6, 21, 30).atZone(taipei).toInstant(), taipei))
        assertEquals(20, RecoveryCopies.cap)
    }

    @Test fun confirmationSaysItMergesAndKeepsACopy() {
        val text = RecoveryCopies.confirmMessage(RecoveryCopy(File("before-import-x.json"), now, "匯入前", RecoveryCopy.Counts(1, 2, 0)))
        assertTrue("匯入前" in text && "持有 1 筆" in text && "合併" in text && "復原副本" in text)
    }

    @Test fun copiesAreLabelledByWhatTheyWereSavedBefore() {
        val uuid = "0F8FAD5B-D9CB-469F-A165-70867728950E"
        assertEquals("匯入前", RecoveryCopy.label("before-import-$uuid.json"))
        assertEquals("同步前的手機資料", RecoveryCopy.label("before-cloud-sync-$uuid.json"))
        assertEquals("同步前的雲端資料", RecoveryCopy.label("before-cloud-copy-$uuid.json"))
        assertEquals("復原副本", RecoveryCopy.label("something.json"))
    }

    @Test fun backupNameAndMessages() {
        assertEquals("存股獸備份-2026-12-11.json", Backups.name(now))
        assertEquals("匯入完成，匯入前資料已保存於復原副本。", Backups.message(false))
        assertEquals("匯入完成，匯入前資料已保存於復原副本。遊戲進度沒有匯入：這支手機已經有進度。", Backups.message(true))
        assertEquals("持有 1 筆・配息 0 筆・收藏 0 檔・投入成本 \$5,000", Backups.preview(Portfolio(holdings = listOf(holding("0050")))))
    }

    /** iPhone testCopyBeforeImportIsListedAndRestores. */
    @Test fun copyBeforeImportIsListedAndRestores() {
        val app = data()
        assertNull(app.saveHolding(holding("0050")))
        app.importBackup(Portfolio(holdings = listOf(holding("0056"))).encode())
        val copies = app.recoveryCopies()
        assertEquals(1, copies.size, "One copy, kept before the import")
        assertEquals("匯入前", copies.first().label)
        assertEquals(1, copies.first().counts.holdings, "It holds the records as they were: 0050 only")
        assertEquals(setOf("0050", "0056"), app.portfolio.value.holdings.map { it.symbol }.toSet())

        assertNull(app.update { p -> p.copy(holdings = p.holdings.filter { it.symbol != "0050" }) })
        app.restoreRecovery(copies.first())
        assertEquals(setOf("0050", "0056"), app.portfolio.value.holdings.map { it.symbol }.toSet())
        assertEquals(2, app.recoveryCopies().size, "Restoring keeps a copy of what was there first")
    }

    /** iPhone testImportKeepsThePhonesOwnGameProgress, through an exported backup. */
    @Test fun exportThenImportMergesAndKeepsThePhonesProgress() {
        val old = data(Files.createTempDirectory("old").toFile())
        assertNull(old.saveHolding(holding("0050").copy(purchaseDate = now), logBuy = true))
        val backup = old.exportBackup()
        val phone = data()
        assertNull(phone.updateGame { it.copy(xp = it.xp + 5) })
        val own = phone.portfolio.value.game
        val message = phone.importBackup(backup)
        assertEquals("匯入完成，匯入前資料已保存於復原副本。遊戲進度沒有匯入：這支手機已經有進度。", message)
        assertEquals(own, phone.portfolio.value.game, "Untouched")
        assertEquals(listOf("0050"), phone.portfolio.value.holdings.map { it.symbol }, "The records themselves are still imported")
    }

    /** iPhone testBrokerReimportReplacesOnlySelectedAccount. */
    @Test fun brokerReimportReplacesOnlySelectedAccount() {
        val app = data()
        assertNull(app.saveHolding(holding("00919")))
        val mapping = BrokerMapping(symbol = 0, name = -1, shares = 1, cost = 2, lots = true)
        val a = BrokerPreview.make(CSVTable.parse("code,shares,cost\n0050,2,100000\n00878,1,20000".toByteArray()), mapping, "A", "主", Fund.starters)
        app.importBroker(a, false); app.importBroker(a, false)
        assertEquals(3, app.portfolio.value.holdings.size)
        assertEquals(2000.0, a.holdings[0].shares)
        val b = BrokerPreview.make(CSVTable.parse("code,shares,cost\n0050,1,50000".toByteArray()), mapping, "A", "主", Fund.starters)
        app.importBroker(b, true)
        assertEquals(2, app.portfolio.value.holdings.size)
        assertTrue(app.portfolio.value.holdings.any { it.symbol == "00919" })
        assertTrue(app.recoveryCopies().isNotEmpty(), "Each import keeps a copy first")
    }

    @Test fun brokerWords() {
        assertEquals("只新增或更新，這次沒有的舊部位保留。", BrokerText.replaceNote(false, true))
        assertEquals("會刪掉這個帳戶上次匯入、這次沒有的部位；其他帳戶和手動紀錄不動。略過的代號保留上次的庫存。", BrokerText.replaceNote(true, true))
        assertEquals("會刪掉這個帳戶上次匯入、這次沒有的部位；其他帳戶和手動紀錄不動。", BrokerText.replaceNote(true, false))
        assertEquals("2. 股數", BrokerText.column(listOf("代號", "股數"), 1))
        assertEquals("未選擇", BrokerText.column(listOf("代號"), -1))
    }
}
