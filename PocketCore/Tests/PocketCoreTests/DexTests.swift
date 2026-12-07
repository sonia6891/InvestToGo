import XCTest
@testable import PocketCore

final class DexTests: XCTestCase {
    private func fund(_ id: String, _ name: String = "測試", _ s: Strategy = .saving, type: String? = nil) -> Fund {
        Fund(id: id, name: name, strategy: s, fundType: type)
    }

    func testSeriesPrecedence() {
        XCTAssertEqual(DexSeries.of(fund("a", "元大美債20年", .saving)), .bond)
        XCTAssertEqual(DexSeries.of(fund("b", "某ETF", .income, type: "債券型")), .bond)
        XCTAssertEqual(DexSeries.of(fund("c", "元大高股息", .saving)), .highDividend)
        XCTAssertEqual(DexSeries.of(fund("d", "某ETF", .income)), .highDividend)
        XCTAssertEqual(DexSeries.of(fund("e", "元大台灣50", .saving)), .marketCap)
        XCTAssertEqual(DexSeries.of(fund("f", "台灣50正2", .risk)), .theme)
        XCTAssertEqual(DexSeries.of(fund("g", "某ETF", .unclassified)), .theme)
    }

    func testRankIntoTenBands() {
        let funds = (1...10).map { fund("f\($0)") }
        var facts = DexFacts()
        for (i, f) in funds.enumerated() { facts.aum[f.id] = Double(i + 1) }
        for (i, f) in funds.enumerated() {
            XCTAssertEqual(Dex.stats(for: f, among: funds, facts: facts).size, i + 1)
        }
        XCTAssertEqual(Dex.stats(for: funds[0], among: [funds[0]], facts: facts).size, 10)
        facts.aum = Dictionary(uniqueKeysWithValues: funds.map { ($0.id, 5.0) })
        XCTAssertEqual(funds.map { Dex.stats(for: $0, among: funds, facts: facts).size }, Array(repeating: 10, count: 10))
    }

    func testTiedCheapestFeeBothGetTen() {
        let a = fund("a"), b = fund("b"), c = fund("c")
        let facts = DexFacts(feeRate: ["a": 0.1, "b": 0.1, "c": 0.5])
        XCTAssertEqual(Dex.stats(for: a, among: [a, b, c], facts: facts).fee, 10)
        XCTAssertEqual(Dex.stats(for: b, among: [a, b, c], facts: facts).fee, 10)
        XCTAssertLessThan(Dex.stats(for: c, among: [a, b, c], facts: facts).fee, 10)
    }

    func testHigherVolatilityMoreBars() {
        let a = fund("a"), b = fund("b")
        let facts = DexFacts(volatility: ["a": 30, "b": 10])
        XCTAssertGreaterThan(Dex.stats(for: a, among: [a, b], facts: facts).volatility,
                             Dex.stats(for: b, among: [a, b], facts: facts).volatility)
    }

    func testMissingSizeAndHistoryAreZero() {
        let a = fund("a")
        let s = Dex.stats(for: a, among: [a], facts: DexFacts())
        XCTAssertEqual(s.size, 0); XCTAssertEqual(s.history, 0); XCTAssertEqual(s.fee, 0)
    }

    func testNonFiniteIsZeroAndExcluded() {
        let a = fund("a"), b = fund("b"), c = fund("c")
        let facts = DexFacts(aum: ["a": .nan, "b": 1, "c": 2])
        XCTAssertEqual(Dex.stats(for: a, among: [a, b, c], facts: facts).size, 0)
        XCTAssertEqual(Dex.stats(for: b, among: [a, b, c], facts: facts).size, 5)
        XCTAssertEqual(Dex.stats(for: c, among: [a, b, c], facts: facts).size, 10)
    }

    func testDuplicateIdsInAmongDoNotSkew() {
        let a = fund("a"), b = fund("b")
        let facts = DexFacts(aum: ["a": 1, "b": 2])
        XCTAssertEqual(Dex.stats(for: a, among: [a, a, a, b], facts: facts), Dex.stats(for: a, among: [a, b], facts: facts))
        XCTAssertEqual(Dex.stats(for: a, among: [a, b], facts: facts).size, 5)
    }

    func testEachNewCardEarnsXP() {
        var g = GameState()
        let now = Date()
        XCTAssertEqual(g.collect("0050", now: now), [.firstDexCard])
        XCTAssertEqual(g.collect("0056", now: now), [.firstDexCard])
        XCTAssertEqual(g.xp, 60)
    }

    func testLowerFeeMoreBars() {
        let a = fund("a"), b = fund("b")
        let facts = DexFacts(feeRate: ["a": 0.1, "b": 0.5])
        XCTAssertGreaterThan(Dex.stats(for: a, among: [a, b], facts: facts).fee,
                             Dex.stats(for: b, among: [a, b], facts: facts).fee)
    }

    func testOlderListingMoreBars() {
        let a = fund("a"), b = fund("b")
        let facts = DexFacts(listed: ["a": Date(timeIntervalSince1970: 1_000), "b": Date(timeIntervalSince1970: 2_000)])
        XCTAssertGreaterThan(Dex.stats(for: a, among: [a, b], facts: facts).history,
                             Dex.stats(for: b, among: [a, b], facts: facts).history)
    }

    func testYieldRanksWithinSeriesOnly() {
        let bond = fund("b1", "美債", .saving), eq1 = fund("e1"), eq2 = fund("e2")
        let facts = DexFacts(yield: ["b1": 9, "e1": 1, "e2": 2])
        let all = [bond, eq1, eq2]
        XCTAssertEqual(Dex.stats(for: bond, among: all, facts: facts).yield, 10)
        XCTAssertEqual(Dex.stats(for: eq1, among: all, facts: facts).yield, 5)
        XCTAssertEqual(Dex.stats(for: eq2, among: all, facts: facts).yield, 10)
    }

    func testMissingFactIsZero() {
        let a = fund("a")
        let s = Dex.stats(for: a, among: [a], facts: DexFacts(feeRate: ["a": 0.3]))
        XCTAssertEqual(s.yield, 0)
        XCTAssertEqual(s.volatility, 0)
        XCTAssertEqual(s.fee, 10)
    }

    func testCollectOnce() {
        var g = GameState()
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        XCTAssertEqual(g.collect("0050", now: now), [.firstDexCard])
        XCTAssertEqual(g.xp, 30)
        XCTAssertEqual(g.collect("0050", now: now.addingTimeInterval(60)), [])
        XCTAssertEqual(g.xp, 30)
        XCTAssertEqual(g.collected["0050"], now)
    }

    func testSeriesProgress() {
        var g = GameState()
        let funds = [fund("0050", "元大台灣50"), fund("006208", "富邦台50"), fund("0056", "元大高股息", .income)]
        _ = g.collect("0050", now: Date())
        let p = g.seriesProgress(.marketCap, funds: funds)
        XCTAssertEqual(p.got, 1); XCTAssertEqual(p.total, 2)
        XCTAssertEqual(g.seriesProgress(.highDividend, funds: funds).got, 0)
    }

    func testBroadMarketIndexFundsAreMarketCap() {
        for name in ["元大中型100", "富邦摩台", "元大MSCI台灣", "永豐臺灣加權", "富邦公司治理", "元大S&P500", "國泰日經225(新臺幣)",
                     "富邦NASDAQ", "中信NASDAQ", "國泰美國道瓊(新臺幣)", "元大歐洲50", "富邦印度", "貝萊德世界股票"] {
            XCTAssertEqual(DexSeries.of(fund("x", name, .unclassified)), .marketCap, name)
        }
        for name in ["期元大道瓊白銀", "群益道瓊美國地產", "復華S&P500成長", "元大納斯達克精選", "富邦科技", "富邦日本正2", "富邦臺灣中小"] {
            XCTAssertEqual(DexSeries.of(fund("x", name, .unclassified)), .theme, name)
        }
        XCTAssertEqual(DexSeries.of(fund("00403A", "主動統一升級50", .unclassified)), .theme, "Active funds are not index funds")
    }

    func testSnapshotFillsTheThreeBars() throws {
        let json = #"{"asOf":"2026-12-03","sizeMonth":"202611","tradingDays":240,"funds":{"0050":{"aum":26332,"holders":4121503,"yield":1.61,"volatility":18.2},"00679B":{"aum":1500.5}}}"#
        let snapshot = try JSONDecoder().decode(DexSnapshot.self, from: Data(json.utf8))
        XCTAssertTrue(snapshot.valid)
        var facts = DexFacts()
        snapshot.apply(to: &facts)
        XCTAssertEqual(facts.aum["0050"], 26332)
        XCTAssertEqual(facts.holders["0050"], 4121503)
        XCTAssertEqual(facts.yield["0050"], 1.61)
        XCTAssertEqual(facts.volatility["0050"], 18.2)
        XCTAssertEqual(facts.aum["00679B"], 1500.5)
        XCTAssertNil(facts.yield["00679B"])
        var bad = snapshot
        bad.funds["0050"]?.yield = 99
        XCTAssertFalse(bad.valid, "A 99% yield is not a fact")
        bad = snapshot
        bad.tradingDays = 20
        XCTAssertFalse(bad.valid, "A month of prices is not a year")
    }

    func testBundledSnapshotCoversMostOfTheCatalogue() throws {
        let snapshot = try XCTUnwrap(DexSnapshot.bundled, "dex-facts.json is bundled and valid")
        let catalogue = try XCTUnwrap(CatalogSnapshot.bundled()).funds
        let sized = catalogue.filter { snapshot.funds[$0.id]?.aum != nil }.count
        XCTAssertGreaterThan(Double(sized) / Double(catalogue.count), 0.9, "規模 for nearly every fund")
        let row = try XCTUnwrap(snapshot.funds["0050"])
        XCTAssertNotNil(row.aum); XCTAssertNotNil(row.yield); XCTAssertNotNil(row.volatility)
    }

    func testSeriesAchievementsNeedEveryBundledCard() {
        let codes = DexSeries.bundledCodes[.marketCap] ?? []
        XCTAssertGreaterThan(codes.count, 10, "市值型 is a real series, not three funds")
        let a = Achievements.all.first { $0.id == "dexSeriesMarketCap" }!
        XCTAssertEqual(a.goal, codes.count)
        XCTAssertFalse(a.comingSoon)
        var g = GameState()
        let now = Date()
        for code in codes.sorted().dropLast() { _ = g.collect(code, now: now) }
        XCTAssertEqual(a.progress(g, Portfolio(), now), codes.count - 1)
        XCTAssertFalse(g.refreshAchievements(Portfolio(), now: now).contains("dexSeriesMarketCap"))
        _ = g.collect(codes.sorted().last!, now: now)
        XCTAssertTrue(g.refreshAchievements(Portfolio(), now: now).contains("dexSeriesMarketCap"))
    }

    /// DEX-SERIES-GOAL: the book and the achievement count the same set, the live listing plus collected cards it
    /// dropped, so a delisting never makes a series impossible and a new listing counts.
    func testSeriesFollowsTheLiveListing() {
        let now = Date()
        var g = GameState()
        _ = g.collect("0050", now: now)
        g.collected["ZZZ1"] = now
        // The new catalogue drops 0050 (collected) and adds 009999.
        let listing = [fund("006208", "富邦台50"), fund("009999", "新上市台灣50"), fund("0056", "元大高股息", .income)]
        XCTAssertEqual(DexSeries.members(.marketCap, funds: listing, collected: g.collected), ["0050", "006208", "009999"],
                       "The delisted card stays (the book marks it 已下市); a card no catalogue knows sits in no series")
        let book = g.seriesProgress(.marketCap, funds: listing)
        XCTAssertEqual(book.got, 1); XCTAssertEqual(book.total, 3)
        XCTAssertEqual(g.seriesProgress(.highDividend, funds: listing).total, 1)

        DexSeries.useListing(listing)
        defer { DexSeries.useListing(DexSeries.bundledFunds) }
        DexSeries.useListing([])
        XCTAssertEqual(DexSeries.listedCodes, ["006208", "009999", "0056"], "An empty catalogue is ignored")
        XCTAssertEqual(g.seriesMembers(.marketCap), ["0050", "006208", "009999"])
        XCTAssertEqual(g.seriesCollected(.marketCap), 1)
        let a = Achievements.all.first { $0.id == "dexSeriesMarketCap" }!
        XCTAssertEqual(a.goal(for: g), 3, "The goal is the book's 「N / M」, not the bundled catalogue")
        XCTAssertEqual(a.goal, DexSeries.bundledCodes[.marketCap]?.count ?? 1)
        XCTAssertFalse(g.refreshAchievements(Portfolio(), now: now).contains("dexSeriesMarketCap"))
        _ = g.collect("006208", now: now)
        _ = g.collect("009999", now: now)
        XCTAssertEqual(a.progress(g, Portfolio(), now), 3)
        XCTAssertTrue(g.refreshAchievements(Portfolio(), now: now).contains("dexSeriesMarketCap"))
    }

    func testBundledListingIsTheDefault() {
        XCTAssertEqual(Set(DexSeries.bundledSeries.keys), Set(DexSeries.bundledFunds.map(\.id)))
        XCTAssertEqual(DexSeries.bundledFunds.count, Set(DexSeries.bundledFunds.map(\.id)).count, "One per code")
        XCTAssertEqual(DexSeries.listing, DexSeries.bundledSeries)
        let g = GameState()
        XCTAssertEqual(g.seriesMembers(.bond), DexSeries.bundledCodes[.bond] ?? [])
    }

    // MARK: Character framing (使用者 2026-12-07: heads and feet cut off, sizes all over the place)

    /// The windows the app draws characters in: the card at its two heights (code plate at the foot), the battle
    /// tile, its compact form, the deck row's thumbnail and a 收藏冊 tile.
    private let windows: [(width: Double, height: Double, foot: Double)] = [
        (320, 200, 40), (320, 140, 28), (330, 132, 0), (300, 66, 0), (44, 44, 0), (160, 160, 0),
    ]

    func testEveryCharacterHasAFrame() {
        XCTAssertEqual(DexCharacters.frames.count, 359)
        XCTAssertEqual(Set(DexCharacters.frames.keys), Set(DexCharacters.names.keys))
    }

    func testEveryCharacterShowsWholeAboveTheFootInEveryWindow() {
        for (code, frame) in DexCharacters.frames {
            for window in windows {
                let spot = CharacterFraming.place(frame, width: window.width, height: window.height, foot: window.foot)
                let room = window.height - window.foot
                let left = spot.x + frame.left * spot.side
                let right = spot.x + frame.right * spot.side
                let top = spot.y + frame.top * spot.side
                let bottom = spot.y + frame.bottom * spot.side
                let label = "\(code) in \(window)"
                XCTAssertGreaterThanOrEqual(left, -0.001, label)
                XCTAssertLessThanOrEqual(right, window.width + 0.001, label)
                XCTAssertGreaterThanOrEqual(top, -0.001, label)
                XCTAssertLessThanOrEqual(bottom, room + 0.001, label)
            }
        }
    }

    func testEveryCharacterComesOutAtAboutOneSize() {
        for (code, frame) in DexCharacters.frames {
            for window in windows {
                let spot = CharacterFraming.place(frame, width: window.width, height: window.height, foot: window.foot)
                let tall = max(frame.bottom - frame.top, CharacterFraming.breadth * (frame.right - frame.left))
                let share = tall * spot.side / (window.height - window.foot)
                XCTAssertGreaterThanOrEqual(share, 0.65, "\(code) in \(window)")
                XCTAssertLessThanOrEqual(share, CharacterFraming.fill + 0.001, "\(code) in \(window)")
            }
        }
    }

    func testATallCharacterInAWideWindowIsCentredAndPaintedAround() {
        let frame = CharacterFrame(left: 0.3, top: 0.1, right: 0.7, bottom: 0.9, topColour: 0x111111, footColour: 0x222222)
        let spot = CharacterFraming.place(frame, width: 300, height: 100)
        XCTAssertEqual(spot.side, 0.9 * 100 / 0.8, accuracy: 1e-9)
        XCTAssertEqual(spot.x + 0.5 * spot.side, 150, accuracy: 1e-9)
        XCTAssertEqual(spot.y + 0.5 * spot.side, 50, accuracy: 1e-9)
        XCTAssertLessThan(spot.side, 300, "The square is narrower than the window: the view paints the backdrop beside it")
    }

    func testASquareThatCoversItsWindowShowsNoEdge() {
        // A character low in its square: centring it would leave the square's top edge inside a square window.
        let frame = CharacterFrame(left: 0.2, top: 0.5, right: 0.8, bottom: 0.95, topColour: 0, footColour: 0)
        let spot = CharacterFraming.place(frame, width: 50, height: 50)
        XCTAssertGreaterThanOrEqual(spot.side, 50)
        XCTAssertLessThanOrEqual(spot.x, 0); XCTAssertGreaterThanOrEqual(spot.x + spot.side, 50)
        XCTAssertLessThanOrEqual(spot.y, 0); XCTAssertGreaterThanOrEqual(spot.y + spot.side, 50)
    }

    func testASmallCharacterIsNotBlownUpPastTheZoomLimit() {
        let frame = CharacterFrame(left: 0.45, top: 0.45, right: 0.55, bottom: 0.55, topColour: 0, footColour: 0)
        let spot = CharacterFraming.place(frame, width: 300, height: 100)
        XCTAssertEqual(spot.side, CharacterFraming.Fit.whole.zoom * 100, accuracy: 1e-9)
    }

    /// The dex card's window at its two heights, code plate at the foot.
    private let cardWindows: [(width: Double, height: Double, foot: Double)] = [(320, 200, 40), (320, 140, 28), (345, 200, 40)]

    func testTheCardShowsEveryCharactersHeadAndUpperBody() {
        for (code, frame) in DexCharacters.frames {
            for window in cardWindows {
                let spot = CharacterFraming.place(frame, width: window.width, height: window.height, foot: window.foot,
                                                  fit: .upperBody)
                let room = window.height - window.foot
                let hips = frame.top + CharacterFraming.Fit.upperBody.upper * (frame.bottom - frame.top)
                let label = "\(code) in \(window)"
                XCTAssertGreaterThanOrEqual(spot.y + frame.top * spot.side, -0.001, label)
                XCTAssertLessThanOrEqual(spot.y + hips * spot.side, room + 0.001, label)
                XCTAssertGreaterThanOrEqual(spot.x + frame.left * spot.side, -0.001, label)
                XCTAssertLessThanOrEqual(spot.x + frame.right * spot.side, window.width + 0.001, label)
            }
        }
    }

    func testTheCardDrawsEveryCharacterAtLeastAsBigAsTheWholeBodyFit() {
        for (code, frame) in DexCharacters.frames {
            for window in cardWindows {
                let bust = CharacterFraming.place(frame, width: window.width, height: window.height, foot: window.foot,
                                                  fit: .upperBody)
                let whole = CharacterFraming.place(frame, width: window.width, height: window.height, foot: window.foot)
                XCTAssertGreaterThanOrEqual(bust.side, whole.side - 0.001, "\(code) in \(window)")
            }
        }
    }

    func testATallCharacterOnTheCardKeepsItsHeadUnderTheTop() {
        let frame = CharacterFrame(left: 0.3, top: 0.1, right: 0.7, bottom: 0.9, topColour: 0, footColour: 0)
        let spot = CharacterFraming.place(frame, width: 320, height: 200, foot: 40, fit: .upperBody)
        XCTAssertEqual(spot.side, 0.9 * 160 / (0.6 * 0.8), accuracy: 1e-9)
        XCTAssertEqual(spot.y + 0.1 * spot.side, 0.05 * 160, accuracy: 1e-9, "The head sits just under the top")
        XCTAssertGreaterThan(spot.y + 0.9 * spot.side, 200, "The legs run on out of the window")
    }

    // MARK: Character stories (使用者 2026-12-07)

    func testEveryCharacterHasAStoryWithThreeShortTraits() {
        XCTAssertEqual(Set(DexCharacters.stories.keys), Set(DexCharacters.names.keys))
        for (code, story) in DexCharacters.stories {
            XCTAssertTrue((20...110).contains(story.why.count), "\(code): \(story.why.count) characters")
            XCTAssertEqual(story.traits.count, 3, code)
            XCTAssertEqual(Set(story.traits).count, 3, "\(code): a tag twice")
            for trait in story.traits { XCTAssertTrue((2...8).contains(trait.count), "\(code): 「\(trait)」") }
        }
    }

    /// Facts only, like the card's bars (spec G5): no story recommends, promises or predicts.
    func testNoStoryReadsAsAdvice() {
        let banned = ["推薦", "值得", "必買", "穩賺", "保證", "安全", "划算", "會漲", "必漲", "賺錢機器", "最好", "首選"]
        for (code, story) in DexCharacters.stories {
            let text = story.why + story.traits.joined()
            for word in banned { XCTAssertFalse(text.contains(word), "\(code) says 「\(word)」") }
        }
    }
}
