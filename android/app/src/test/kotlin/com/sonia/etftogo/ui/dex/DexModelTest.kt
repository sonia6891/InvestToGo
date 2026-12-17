package com.sonia.etftogo.ui.dex

import com.sonia.etftogo.core.game.BattleMoves
import com.sonia.etftogo.core.game.BattleStat
import com.sonia.etftogo.core.game.CardTraining
import com.sonia.etftogo.core.game.Dex
import com.sonia.etftogo.core.game.DexCardStage
import com.sonia.etftogo.core.game.DexCharacters
import com.sonia.etftogo.core.game.DexFacts
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.game.FundVisit
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.MonsterGrowth
import com.sonia.etftogo.core.game.MonsterStage
import com.sonia.etftogo.core.game.StatAllocation
import com.sonia.etftogo.core.game.counters
import com.sonia.etftogo.core.game.deckCard
import com.sonia.etftogo.core.game.seriesProgress
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.AnnualExpense
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.data.DexRevealItem
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dex's view state, as iPhone Tests/DexBookTests, DexCardTests and DexRevealTests check it. */
class DexModelTest {
    private val now = Instant.parse("2026-11-12T04:00:00Z")
    private val advice = listOf("推薦", "建議", "最好", "必買", "適合", "值得", "首選")

    private fun fund(id: String, name: String, strategy: Strategy = Strategy.SAVING) = Fund(id, name, strategy)

    /** A catalogue that dropped 0050 and lists the new 009999. */
    private val listing = listOf(fund("006208", "富邦台50"), fund("009999", "新上市台灣50"), fund("0056", "元大高股息", Strategy.INCOME))
    private val collected = mapOf("0050" to now, "009999" to now, "ZZZ1" to now)

    // MARK: 收藏冊

    @Test
    fun shelvesHoldTheSeriesMembersNumberedInCodeOrder() {
        assertEquals(DexSeries.MARKET_CAP, DexSeries.bundledSeries["0050"], "The bundled catalogue places the delisted 0050")
        val asked = mutableListOf<String>()
        val shelves = DexBook.shelves(listing, collected) { code -> asked += code; Fund(code, "記得的名字", Strategy.UNCLASSIFIED) }
        assertEquals(DexSeries.entries.toList(), shelves.map { it.series })
        val cap = shelves.first { it.series == DexSeries.MARKET_CAP }
        assertEquals(listOf("0050", "006208", "009999"), cap.slots.map { it.id })
        assertEquals(listOf(1, 2, 3), cap.slots.map { it.number })
        assertEquals(listOf(true, false, false), cap.slots.map { it.delisted })
        assertEquals(listOf(true, false, true), cap.slots.map { it.collected })
        assertEquals("記得的名字", cap.slots[0].fund.name)
        assertEquals("富邦台50", cap.slots[1].fund.name)
        assertEquals(listOf("0050"), asked, "Only a card the catalogue dropped is asked of the store")
        assertEquals(2, cap.got)
        assertEquals(3, cap.total)
        assertFalse(cap.complete)
        assertEquals(listOf("0056"), shelves.first { it.series == DexSeries.HIGH_DIVIDEND }.slots.map { it.id })

        val game = GameState(collected = collected)
        for (shelf in shelves) {
            val (got, total) = game.seriesProgress(shelf.series, listing)
            assertEquals(got, shelf.got, shelf.series.rawValue)
            assertEquals(total, shelf.total, shelf.series.rawValue)
        }
        val (got, total) = DexBook.count(listing, collected)
        assertEquals(2, got)
        assertEquals(4, total, "ZZZ1 sits on no shelf")
        assertEquals(shelves.sumOf { it.got }, got)
        assertEquals(shelves.sumOf { it.total }, total)
        assertEquals("已收集 2 / 4", DexBook.countText(got, total))
        assertEquals("我的圖鑑 2 / 4　›", DexBook.linkText(got, total))
    }

    @Test
    fun collectedSlotsCarryTheirStageAndCountLitAndFoil() {
        val stages = mapOf("006208" to DexCardStage.FOIL, "009999" to DexCardStage.LIT)
        val shelves = DexBook.shelves(listing, mapOf("006208" to now, "009999" to now, "0056" to now), stage = { stages[it] }) {
            Fund(it, it, Strategy.UNCLASSIFIED)
        }
        val cap = shelves.first { it.series == DexSeries.MARKET_CAP }
        assertEquals(listOf(DexCardStage.FOIL, DexCardStage.LIT), cap.slots.map { it.stage })
        assertEquals(DexCardStage.SHADOW, shelves.first { it.series == DexSeries.HIGH_DIVIDEND }.slots[0].stage, "A collected card with no stage is a shadow")
        assertEquals(2, cap.lit, "Foil counts as lit too")
        assertEquals(1, cap.foil)
        assertEquals("點亮 2・閃卡 1", DexBook.litText(2, 1))
        assertNull(DexBook.shelves(listing, emptyMap()) { Fund(it, it, Strategy.UNCLASSIFIED) }.first().slots.first().stage, "Not collected: no stage")
    }

    @Test
    fun shelfIsCompleteOnlyWhenEveryCardIsIn() {
        val shelves = DexBook.shelves(listing, mapOf("006208" to now, "009999" to now)) { Fund(it, it, Strategy.UNCLASSIFIED) }
        assertTrue(shelves.first { it.series == DexSeries.MARKET_CAP }.complete)
        assertFalse(shelves.first { it.series == DexSeries.HIGH_DIVIDEND }.complete)
        val bond = shelves.first { it.series == DexSeries.BOND }
        assertEquals(0, bond.total)
        assertFalse(bond.complete, "Nothing to collect is not 收齊")
    }

    @Test
    fun searchFindsCodeNameAndCollectedCharacterOnly() {
        val leveraged = DexBookSlot(fund("00631L", "元大台灣50正2", Strategy.RISK), 1, collected = false, delisted = false)
        assertTrue(DexBook.matches(leveraged, ""))
        assertTrue(DexBook.matches(leveraged, "   "))
        assertTrue(DexBook.matches(leveraged, "  00631 "))
        assertTrue(DexBook.matches(leveraged, "00631l"), "Case is ignored")
        assertTrue(DexBook.matches(leveraged, "正2"))
        assertFalse(DexBook.matches(leveraged, "0056"))
        val character = DexCharacters.name("0050")
        assertTrue(character != null, "The bundle names 0050's character")
        val unseen = DexBookSlot(fund("0050", "元大台灣50"), 1, collected = false, delisted = false)
        val seen = unseen.copy(collected = true)
        assertFalse(DexBook.matches(unseen, character!!), "A card not collected keeps its character a surprise")
        assertTrue(DexBook.matches(seen, character))
    }

    @Test
    fun filtersKeepNumbersAndSayWhyAShelfIsEmpty() {
        val shelves = DexBook.shelves(listing, collected) { Fund(it, it, Strategy.UNCLASSIFIED) }
        val cap = shelves.first { it.series == DexSeries.MARKET_CAP }
        assertEquals(listOf(3), DexBook.visible(cap, onlyCollected = false, query = "009999").map { it.number })
        assertEquals(listOf(1, 3), DexBook.visible(cap, onlyCollected = true, query = "").map { it.number })
        assertTrue(DexBook.visible(shelves.first { it.series == DexSeries.HIGH_DIVIDEND }, onlyCollected = true, query = "").isEmpty())
        assertEquals("這個系列還沒有收集的卡。", DexBook.emptyText(true))
        assertEquals("這個系列目前沒有 ETF。", DexBook.emptyText(false))
        assertEquals("No.003", DexBook.slotNumber(3))
        assertTrue(DexBook.footnote.contains("持有滿 90 天變成閃卡"))
    }

    // MARK: The card's words

    @Test
    fun skillLineIsPlainFactsWithoutAdvice() {
        val funds = listOf(
            fund("0050", "元大台灣50"),
            fund("0056", "元大高股息", Strategy.INCOME),
            Fund("00679B", "元大美債20年", Strategy.UNCLASSIFIED, fundType = "國外成分證券指數股票型基金(債券)"),
            fund("00631L", "元大台灣50正2", Strategy.RISK),
            fund("00400A", "主動國泰動能高息", Strategy.INCOME),
        )
        for (f in funds) {
            val line = DexText.skill(f, null)
            advice.forEach { assertFalse(line.contains(it), "${f.id}: $line") }
            assertTrue(line.endsWith("。"))
        }
        assertEquals("依市值挑選大型公司，一次買進一籃股票；年度費用尚未公布。", DexText.skill(funds[0], null))
        assertTrue(DexText.skill(funds[2], null).startsWith("以債券為主"))
        assertTrue(DexText.skill(funds[3], null).startsWith("每天追蹤指數漲跌的倍數"))
        assertTrue(DexText.skill(funds[4], null).startsWith("由經理人主動挑選持股；挑選配息較高的股票"))
    }

    @Test
    fun barsNameFeeAndHistoryAsFactsAndShowDashWhenMissing() {
        val f = Fund("0050", "元大台灣50", Strategy.SAVING, listingDate = "2003-06-30")
        val other = fund("0056", "元大高股息", Strategy.INCOME)
        val facts = DexFacts(feeRate = mapOf("0050" to 0.22, "0056" to 0.6),
            listed = mapOf("0050" to DataChecks.date("2003-06-30")!!, "0056" to DataChecks.date("2007-12-26")!!))
        val bars = DexText.bars(Dex.stats(f, listOf(f, other), facts), f, facts, now)
        assertEquals(listOf("fee", "size", "yield", "volatility", "history"), bars.map { it.id })
        assertEquals(listOf("低費用", "規模", "殖利率", "波動", "上市時間"), bars.map { it.title })
        assertEquals(DexBar("fee", "低費用", 10, "0.22%"), bars[0])
        assertEquals(DexBar("history", "上市時間", 10, "23 年"), bars[4])
        bars.subList(1, 4).forEach { assertEquals(0, it.blocks); assertEquals("—", it.value) }
        val young = DexText.bars(Dex.stats(other, listOf(f, other), facts), other, facts, now)
        assertEquals(5, young[0].blocks); assertEquals(5, young[4].blocks)
        assertEquals("低費用 10 格，共 10 格", DexText.barSpoken(bars[0]))
        assertEquals("規模 沒有資料", DexText.barSpoken(bars[1]))
    }

    @Test
    fun sizeReadsInYiAndZhao() {
        assertEquals("2.63 兆", DexText.size(26332.0))
        assertEquals("7,703 億", DexText.size(7703.0))
        assertEquals("44 億", DexText.size(44.4))
        assertEquals("0.5 億", DexText.size(0.53))
    }

    @Test
    fun snapshotBarsAndAYoungFund() {
        val old = fund("0050", "元大台灣50")
        val young = fund("00999A", "主動測試", Strategy.UNCLASSIFIED)
        val facts = DexFacts(
            listed = mapOf("0050" to DataChecks.date("2003-06-30")!!, "00999A" to DataChecks.date("2026-06-01")!!),
            aum = mapOf("0050" to 26332.0, "00999A" to 12.0), yield = mapOf("0050" to 1.61), volatility = mapOf("0050" to 18.2),
        )
        val bars = DexText.bars(Dex.stats(old, listOf(old, young), facts), old, facts, now)
        assertEquals(listOf("2.63 兆", "1.61%", "18.2%"), bars.subList(1, 4).map { it.value })
        val fresh = DexText.bars(Dex.stats(young, listOf(old, young), facts), young, facts, now)
        assertEquals(listOf("12 億", "未滿 1 年", "未滿 1 年"), fresh.subList(1, 4).map { it.value })
    }

    @Test
    fun skillFactsArePlainFacts() {
        val f = Fund("0050", "元大台灣50", Strategy.SAVING, fundType = "國內成分證券指數股票型基金", listingDate = "2003-06-30")
        val rows = DexText.skillFacts(f, null, null, null)
        assertEquals(listOf("style", "asset", "region"), rows.map { it.id }.take(3))
        assertEquals("risk", rows.last().id)
        assertEquals("被動式：照指數的規則配置持股", rows.first { it.id == "style" }.value)
        assertEquals("年度費用尚未公布", rows.first { it.id == "fee" }.value)
        assertEquals("2003/06/30", rows.first { it.id == "listed" }.value)
        assertEquals("元大投信", rows.first { it.id == "issuer" }.value)
        assertNull(rows.firstOrNull { it.id == "holders" })
        assertNull(rows.firstOrNull { it.id == "structure" })
        assertEquals("4,121,503 人（截至 2026-12-03）", DexText.skillFacts(f, null, 4_121_503, "2026-12-03").first { it.id == "holders" }.value)
        assertEquals("4,121,503 人", DexText.skillFacts(f, null, 4_121_503, null).first { it.id == "holders" }.value)
        assertEquals("槓桿型", DexText.skillFacts(fund("00631L", "元大台灣50正2", Strategy.RISK), null, null, null).first { it.id == "structure" }.value)
        assertEquals("主動式：由經理人挑選持股", DexText.skillFacts(fund("00400A", "主動國泰動能高息", Strategy.INCOME), null, null, null).first { it.id == "style" }.value)
        rows.forEach { row -> advice.forEach { assertFalse(row.value.contains(it), "${row.id}: ${row.value}") } }
    }

    @Test
    fun feePartsAddUpToTheTotal() {
        fun expense(management: Double, custody: Double, total: Double) = AnnualExpense("0050", "12345678", "元大台灣卓越50基金", 2025, 0.01, 0.02, 0.0,
            management, custody, 0.0, 0.05, total)
        assertEquals("2025 年總費用率 0.22%（經理費 0.11%、保管費 0.03%、交易成本與其他 0.08%）", DexText.feeParts(expense(0.11, 0.03, 0.22)))
        assertEquals("2025 年總費用率 0.34%（經理費 0.3%、保管費 0.04%）", DexText.feeParts(expense(0.3, 0.04, 0.34)))
        assertEquals("2025 年總費用率 0.33%（經理費 0.3%、保管費 0.04%）", DexText.feeParts(expense(0.3, 0.04, 0.33)))
    }

    @Test
    fun riskStarsFollowTheAssetType() {
        assertEquals(5, DexText.riskStars(fund("00631L", "元大台灣50正2", Strategy.RISK)))
        assertEquals(3, DexText.riskStars(fund("00679B", "元大美債20年", Strategy.UNCLASSIFIED)))
        assertEquals(4, DexText.riskStars(Fund("0050", "元大台灣50", Strategy.SAVING, fundType = "國內成分證券指數股票型基金")))
    }

    @Test
    fun footnoteNamesTheDataDayAndNeverRecommends() {
        val snapshot = DexSnapshot.bundled!!
        val note = DexCardText.footnote(snapshot)
        assertTrue(note.contains("截至 ${snapshot.asOf}"))
        assertTrue(note.contains("受益人數"))
        assertFalse(DexCardText.footnote(null).contains("截至"))
        val rest = note.replace("不是評分或推薦", "")
        listOf("推薦", "建議", "適合").forEach { assertFalse(rest.contains(it), it) }
        advice.forEach { assertFalse(DexCardPanel.noStory.contains(it)) }
    }

    @Test
    fun eachSeriesHasItsOwnColour() {
        val hues = DexSeries.entries.map { it.hue }
        assertEquals(hues.size, hues.toSet().size)
    }

    // MARK: Deck and pager

    @Test
    fun deckIsTheCollectedCardsInCodeOrderPlusTheOpenedAndShownOnes() {
        assertEquals(listOf("0050", "0056", "00878"), DexPager.deck(setOf("00878", "0050"), opened = "0056", showing = "0056"))
        assertEquals(listOf("0050", "00878"), DexPager.deck(setOf("00878", "0050"), opened = "0050", showing = "00878"), "No duplicates")
        assertEquals(listOf("0056"), DexPager.deck(emptySet(), opened = "0056", showing = "0056"))
    }

    @Test
    fun pagerStopsAtBothEndsAndNeverWraps() {
        val deck = listOf("0050", "0056", "00878")
        assertEquals("0056", DexPager.step(deck, "0050", 1))
        assertEquals("0050", DexPager.step(deck, "0056", -1))
        assertNull(DexPager.step(deck, "00878", 1), "No wrap past the last")
        assertNull(DexPager.step(deck, "0050", -1), "No wrap before the first")
        assertNull(DexPager.step(deck, "9999", 1))
        assertEquals(false to true, DexPager.arrows(0, 3))
        assertEquals(true to true, DexPager.arrows(1, 3))
        assertEquals(true to false, DexPager.arrows(2, 3))
        assertEquals(false to false, DexPager.arrows(0, 1))
        assertEquals("第 1 張，共 359 張", DexPager.pageText(0, 359))
    }

    @Test
    fun swipeNeedsAClearSidewaysDrag() {
        assertEquals(1, DexPager.swipe(-80f, 10f), "Left drag: next card")
        assertEquals(-1, DexPager.swipe(80f, 10f), "Right drag: previous card")
        assertEquals(0, DexPager.swipe(50f, 0f), "Too short")
        assertEquals(0, DexPager.swipe(70f, 90f), "More down than sideways")
    }

    @Test
    fun headerBarIsTheCollectedShare() {
        assertEquals(0.06, DexPager.collected(3, 50), 0.0001)
        assertEquals(1.0, DexPager.collected(50, 50))
        assertEquals(0.0, DexPager.collected(0, 0))
        assertEquals(1.0, DexPager.collected(7, 5))
    }

    @Test
    fun threeTabsInTheApprovedOrder() {
        assertEquals(listOf("特質", "特技", "對戰數值"), DexCardPanel.entries.map { it.title })
        assertEquals(listOf("story", "skill", "battle"), DexCardPanel.entries.map { it.rawValue })
    }

    // MARK: Battle numbers

    @Test
    fun battleInfoIsTheDeckCard() {
        val fresh = DexBattleInfo.make("0050", GameState(), listed = true, series = DexSeries.MARKET_CAP)!!
        assertFalse(fresh.collected)
        assertEquals(1, fresh.card.level)
        assertEquals(listOf(10, 10, 30, 10), BattleStat.entries.map { fresh.card.alloc.value(it) })
        assertEquals(listOf(BattleMoves.primary("0050")), fresh.moves)
        assertFalse(fresh.enhanced)
        assertNull(DexBattleInfo.make("0050", GameState(), listed = false, series = DexSeries.MARKET_CAP))
        assertNull(DexBattleInfo.make("AB-1", GameState(), listed = true, series = DexSeries.THEME))
        val game = GameState(collected = mapOf("0050" to now), cardTraining = mapOf("0050" to CardTraining(level = 5, alloc = StatAllocation(atk = 3, hp = 1))))
        val trained = DexBattleInfo.make("0050", game, listed = true, series = DexSeries.MARKET_CAP)!!
        assertTrue(trained.collected)
        assertEquals(game.deckCard("0050", 1, DexSeries.MARKET_CAP), trained.card)
        assertEquals(16, trained.card.alloc.value(BattleStat.ATK))
        assertEquals(36, trained.card.alloc.value(BattleStat.HP))
        assertTrue(trained.enhanced)
        assertTrue(DexBattleInfo.showsButtons(game.collected, "0050"))
        assertFalse(DexBattleInfo.showsButtons(emptyMap(), "0050"))
        advice.forEach { assertFalse(DexBattleInfo.notCollected.contains(it)); assertFalse(DexBattleInfo.unavailable.contains(it)) }
    }

    @Test
    fun typeLineFollowsTheWheel() {
        assertEquals("市值型剋主題、被債券剋。剋到對方傷害 ×1.5，被剋 ×0.75。", DexBattleInfo.typeLine(DexSeries.MARKET_CAP))
        DexSeries.entries.forEach {
            assertEquals(it, DexBattleInfo.beatenBy(it).counters)
            assertNotEquals(it, DexBattleInfo.beatenBy(it))
        }
    }

    @Test
    fun statBarsAreAShareOfTheMost() {
        assertEquals(10.0 / 28, DexBattleInfo.fraction(BattleStat.ATK, 10), 0.0001)
        assertEquals(1.0, DexBattleInfo.fraction(BattleStat.HP, 84), 0.0001)
        assertEquals(1.0, DexBattleInfo.fraction(BattleStat.SPD, 999))
        assertEquals(0.0, DexBattleInfo.fraction(BattleStat.DEF, -3))
    }

    // MARK: Growth

    @Test
    fun growthCountsSharesValueAtCostWithoutAPriceAndPaidDividendsOnly() {
        val a = Holding(symbol = "0050", name = "元大台灣50", shares = 600.0, unitCost = 100.0, broker = "元大", strategy = Strategy.SAVING)
        val b = Holding(symbol = "0050", name = "元大台灣50", shares = 400.0, unitCost = 100.0, broker = "富邦", strategy = Strategy.SAVING)
        val other = Holding(symbol = "0056", name = "元大高股息", shares = 5000.0, unitCost = 30.0, broker = "元大", strategy = Strategy.INCOME)
        val dividends = listOf(
            Dividend(symbol = "0050", date = now, amount = 800.0, status = DividendStatus.PAID),
            Dividend(symbol = "0050", date = now, amount = 900.0, status = DividendStatus.ESTIMATED),
            Dividend(symbol = "0056", date = now, amount = 5000.0, status = DividendStatus.PAID),
        )
        val summary = DexWiring.growthSummary("0050", listOf(a, b, other), dividends) { if (it.broker == "元大") 90_000.0 else null }
        assertEquals(1000.0, summary.shares)
        assertEquals(90_000.0 + 40_000.0, summary.marketValue, "A holding without a price counts at cost")
        assertEquals(800.0, summary.totalDividendsReceived, "Estimated dividends are not food")
        assertEquals(MonsterStage.GROWING, DexWiring.growth("0050", listOf(a, b), dividends) { null }.stage)
    }

    @Test
    fun growthHintNamesEveryPathToTheNextStage() {
        val unheld = MonsterGrowth.progress(com.sonia.etftogo.core.game.MonsterHoldingSummary())
        assertEquals("買進第一股，這隻怪獸就會醒來，跟著你一起存。", DexCardText.growthHint(unheld, MonsterStage.SEEDLING))
        val seedling = MonsterGrowth.progress(com.sonia.etftogo.core.game.MonsterHoldingSummary(shares = 100.0, marketValue = 10_000.0))
        assertEquals("再存 900 股湊滿一張，或市值再累積約 40,000 元，就進化到「成長」階段。", DexCardText.growthHint(seedling, seedling.next!!))
        val growing = MonsterGrowth.progress(com.sonia.etftogo.core.game.MonsterHoldingSummary(shares = 2000.0, marketValue = 150_000.0, totalDividendsReceived = 4000.0))
        assertEquals("市值再累積約 50,000 元，或再領約 6,000 元配息，就進化到「成熟」階段。", DexCardText.growthHint(growing, growing.next!!))
        assertEquals(1f, DexCardText.growthScale(null))
        assertTrue(DexCardText.growthScale(MonsterStage.ULTIMATE) > DexCardText.growthScale(MonsterStage.SEEDLING))
        assertEquals(0.55f, DexCardText.glowOpacity(null))
        assertEquals(0.8f, DexCardText.glowOpacity(MonsterStage.ULTIMATE), 0.0001f)
    }

    @Test
    fun foilGlintGoesRoundThenRests() {
        assertEquals(0.0, DexFoil.phase(0.0))
        assertEquals(0.5, DexFoil.phase(0.9), 0.0001)
        assertEquals(1.0, DexFoil.phase(2.5), "It rests after a full lap")
        assertEquals(DexFoil.phase(0.9), DexFoil.phase(4.9), 0.0001, "Every four seconds")
    }

    // MARK: Reveal

    @Test
    fun revealStartPhase() {
        assertEquals(DexRevealPhase.BUTTONS, DexRevealText.start(reduceMotion = false, uiTesting = true))
        assertEquals(DexRevealPhase.FACE, DexRevealText.start(reduceMotion = true, uiTesting = false))
        assertEquals(DexRevealPhase.BUTTONS, DexRevealText.start(reduceMotion = true, uiTesting = true))
        assertEquals(DexRevealPhase.BACK, DexRevealText.start(reduceMotion = false, uiTesting = false))
    }

    @Test
    fun revealRewardText() {
        assertEquals("+30 經驗", DexRevealText.rewardText(FundVisit(new = true, cardXP = 30)))
        assertEquals("收進圖鑑", DexRevealText.rewardText(FundVisit(new = true, cardXP = 0)))
        val f = fund("0050", "元大台灣50")
        assertEquals("收進圖鑑：0050 元大台灣50，+30 經驗", DexRevealText.spoken(f, FundVisit(new = true, cardXP = 30)))
        assertEquals("收進圖鑑：0050 元大台灣50", DexRevealText.spoken(f, FundVisit(new = true, cardXP = 0)))
    }

    @Test
    fun revealUpgradeWording() {
        val f = fund("0050", "元大台灣50")
        val lit = DexRevealItem("0050", FundVisit(), DexCardStage.LIT, upgrade = true)
        val foil = DexRevealItem("0050", FundVisit(), DexCardStage.FOIL, upgrade = true)
        assertEquals("點亮了", DexRevealText.rewardText(lit))
        assertEquals("升級成閃卡", DexRevealText.rewardText(foil))
        assertEquals("升級成閃卡：0050 元大台灣50", DexRevealText.spoken(f, foil))
        val first = DexRevealItem("0050", FundVisit(new = true, cardXP = 30), DexCardStage.SHADOW)
        assertEquals(DexRevealText.rewardText(first.visit), DexRevealText.rewardText(first))
    }

    @Test
    fun factsComeFromFeesListingDaysAndTheSnapshot() {
        val f = Fund("0050", "元大台灣50", Strategy.SAVING, listingDate = "2003-06-30")
        val bad = Fund("0056", "元大高股息", Strategy.INCOME, listingDate = "not a day")
        val fee = AnnualExpense("0050", "12345678", "元大台灣卓越50基金", 2025, 0.0, 0.0, 0.0, 0.1, 0.03, 0.0, 0.0, 0.22)
        val facts = DexWiring.facts(listOf(f, bad), mapOf("0050" to fee), snapshot = null)
        assertEquals(mapOf("0050" to 0.22), facts.feeRate)
        assertEquals(setOf("0050"), facts.listed.keys)
        val withSnapshot = DexWiring.facts(listOf(f), null)
        assertTrue(withSnapshot.aum.isNotEmpty(), "The bundled snapshot fills 規模")
    }
}
