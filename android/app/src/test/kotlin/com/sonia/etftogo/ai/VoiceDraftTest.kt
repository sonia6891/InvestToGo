package com.sonia.etftogo.ai

import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.data.QuickDCADraft
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 語音記帳: the model's answer as a draft the person checks, the records a confirmed draft becomes (the same ones 記一筆
 * and the 配息 form save), and what the request sends. Ported from the iPhone's VoiceEntryTests with the same cases.
 */
class VoiceDraftTest {
    /** 2026-12-06 12:00 in Taiwan. */
    private val now = Instant.parse("2026-12-06T04:00:00Z")

    private fun entry(action: String, code: String = "0050", shares: Double = 0.0, price: Double = 0.0, amount: Double = 0.0,
                      date: String = "", note: String = "") = AIVoiceEntry(action, code, "", shares, price, amount, date, note)

    @Test fun aBuyIsDatedTodayOrThatDaysNoonAndNeverLater() {
        var draft = VoiceDraft.make(entry("buy", shares = 100.0, price = 150.5, date = "2026-12-06", note = "請確認價格"), now)
        assertEquals(VoiceDraft.Kind.BUY, draft.kind)
        assertFalse(draft.sold)
        assertEquals("0050", draft.symbol)
        assertEquals("100", draft.shares)
        assertEquals("150.5", draft.price)
        assertEquals("", draft.amount, "Not said: left empty, not 0")
        assertEquals(now, draft.date, "Today is now")
        assertEquals("請確認價格", draft.note)
        assertEquals(Instant.parse("2026-12-05T04:00:00Z"), VoiceDraft.make(entry("buy", date = "2026-12-05"), now).date, "Yesterday at noon in Taiwan")
        assertEquals(now, VoiceDraft.make(entry("buy", date = "2026-12-09"), now).date, "A buy is never later than now")
        assertEquals(now, VoiceDraft.make(entry("buy", date = "not a date"), now).date)
        draft = VoiceDraft.make(entry("buy", code = "00679b"), now)
        assertEquals("00679B", draft.symbol)
    }

    @Test fun aDividendMayBeDatedAhead() {
        val draft = VoiceDraft.make(entry("dividend", code = "00878", amount = 850.0, date = "2026-12-20"), now)
        assertEquals(VoiceDraft.Kind.DIVIDEND, draft.kind)
        assertEquals(Instant.parse("2026-12-20T04:00:00Z"), draft.date)
        assertEquals("850", draft.amount)
        val item = assertNotNull(draft.dividend(now))
        assertEquals(DividendStatus.ANNOUNCED, item.status, "A payment still ahead is an announcement")
        assertEquals(DividendSource.ANNOUNCEMENT.rawValue, item.source)
    }

    @Test fun aSaleOrAnUnclearSentenceHasNoKind() {
        val sold = VoiceDraft.make(entry("sell", shares = 100.0), now)
        assertNull(sold.kind)
        assertTrue(sold.sold)
        assertEquals("賣出不從這裡記，請到「新增交易紀錄」記。", sold.problem({ true }, now))
        val unclear = VoiceDraft.make(entry("whatever"), now)
        assertNull(unclear.kind)
        assertFalse(unclear.sold)
        assertEquals("看不出是買進還是配息，請選一個。", unclear.problem({ true }, now))
    }

    @Test fun aBuyBecomesTheQuickDCADraft() {
        var draft = VoiceDraft(kind = VoiceDraft.Kind.BUY, symbol = " 0050 ", shares = "100", price = "150.5", date = now)
        assertEquals(100L, draft.shareCount)
        assertEquals(15050L, draft.buyAmount, "Shares × price when no amount was said")
        assertEquals(QuickDCADraft("0050", 15050, 100, 15050, now, "元大", null), draft.quickDCA("元大"))
        draft = draft.copy(amount = "15,070")
        assertEquals(15070L, draft.buyAmount, "The amount said wins")
        draft = draft.copy(shares = "10.5")
        assertNull(draft.shareCount, "記一筆 takes whole shares")
    }

    @Test fun aDividendKeepsSharesPerShareAndTheDeduction() {
        var draft = VoiceDraft(kind = VoiceDraft.Kind.DIVIDEND, symbol = "0056", shares = "1000", price = "1.1", amount = "1000", date = now.minusSeconds(3600))
        var item = assertNotNull(draft.dividend(now))
        assertEquals("0056", item.symbol)
        assertEquals(1000.0, item.amount, "What was received")
        assertEquals(DividendStatus.PAID, item.status)
        assertEquals(DividendSource.BROKER.rawValue, item.source)
        assertEquals(1000.0, item.shares)
        assertEquals(1.1, item.perShare)
        assertEquals(100.0, item.deduction, "Gross 1,100 less the 1,000 received")

        draft = draft.copy(amount = "")
        item = assertNotNull(draft.dividend(now))
        assertEquals(1100.0, item.amount, "No amount said: shares × per share")
        assertEquals(0.0, item.deduction)

        draft = draft.copy(shares = "", price = "", amount = "850")
        item = assertNotNull(draft.dividend(now))
        assertEquals(850.0, item.amount)
        assertNull(item.shares); assertNull(item.perShare); assertNull(item.deduction)

        assertNull(draft.copy(amount = "").dividend(now))
    }

    @Test fun nothingIsSavedUntilTheDraftIsComplete() {
        val knows: (String) -> Boolean = { it in setOf("0050", "0056") }
        var buy = VoiceDraft(kind = VoiceDraft.Kind.BUY, date = now)
        assertEquals("還沒有 ETF 代號，請填入。", buy.problem(knows, now))
        buy = buy.copy(symbol = "9999")
        assertEquals("找不到 9999 這檔 ETF，請確認代號。", buy.problem(knows, now))
        buy = buy.copy(symbol = "0050")
        assertEquals("請填成交股數（整數）。", buy.problem(knows, now))
        buy = buy.copy(shares = "100")
        assertEquals("請填成交金額，或每股價格。", buy.problem(knows, now))
        buy = buy.copy(amount = "15000")
        assertNull(buy.problem(knows, now))
        assertEquals("買進的日期不能在未來。", buy.copy(date = now.plusSeconds(86_400)).problem(knows, now))

        var dividend = VoiceDraft(kind = VoiceDraft.Kind.DIVIDEND, symbol = "0056", date = now)
        assertEquals("請填領到的金額，或股數與每股配息。", dividend.problem(knows, now))
        dividend = dividend.copy(amount = "850")
        assertNull(dividend.problem(knows, now))
    }

    @Test fun theRequestSendsTheWordsTodayAndTheFundsOnce() {
        val held = mutableListOf("0050" to "元大台灣50", "0050" to "元大台灣50", "" to "沒有代號")
        for (n in 0 until 60) held += "${1000 + n}" to "測試$n"
        val input = VoiceEntry.input("  今天買了一百股 0050  ", held, now)
        assertEquals("今天買了一百股 0050", input.transcript)
        assertEquals("2026-12-06", input.today)
        assertEquals(VoiceEntry.FUND_LIMIT, input.funds.size)
        assertEquals(AIVoiceInput.FundRef("0050", "元大台灣50"), input.funds.first())
        assertEquals(1, input.funds.count { it.code == "0050" })
        assertFalse(input.funds.any { it.code.isEmpty() })

        val long = VoiceEntry.input("買".repeat(600), emptyList(), now)
        assertEquals(300, VoiceEntry.TRANSCRIPT_LIMIT, "The Edge Function's LIMITS.voiceTranscript")
        assertEquals(VoiceEntry.TRANSCRIPT_LIMIT, long.transcript.length)
        val emoji = VoiceEntry.input("😀".repeat(200), emptyList(), now)
        assertEquals(VoiceEntry.TRANSCRIPT_LIMIT, emoji.transcript.length, "Counted as JavaScript counts")
        val named = VoiceEntry.input("買", listOf("0050" to "名".repeat(60)), now)
        assertEquals(VoiceEntry.NAME_LIMIT, named.funds.first().name.length)
        val lines = VoiceEntry.lines(long)
        assertTrue(lines.any { "2026-12-06" in it })
        assertTrue(lines.any { "錄音" in it }, "Says the audio is not sent")
        assertEquals("你說的內容（轉成的文字）：還沒有", VoiceEntry.lines(VoiceEntry.input("  ", emptyList(), now)).first())
        assertEquals("你持有的 ETF：沒有，代號要說出來", VoiceEntry.lines(long)[2])
    }

    @Test fun theRecognizerExpectsTheFundsNamesAndCodes() {
        assertEquals(listOf("元大台灣50", "0050", "00878"), VoiceEntry.hints(listOf("0050" to "元大台灣50", "0050" to "元大台灣50", "00878" to "")))
    }
}
