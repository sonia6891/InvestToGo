import XCTest
@testable import ETFToGo

/// What the battle screens compute without the simulator UI (contract 2026-12-06 §C.5, §C.6): the replay's frames
/// from reference battle 1, the deck builder's rules, the challenge's share text and the type wheel's order.
final class BattleViewModelTests: XCTestCase {
    private func referenceResult() throws -> BattleResult {
        let seed = try XCTUnwrap(Battle.seed(hex: Battle.demoSeed))
        return try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed))
    }

    // MARK: Replay

    func testReplayHasAFramePerEventFromOurSide() throws {
        let result = try referenceResult()
        let script = try XCTUnwrap(BattleReplayScript(record: Battle.demoRecord(now: Date())))
        XCTAssertEqual(script.mySide, .a)
        XCTAssertEqual(script.frames.count, result.events.count)
        XCTAssertEqual(script.frames.map(\.index), Array(0..<result.events.count))
        XCTAssertEqual(script.frames.filter(\.finished).count, 1, "Only the last frame ends the battle")

        let first = try XCTUnwrap(script.frames.first)
        XCTAssertEqual(first.round, 1)
        XCTAssertEqual(first.a?.card.code, "0050")
        XCTAssertEqual(first.b?.card.code, "0056")
        XCTAssertEqual(first.hpA, first.a?.maxHP)
        XCTAssertEqual(first.hpB, first.b?.maxHP)
        XCTAssertEqual(first.caption, "第 1 回合：你的 0050 對上對手的 0056，0056 先出手（速度一樣，看運氣）")

        let last = try XCTUnwrap(script.frames.last)
        XCTAssertTrue(last.finished)
        XCTAssertEqual(last.winsA, 3)
        XCTAssertEqual(last.winsB, 2)
        XCTAssertEqual(last.caption, "對戰結束：你贏了！")
        XCTAssertEqual(last.duration, 0)
    }

    /// Appendix 1's first round: ten hits, 0056's 回氣, then the round to a at 5 to 4.
    func testReplayFollowsReferenceBattleOnesFirstRound() throws {
        let script = try XCTUnwrap(BattleReplayScript(record: Battle.demoRecord(now: Date())))
        XCTAssertGreaterThan(script.frames.count, 12)
        let hit = script.frames[1]
        XCTAssertEqual(hit.attacker, .b)
        XCTAssertEqual(hit.hpA, 25)
        XCTAssertEqual(hit.hpB, 30)
        XCTAssertEqual(hit.popup, ReplayFrame.Popup(side: .a, text: "-5"))
        XCTAssertTrue(hit.caption.hasPrefix("0056 第 1 擊，造成 5 點傷害"), hit.caption)
        XCTAssertEqual(hit.duration, 0.45)

        let heal = script.frames[11]
        XCTAssertNil(heal.attacker)
        XCTAssertEqual(heal.popup, ReplayFrame.Popup(side: .b, text: "+3"))
        XCTAssertEqual(heal.moves, ["回氣"])
        XCTAssertEqual(heal.hpA, 5)
        XCTAssertEqual(heal.hpB, 4)
        XCTAssertEqual(heal.caption, "0056 回氣，體力回復 3")

        let end = script.frames[12]
        XCTAssertNil(end.popup)
        XCTAssertEqual(end.winsA, 1)
        XCTAssertEqual(end.winsB, 0)
        XCTAssertEqual(end.caption, "第 1 回合你拿下，比數 1:0")
        XCTAssertEqual(end.round, 1)
        XCTAssertEqual(script.frames[13].round, 2)
    }

    func testReplayFromTheOtherSideTellsItTheOtherWay() throws {
        let script = try XCTUnwrap(BattleReplayScript(result: referenceResult(), mySide: .b))
        XCTAssertEqual(script.frames.first?.caption, "第 1 回合：你的 0056 對上對手的 0050，0056 先出手（速度一樣，看運氣）")
        XCTAssertEqual(script.frames[12].caption, "第 1 回合對手拿下，比數 0:1")
        XCTAssertEqual(script.frames.last?.caption, "對戰結束：這次輸了，再接再厲")
    }

    func testReplayNeedsAValidSeed() {
        var record = Battle.demoRecord(now: Date())
        record.seed = "zz"
        XCTAssertNil(BattleReplayScript(record: record))
        XCTAssertNil(BattleReplayScript(result: BattleResult(winner: .a, rounds: [], winsA: 0, winsB: 0, events: []), mySide: .a))
    }

    func testTypeHintsAndTiming() {
        XCTAssertEqual(BattleReplayScript.hint(150), "剋！")
        XCTAssertEqual(BattleReplayScript.hint(170), "剋！")
        XCTAssertEqual(BattleReplayScript.hint(75), "被剋")
        XCTAssertNil(BattleReplayScript.hint(100))
        let hit = BattleEvent.hit(round: 1, attacker: .a, number: 1, damage: 5, typePercent: 100, roll: 95,
                                  attackerMoves: [], defenderMoves: [], hpA: 30, hpB: 25)
        XCTAssertEqual(BattleReplayScript.duration(hit), 0.45, "About 0.45 s a hit")
        XCTAssertEqual(BattleReplayScript.duration(.knockout(round: 1, side: .b)), 0.6)
        XCTAssertEqual(BattleReplayScript.duration(.battleEnd(winner: .a, winsA: 3, winsB: 0)), 0)
    }

    func testAHitNamesItsTypeBonusAndMovesOnce() {
        let hit = BattleEvent.hit(round: 1, attacker: .a, number: 3, damage: 9, typePercent: 150, roll: 100,
                                  attackerMoves: [.charge, .pierce], defenderMoves: [.intimidate, .charge], hpA: 30, hpB: 21)
        let frames = BattleReplayScript.makeFrames([hit], mySide: .a)
        XCTAssertEqual(frames.count, 1)
        XCTAssertEqual(frames[0].hint, "剋！")
        XCTAssertEqual(frames[0].moves, ["蓄力", "穿透", "威嚇"])
        XCTAssertEqual(frames[0].popup, ReplayFrame.Popup(side: .b, text: "-9"))
    }

    // MARK: Deck builder

    func testPrefillTakesTheBroughtCardOrTheLastDeck() {
        let available = ["0050", "0056", "006208", "00878", "00713", "00679B"]
        XCTAssertEqual(BattleDeck.prefill(preselect: "0056", last: ["0050"], available: available), ["0056"])
        XCTAssertEqual(BattleDeck.prefill(preselect: "9999", last: ["0050"], available: available), [],
                       "A card that can not fight is not put in")
        XCTAssertEqual(BattleDeck.prefill(preselect: nil, last: ["0056", "0050", "0056", "9999", "006208", "00878", "00713", "00679B"],
                                          available: available),
                       ["0056", "0050", "006208", "00878", "00713"], "Each once, still collected, five at most")
        XCTAssertEqual(BattleDeck.prefill(preselect: nil, last: [], available: available), [])
    }

    func testADeckIsFiveCardsInSlotOrderWithTheirTraining() throws {
        var game = GameState()
        game.cardTraining["0050"] = CardTraining(level: 3, alloc: StatAllocation(atk: 2, def: 0, hp: 0, spd: 0))
        let codes = ["0050", "0056", "006208", "00878", "00713"]
        let deck = try XCTUnwrap(BattleDeck.deck(codes, game: game, series: { _ in .marketCap }))
        XCTAssertEqual(deck.map(\.code), codes)
        XCTAssertEqual(deck.map(\.order), [1, 2, 3, 4, 5])
        XCTAssertEqual(deck.first?.level, 3)
        XCTAssertEqual(deck.first?.alloc.atk, 2)
        XCTAssertNil(BattleDeck.deck(Array(codes.prefix(4)), game: game, series: { _ in .marketCap }))
        XCTAssertNil(BattleDeck.deck(["0050", "0050", "006208", "00878", "00713"], game: game, series: { _ in .marketCap }))
    }

    func testCandidatesAreCollectedCatalogueCardsOnce() {
        let funds = [
            Fund(id: "0056", name: "元大高股息", strategy: .income),
            Fund(id: "0050", name: "元大台灣50", strategy: .saving),
            Fund(id: "0050", name: "元大台灣50", strategy: .saving),
            Fund(id: "bad code", name: "壞代號", strategy: .saving),
            Fund(id: "006208", name: "富邦台50", strategy: .saving),
        ]
        let now = Date()
        let collected: [String: Date] = ["0050": now, "0056": now, "bad code": now, "00878": now]
        XCTAssertEqual(BattleDeck.candidates(collected: collected, funds: funds).map(\.id), ["0050", "0056"])
    }

    func testChallengeCodes() {
        XCTAssertEqual(BattleDeck.codeDigits("12a3４5678"), "123567")
        XCTAssertEqual(BattleDeck.codeDigits(""), "")
        XCTAssertTrue(BattleDeck.isCode("123456"))
        XCTAssertFalse(BattleDeck.isCode("12345"))
        XCTAssertFalse(BattleDeck.isCode("1234567"))
        XCTAssertFalse(BattleDeck.isCode("１２３４５６"))
    }

    func testDaysLeftRoundUpAndStopAtZero() {
        let now = Date()
        XCTAssertEqual(BattleDeck.daysLeft(until: now.addingTimeInterval(7 * 86_400), now: now), 7)
        XCTAssertEqual(BattleDeck.daysLeft(until: now.addingTimeInterval(6.1 * 86_400), now: now), 7)
        XCTAssertEqual(BattleDeck.daysLeft(until: now.addingTimeInterval(1), now: now), 1)
        XCTAssertEqual(BattleDeck.daysLeft(until: now.addingTimeInterval(-60), now: now), 0)
        XCTAssertEqual(BattleText.daysLeft(3), "還有 3 天")
    }

    func testScoresAreFromOurSide() {
        var record = Battle.demoRecord(now: Date())
        XCTAssertEqual(BattleDeck.score(record), "3:2")
        XCTAssertEqual(BattleDeck.outcome(record), "贏 3:2")
        record.mySide = .b
        XCTAssertEqual(BattleDeck.score(record), "2:3")
        XCTAssertEqual(BattleDeck.outcome(record), "輸 2:3")
    }

    func testDatesAreInTaipeiTime() {
        XCTAssertEqual(BattleDeck.dateText(Date(timeIntervalSince1970: 0)), "1970/01/01 08:00")
    }

    func testTheLastDeckIsRemembered() {
        let name = "BattleViewModelTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defer { defaults.removePersistentDomain(forName: name) }
        XCTAssertEqual(BattleDeck.last(defaults), [])
        BattleDeck.save(["0050", "0056"], defaults)
        XCTAssertEqual(BattleDeck.last(defaults), ["0050", "0056"])
    }

    // MARK: Words

    func testShareTextIsWordForWord() {
        XCTAssertEqual(BattleShare.text(code: "123456"),
                       "我在存股獸向你發出卡牌挑戰！挑戰碼 123456，7 天內有效。打開存股獸 › 對戰 › 輸入挑戰碼就能應戰：etftogo://battle?code=123456")
    }

    func testCollectMoreSaysHowMany() {
        XCTAssertEqual(BattleText.collectMore(3), "收集 5 張圖鑑卡才能組牌組（目前 3 張）")
    }

    func testTheWheelGoesRoundInCounterOrder() {
        let order = TypeWheelView.order
        XCTAssertEqual(order, [.marketCap, .theme, .highDividend, .bond])
        for index in order.indices {
            XCTAssertEqual(order[index].counters, order[(index + 1) % order.count], "Each series counters the next one")
        }
        XCTAssertEqual(Set(order).count, DexSeries.allCases.count)
    }
}
