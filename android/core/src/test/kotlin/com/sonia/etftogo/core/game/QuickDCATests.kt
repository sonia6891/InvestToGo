package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuickDCATests {
    private fun date(y: Int, m: Int, d: Int): Instant = taipei(y, m, d, 12)
    private fun holding(symbol: String) =
        Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)
    private fun buy(symbol: String, on: Instant): Trade = Trade.of(TradeAction.BUY, holding(symbol), on)

    @Test fun defaultsOrder() {
        var p = Portfolio()
        val preset = QuickDCAPreset(symbol = "00878", amount = 3000, broker = "國泰")
        assertEquals(QuickDCADefaults("00878", 3000, "國泰"), QuickDCA.defaults(preset, "0050", 1, p))
        assertEquals(QuickDCADefaults("006208", 5000, ""), QuickDCA.defaults(null, "006208", 5000, p))
        p = p.copy(holdings = listOf(holding("0050"), holding("00878")),
            trades = listOf(buy("0050", date(2026, 10, 5)), buy("00878", date(2026, 11, 5))))
        assertEquals(QuickDCADefaults("00878", null, ""), QuickDCA.defaults(null, null, null, p))
        p = p.copy(holdings = listOf(holding("0050")))
        assertEquals("0050", QuickDCA.defaults(null, null, null, p).symbol)
        assertNull(QuickDCA.defaults(null, null, 0, p).amount)
    }

    private fun held(symbol: String, at: String) =
        Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 10.0, broker = at, strategy = Strategy.SAVING)

    /**
     * QUICKDCA M9: a code held at two brokers defaults to the broker of its latest buy, so an empty broker never
     * opens a third holding.
     */
    @Test fun brokerFollowsTheLatestBuy() {
        var p = Portfolio()
        assertNull(QuickDCA.broker("0050", p), "Nothing recorded: no broker to suggest")
        p = p.copy(holdings = listOf(held("0050", "國泰"), held("0050", "富邦")))
        assertNull(QuickDCA.broker("0050", p), "Held at two brokers and never bought here: no guess")
        p = p.copy(trades = listOf(
            Trade.of(TradeAction.BUY, held("0050", "國泰"), date(2026, 10, 5)),
            Trade.of(TradeAction.BUY, held("0050", "富邦"), date(2026, 11, 5)),
            Trade.of(TradeAction.BUY, held("0050", "  "), date(2026, 11, 20)),
            Trade.of(TradeAction.SELL, held("0050", "國泰"), date(2026, 11, 25)),
            Trade.of(TradeAction.BUY, held("00878", "元大"), date(2026, 11, 28)),
        ))
        assertEquals("富邦", QuickDCA.broker("0050", p), "The latest buy that named a broker, not a sell or another code")
        p = p.copy(trades = null, holdings = listOf(held("0050", " 國泰 ")))
        assertEquals("國泰", QuickDCA.broker("0050", p), "Held at one broker only")
        p = p.copy(holdings = listOf(held("0050", "")))
        assertNull(QuickDCA.broker("0050", p))
    }

    @Test fun defaultsUseTheBuyBrokerUnlessThePresetNamesOne() {
        val p = Portfolio(holdings = listOf(held("0050", "國泰"), held("0050", "富邦")),
            trades = listOf(Trade.of(TradeAction.BUY, held("0050", "富邦"), date(2026, 11, 5))))
        assertEquals("富邦", QuickDCA.defaults(null, null, null, p).broker)
        val blank = QuickDCAPreset(symbol = "0050", amount = 3000, broker = "")
        assertEquals("富邦", QuickDCA.defaults(blank, null, null, p).broker)
        val named = QuickDCAPreset(symbol = "0050", amount = 3000, broker = "國泰")
        assertEquals("國泰", QuickDCA.defaults(named, null, null, p).broker)
        assertEquals("", QuickDCA.defaults(null, "00919", 5000, p).broker)
    }

    private val listPrice = SellCosts.standard
    private val cathay = FeeRate(2.8, 1.0)

    @Test fun estimatedShares() {
        assertEquals(45L, QuickDCA.estimatedShares(5000, 109.0, listPrice))
        assertEquals(24L, QuickDCA.estimatedShares(5000, 200.0, listPrice), "25 shares are 5,000 before the fee")
        assertNull(QuickDCA.estimatedShares(50, 109.0, listPrice))
        assertNull(QuickDCA.estimatedShares(5000, null, listPrice))
        assertNull(QuickDCA.estimatedShares(5000, 0.0, listPrice))
        assertNull(QuickDCA.estimatedShares(null, 109.0, listPrice))
    }

    /** The broker's 定期定額 debit includes the fee: shares × close + fee stays within the budget. */
    @Test fun estimatedSharesLeaveRoomForTheFee() {
        // 30 shares at 100 are the whole 3,000; the fee then needs 20 (the minimum) or 1 more.
        assertEquals(29L, QuickDCA.estimatedShares(3000, 100.0, listPrice))
        assertEquals(2920L, QuickDCA.debit(29, 100.0, listPrice), "2,900 and the 20 minimum, not 0.1425% of it (4)")
        assertEquals(29L, QuickDCA.estimatedShares(3000, 100.0, cathay))
        assertEquals(2901L, QuickDCA.debit(29, 100.0, cathay), "The discounted fee rounds down to 1, the minimum")
        // Past the minimum the 0.1425% decides: 9,985 shares cost 998,500 + 1,422.
        assertEquals(9985L, QuickDCA.estimatedShares(1_000_000, 100.0, listPrice))
        assertEquals(999_922L, QuickDCA.debit(9985, 100.0, listPrice))
        assertEquals(27L, QuickDCA.estimatedShares(3000, 109.15, FeeRate(6.0, 20.0)))
        assertEquals(2967L, QuickDCA.debit(27, 109.15, FeeRate(6.0, 20.0)), "2,947.05 + 20, to the dollar")
        assertEquals(50L, QuickDCA.estimatedShares(5000, 100.0, FeeRate(0.0, 0.0)), "No fee: the whole budget")
        assertNull(QuickDCA.estimatedShares(105, 100.0, listPrice), "One share and the minimum fee are more than the budget")
        assertNull(QuickDCA.debit(null, 100.0, listPrice))
        assertNull(QuickDCA.debit(0, 100.0, listPrice))
        assertNull(QuickDCA.debit(29, null, listPrice))
    }

    @Test fun closeNote() {
        assertEquals("以 11/20 收盤價估算，可改成實際成交股數", QuickDCA.closeNote("2026-11-20"))
        assertEquals("以 1/5 收盤價估算，可改成實際成交股數", QuickDCA.closeNote("2026-01-05"))
        assertNull(QuickDCA.closeNote(""))
    }

    @Test fun problemOrder() {
        assertEquals(QuickDCAProblem.UNKNOWN_FUND, QuickDCA.problem(known = false, shares = 45, amount = 5000, debit = 4925))
        assertEquals("找不到這檔 ETF", QuickDCAProblem.UNKNOWN_FUND.message)
        assertEquals(QuickDCAProblem.INVALID_AMOUNT, QuickDCA.problem(known = true, shares = 45, amount = 0, debit = 4925))
        assertEquals(QuickDCAProblem.INVALID_SHARES, QuickDCA.problem(known = true, shares = null, amount = 5000, debit = 4925))
        assertEquals(QuickDCAProblem.INVALID_SHARES, QuickDCA.problem(known = true, shares = 0, amount = 5000, debit = 4925))
        assertEquals(QuickDCAProblem.INVALID_DEBIT, QuickDCA.problem(known = true, shares = 45, amount = 5000, debit = null))
        assertEquals(QuickDCAProblem.INVALID_DEBIT, QuickDCA.problem(known = true, shares = 45, amount = 5000, debit = 0))
        assertNull(QuickDCA.problem(known = true, shares = 45, amount = 5000, debit = 4925))
        assertNull(QuickDCAProblem.INVALID_SHARES.message)
        assertNull(QuickDCAProblem.INVALID_DEBIT.message)
    }

    @Test fun amountText() {
        assertEquals("5,000", QuickDCA.amountText(5000)); assertEquals("12,000", QuickDCA.amountText(12000)); assertEquals("800", QuickDCA.amountText(800))
    }

    @Test fun dcaLoggedNeedsABuyStillInTheRecords() {
        val nov = YearMonth(2026, 11)
        val game = GameState(dcaMonths = setOf(nov), questsDone = mapOf("2026-11" to setOf("dcaLogged")))
        var p = Portfolio(game = game, trades = listOf(buy("0050", date(2026, 11, 6))))
        assertTrue(p.dcaLogged(nov))
        assertTrue(game.isDone(Quests.dcaLogged, nov, p))
        p = p.copy(trades = emptyList())
        assertFalse(p.dcaLogged(nov))
        assertFalse(game.isDone(Quests.dcaLogged, nov, p))
        assertTrue(game.isDone(Quests.dcaLogged, nov))
        val noMonth = Portfolio(game = GameState(), trades = listOf(buy("0050", date(2026, 11, 6))))
        assertFalse(noMonth.dcaLogged(nov)); assertTrue(noMonth.hasBuy(nov))
        val other = GameState(questsDone = mapOf("2026-11" to setOf("dividendsViewed")))
        assertTrue(other.isDone(Quests.dividendsViewed, nov, Portfolio()))
    }

    private fun backupData(preset: JsonElement?): ByteArray {
        val base = CoreJson.json.encodeToJsonElement(Portfolio.serializer(), Portfolio()).jsonObject.toMutableMap()
        base["holdings"] = CoreJson.json.encodeToJsonElement(ListSerializer(Holding.serializer()), listOf(holding("0050")))
        if (preset != null) base["quickDCA"] = preset else base.remove("quickDCA")
        return JsonObject(base).toString().toByteArray()
    }

    @Test fun oldBackupHasNoPreset() {
        val p = Portfolio.decodeBackup(backupData(null))
        assertNull(p.quickDCA)
        assertEquals(1, p.holdings.size)
    }

    @Test fun invalidPresetIsDroppedNotFatal() {
        val bad = Portfolio.decodeBackup(backupData(CoreJson.json.parseToJsonElement("""{"symbol":"bad code!","amount":5000,"broker":""}""")))
        assertNull(bad.quickDCA)
        assertEquals(1, bad.holdings.size)
        val p = Portfolio(quickDCA = QuickDCAPreset(symbol = "00878", amount = 3000, broker = "國泰"))
        val back = Portfolio.decodeBackup(CoreJson.json.encodeToString(Portfolio.serializer(), p).toByteArray())
        assertEquals(p.quickDCA, back.quickDCA)
    }
}
