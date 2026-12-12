package com.sonia.etftogo.ai

import com.sonia.etftogo.account.FakeTransport
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.core.analytics.ReportCard
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.OfficialDistribution
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 會員＋AI's requests against a fake network (nothing reaches etftogo-ai, no use is counted) and the figures each screen
 * lists under 「會送出的資料」. Ported from the iPhone's AIClientTests with the same numbers.
 */
class AIContractsTest {
    /** 2026-12-06 12:00, Taipei. */
    private val now = Instant.parse("2026-12-06T04:00:00Z")
    private val aiToken = "tok.abcDEF_123-xyz"
    private val member = Entitlement(setOf(MembershipProducts.aiMonthly), answered = true, tokens = mapOf(MembershipProducts.aiMonthly to aiToken))

    private fun taipei(y: Int, m: Int, d: Int): Instant = LocalDateTime.of(y, m, d, 12, 0).atZone(com.sonia.etftogo.core.support.TAIPEI).toInstant()

    private fun client(transport: FakeTransport) = AIClient({ "access" }, { AIProof.of(member, false) }, transport)

    private val holdings = listOf(
        Holding(symbol = "0050", name = "元大台灣50", shares = 1000.0, unitCost = 50.0, broker = "A", strategy = Strategy.SAVING),
        Holding(symbol = "0056", name = "元大高股息", shares = 2000.0, unitCost = 30.0, broker = "A", strategy = Strategy.INCOME),
        Holding(symbol = "0050", name = "元大台灣50", shares = 500.0, unitCost = 60.0, broker = "B", strategy = Strategy.SAVING),
    )

    private fun catalogue(h: Holding): Fund = Fund.starters.firstOrNull { it.id == h.symbol } ?: Fund(h.symbol, h.name, h.strategy)

    private fun pocket(amounts: Boolean, priced: Set<String> = setOf("0050", "0056")): AIPocketContext {
        val prices = mapOf("0050" to 100.0, "0056" to 35.0)
        return AIPocketContext.make(holdings,
            listOf(Dividend(symbol = "0050", date = taipei(2026, 11, 20), amount = 1200.0, status = DividendStatus.PAID),
                Dividend(symbol = "0056", date = taipei(2025, 11, 1), amount = 900.0, status = DividendStatus.PAID),
                Dividend(symbol = "0056", date = taipei(2026, 12, 20), amount = 700.0, status = DividendStatus.ANNOUNCED)),
            fund = ::catalogue, value = { h -> if (h.symbol in priced) prices[h.symbol]?.times(h.shares) else null },
            amounts = amounts, now = now)
    }

    private fun body(transport: FakeTransport): JsonObject = Json.parseToJsonElement(transport.sent.single().body).jsonObject

    // MARK: What each kind sends

    @Test fun eachKindSendsItsOwnNameAndInput() = runTest {
        val usage = """"usage":{"month":"2026-12","used":4,"cap":20}"""
        val cases: List<Triple<String, String, suspend (AIClient) -> Unit>> = listOf(
            Triple("ask", """{"reply":"r"}""", { it.ask(listOf(AIChatMessage(AIChatMessage.Role.USER, "嗨")), pocket(false)) }),
            Triple("checkup", """{"summary":"s","observations":[]}""", { it.checkup(AICheckupFacts.make(pocket(false), { null }, { null }, { emptyList() }, now)) }),
            Triple("explain_dividend", """{"headline":"h"}""", { it.explainDividend(AIDividendInput("0056", "元大高股息", "季配", listOf(AIDividendInput.Notice("2026-10-22", "2026-11-13", 0.8)))) }),
            Triple("narrative", """{"title":"t","story":"s"}""", { it.narrative(AINarrativeInput("2026 年 11 月", AINarrativeInput.Card(null, 1, 0, 0, 3, null, null, emptyList()))) }),
            Triple("prospectus", """{"summary":"s"}""", { it.prospectus(AIProspectusInput("0050", "元大台灣50", "x".repeat(60))) }),
            Triple("voice_entry", """{"action":"buy"}""", { it.voiceEntry(VoiceEntry.input("買 0050", listOf("0050" to "元大台灣50"), now)) }),
        )
        for ((kind, output, call) in cases) {
            val transport = FakeTransport { FakeTransport.json(200, """{"kind":"$kind","output":$output,$usage}""") }
            call(client(transport))
            val sent = body(transport)
            assertEquals(kind, sent["kind"]!!.jsonPrimitive.content)
            assertEquals(aiToken, sent["googlePlay"]!!.jsonObject["purchaseToken"]!!.jsonPrimitive.content, kind)
            assertTrue("input" in sent, kind)
        }
    }

    @Test fun theRequestsCarryExactlyTheListedFields() = runTest {
        val transport = FakeTransport { FakeTransport.json(200, """{"output":{"reply":"好"},"usage":{"month":"2026-12","used":3,"cap":200}}""") }
        val answer = client(transport).ask(listOf(AIChatMessage(AIChatMessage.Role.USER, "我的怪獸哪一類占比最高？")), pocket(false))
        assertEquals("好", answer.output.reply)
        assertEquals(AIUsageCount("2026-12", 3, 200), answer.usage, "The answer comes back with this month's count")
        val input = body(transport)["input"]!!.jsonObject
        assertEquals(setOf("messages", "pocket"), input.keys)
        val message = input["messages"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("role", "content"), message.keys, "The id stays on the phone")
        val raw = transport.sent.single().body
        assertTrue("\"shares\":1500," in raw, "A whole number is written as the iPhone writes it: $raw")
        assertFalse("\"cost\":" in raw || "\"value\":" in raw || "dividends12Months" in raw || "fundsLeftOut" in raw, raw)

        val voice = FakeTransport { FakeTransport.json(200, """{"output":{"action":"dividend","code":"00878","amount":"x"}}""") }
        val entry = client(voice).voiceEntry(VoiceEntry.input("今天 00878 配息", listOf("00878" to "國泰永續高股息"), now))
        val sent = body(voice)["input"]!!.jsonObject
        assertEquals(setOf("transcript", "today", "funds"), sent.keys)
        assertEquals("2026-12-06", sent["today"]!!.jsonPrimitive.content)
        assertEquals(0.0, entry.output.amount, "Read leniently: a bad number is 0")
        assertNull(entry.usage)
    }

    @Test fun usageIsAskedWithoutAnInput() = runTest {
        val transport = FakeTransport { FakeTransport.json(200, """{"kind":"usage","usage":{"month":"2026-12","kinds":{"checkup":{"used":2,"cap":20}}}}""") }
        assertEquals(AIUsageCount("2026-12", 2, 20), client(transport).usage(AIKind.CHECKUP))
        val sent = body(transport)
        assertEquals("usage", sent["kind"]!!.jsonPrimitive.content)
        assertFalse("input" in sent)
    }

    @Test fun refusalsAndFailuresBecomeTheScreensWords() = runTest {
        val limit = FakeTransport { FakeTransport.json(429, """{"error":"limit","cap":60}""") }
        try { client(limit).explainDividend(AIDividendInput("0056", "", "", emptyList())); fail() } catch (e: AIError) {
            assertEquals(AIError.LimitReached(60), e)
            assertFalse(e.retries, "Next month, not 再試一次")
        }
        try { client(FakeTransport.offline()).narrative(AINarrativeInput("p", AINarrativeInput.Card(null, 0, 0, 0, 1, null, null, emptyList()))); fail() }
        catch (e: AIError) { assertEquals(AIError.Offline, e); assertTrue(e.retries) }
        val broken = FakeTransport { FakeTransport.json(200, "not json") }
        try { client(broken).checkup(AICheckupFacts.make(pocket(false), { null }, { null }, { emptyList() }, now)); fail() }
        catch (e: AIError) { assertEquals(AIError.Failed, e) }
        val none = FakeTransport { throw IOException("never") }
        try { AIClient({ "access" }, { null }, none).ask(emptyList(), pocket(false)); fail() } catch (e: AIError) { assertEquals(AIError.NotMember, e) }
        assertTrue(none.sent.isEmpty(), "Nothing is sent without 會員＋AI")
    }

    @Test fun answersMissingFieldsStillDecode() {
        val summary = AIProspectusSummary.from(Json.parseToJsonElement("""{"summary":"s","risks":[1]}""").jsonObject)
        assertTrue(summary.sections.isEmpty() && summary.risks.isEmpty())
        val explained = AIDividendExplanation.from(Json.parseToJsonElement("""{"headline":"h","terms":[{"term":"除息日"}]}""").jsonObject)
        assertEquals(emptyList(), explained.points)
        assertEquals(listOf(AIDividendExplanation.Term("除息日", "")), explained.terms)
        assertEquals(AINarrative("", "s"), AINarrative.from(Json.parseToJsonElement("""{"story":"s"}""").jsonObject))
        val checkup = AICheckupResult.from(Json.parseToJsonElement("""{"observations":[{"topic":"score","title":"t","body":"b"}]}""").jsonObject)
        assertEquals(AICheckupResult.Topic.OTHER, checkup.observations.single().kind, "An unknown topic is 其他")
    }

    // MARK: What each screen sends

    @Test fun thePocketAddsLotsTogetherAndWeighsByValue() {
        val context = pocket(amounts = true)
        assertEquals("2026-12-06", context.asOf)
        assertEquals("value", context.weightBasis)
        assertEquals(listOf("0050", "0056"), context.funds.map { it.code })
        val first = context.funds[0]
        assertEquals(1500.0, first.shares, "Two lots of 0050, one code")
        assertEquals(80_000.0, first.cost)
        assertEquals(150_000.0, first.value)
        assertEquals(0.682, first.weight, 0.0001)
        assertEquals(DexSeries.MARKET_CAP.rawValue, first.series)
        assertEquals(DexSeries.HIGH_DIVIDEND.rawValue, context.funds[1].series)
        assertEquals(1, context.dividendCount12Months, "Only the paid record of the past 12 months")
        assertEquals(1200.0, context.dividends12Months)
        assertEquals(listOf(AIPocketContext.Month("2026-11", 1200.0)), context.dividendsByMonth)
        assertEquals("0050 元大台灣50（市值型）1,500 股，占 68%，市值約 NT$150,000", context.lines.first())
        assertEquals("占比用市值計算", context.lines.last())
    }

    @Test fun withoutAmountsNoDollarFigureIsSent() {
        val context = pocket(amounts = false)
        assertFalse(context.amountsIncluded)
        assertTrue(context.funds.all { it.cost == null && it.value == null })
        assertNull(context.dividends12Months)
        assertTrue(context.dividendsByMonth.isEmpty())
        assertFalse(context.lines.joinToString().contains("NT$"))
        val sent = context.json()
        assertFalse("dividends12Months" in sent)
        assertEquals(0, sent["dividendsByMonth"]!!.jsonArray.size)
        sent["funds"]!!.jsonArray.forEach { assertFalse("cost" in it.jsonObject || "value" in it.jsonObject) }
        assertFalse("fundsLeftOut" in sent)
    }

    @Test fun aFundWithoutAPriceWeighsTheWholePocketByCost() {
        val context = pocket(amounts = true, priced = setOf("0050"))
        assertEquals("cost", context.weightBasis)
        assertEquals(0.571, context.funds[0].weight, 0.0001)
        assertNull(context.funds[1].value)
        assertEquals(60_000.0, context.funds[1].cost)
        assertEquals("占比用成本計算（有的持股還沒有價格）", context.lines.last())
    }

    @Test fun theCheckupFactsHaveNoAmountAndNoScore() {
        val components = mapOf(
            "0050" to ComponentSnapshot("0050", "2026-11-30", listOf(FundComponent("2330", "台積電", 50.0), FundComponent("2317", "鴻海", 10.0)), "test"),
            "0056" to ComponentSnapshot("0056", "2026-11-30", listOf(FundComponent("2330", "台積電", 5.0), FundComponent("2454", "聯發科", 3.0)), "test"))
        val notices = mapOf(
            "0050" to listOf(OfficialDistribution("2026-10-21", "2026-11-20", 1.0), OfficialDistribution("2026-07-17", "2026-08-12", 1.0),
                OfficialDistribution("2025-10-20", "2025-11-14", 1.0)),
            "0056" to listOf(OfficialDistribution("2026-10-22", "2026-11-13", 0.8)))
        val facts = AICheckupFacts.make(pocket(false), { if (it == "0050") 0.43 else null }, { components[it] }, { notices[it] ?: emptyList() }, now)
        assertEquals(listOf(listOf(7, 10), listOf(10)), facts.funds.map { it.payMonths }, "Only ex-dates of the past year")
        assertEquals(listOf(AICheckupFacts.MonthCount(7, 1), AICheckupFacts.MonthCount(10, 2)), facts.payMonths)
        assertEquals(listOf(AICheckupFacts.Pair("0050", "0056", 1, 5.0)), facts.overlaps)
        assertEquals(0.43, facts.weightedFeePercent!!, 0.0001)
        assertEquals(0.682, facts.feeKnownWeight, 0.0001)
        val json = facts.json().toString()
        assertFalse("cost" in json || "value\":" in json || "score" in json, json)
        assertFalse(facts.lines.joinToString().contains("NT$"))
        assertTrue("0050 × 0056：共同持股 1 檔，重疊權重約 5%" in facts.lines)
        assertTrue("有公布費用的部分（占 68%）加權費用率約 0.43%" in facts.lines)
    }

    @Test fun theDividendNoticesAreTheNewestEight() {
        assertNull(AIDividendInput.make("0056", "元大高股息", "季配", emptyList()))
        val list = (1..10).map { OfficialDistribution("2026-%02d-15".format(it), "", if (it == 10) null else 1.0) }
        val input = assertNotNull(AIDividendInput.make("0056", "元大高股息", null, list.shuffled()))
        assertEquals("", input.frequency)
        assertEquals(8, input.announcements.size)
        assertEquals("2026-10-15", input.announcements.first().exDate)
        assertEquals("2026-03-15", input.announcements.last().exDate)
        assertEquals(0.0, input.announcements.first().perShare, "Not announced yet")
        assertTrue(input.lines[1].contains("金額未公告"))
        assertTrue("\"perShare\":0" in input.json().toString())
    }

    @Test fun theStoryGetsTheReportCardButNeverTheFeeComparison() {
        val card = ReportCard("2026 年 11 月", 3_200.4, 1, 1, 2, 5, 180, listOf("領息 2 筆，來自 1 檔。"), feeSavings = 500)
        val shown = AINarrativeInput.make(card, showDividends = true)
        assertEquals("2026 年 11 月", shown.period)
        assertEquals(3_200.0, shown.card.dividends)
        assertNull(shown.card.feeSavings)
        assertFalse("feeSavings" in shown.json()["card"]!!.jsonObject)
        assertEquals(listOf("2026 年 11 月", "領息 NT$3,200", "定期定額 1 個月・對帳 1 次・新圖鑑卡 2 張", "等級 Lv.5，這段時間獲得 180 經驗", "領息 2 筆，來自 1 檔。"), shown.lines)
        val hidden = AINarrativeInput.make(card, showDividends = false)
        assertNull(hidden.card.dividends)
        assertFalse(hidden.lines.joinToString().contains("NT$"))
    }

    // MARK: The conversation (the same steps as `conversation` in plans.ts)

    @Test fun theConversationStartsWithAQuestion() {
        val turns = (0 until 13).map { AIChatMessage(if (it % 2 == 0) AIChatMessage.Role.USER else AIChatMessage.Role.ASSISTANT, "$it") }
        val sent = AskPocket.history(turns)
        assertEquals(AIChatMessage.Role.USER, sent.first().role)
        assertEquals(11, sent.size)
        assertEquals("2", sent.first().content)
        assertEquals("12", sent.last().content)
        val roles = listOf("u", "a", "u", "u", "a", "u", "a", "u", "a", "u", "a", "u")
        val unanswered = roles.mapIndexed { i, r -> AIChatMessage(if (r == "u") AIChatMessage.Role.USER else AIChatMessage.Role.ASSISTANT, "$i") }
        assertEquals((2 until 12).map { "$it" }, AskPocket.history(unanswered).map { it.content })
    }

    @Test fun theConversationIsCutAsTheServerCutsIt() {
        assertEquals(listOf(500, 11, 1_200, 6_000), listOf(AskPocket.QUESTION_LIMIT, AskPocket.TURN_LIMIT, AskPocket.REPLY_LIMIT, AskPocket.CONVERSATION_LIMIT))
        val long = (0 until 11).map {
            if (it % 2 == 0) AIChatMessage(AIChatMessage.Role.USER, "問".repeat(5_000)) else AIChatMessage(AIChatMessage.Role.ASSISTANT, "答".repeat(5_000))
        }
        val kept = AskPocket.history(long)
        val total = kept.sumOf { it.content.length }
        assertEquals(7, kept.size)
        assertEquals(4 * 500 + 3 * 1_200, total)
        assertEquals(AIChatMessage.Role.USER, kept.first().role)
        val largest = (0 until 7).map {
            if (it % 2 == 0) AIChatMessage(AIChatMessage.Role.USER, "問".repeat(500)) else AIChatMessage(AIChatMessage.Role.ASSISTANT, "答".repeat(1_200))
        }
        assertEquals(largest.map { it.content }, AskPocket.history(largest).map { it.content })
        val emoji = AskPocket.history(listOf(AIChatMessage(AIChatMessage.Role.USER, "😀".repeat(400))))
        assertEquals("😀".repeat(250), emoji.first().content, "Counted in UTF-16 units, an emoji never cut in half")
    }

    @Test fun textIsCutBetweenCharactersInUTF16Units() {
        assertEquals("說明", AIText.prefix("說明書", 2))
        assertEquals("說明書", AIText.prefix("說明書", 10))
        assertEquals("a", AIText.prefix("a😀b", 2))
        assertEquals("a😀", AIText.prefix("a😀b", 3))
        assertEquals("""{"series":"市值型","weight":0.5}""".length,
            AIText.jsonLength(kotlinx.serialization.json.buildJsonObject { put("series", kotlinx.serialization.json.JsonPrimitive("市值型")); put("weight", jsonNumber(0.5)) }))
    }

    @Test fun aBigPocketLeavesOutItsSmallestFunds() {
        val funds = (0 until 100).map {
            AIPocketContext.PocketFund("%05d".format(it), "測試用的一檔很長很長的 ETF 名稱 $it", "市值型", 1_000.0, 100_000.0, 120_000.0, (100 - it) / 5_050.0)
        }
        val whole = AIPocketContext("2026-12-06", "value", funds, listOf(AIPocketContext.Slice("市值型", 1.0)), 3, 1_200.0,
            listOf(AIPocketContext.Month("2026-11", 1_200.0)), true)
        assertTrue(AIText.jsonLength(whole.json()) > 5_000)
        val sent = whole.fitted()
        assertTrue(AIText.jsonLength(sent.json()) <= AIPocketContext.SEND_LIMIT)
        assertTrue(sent.funds.size > 10)
        assertEquals(funds.take(sent.funds.size), sent.funds, "The largest are kept")
        assertEquals(funds.size - sent.funds.size, sent.fundsLeftOut)
        val more = sent.copy(funds = funds.take(sent.funds.size + 1), fundsLeftOut = funds.size - sent.funds.size - 1)
        assertTrue(AIText.jsonLength(more.json()) > AIPocketContext.SEND_LIMIT, "As many as fit: one more would not")
        assertTrue("另有 ${funds.size - sent.funds.size} 檔占比較小的持股沒有送出（資料太長）" in sent.lines)
        assertEquals(funds.size - sent.funds.size, sent.json()["fundsLeftOut"]!!.jsonPrimitive.int)
        val small = pocket(amounts = true)
        assertEquals(small, small.fitted())
    }

    @Test fun bigCheckupFactsLeaveOutTheSmallestFundsAndTheirOverlaps() {
        val funds = (0 until 150).map { AICheckupFacts.CheckupFund("%05d".format(it), "測試用的一檔很長很長的 ETF 名稱 $it", "高股息", 0.006, 0.3, listOf(1, 4, 7, 10)) }
        val whole = AICheckupFacts("cost", funds, listOf(AIPocketContext.Slice("高股息", 1.0)),
            listOf(AICheckupFacts.Pair("00000", "00001", 3, 1.0), AICheckupFacts.Pair("00000", "00149", 2, 0.5)), 0.3, 1.0,
            listOf(1, 4, 7, 10).map { AICheckupFacts.MonthCount(it, 150) })
        val sent = whole.fitted()
        assertTrue(AIText.jsonLength(sent.json()) <= AICheckupFacts.SEND_LIMIT)
        assertEquals(funds.take(sent.funds.size), sent.funds)
        assertEquals(funds.size - sent.funds.size, sent.fundsLeftOut)
        assertEquals(listOf(whole.overlaps[0]), sent.overlaps, "An overlap naming a fund left out goes too")
        assertEquals(whole.payMonths, sent.payMonths)
    }

    // MARK: Prospectus

    @Test fun theProspectusScreenListsWhatGoesAndSortsTheAnswer() {
        val lines = ProspectusInput.lines("說明書.pdf", "", "", "字".repeat(120), pages = 80, readPages = 30, clipped = true)
        assertEquals(listOf("從「說明書.pdf」讀出的文字：第 1 到 30 頁，共 120 字（只有文字，不傳檔案本身）",
            "說明書很長，只送前 30 頁（全份 80 頁）；後面的內容不會整理到", "ETF 代號：沒有填", "不會送出：檔案、你的持股與金額、帳號名稱與 e-mail"), lines)
        assertEquals("00878", ProspectusInput.guessCode("國泰永續高股息 00878 … 00878 及 0050 … 123456789 00878B", setOf("00878", "0050")))
        assertNull(ProspectusInput.guessCode("沒有代號", setOf("0050")))
        assertEquals("0050", ProspectusInput.guessCode("0050 00878", setOf("00878", "0050")), "The first named wins a tie")

        val blocks = ProspectusLayout.blocks(AIProspectusSummary("s",
            listOf(AIProspectusSummary.Section("投資目的", "追蹤指數報酬"), AIProspectusSummary.Section("收益分配", "季配"),
                AIProspectusSummary.Section("風險說明", "產業集中"), AIProspectusSummary.Section("基金經理人", "某某")),
            listOf(AIProspectusSummary.Fee("經理費", "0.3%")), listOf("匯率風險")))
        assertEquals(listOf("投資目標", "追蹤指數", "費用", "配息政策", "主要風險", "基金經理人"), blocks.map { it.title })
        assertEquals(listOf(ProspectusLayout.MISSING), blocks[1].lines)
        assertFalse(blocks[1].found)
        assertEquals(listOf("經理費：0.3%"), blocks[2].lines)
        assertEquals(listOf("產業集中", "匯率風險"), blocks[4].lines)
    }

    // MARK: The demo

    @Test fun theDemoAnswersSayTheyAreSamplesAndNeverTouchTheNetwork() = runTest {
        val demo = AIClient({ "demo" }, { AIProof.Developer }, AIDemoTransport)
        assertTrue(demo.ask(listOf(AIChatMessage(AIChatMessage.Role.USER, "嗨")), pocket(false)).output.reply.startsWith(AIDemoTransport.MARK))
        assertTrue(demo.checkup(AICheckupFacts.make(pocket(false), { null }, { null }, { emptyList() }, now)).output.summary.startsWith(AIDemoTransport.MARK))
        assertTrue(demo.explainDividend(AIDividendInput("0056", "", "", emptyList())).output.headline.startsWith(AIDemoTransport.MARK))
        assertTrue(demo.narrative(AINarrativeInput("", AINarrativeInput.Card(null, 0, 0, 0, 1, null, null, emptyList()))).output.title.startsWith(AIDemoTransport.MARK))
        assertTrue(demo.prospectus(AIProspectusInput("0050", "", "x")).output.summary.startsWith(AIDemoTransport.MARK))
        assertTrue(demo.voiceEntry(VoiceEntry.input("x", emptyList(), now)).output.note.startsWith(AIDemoTransport.MARK))
        assertEquals(200, demo.usage(AIKind.ASK)?.cap)
        assertEquals(0, demo.usage(AIKind.CHECKUP)?.used)
    }
}
