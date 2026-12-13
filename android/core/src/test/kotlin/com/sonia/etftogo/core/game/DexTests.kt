package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.charCount
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DexTests {
    private fun fund(id: String, name: String = "測試", s: Strategy = Strategy.SAVING, type: String? = null) = Fund(id = id, name = name, strategy = s, fundType = type)
    private val card = listOf(XPEvent.FIRST_DEX_CARD)

    @Test fun seriesPrecedence() {
        assertEquals(DexSeries.BOND, DexSeries.of(fund("a", "元大美債20年", Strategy.SAVING)))
        assertEquals(DexSeries.BOND, DexSeries.of(fund("b", "某ETF", Strategy.INCOME, type = "債券型")))
        assertEquals(DexSeries.HIGH_DIVIDEND, DexSeries.of(fund("c", "元大高股息", Strategy.SAVING)))
        assertEquals(DexSeries.HIGH_DIVIDEND, DexSeries.of(fund("d", "某ETF", Strategy.INCOME)))
        assertEquals(DexSeries.MARKET_CAP, DexSeries.of(fund("e", "元大台灣50", Strategy.SAVING)))
        assertEquals(DexSeries.THEME, DexSeries.of(fund("f", "台灣50正2", Strategy.RISK)))
        assertEquals(DexSeries.THEME, DexSeries.of(fund("g", "某ETF", Strategy.UNCLASSIFIED)))
    }

    @Test fun rankIntoTenBands() {
        val funds = (1..10).map { fund("f$it") }
        var facts = DexFacts(aum = funds.mapIndexed { i, f -> f.id to (i + 1).toDouble() }.toMap())
        funds.forEachIndexed { i, f -> assertEquals(i + 1, Dex.stats(f, funds, facts).size) }
        assertEquals(10, Dex.stats(funds[0], listOf(funds[0]), facts).size)
        facts = facts.copy(aum = funds.associate { it.id to 5.0 })
        assertEquals(List(10) { 10 }, funds.map { Dex.stats(it, funds, facts).size })
    }

    @Test fun tiedCheapestFeeBothGetTen() {
        val a = fund("a"); val b = fund("b"); val c = fund("c")
        val facts = DexFacts(feeRate = mapOf("a" to 0.1, "b" to 0.1, "c" to 0.5))
        assertEquals(10, Dex.stats(a, listOf(a, b, c), facts).fee)
        assertEquals(10, Dex.stats(b, listOf(a, b, c), facts).fee)
        assertTrue(Dex.stats(c, listOf(a, b, c), facts).fee < 10)
    }

    @Test fun higherVolatilityMoreBars() {
        val a = fund("a"); val b = fund("b")
        val facts = DexFacts(volatility = mapOf("a" to 30.0, "b" to 10.0))
        assertTrue(Dex.stats(a, listOf(a, b), facts).volatility > Dex.stats(b, listOf(a, b), facts).volatility)
    }

    @Test fun missingSizeAndHistoryAreZero() {
        val a = fund("a")
        val s = Dex.stats(a, listOf(a), DexFacts())
        assertEquals(0, s.size); assertEquals(0, s.history); assertEquals(0, s.fee)
    }

    @Test fun nonFiniteIsZeroAndExcluded() {
        val a = fund("a"); val b = fund("b"); val c = fund("c")
        val facts = DexFacts(aum = mapOf("a" to Double.NaN, "b" to 1.0, "c" to 2.0))
        assertEquals(0, Dex.stats(a, listOf(a, b, c), facts).size)
        assertEquals(5, Dex.stats(b, listOf(a, b, c), facts).size)
        assertEquals(10, Dex.stats(c, listOf(a, b, c), facts).size)
    }

    @Test fun duplicateIdsInAmongDoNotSkew() {
        val a = fund("a"); val b = fund("b")
        val facts = DexFacts(aum = mapOf("a" to 1.0, "b" to 2.0))
        assertEquals(Dex.stats(a, listOf(a, b), facts), Dex.stats(a, listOf(a, a, a, b), facts))
        assertEquals(5, Dex.stats(a, listOf(a, b), facts).size)
    }

    @Test fun eachNewCardEarnsXP() {
        var g = GameState()
        val now = Instant.now()
        g.collect("0050", now).let { (next, e) -> assertEquals(card, e); g = next }
        g.collect("0056", now).let { (next, e) -> assertEquals(card, e); g = next }
        assertEquals(60, g.xp)
    }

    @Test fun lowerFeeMoreBars() {
        val a = fund("a"); val b = fund("b")
        val facts = DexFacts(feeRate = mapOf("a" to 0.1, "b" to 0.5))
        assertTrue(Dex.stats(a, listOf(a, b), facts).fee > Dex.stats(b, listOf(a, b), facts).fee)
    }

    @Test fun olderListingMoreBars() {
        val a = fund("a"); val b = fund("b")
        val facts = DexFacts(listed = mapOf("a" to Instant.ofEpochSecond(1_000), "b" to Instant.ofEpochSecond(2_000)))
        assertTrue(Dex.stats(a, listOf(a, b), facts).history > Dex.stats(b, listOf(a, b), facts).history)
    }

    @Test fun yieldRanksWithinSeriesOnly() {
        val bond = fund("b1", "美債", Strategy.SAVING); val eq1 = fund("e1"); val eq2 = fund("e2")
        val facts = DexFacts(yield = mapOf("b1" to 9.0, "e1" to 1.0, "e2" to 2.0))
        val all = listOf(bond, eq1, eq2)
        assertEquals(10, Dex.stats(bond, all, facts).yield)
        assertEquals(5, Dex.stats(eq1, all, facts).yield)
        assertEquals(10, Dex.stats(eq2, all, facts).yield)
    }

    @Test fun missingFactIsZero() {
        val a = fund("a")
        val s = Dex.stats(a, listOf(a), DexFacts(feeRate = mapOf("a" to 0.3)))
        assertEquals(0, s.yield)
        assertEquals(0, s.volatility)
        assertEquals(10, s.fee)
    }

    @Test fun collectOnce() {
        val now = Instant.ofEpochSecond(1_700_000_000)
        var g = GameState()
        g.collect("0050", now).let { (next, e) -> assertEquals(card, e); g = next }
        assertEquals(30, g.xp)
        g.collect("0050", now.plusSeconds(60)).let { (next, e) -> assertEquals(emptyList(), e); g = next }
        assertEquals(30, g.xp)
        assertEquals(now, g.collected["0050"])
    }

    @Test fun seriesProgress() {
        val funds = listOf(fund("0050", "元大台灣50"), fund("006208", "富邦台50"), fund("0056", "元大高股息", Strategy.INCOME))
        val g = GameState().collect("0050", Instant.now()).first
        assertEquals(1 to 2, g.seriesProgress(DexSeries.MARKET_CAP, funds))
        assertEquals(0, g.seriesProgress(DexSeries.HIGH_DIVIDEND, funds).first)
    }

    @Test fun broadMarketIndexFundsAreMarketCap() {
        for (name in listOf("元大中型100", "富邦摩台", "元大MSCI台灣", "永豐臺灣加權", "富邦公司治理", "元大S&P500", "國泰日經225(新臺幣)",
                "富邦NASDAQ", "中信NASDAQ", "國泰美國道瓊(新臺幣)", "元大歐洲50", "富邦印度", "貝萊德世界股票")) {
            assertEquals(DexSeries.MARKET_CAP, DexSeries.of(fund("x", name, Strategy.UNCLASSIFIED)), name)
        }
        for (name in listOf("期元大道瓊白銀", "群益道瓊美國地產", "復華S&P500成長", "元大納斯達克精選", "富邦科技", "富邦日本正2", "富邦臺灣中小")) {
            assertEquals(DexSeries.THEME, DexSeries.of(fund("x", name, Strategy.UNCLASSIFIED)), name)
        }
        assertEquals(DexSeries.THEME, DexSeries.of(fund("00403A", "主動統一升級50", Strategy.UNCLASSIFIED)), "Active funds are not index funds")
    }

    @Test fun snapshotFillsTheThreeBars() {
        val json = """{"asOf":"2026-12-03","sizeMonth":"202611","tradingDays":240,"funds":{"0050":{"aum":26332,"holders":4121503,"yield":1.61,"volatility":18.2},"00679B":{"aum":1500.5}}}"""
        val snapshot = CoreJson.decode(DexSnapshot.serializer(), json)
        assertTrue(snapshot.valid)
        val facts = snapshot.applied(DexFacts())
        assertEquals(26332.0, facts.aum["0050"])
        assertEquals(4121503, facts.holders["0050"])
        assertEquals(1.61, facts.yield["0050"])
        assertEquals(18.2, facts.volatility["0050"])
        assertEquals(1500.5, facts.aum["00679B"])
        assertNull(facts.yield["00679B"])
        var bad = snapshot.copy(funds = snapshot.funds + ("0050" to snapshot.funds.getValue("0050").copy(yield = 99.0)))
        assertFalse(bad.valid, "A 99% yield is not a fact")
        bad = snapshot.copy(tradingDays = 20)
        assertFalse(bad.valid, "A month of prices is not a year")
    }

    @Test fun bundledSnapshotCoversMostOfTheCatalogue() {
        val snapshot = assertNotNull(DexSnapshot.bundled, "dex-facts.json is bundled and valid")
        val catalogue = assertNotNull(CatalogSnapshot.bundled()).funds
        val sized = catalogue.count { snapshot.funds[it.id]?.aum != null }
        assertTrue(sized.toDouble() / catalogue.size > 0.9, "規模 for nearly every fund")
        val row = assertNotNull(snapshot.funds["0050"])
        assertNotNull(row.aum); assertNotNull(row.yield); assertNotNull(row.volatility)
    }

    @Test fun seriesAchievementsNeedEveryBundledCard() {
        val codes = DexSeries.bundledCodes[DexSeries.MARKET_CAP] ?: emptySet()
        assertTrue(codes.size > 10, "市值型 is a real series, not three funds")
        val a = Achievements.all.first { it.id == "dexSeriesMarketCap" }
        assertEquals(codes.size, a.goal)
        assertFalse(a.comingSoon)
        var g = GameState()
        val now = Instant.now()
        for (code in codes.sorted().dropLast(1)) g = g.collect(code, now).first
        assertEquals(codes.size - 1, a.progress(g, Portfolio(), now))
        g.refreshAchievements(Portfolio(), now).let { (next, ids) -> assertFalse("dexSeriesMarketCap" in ids); g = next }
        g = g.collect(codes.sorted().last(), now).first
        assertTrue("dexSeriesMarketCap" in g.refreshAchievements(Portfolio(), now).second)
    }

    /**
     * DEX-SERIES-GOAL: the book and the achievement count the same set, the live listing plus collected cards it
     * dropped, so a delisting never makes a series impossible and a new listing counts.
     */
    @Test fun seriesFollowsTheLiveListing() {
        val now = Instant.now()
        var g = GameState().collect("0050", now).first
        g = g.copy(collected = g.collected + ("ZZZ1" to now))
        // The new catalogue drops 0050 (collected) and adds 009999.
        val listing = listOf(fund("006208", "富邦台50"), fund("009999", "新上市台灣50"), fund("0056", "元大高股息", Strategy.INCOME))
        assertEquals(setOf("0050", "006208", "009999"), DexSeries.members(DexSeries.MARKET_CAP, listing, g.collected),
            "The delisted card stays (the book marks it 已下市); a card no catalogue knows sits in no series")
        val book = g.seriesProgress(DexSeries.MARKET_CAP, listing)
        assertEquals(1, book.first); assertEquals(3, book.second)
        assertEquals(1, g.seriesProgress(DexSeries.HIGH_DIVIDEND, listing).second)

        DexSeries.useListing(listing)
        try {
            DexSeries.useListing(emptyList())
            assertEquals(setOf("006208", "009999", "0056"), DexSeries.listedCodes, "An empty catalogue is ignored")
            assertEquals(setOf("0050", "006208", "009999"), g.seriesMembers(DexSeries.MARKET_CAP))
            assertEquals(1, g.seriesCollected(DexSeries.MARKET_CAP))
            val a = Achievements.all.first { it.id == "dexSeriesMarketCap" }
            assertEquals(3, a.goal(g), "The goal is the book's 「N / M」, not the bundled catalogue")
            assertEquals(DexSeries.bundledCodes[DexSeries.MARKET_CAP]?.size ?: 1, a.goal)
            assertFalse("dexSeriesMarketCap" in g.refreshAchievements(Portfolio(), now).second)
            g = g.collect("006208", now).first
            g = g.collect("009999", now).first
            assertEquals(3, a.progress(g, Portfolio(), now))
            assertTrue("dexSeriesMarketCap" in g.refreshAchievements(Portfolio(), now).second)
        } finally {
            DexSeries.useListing(DexSeries.bundledFunds)
        }
    }

    @Test fun bundledListingIsTheDefault() {
        assertEquals(DexSeries.bundledFunds.map { it.id }.toSet(), DexSeries.bundledSeries.keys)
        assertEquals(DexSeries.bundledFunds.map { it.id }.toSet().size, DexSeries.bundledFunds.size, "One per code")
        assertEquals(DexSeries.bundledSeries, DexSeries.listing)
        val g = GameState()
        assertEquals(DexSeries.bundledCodes[DexSeries.BOND] ?: emptySet(), g.seriesMembers(DexSeries.BOND))
    }

    // Character framing (使用者 2026-12-07: heads and feet cut off, sizes all over the place)

    private data class Window(val width: Double, val height: Double, val foot: Double)

    /**
     * The windows the app draws characters in: the card at its two heights (code plate at the foot), the battle
     * tile, its compact form, the deck row's thumbnail and a 收藏冊 tile.
     */
    private val windows = listOf(
        Window(320.0, 200.0, 40.0), Window(320.0, 140.0, 28.0), Window(330.0, 132.0, 0.0), Window(300.0, 66.0, 0.0),
        Window(44.0, 44.0, 0.0), Window(160.0, 160.0, 0.0),
    )

    private fun assertNear(expected: Double, actual: Double, tolerance: Double, message: String? = null) =
        assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "${message ?: ""}: expected $expected, got $actual")

    @Test fun everyCharacterHasAFrame() {
        assertEquals(359, DexCharacters.frames.size)
        assertEquals(DexCharacters.names.keys, DexCharacters.frames.keys)
    }

    @Test fun everyCharacterShowsWholeAboveTheFootInEveryWindow() {
        for ((code, frame) in DexCharacters.frames) {
            for (window in windows) {
                val spot = CharacterFraming.place(frame, window.width, window.height, window.foot)
                val room = window.height - window.foot
                val left = spot.x + frame.left * spot.side
                val right = spot.x + frame.right * spot.side
                val top = spot.y + frame.top * spot.side
                val bottom = spot.y + frame.bottom * spot.side
                val label = "$code in $window"
                assertTrue(left >= -0.001, label)
                assertTrue(right <= window.width + 0.001, label)
                assertTrue(top >= -0.001, label)
                assertTrue(bottom <= room + 0.001, label)
            }
        }
    }

    @Test fun everyCharacterComesOutAtAboutOneSize() {
        for ((code, frame) in DexCharacters.frames) {
            for (window in windows) {
                val spot = CharacterFraming.place(frame, window.width, window.height, window.foot)
                val tall = maxOf(frame.bottom - frame.top, CharacterFraming.breadth * (frame.right - frame.left))
                val share = tall * spot.side / (window.height - window.foot)
                assertTrue(share >= 0.65, "$code in $window")
                assertTrue(share <= CharacterFraming.fill + 0.001, "$code in $window")
            }
        }
    }

    @Test fun aTallCharacterInAWideWindowIsCentredAndPaintedAround() {
        val frame = CharacterFrame(left = 0.3, top = 0.1, right = 0.7, bottom = 0.9, topColour = 0x111111L, footColour = 0x222222L)
        val spot = CharacterFraming.place(frame, width = 300.0, height = 100.0)
        assertNear(0.9 * 100 / 0.8, spot.side, 1e-9)
        assertNear(150.0, spot.x + 0.5 * spot.side, 1e-9)
        assertNear(50.0, spot.y + 0.5 * spot.side, 1e-9)
        assertTrue(spot.side < 300, "The square is narrower than the window: the view paints the backdrop beside it")
    }

    @Test fun aSquareThatCoversItsWindowShowsNoEdge() {
        // A character low in its square: centring it would leave the square's top edge inside a square window.
        val frame = CharacterFrame(left = 0.2, top = 0.5, right = 0.8, bottom = 0.95, topColour = 0L, footColour = 0L)
        val spot = CharacterFraming.place(frame, width = 50.0, height = 50.0)
        assertTrue(spot.side >= 50)
        assertTrue(spot.x <= 0); assertTrue(spot.x + spot.side >= 50)
        assertTrue(spot.y <= 0); assertTrue(spot.y + spot.side >= 50)
    }

    @Test fun aSmallCharacterIsNotBlownUpPastTheZoomLimit() {
        val frame = CharacterFrame(left = 0.45, top = 0.45, right = 0.55, bottom = 0.55, topColour = 0L, footColour = 0L)
        val spot = CharacterFraming.place(frame, width = 300.0, height = 100.0)
        assertNear(CharacterFraming.Fit.whole.zoom * 100, spot.side, 1e-9)
    }

    /** The dex card's window at its two heights, code plate at the foot. */
    private val cardWindows = listOf(Window(320.0, 200.0, 40.0), Window(320.0, 140.0, 28.0), Window(345.0, 200.0, 40.0))

    @Test fun theCardShowsEveryCharactersHeadAndUpperBody() {
        for ((code, frame) in DexCharacters.frames) {
            for (window in cardWindows) {
                val spot = CharacterFraming.place(frame, window.width, window.height, window.foot, CharacterFraming.Fit.upperBody)
                val room = window.height - window.foot
                val hips = frame.top + CharacterFraming.Fit.upperBody.upper * (frame.bottom - frame.top)
                val label = "$code in $window"
                assertTrue(spot.y + frame.top * spot.side >= -0.001, label)
                assertTrue(spot.y + hips * spot.side <= room + 0.001, label)
                assertTrue(spot.x + frame.left * spot.side >= -0.001, label)
                assertTrue(spot.x + frame.right * spot.side <= window.width + 0.001, label)
            }
        }
    }

    @Test fun theCardDrawsEveryCharacterAtLeastAsBigAsTheWholeBodyFit() {
        for ((code, frame) in DexCharacters.frames) {
            for (window in cardWindows) {
                val bust = CharacterFraming.place(frame, window.width, window.height, window.foot, CharacterFraming.Fit.upperBody)
                val whole = CharacterFraming.place(frame, window.width, window.height, window.foot)
                assertTrue(bust.side >= whole.side - 0.001, "$code in $window")
            }
        }
    }

    @Test fun aTallCharacterOnTheCardKeepsItsHeadUnderTheTop() {
        val frame = CharacterFrame(left = 0.3, top = 0.1, right = 0.7, bottom = 0.9, topColour = 0L, footColour = 0L)
        val spot = CharacterFraming.place(frame, width = 320.0, height = 200.0, foot = 40.0, fit = CharacterFraming.Fit.upperBody)
        assertNear(0.9 * 160 / (0.6 * 0.8), spot.side, 1e-9)
        assertNear(0.05 * 160, spot.y + 0.1 * spot.side, 1e-9, "The head sits just under the top")
        assertTrue(spot.y + 0.9 * spot.side > 200, "The legs run on out of the window")
    }

    // Character stories (使用者 2026-12-07)

    @Test fun everyCharacterHasAStoryWithThreeShortTraits() {
        assertEquals(DexCharacters.names.keys, DexCharacters.stories.keys)
        for ((code, story) in DexCharacters.stories) {
            assertTrue(story.why.charCount in 20..110, "$code: ${story.why.charCount} characters")
            assertEquals(3, story.traits.size, code)
            assertEquals(3, story.traits.toSet().size, "$code: a tag twice")
            for (trait in story.traits) assertTrue(trait.charCount in 2..8, "$code: 「$trait」")
        }
    }

    /** Facts only, like the card's bars (spec G5): no story recommends, promises or predicts. */
    @Test fun noStoryReadsAsAdvice() {
        val banned = listOf("推薦", "值得", "必買", "穩賺", "保證", "安全", "划算", "會漲", "必漲", "賺錢機器", "最好", "首選")
        for ((code, story) in DexCharacters.stories) {
            val text = story.why + story.traits.joinToString("")
            for (word in banned) assertFalse(text.contains(word), "$code says 「$word」")
        }
    }
}
