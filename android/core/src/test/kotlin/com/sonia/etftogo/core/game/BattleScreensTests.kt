package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Strategy
import java.io.File
import java.time.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ports of NicknameRulesTests.swift, BattleViewModelTests.swift and BattleBackendTests.swift's server objects. */
class BattleScreensTests {
    @BeforeTest fun loadWords() { NicknameRules.load(File("../../App/Battle/nickname-blocklist.json").readBytes()) }

    // MARK: Nickname

    @Test fun nicknameContractVectors() {
        val passing = listOf("小存" to "小存", "\u3000ＡＢ\u3000" to "AB", "A  B" to "A B", "🐉存股" to "🐉存股", "存股獸迷" to "存股獸迷", "8787" to "8787")
        for ((raw, folded) in passing) {
            assertNull(NicknameRules.problem(raw), raw)
            assertEquals(folded, NicknameRules.fold(raw), raw)
        }
        val refused = listOf(
            "a" to NicknameRules.Problem.NICKNAME_LENGTH, "12345678901" to NicknameRules.Problem.NICKNAME_LENGTH,
            "  " to NicknameRules.Problem.NICKNAME_LENGTH, "小\u200B存" to NicknameRules.Problem.NICKNAME_CHARS,
            "\tAB" to NicknameRules.Problem.NICKNAME_CHARS, "Ａｄｍｉｎ" to NicknameRules.Problem.NICKNAME_BLOCKED,
            "a d m i n" to NicknameRules.Problem.NICKNAME_BLOCKED, "幹你娘" to NicknameRules.Problem.NICKNAME_BLOCKED,
            "存股獸" to NicknameRules.Problem.NICKNAME_BLOCKED, "87" to NicknameRules.Problem.NICKNAME_BLOCKED,
        )
        for ((raw, problem) in refused) assertEquals(problem, NicknameRules.problem(raw), raw)
    }

    @Test fun foldingAndKey() {
        assertEquals("小 存", NicknameRules.fold("\u00A0小\u2003\u2003存\u00A0"))
        assertEquals("ABC123!", NicknameRules.fold("ＡＢＣ１２３！"))
        assertEquals("", NicknameRules.fold("   "))
        assertEquals(2, NicknameRules.fold("e\u0301").codePointCount(0, NicknameRules.fold("e\u0301").length))
        assertEquals("admin", NicknameRules.key("A-d.M i·N"))
        assertEquals("小存2026", NicknameRules.key("小存_2026!"))
        assertEquals("\u00C9cole", NicknameRules.key("\u00C9COLE"))
        assertNull(NicknameRules.problem("1234567890"))
        assertEquals(NicknameRules.Problem.NICKNAME_LENGTH, NicknameRules.problem("小"))
        assertEquals("暱稱要 2–10 個字。", NicknameRules.message(NicknameRules.Problem.NICKNAME_LENGTH))
        assertEquals("暱稱裡有不能用的符號。", NicknameRules.message(NicknameRules.Problem.NICKNAME_CHARS))
        assertEquals("這個暱稱不能用，換一個吧。", NicknameRules.message(NicknameRules.Problem.NICKNAME_BLOCKED))
    }

    @Test fun bundledListAndExactWords() {
        val words = NicknameRules.words
        assertEquals(81, words.contains.size)
        assertEquals(7, words.exact.size)
        for (word in words.contains + words.exact) assertEquals(word, NicknameRules.key(word), word)
        assertEquals(NicknameRules.Problem.NICKNAME_BLOCKED, NicknameRules.problem("System"))
        assertNull(NicknameRules.problem("systems"))
    }

    @Test fun suggestionFitsTheLength() {
        assertEquals("王小明", NicknameRules.suggestion("  王小明 "))
        assertEquals("John Apple", NicknameRules.suggestion("John Appleseed"))
        assertEquals("Anna Mari", NicknameRules.suggestion("Anna Mari Lopez"))
    }

    // MARK: Replay

    private fun reference(): BattleResult = Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, Battle.seed(Battle.demoSeed)!!)!!

    @Test fun replayHasAFramePerEventFromOurSide() {
        val result = reference()
        val script = assertNotNull(BattleReplayScript.of(Battle.demoRecord(Instant.now())))
        assertEquals(BattleSide.A, script.mySide)
        assertEquals(result.events.size, script.frames.size)
        assertEquals(1, script.frames.count { it.finished })
        val first = script.frames.first()
        assertEquals("第 1 回合：你的 0050 對上對手的 0056，0056 先出手（速度一樣，看運氣）", first.caption)
        val last = script.frames.last()
        assertEquals(3, last.winsA); assertEquals(2, last.winsB)
        assertEquals("對戰結束：你贏了！", last.caption)
        assertEquals(0.0, last.duration)
    }

    @Test fun replayFollowsReferenceBattleOnesFirstRound() {
        val script = BattleReplayScript.of(Battle.demoRecord(Instant.now()))!!
        val hit = script.frames[1]
        assertEquals(BattleSide.B, hit.attacker)
        assertEquals(25, hit.hpA); assertEquals(30, hit.hpB)
        assertEquals(ReplayFrame.Popup(BattleSide.A, "-5"), hit.popup)
        assertTrue(hit.caption.startsWith("0056 第 1 擊，造成 5 點傷害"), hit.caption)
        val heal = script.frames[11]
        assertEquals(ReplayFrame.Popup(BattleSide.B, "+3"), heal.popup)
        assertEquals(listOf("回氣"), heal.moves)
        assertEquals("0056 回氣，體力回復 3", heal.caption)
        assertEquals("第 1 回合你拿下，比數 1:0", script.frames[12].caption)
        assertEquals(2, script.frames[13].round)
        val other = BattleReplayScript.of(reference(), BattleSide.B)!!
        assertEquals("第 1 回合對手拿下，比數 0:1", other.frames[12].caption)
        assertEquals("對戰結束：這次輸了，再接再厲", other.frames.last().caption)
        assertNull(BattleReplayScript.of(Battle.demoRecord(Instant.now()).copy(seed = "zz")))
    }

    @Test fun hintsAndMovesOnce() {
        assertEquals("剋！", BattleReplayScript.hint(170))
        assertEquals("被剋", BattleReplayScript.hint(75))
        assertNull(BattleReplayScript.hint(100))
        val hit = BattleEvent.Hit(1, BattleSide.A, 3, 9, 150, 100, listOf(BattleMove.CHARGE, BattleMove.PIERCE),
            listOf(BattleMove.INTIMIDATE, BattleMove.CHARGE), 30, 21)
        val frame = BattleReplayScript.makeFrames(listOf(hit), BattleSide.A).single()
        assertEquals(listOf("蓄力", "穿透", "威嚇"), frame.moves)
        assertEquals(ReplayFrame.Popup(BattleSide.B, "-9"), frame.popup)
    }

    // MARK: Deck

    @Test fun deckRules() {
        val available = listOf("0050", "0056", "006208", "00878", "00713", "00679B")
        assertEquals(listOf("0056"), BattleDeck.prefill("0056", listOf("0050"), available))
        assertEquals(emptyList(), BattleDeck.prefill("9999", listOf("0050"), available))
        assertEquals(listOf("0056", "0050", "006208", "00878", "00713"),
            BattleDeck.prefill(null, listOf("0056", "0050", "0056", "9999", "006208", "00878", "00713", "00679B"), available))
        val game = GameState(cardTraining = mapOf("0050" to CardTraining(level = 3, alloc = StatAllocation(atk = 2))))
        val codes = listOf("0050", "0056", "006208", "00878", "00713")
        val deck = assertNotNull(BattleDeck.deck(codes, game) { DexSeries.MARKET_CAP })
        assertEquals(listOf(1, 2, 3, 4, 5), deck.map { it.order })
        assertEquals(3, deck.first().level)
        assertNull(BattleDeck.deck(codes.take(4), game) { DexSeries.MARKET_CAP })
        assertEquals(listOf("0056", "0050"), BattleDeck.move(listOf("0050", "0056"), "0056", -1))
        assertEquals(listOf("0050"), BattleDeck.toggle(listOf("0050", "0056"), "0056"))
        assertEquals(codes, BattleDeck.toggle(codes, "00679B"))
    }

    @Test fun candidates() {
        val funds = listOf(Fund("0056", "元大高股息", Strategy.INCOME), Fund("0050", "元大台灣50", Strategy.SAVING),
            Fund("0050", "元大台灣50", Strategy.SAVING), Fund("bad code", "壞代號", Strategy.SAVING), Fund("006208", "富邦台50", Strategy.SAVING))
        val now = Instant.now()
        val collected = mapOf("0050" to now, "0056" to now, "bad code" to now, "00878" to now)
        assertEquals(listOf("0050", "0056"), BattleDeck.candidates(collected, funds).map { it.id })
    }

    @Test fun codesDaysScoresDates() {
        assertEquals("123567", BattleDeck.codeDigits("12a3４5678"))
        assertTrue(BattleDeck.isCode("123456"))
        assertTrue(!BattleDeck.isCode("１２３４５６"))
        val now = Instant.ofEpochSecond(1_000_000)
        assertEquals(7, BattleDeck.daysLeft(now.plusSeconds(7 * 86_400), now))
        assertEquals(7, BattleDeck.daysLeft(now.plusMillis((6.1 * 86_400_000).toLong()), now))
        assertEquals(1, BattleDeck.daysLeft(now.plusSeconds(1), now))
        assertEquals(0, BattleDeck.daysLeft(now.minusSeconds(60), now))
        val record = Battle.demoRecord(Instant.now())
        assertEquals("贏 3:2", BattleDeck.outcome(record))
        assertEquals("輸 2:3", BattleDeck.outcome(record.copy(mySide = BattleSide.B)))
        assertEquals("1970/01/01 08:00", BattleDeck.dateText(Instant.EPOCH))
    }

    @Test fun wordsAndLinks() {
        assertEquals("我在存股獸向你發出卡牌挑戰！挑戰碼 123456，7 天內有效。打開存股獸 › 對戰 › 輸入挑戰碼就能應戰：etftogo://battle?code=123456",
            BattleDeck.shareText("123456"))
        assertEquals("收集 5 張圖鑑卡才能組牌組（目前 3 張）", BattleText.collectMore(3))
        assertEquals("123456", BattleDeck.codeFromLink("etftogo://battle?code=123456"))
        assertEquals("123456", BattleDeck.codeFromLink("ETFTOGO://Battle?x=1&code=123456"))
        assertNull(BattleDeck.codeFromLink("etftogo://lobby?code=123456"))
        assertNull(BattleDeck.codeFromLink("etftogo://battle?code=12345"))
        assertNull(BattleDeck.codeFromLink("etftogo://battle?code=%EF%BC%91%EF%BC%92%EF%BC%93%EF%BC%94%EF%BC%95%EF%BC%96"))
        assertNull(BattleDeck.codeFromLink("https://battle?code=123456"))
        val order = BattleText.wheelOrder
        for (i in order.indices) assertEquals(order[(i + 1) % order.size], order[i].counters)
        assertEquals("相剋輪：市值型剋主題，主題剋高股息，高股息剋債券，債券剋市值型", BattleText.wheelSpoken)
    }

    // MARK: Server objects

    private fun deckJSON(deck: List<DeckCard>) = deck.joinToString(",", "[", "]") { DeckCardSerializer.toJson(it).toString() }

    private fun battleJSON(done: Boolean, side: String = "a"): ByteArray {
        val deckB = if (done) deckJSON(Battle.demoDeckB) else "null"
        val text = """{"id":"4F0C2B9A-1111-4000-8000-00000000AB12","code":"654321","status":"${if (done) "done" else "waiting"}",
            "side":"$side","challenger":"小明","opponent":${if (done) "\"阿股\"" else "null"},
            "deck_a":${deckJSON(Battle.demoDeckA)},"deck_b":$deckB,"seed":${if (done) "\"0123456789abcdef\"" else "null"},
            "created_at":"2026-12-06T04:00:00Z","expires_at":"2026-12-13T04:00:00Z",
            "accepted_at":${if (done) "\"2026-12-07T09:30:00.123456Z\"" else "null"}}"""
        return """{"ok":true,"battle":$text}""".toByteArray()
    }

    @Test fun serverBattles() {
        val waiting = BattleWire.one(battleJSON(false))
        assertEquals(ServerBattle.Status.WAITING, waiting.status)
        assertNull(waiting.deckB); assertNull(waiting.acceptedAt)
        assertEquals(Instant.parse("2026-12-13T04:00:00Z"), waiting.expiresAt)
        assertNull(waiting.record())
        val done = BattleWire.one(battleJSON(true))
        val record = assertNotNull(done.record())
        assertEquals("4f0c2b9a-1111-4000-8000-00000000ab12", record.id)
        assertEquals("阿股", record.opponent)
        assertEquals(3, record.winsA); assertEquals(2, record.winsB)
        assertEquals(Instant.parse("2026-12-07T09:30:00Z").epochSecond, record.playedAt.epochSecond)
        val b = BattleWire.one(battleJSON(true, "b")).record()!!
        assertEquals("小明", b.opponent)
        assertTrue(!b.won)
    }

    @Test fun repliesAndProblems() {
        val preview = """{"ok":true,"challenge":{"code":"123456","challenger":"小存","expires_at":"2026-12-13T04:00:00Z",
            "cards":[{"code":"0056","series":"highDividend"},{"code":"00881","series":"theme"},{"code":"00999","series":"dragon"}]}}"""
        val challenge = BattleWire.challenge(preview.toByteArray())
        assertEquals(listOf(DexSeries.HIGH_DIVIDEND, DexSeries.THEME, null), challenge.cards.map { it.dexSeries })
        assertNull(BattleWire.nickname("""{"ok":true,"nickname":null}""".toByteArray()))
        assertEquals("小明", BattleWire.nickname("""{"ok":true,"nickname":"小明"}""".toByteArray()))
        assertFailsWith<BattleTransportError.Server> { BattleWire.one("{}".toByteArray()) }
        val item = { id: String, series: String ->
            val cards = deckJSON(Battle.demoDeckA).replace("\"marketCap\"", "\"$series\"")
            """{"id":"$id","code":"123456","status":"waiting","side":"a","challenger":"小明","opponent":null,"deck_a":$cards,
                "deck_b":null,"seed":null,"created_at":"2026-12-06T04:00:00Z","expires_at":"2026-12-13T04:00:00Z","accepted_at":null}"""
        }
        val list = """{"ok":true,"battles":[${item("one", "marketCap")},${item("later", "dragon")},${item("two", "marketCap")}]}"""
        assertEquals(listOf("one", "two"), BattleWire.list(list.toByteArray()).map { it.id })
        assertNull(BattleWire.problem(200, ByteArray(0)))
        assertEquals(BattleTransportError.Unauthorized, BattleWire.problem(401, """{"error":"x"}""".toByteArray()))
        assertEquals(BattleTransportError.Server(BattleText.notOpen), BattleWire.problem(404, """{"message":"Requested function was not found"}""".toByteArray()))
        assertEquals(BattleTransportError.Server("這個挑戰已經有人應戰了。"), BattleWire.problem(409, """{"error":"這個挑戰已經有人應戰了。"}""".toByteArray()))
        assertEquals(BattleTransportError.Server("對戰伺服器暫時無法使用（502），請稍後再試。"), BattleWire.problem(502, ByteArray(0)))
        val body = BattleWire.body("issue", deck = Battle.demoDeckA)
        assertTrue(body.startsWith("""{"action":"issue","deck":[{"code":"0050","order":1,"series":"marketCap","level":1,"alloc":"""), body)
        assertTrue("lv10" !in body)
    }
}
