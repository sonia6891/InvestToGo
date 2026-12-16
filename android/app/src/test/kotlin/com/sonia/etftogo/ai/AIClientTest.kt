package com.sonia.etftogo.ai

import com.sonia.etftogo.account.AuthError
import com.sonia.etftogo.account.FakeTransport
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.core.importing.PDFHoldings
import com.sonia.etftogo.core.importing.ScreenshotImport
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.ui.backup.HoldingsPdfText
import com.sonia.etftogo.ui.backup.ImportDraftText
import com.sonia.etftogo.ui.backup.ScreenshotReader
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The AI reading of 集保 PDF 匯入 against a fake network (nothing reaches etftogo-ai, no use is counted), and the words the
 * screenshot and PDF imports write. iPhone counterparts: AIClientTests, PDFHoldingsParseTests.
 */
class AIClientTest {
    private val aiToken = "tok.abcDEF_123-xyz"
    private val member = Entitlement(setOf(MembershipProducts.aiMonthly), answered = true, tokens = mapOf(MembershipProducts.aiMonthly to aiToken))

    private fun client(transport: FakeTransport, proof: AIProof? = AIProof.of(member, false), token: suspend () -> String = { "access" }) =
        AIClient(token, { proof }, transport)

    @Test fun pdfHoldingsSendsTheTextAndThePlayPurchase() = runTest {
        val transport = FakeTransport {
            FakeTransport.json(200, """{"kind":"pdf_holdings","output":{"lots":[{"code":"0050","name":"元大台灣50","shares":1000,"unitCost":0,"date":""},{"code":"00878","shares":"x"}],"notes":["第 2 頁看不清楚"]},"usage":{"month":"2026-12","used":3,"cap":20}}""")
        }
        val answer = client(transport).pdfHoldings("0050 元大台灣50 1,000", AIHoldingsSource.PDF)
        val sent = transport.sent.single()
        assertEquals("POST", sent.method)
        assertTrue(sent.url.endsWith("/functions/v1/etftogo-ai"))
        assertEquals("Bearer access", sent.headers["Authorization"])
        val body = Json.parseToJsonElement(sent.body).jsonObject
        assertEquals("pdf_holdings", body["kind"]!!.jsonPrimitive.content)
        assertEquals(aiToken, body["googlePlay"]!!.jsonObject["purchaseToken"]!!.jsonPrimitive.content)
        assertEquals(MembershipProducts.aiMonthly, body["googlePlay"]!!.jsonObject["productId"]!!.jsonPrimitive.content)
        assertEquals("pdf", body["input"]!!.jsonObject["source"]!!.jsonPrimitive.content)
        assertEquals("0050 元大台灣50 1,000", body["input"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertFalse("entitlement" in body, "No App Store field from Android")

        assertEquals(2, answer.output.lots.size, "Read leniently: a bad field is 0, the lot stays")
        assertEquals(1000.0, answer.output.lots[0].shares)
        assertEquals(0.0, answer.output.lots[1].shares)
        assertEquals(listOf("第 2 頁看不清楚"), answer.output.notes)
        assertEquals(AIUsageCount("2026-12", 3, 20), answer.usage)
    }

    @Test fun aDeveloperSendsNoPurchaseAndNobodyElseIsAsked() = runTest {
        assertEquals(AIProof.Developer, AIProof.of(Entitlement(answered = true), developer = true))
        assertNull(AIProof.of(Entitlement(setOf(MembershipProducts.pocketMonthly), answered = true,
            tokens = mapOf(MembershipProducts.pocketMonthly to aiToken)), developer = false), "怪獸會員 alone is no AI plan")

        val transport = FakeTransport { FakeTransport.json(200, """{"output":{"lots":[],"notes":[]}}""") }
        client(transport, AIProof.Developer).pdfHoldings("x", AIHoldingsSource.PDF)
        val body = Json.parseToJsonElement(transport.sent.single().body).jsonObject
        assertEquals("", body["entitlement"]!!.jsonPrimitive.content, "As iPhone: the server checks its developer list")
        assertFalse("googlePlay" in body)

        val none = FakeTransport { fail("Nothing is sent without a plan") }
        try { client(none, proof = null).pdfHoldings("x", AIHoldingsSource.PDF); fail() } catch (e: AIError) { assertEquals(AIError.NotMember, e) }
        assertTrue(none.sent.isEmpty())
    }

    @Test fun errorsSpeakTheIPhonesWords() = runTest {
        assertEquals(AIError.LimitReached(20), AIError.from(429, """{"error":"limit","cap":20}""".toByteArray()))
        assertEquals("這個月的次數用完了（每月 20 次），下個月 1 號會重新計算。", AIError.from(429, """{"error":"limit","cap":20}""".toByteArray()).message)
        assertEquals(AIError.NotMember, AIError.from(402, ByteArray(0)))
        assertEquals(AIError.NotOpen, AIError.from(500, """{"error":"ai_not_configured"}""".toByteArray()))
        assertEquals(AIError.Failed, AIError.from(500, ByteArray(0)))
        assertTrue(AIError.Offline.retries && !AIError.NotMember.retries)

        try { client(FakeTransport.offline()).pdfHoldings("x", AIHoldingsSource.PDF); fail() } catch (e: AIError) { assertEquals(AIError.Offline, e) }
        // Sent, then no answer in time: the use may have been counted. Never connected: still 「需要網路」.
        try { client(FakeTransport { throw com.sonia.etftogo.net.AnswerTimeout(java.net.SocketTimeoutException("Read timed out")) }).pdfHoldings("x", AIHoldingsSource.PDF); fail() }
        catch (e: AIError) { assertEquals(AIError.Interrupted, e) }
        try { client(FakeTransport { throw java.net.SocketTimeoutException("connect timed out") }).pdfHoldings("x", AIHoldingsSource.PDF); fail() }
        catch (e: AIError) { assertEquals(AIError.Offline, e) }
        try { client(FakeTransport { fail() }, token = { throw AuthError.Expired }).pdfHoldings("x", AIHoldingsSource.PDF); fail() }
        catch (e: AIError) { assertEquals(AIError.NotSignedIn, e) }
        try { client(FakeTransport { FakeTransport.json(200, "not json") }).pdfHoldings("x", AIHoldingsSource.PDF); fail() }
        catch (e: AIError) { assertEquals(AIError.Failed, e) }
    }

    @Test fun usageReadsTheKindsCount() = runTest {
        val transport = FakeTransport { FakeTransport.json(200, """{"kind":"usage","usage":{"month":"2026-12","kinds":{"pdf_holdings":{"used":0,"cap":20}}}}""") }
        assertEquals(AIUsageCount("2026-12", 0, 20), client(transport).usage(AIKind.PDF_HOLDINGS))
        assertEquals("usage", Json.parseToJsonElement(transport.sent.single().body).jsonObject["kind"]!!.jsonPrimitive.content)
        assertNull(client(transport).usage(AIKind.ASK))
    }

    // The screens' words

    private val funds = listOf(Fund("0050", "元大台灣50", Strategy.UNCLASSIFIED))

    @Test fun pdfScreenWords() {
        assertEquals("對帳單裡沒有讀到 ETF 名單中的代號與股數。可以請 AI 幫忙讀（會員＋AI），或按「新增一筆」自己填。", HoldingsPdfText.read(0))
        assertTrue(HoldingsPdfText.read(2).startsWith("已從對帳單讀出 2 檔 ETF 的股數"))
        val made = PDFHoldings.Picked(listOf(ScreenshotImport.Draft(symbol = "0050", shares = "1000")), left = 1)
        assertEquals("AI 讀出 1 筆，請逐筆對照對帳單確認，並填入成本。\n另有 1 筆不在 ETF 名單，沒有列出。\nAI 的提醒：看不清楚", HoldingsPdfText.ai(made, listOf("看不清楚")))
        assertEquals("AI 也沒有找到 ETF 的代號與股數，可以按「新增一筆」自己填。", HoldingsPdfText.ai(PDFHoldings.Picked(emptyList(), 0), emptyList()))
        assertTrue(HoldingsPdfText.replaceNote(true).startsWith("對帳單列出的是這個帳戶的全部庫存"))
        assertEquals("0050 元大台灣50", ImportDraftText.pdfTitle(ScreenshotImport.Draft(symbol = " 0050"), funds))
        assertEquals("新的一筆", ImportDraftText.pdfTitle(ScreenshotImport.Draft(seen = "元大"), funds))
    }

    @Test fun screenshotWords() {
        assertEquals("「元大」", ImportDraftText.title(ScreenshotImport.Draft(seen = "元大"), funds))
        assertEquals("00999 （不在 ETF 名單）", ImportDraftText.title(ScreenshotImport.Draft(symbol = "00999"), funds))
        assertEquals("截圖上的「元大」有 2 個可能，請選擇代號。", ImportDraftText.unresolved(ScreenshotImport.Draft(seen = "元大", choices = listOf("0050", "0056"))))
        assertEquals("截圖上的「某檔」對不到 ETF 名單，請填代號。", ImportDraftText.unresolved(ScreenshotImport.Draft(seen = "某檔")))
        assertEquals("1,000 股 · 每股成本 150.00 元 · 總成本 150,000 元",
            ImportDraftText.figures(ScreenshotImport.Draft(symbol = "0050", shares = "1000", cost = "150000"), null))
        assertEquals("0050 元大台灣50 · 1,000 股", ImportDraftText.describe(ScreenshotImport.Row("0050", shares = 1000.0), funds))
        val drafts = listOf(ScreenshotImport.Draft(symbol = "0050", costNote = "x"), ScreenshotImport.Draft(seen = "元大"))
        assertEquals("已從 2 張截圖讀出 2 批，請在上方逐筆對照確認。同一檔分批買進的會分列，匯入時再依現股／融資合併。\n" +
            "其中 1 批的成本看不出是每股價格還是總金額，已留空待確認。\n其中 1 批只辨識出名稱，請選擇或填入代號。\n有 1 張圖片無法辨識。",
            ImportDraftText.readNotes(2, drafts, 0, 1))
        assertTrue(ImportDraftText.readNotes(1, emptyList(), 0, 0)!!.startsWith("截圖裡沒有找到 ETF 名單中的代號或名稱"))
        assertNull(ImportDraftText.readNotes(0, emptyList(), 0, 0))
    }

    @Test fun mlKitBoxesBecomeVisionBoxes() {
        // A line across the top of a 1000×2000 screenshot: Vision's origin is the bottom left.
        val box = ScreenshotReader.normalised(100, 200, 600, 260, 1000.0, 2000.0)
        assertEquals(0.1, box.x, 1e-9)
        assertEquals(0.87, box.y, 1e-9)
        assertEquals(0.5, box.width, 1e-9)
        assertEquals(0.03, box.height, 1e-9)
        assertIs<Double>(box.midY)
    }
}
