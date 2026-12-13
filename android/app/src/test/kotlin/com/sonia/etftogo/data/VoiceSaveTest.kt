package com.sonia.etftogo.data

import com.sonia.etftogo.ai.VoiceDraft
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 語音記帳's 「記好了」 saves through the same calls as 記一筆 and the 配息 form (iPhone testAConfirmedDraftIsSavedAsTheFormsSaveIt). */
class VoiceSaveTest {
    private val now = Instant.parse("2026-12-11T04:00:00Z")
    private val closes = MarketCloses("""{"closeDate":{"twse":"2026-12-10"},"close":{"0050":[200.0,1.0,199,201,198,1000000,0]}}""".toByteArray())

    @Test fun aConfirmedDraftIsSavedAsTheFormsSaveIt() {
        val app = AppData(Files.createTempDirectory("voice").toFile(), MemoryKeyValueStore(), { closes }) { now }
        assertNull(app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-12-05T02:00:00Z"), 1000.0, 100_000.0, ""))
        val buy = VoiceDraft(kind = VoiceDraft.Kind.BUY, symbol = "0050", shares = "100", price = "150", date = now)
        assertNull(buy.problem({ app.quickDCAKnows(it) }, now))
        assertNull(app.logQuickDCA(buy.quickDCA("")))
        assertEquals(1100.0, app.portfolio.value.holdings.single().shares)
        assertEquals(TradeAction.BUY, app.portfolio.value.trades!!.last().action)

        val pay = VoiceDraft(kind = VoiceDraft.Kind.DIVIDEND, symbol = "0050", amount = "850", date = now.minusSeconds(60))
        val record = assertNotNull(pay.dividend(now))
        assertNull(app.saveDividend(record, rewardNew = true))
        val saved = app.portfolio.value.dividends.single()
        assertEquals(850.0, saved.amount)
        assertEquals(DividendStatus.PAID, saved.status)
    }
}
