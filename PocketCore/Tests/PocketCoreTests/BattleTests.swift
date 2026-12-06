import XCTest
@testable import PocketCore

/// One event as the contract's appendix 1 writes it (scratch tool: the Python reference model), so a whole battle
/// compares as a list of strings:
/// 「start round first bySeed」, 「hit round attacker number damage roll hpA hpB」, 「reflect round by damage hpA hpB」,
/// 「heal round side amount hpA hpB」, 「ko round side」, 「end round winner hpA hpB winsA winsB bySeed」,
/// 「battle winner winsA winsB」.
private func describe(_ event: BattleEvent) -> String {
    switch event {
    case let .roundStart(round, _, _, first, bySeed):
        return "start \(round) \(first.rawValue) \(bySeed)"
    case let .hit(round, attacker, number, damage, _, roll, _, _, hpA, hpB):
        return "hit \(round) \(attacker.rawValue) \(number) \(damage) \(roll) \(hpA) \(hpB)"
    case let .reflect(round, by, damage, hpA, hpB):
        return "reflect \(round) \(by.rawValue) \(damage) \(hpA) \(hpB)"
    case let .heal(round, side, amount, hpA, hpB):
        return "heal \(round) \(side.rawValue) \(amount) \(hpA) \(hpB)"
    case let .knockout(round, side):
        return "ko \(round) \(side.rawValue)"
    case let .roundEnd(round, winner, hpA, hpB, winsA, winsB, bySeed):
        return "end \(round) \(winner.rawValue) \(hpA) \(hpB) \(winsA) \(winsB) \(bySeed)"
    case let .battleEnd(winner, winsA, winsB):
        return "battle \(winner.rawValue) \(winsA) \(winsB)"
    }
}

/// The round an event belongs to; nil for the battle's end.
private func roundNumber(of event: BattleEvent) -> Int? {
    switch event {
    case let .roundStart(round, _, _, _, _): return round
    case let .hit(round, _, _, _, _, _, _, _, _, _): return round
    case let .reflect(round, _, _, _, _): return round
    case let .heal(round, _, _, _, _): return round
    case let .knockout(round, _): return round
    case let .roundEnd(round, _, _, _, _, _, _): return round
    case .battleEnd: return nil
    }
}

/// What a hit says beyond its numbers: the type bonus and the moves that worked.
private struct HitInfo: Equatable {
    let round: Int
    let attacker: BattleSide
    let number: Int
    let typePercent: Int
    let attackerMoves: [BattleMove]
    let defenderMoves: [BattleMove]
}

private func hitInfo(_ events: [BattleEvent]) -> [HitInfo] {
    events.compactMap { (event) -> HitInfo? in
        guard case let .hit(round, attacker, number, _, typePercent, _, attackerMoves, defenderMoves, _, _) = event else { return nil }
        return HitInfo(round: round, attacker: attacker, number: number, typePercent: typePercent,
                       attackerMoves: attackerMoves, defenderMoves: defenderMoves)
    }
}

/// The two fighters of a round as the round's start event shows them.
private func fighters(_ events: [BattleEvent], round wanted: Int) -> (a: BattleFighter, b: BattleFighter)? {
    for event in events {
        if case let .roundStart(round, a, b, _, _) = event, round == wanted { return (a, b) }
    }
    return nil
}

private func stats(_ atk: Int, _ def: Int, _ hp: Int, _ spd: Int) -> StatAllocation {
    StatAllocation(atk: atk, def: def, hp: hp, spd: spd)
}

/// Card battle (contract §A.2–A.9): the golden vectors, every move, best of five, invalid decks, the wire format, and
/// that no fund figure can reach a battle.
final class BattleTests: XCTestCase {
    /// Round 1 is played by `lead`; orders 2–5 are plain level-1 市值型 cards (codes 2000–2003) that never play in it.
    private func deck(_ lead: DeckCard) -> [DeckCard] {
        [lead] + ["2000", "2001", "2002", "2003"].enumerated().map { DeckCard(code: $0.element, order: $0.offset + 2, series: .marketCap) }
    }

    private func lead(_ code: String, level: Int = 1, _ alloc: StatAllocation = StatAllocation()) -> DeckCard {
        DeckCard(code: code, order: 1, series: .marketCap, level: level, alloc: alloc)
    }

    /// Round 1's events of the two leads (seed 42 unless given). Empty when a deck is refused, so the comparison fails.
    private func roundOne(_ a: DeckCard, _ b: DeckCard, seed: UInt64 = 42) -> [BattleEvent] {
        guard let result = Battle.simulate(deckA: deck(a), deckB: deck(b), seed: seed) else { return [] }
        return result.events.filter { roundNumber(of: $0) == 1 }
    }

    private func percent(_ attacker: DeckCard, _ defender: DeckCard) -> Int {
        Battle.typePercent(attacker: BattleFighter.make(attacker, side: .a, opponent: defender),
                           defender: BattleFighter.make(defender, side: .b, opponent: attacker))
    }

    // MARK: Random numbers and moves (§A.9)

    func testSplitMix64GoldenVectors() {
        var zero = SplitMix64(seed: 0)
        let fromZero = [zero.next(), zero.next(), zero.next()]
        let expectedZero: [UInt64] = [0xe220a8397b1dcdaf, 0x6e789e6aa1b965f4, 0x06c45d188009454f]
        XCTAssertEqual(fromZero, expectedZero)
        var demo = SplitMix64(seed: 0x0123456789abcdef)
        let fromDemo = [demo.next(), demo.next(), demo.next()]
        let expectedDemo: [UInt64] = [0x157a3807a48faa9d, 0xd573529b34a1d093, 0x2f90b72e996dccbe]
        XCTAssertEqual(fromDemo, expectedDemo)
    }

    func testFNVGoldenVectors() {
        let empty: UInt64 = 0xcbf29ce484222325, a: UInt64 = 0xaf63dc4c8601ec8c
        XCTAssertEqual(BattleMoves.fnv1a64(""), empty)
        XCTAssertEqual(BattleMoves.fnv1a64("a"), a)
        let hashes: [String: UInt64] = [
            "0050": 0xc29bd7f9ebb60f68, "00878": 0x49f1d2ab76d77550, "006208": 0x8b4edc8d219ddd39,
            "00679B": 0xa4901d8d2fb69479, "00713": 0x755c32ab8f762a7a, "0056": 0xc29bddf9ebb6199a,
            "00919": 0x40f6b6ab71aa0dea, "00720B": 0xc841be84b76c236a,
        ]
        for (code, hash) in hashes { XCTAssertEqual(BattleMoves.fnv1a64(code), hash, code) }
    }

    func testEachCardsMovesAreFixedByItsCode() {
        // The case order is the index the hash picks from: changing it would change every card's move.
        XCTAssertEqual(BattleMove.allCases.map(\.rawValue), ["first", "ironWall", "recover", "charge", "counter", "pierce",
                                                            "combo", "sturdy", "lastStand", "intimidate", "insight", "steady"])
        let table: [(code: String, primary: BattleMove, second: BattleMove)] = [
            ("0050", .lastStand, .insight), ("00878", .counter, .combo), ("006208", .pierce, .ironWall),
            ("00679B", .ironWall, .intimidate), ("00713", .combo, .first), ("0056", .recover, .sturdy),
            ("00919", .recover, .combo), ("00720B", .recover, .pierce), ("00881", .first, .lastStand),
            ("00692", .recover, .first),
        ]
        for row in table {
            XCTAssertEqual(BattleMoves.primary(for: row.code), row.primary, row.code)
            XCTAssertEqual(BattleMoves.second(for: row.code), row.second, row.code)
        }
        for n in 1000..<1200 {
            let code = String(n)
            XCTAssertNotEqual(BattleMoves.primary(for: code), BattleMoves.second(for: code), "The second move is another one")
        }
        // The second move only at level 10 and only when chosen.
        let ten = DeckCard(code: "0050", order: 1, series: .marketCap, level: 10, lv10: .move)
        XCTAssertEqual(BattleMoves.moves(for: ten), [.lastStand, .insight])
        XCTAssertEqual(BattleMoves.moves(for: DeckCard(code: "0050", order: 1, series: .marketCap, level: 10, lv10: .boost)), [.lastStand])
        XCTAssertEqual(BattleMoves.moves(for: DeckCard(code: "0050", order: 1, series: .marketCap, level: 9, lv10: .move)), [.lastStand])
        XCTAssertEqual(BattleMoves.moves(for: DeckCard(code: "0050", order: 1, series: .marketCap)), [.lastStand])
    }

    func testEveryMoveHasItsWords() {
        for move in BattleMove.allCases {
            XCTAssertFalse(move.name.isEmpty)
            XCTAssertFalse(move.summary.isEmpty)
            XCTAssertFalse(move.enhancedSummary.isEmpty)
            XCTAssertNotEqual(move.summary, move.enhancedSummary, move.rawValue)
        }
    }

    // MARK: Reference battles (§A.9, appendix 1)

    private let referenceOne: [String] = [
        "start 1 b true", "hit 1 b 1 5 107 25 30", "hit 1 a 1 5 95 25 25", "hit 1 b 2 5 101 20 25",
        "hit 1 a 2 5 95 20 20", "hit 1 b 3 5 94 15 20", "hit 1 a 3 6 95 15 14", "hit 1 b 4 5 93 10 14",
        "hit 1 a 4 7 104 10 7", "hit 1 b 5 5 96 5 7", "hit 1 a 5 6 95 5 1", "heal 1 b 3 5 4",
        "end 1 a 5 4 1 0 false", "start 2 a true", "hit 2 a 1 5 92 30 25", "hit 2 b 1 5 97 25 25",
        "reflect 2 a 1 25 24", "hit 2 a 2 5 98 25 19", "hit 2 b 2 5 93 20 19", "reflect 2 a 1 20 18",
        "hit 2 a 3 5 95 20 13", "hit 2 b 3 6 110 14 13", "reflect 2 a 1 14 12", "hit 2 a 4 5 102 14 7",
        "hit 2 b 4 5 96 9 7", "hit 2 a 5 5 108 9 2", "hit 2 b 5 5 100 4 2", "heal 2 b 3 4 5",
        "end 2 b 4 5 1 1 false", "start 3 a true", "hit 3 a 1 4 91 30 26", "hit 3 b 1 8 100 22 26",
        "hit 3 a 2 4 99 22 22", "hit 3 b 2 8 100 14 22", "hit 3 a 3 4 98 14 18", "hit 3 b 3 7 97 7 18",
        "hit 3 a 4 4 98 7 14", "hit 3 b 4 7 91 0 14", "ko 3 a", "heal 3 b 3 0 17",
        "end 3 b 0 17 1 2 false", "start 4 b false", "hit 4 b 1 4 110 26 30", "hit 4 a 1 5 95 26 25",
        "hit 4 b 2 5 92 21 25", "hit 4 a 2 5 95 21 20", "hit 4 b 3 5 103 16 20", "hit 4 a 3 5 94 16 15",
        "hit 4 b 4 5 105 11 15", "hit 4 a 4 5 104 11 10", "hit 4 b 5 5 105 6 10", "hit 4 a 5 5 105 6 5",
        "end 4 a 6 5 2 2 false", "start 5 a true", "hit 5 a 1 5 90 30 25", "hit 5 b 1 5 91 25 25",
        "hit 5 a 2 5 104 25 20", "hit 5 b 2 5 105 20 20", "hit 5 a 3 5 109 20 15", "hit 5 b 3 5 103 15 15",
        "hit 5 a 4 5 101 15 10", "hit 5 b 4 5 95 10 10", "hit 5 a 5 6 110 10 4", "hit 5 b 5 5 104 5 4",
        "hit 5 a 6 3 99 5 1", "heal 5 b 3 5 4", "end 5 a 5 4 3 2 false", "battle a 3 2",
    ]

    private let referenceTwo: [String] = [
        "start 1 a false", "hit 1 a 1 10 106 42 32", "hit 1 b 1 7 105 35 32", "hit 1 a 2 10 106 35 22",
        "hit 1 b 2 7 94 28 22", "hit 1 a 3 10 106 28 12", "hit 1 b 3 7 99 21 12", "hit 1 a 4 14 98 21 0",
        "ko 1 b", "end 1 a 21 0 1 0 false", "start 2 b false", "hit 2 b 1 11 92 25 48",
        "reflect 2 a 2 25 46", "hit 2 a 1 9 98 25 37", "hit 2 b 2 11 95 14 37", "reflect 2 a 2 14 35",
        "hit 2 a 2 10 109 14 25", "hit 2 b 3 11 94 3 25", "reflect 2 a 2 3 23", "hit 2 a 3 9 105 3 14",
        "hit 2 b 4 13 105 0 14", "ko 2 a", "heal 2 b 8 0 22", "end 2 b 0 22 1 1 false",
        "start 3 a false", "hit 3 a 1 7 92 48 29", "hit 3 b 1 8 103 40 29", "hit 3 a 2 8 108 40 21",
        "hit 3 b 2 8 110 32 21", "hit 3 a 3 7 96 32 14", "hit 3 b 3 8 103 24 14", "hit 3 a 4 7 102 24 7",
        "hit 3 b 4 7 93 17 7", "hit 3 a 5 7 96 17 0", "ko 3 b", "end 3 a 17 0 2 1 false",
        "start 4 b false", "hit 4 b 1 2 97 40 30", "hit 4 a 1 5 96 40 25", "hit 4 b 2 1 104 39 25",
        "hit 4 a 2 6 110 39 19", "hit 4 b 3 2 106 37 19", "hit 4 a 3 5 91 37 14", "hit 4 b 4 2 91 35 14",
        "hit 4 a 4 5 94 35 9", "hit 4 b 5 2 110 33 9", "hit 4 a 5 5 108 33 4", "end 4 a 33 4 3 1 false",
        "battle a 3 1",
    ]

    private let referenceTwoA: [DeckCard] = [
        DeckCard(code: "0050", order: 1, series: .marketCap, level: 10, alloc: stats(3, 2, 2, 2), lv10: .move),
        DeckCard(code: "00878", order: 2, series: .highDividend, level: 5, alloc: stats(2, 1, 1, 0)),
        DeckCard(code: "006208", order: 3, series: .marketCap, level: 10, alloc: stats(2, 2, 3, 2), lv10: .boost),
        DeckCard(code: "00679B", order: 4, series: .bond, level: 6, alloc: stats(0, 3, 2, 0)),
        DeckCard(code: "00713", order: 5, series: .highDividend, level: 3, alloc: stats(1, 0, 1, 0)),
    ]

    private let referenceTwoB: [DeckCard] = [
        DeckCard(code: "0056", order: 1, series: .highDividend, level: 7, alloc: stats(2, 2, 2, 0)),
        DeckCard(code: "00919", order: 2, series: .highDividend, level: 10, alloc: stats(4, 0, 3, 2), lv10: .move),
        DeckCard(code: "00720B", order: 3, series: .bond, level: 5, alloc: stats(1, 1, 1, 1)),
        DeckCard(code: "00881", order: 4, series: .theme, level: 2, alloc: stats(0, 0, 0, 1)),
        DeckCard(code: "00692", order: 5, series: .marketCap, level: 4, alloc: stats(1, 1, 1, 0)),
    ]

    func testReferenceBattleOneEventByEvent() throws {
        let seed = try XCTUnwrap(Battle.seed(hex: Battle.demoSeed))
        let result = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed))
        XCTAssertEqual(result.events.map(describe), referenceOne)
        XCTAssertEqual(result.winner, .a)
        XCTAssertEqual(result.rounds, [.a, .b, .b, .a, .a])
        XCTAssertEqual(result.winsA, 3)
        XCTAssertEqual(result.winsB, 2)
        // Round 3 is 006208 市值型 against 00720B 債券: 債券 beats 市值型 on the wheel.
        let third = hitInfo(result.events).filter { $0.round == 3 }
        XCTAssertEqual(Set(third.filter { $0.attacker == .a }.map(\.typePercent)), [75])
        XCTAssertEqual(Set(third.filter { $0.attacker == .b }.map(\.typePercent)), [150])
        XCTAssertEqual(Set(hitInfo(result.events).filter { $0.round != 3 }.map(\.typePercent)), [100])
    }

    func testReferenceBattleTwoEventByEvent() throws {
        let result = try XCTUnwrap(Battle.simulate(deckA: referenceTwoA, deckB: referenceTwoB, seed: 0))
        XCTAssertEqual(result.events.map(describe), referenceTwo)
        XCTAssertEqual(result.winner, .a)
        XCTAssertEqual(result.rounds, [.a, .b, .a, .a])
        XCTAssertEqual(result.winsA, 3)
        XCTAssertEqual(result.winsB, 1)
        // 0050 learnt 看破 as its second move: 0056's 回氣 stops working in round 1.
        let first = try XCTUnwrap(fighters(result.events, round: 1))
        XCTAssertEqual(first.a.moves, [.lastStand, .insight])
        XCTAssertEqual(first.b.moves, [])
        XCTAssertEqual(first.b.cancelled, [.recover])
        XCTAssertEqual(first.a.maxHP, 42)
        let second = try XCTUnwrap(fighters(result.events, round: 2))
        XCTAssertEqual(second.b.moves, [.recover, .combo])
    }

    func testTheBattleIsTheSameEveryTime() throws {
        let seed: UInt64 = 0x0123456789abcdef
        let once = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed))
        for _ in 0..<5 {
            XCTAssertEqual(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed), once)
        }
        // The line-up is the order field, not the order the cards arrive in.
        let shuffledA = Array(Battle.demoDeckA.reversed()), shuffledB = [Battle.demoDeckB[2], Battle.demoDeckB[0], Battle.demoDeckB[4],
                                                                         Battle.demoDeckB[1], Battle.demoDeckB[3]]
        XCTAssertEqual(Battle.simulate(deckA: shuffledA, deckB: shuffledB, seed: seed), once)
        // The seed is the only chance: another seed, another battle.
        let other = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: 0))
        XCTAssertNotEqual(other.events, once.events)
        XCTAssertEqual(other.winner, .b)
        XCTAssertEqual(other.rounds, [.a, .b, .b, .a, .b])
    }

    func testSwappedDecksAreAnotherBattle() throws {
        let seed: UInt64 = 0x0123456789abcdef
        let one = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckB, deckB: Battle.demoDeckA, seed: seed))
        XCTAssertEqual(one.winner, .a)
        XCTAssertEqual(one.rounds, [.a, .b, .a, .b, .a])
        let two = try XCTUnwrap(Battle.simulate(deckA: referenceTwoB, deckB: referenceTwoA, seed: 0))
        XCTAssertEqual(two.winner, .b)
        XCTAssertEqual(two.rounds, [.b, .a, .b, .b])
    }

    // MARK: Best of five

    func testBestOfFiveStopsAtThreeWins() throws {
        let strong = (0..<5).map { DeckCard(code: String(2000 + $0), order: $0 + 1, series: .marketCap, level: 10, alloc: stats(9, 0, 0, 0)) }
        let weak = (0..<5).map { DeckCard(code: String(2000 + $0), order: $0 + 1, series: .marketCap) }
        let result = try XCTUnwrap(Battle.simulate(deckA: strong, deckB: weak, seed: 7))
        XCTAssertEqual(result.rounds, [.a, .a, .a], "Rounds 4 and 5 are not played")
        XCTAssertEqual(result.winner, .a)
        XCTAssertEqual(result.winsA, 3)
        XCTAssertEqual(result.winsB, 0)
        XCTAssertEqual(result.events.compactMap(roundNumber).max(), 3)
        XCTAssertEqual(result.events.last, .battleEnd(winner: .a, winsA: 3, winsB: 0))
        XCTAssertEqual(result.events.filter { if case .battleEnd = $0 { return true } else { return false } }.count, 1)
        // A full five rounds when it goes to 2–2.
        let five = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: 0x0123456789abcdef))
        XCTAssertEqual(five.rounds.count, 5)
        XCTAssertEqual(five.events.compactMap(roundNumber).max(), 5)
    }

    // MARK: Stats and the type wheel

    func testStatsComeFromTheBaseAndTheTraining() {
        let plain = BattleFighter.make(DeckCard(code: "2004", order: 1, series: .bond), side: .a,
                                       opponent: DeckCard(code: "2004", order: 1, series: .bond))
        XCTAssertEqual([plain.atk, plain.def, plain.maxHP, plain.spd], [10, 10, 30, 10])
        XCTAssertFalse(plain.enhanced)
        let trained = BattleFighter.make(DeckCard(code: "2004", order: 1, series: .bond, level: 10, alloc: stats(1, 2, 3, 3)), side: .b,
                                         opponent: DeckCard(code: "2004", order: 1, series: .bond))
        XCTAssertEqual([trained.atk, trained.def, trained.maxHP, trained.spd], [12, 14, 48, 16])
        XCTAssertTrue(trained.enhanced)
        XCTAssertFalse(BattleFighter.make(DeckCard(code: "2004", order: 1, series: .bond, level: 4), side: .a,
                                          opponent: plain.card).enhanced, "Moves grow stronger from level 5")
        XCTAssertTrue(BattleFighter.make(DeckCard(code: "2004", order: 1, series: .bond, level: 5), side: .a,
                                         opponent: plain.card).enhanced)
    }

    func testTypeWheelMultipliers() {
        XCTAssertEqual(DexSeries.marketCap.counters, .theme)
        XCTAssertEqual(DexSeries.theme.counters, .highDividend)
        XCTAssertEqual(DexSeries.highDividend.counters, .bond)
        XCTAssertEqual(DexSeries.bond.counters, .marketCap)
        for s in DexSeries.allCases {
            XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: s), DeckCard(code: "2004", order: 1, series: s.counters)), 150, s.key)
            XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: s.counters), DeckCard(code: "2004", order: 1, series: s)), 75, s.key)
            XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: s), DeckCard(code: "2004", order: 1, series: s)), 100, s.key)
        }
        // Across the wheel nobody has the edge.
        XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: .marketCap), DeckCard(code: "2004", order: 1, series: .highDividend)), 100)
        XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: .highDividend), DeckCard(code: "2004", order: 1, series: .marketCap)), 100)
        XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: .theme), DeckCard(code: "2004", order: 1, series: .bond)), 100)
        XCTAssertEqual(percent(DeckCard(code: "2000", order: 1, series: .bond), DeckCard(code: "2004", order: 1, series: .theme)), 100)
    }

    func testLevelTenBoostRaisesOnlyTheAdvantage() {
        let boosted = DeckCard(code: "2000", order: 1, series: .marketCap, level: 10, lv10: .boost)
        XCTAssertEqual(percent(boosted, DeckCard(code: "2004", order: 1, series: .theme)), 170)
        XCTAssertEqual(percent(boosted, DeckCard(code: "2004", order: 1, series: .bond)), 75, "Being beaten is not softened")
        XCTAssertEqual(percent(boosted, DeckCard(code: "2004", order: 1, series: .highDividend)), 100)
        let learnt = DeckCard(code: "2000", order: 1, series: .marketCap, level: 10, lv10: .move)
        XCTAssertEqual(percent(learnt, DeckCard(code: "2004", order: 1, series: .theme)), 150, "The other choice keeps ×1.5")
    }

    func testEnhancedInsightCancelsTheDisadvantage() {
        // 1015's move is 看破; 市值型 beats 主題.
        XCTAssertEqual(BattleMoves.primary(for: "1015"), .insight)
        let beaten = DeckCard(code: "2004", order: 1, series: .marketCap)
        XCTAssertEqual(percent(DeckCard(code: "1015", order: 1, series: .theme, level: 4), beaten), 75)
        XCTAssertEqual(percent(DeckCard(code: "1015", order: 1, series: .theme, level: 5), beaten), 100)
        XCTAssertEqual(percent(DeckCard(code: "1015", order: 1, series: .marketCap, level: 5), DeckCard(code: "2004", order: 1, series: .theme)), 150)
    }

    // MARK: Every move (§A.5), round 1 of two one-card line-ups

    func testFirstGoesFirstAndHitsHarder() {
        XCTAssertEqual(BattleMoves.primary(for: "1004"), .first)
        // 1006 is faster, but 先制 still goes first; hit 1 ×1.6.
        let events = roundOne(lead("1004"), lead("1006", level: 2, stats(0, 0, 0, 1)))
        XCTAssertEqual(events.map(describe), [
            "start 1 a false", "hit 1 a 1 9 109 30 21", "hit 1 b 1 5 109 25 21", "hit 1 a 2 5 90 25 16", "hit 1 b 2 5 99 20 16",
            "hit 1 a 3 5 103 20 11", "hit 1 b 3 5 108 15 11", "hit 1 a 4 5 106 15 6", "hit 1 b 4 6 110 9 6", "hit 1 a 5 5 103 9 1",
            "hit 1 b 5 5 95 4 1", "heal 1 b 3 4 4", "end 1 b 4 4 0 1 true",
        ])
        let hits = hitInfo(events)
        XCTAssertEqual(hits.first { $0.attacker == .a && $0.number == 1 }?.attackerMoves, [.first])
        XCTAssertEqual(hits.first { $0.attacker == .a && $0.number == 2 }?.attackerMoves, [])
        // Both have 先制: the faster one goes first.
        XCTAssertEqual(roundOne(lead("1004"), lead("1013", level: 2, stats(0, 0, 0, 1))).map(describe), [
            "start 1 b false", "hit 1 b 1 9 109 21 30", "hit 1 a 1 9 109 21 21", "hit 1 b 2 5 90 16 21", "hit 1 a 2 5 99 16 16",
            "hit 1 b 3 5 103 11 16", "hit 1 a 3 5 108 11 11", "hit 1 b 4 5 106 6 11", "hit 1 a 4 6 110 6 5", "hit 1 b 5 5 103 1 5",
            "hit 1 a 5 5 95 1 0", "ko 1 b", "end 1 a 1 0 1 0 false",
        ])
        // Enhanced: hit 2 too.
        let enhanced = roundOne(lead("1004", level: 5), lead("1006"))
        XCTAssertEqual(enhanced.map(describe), [
            "start 1 a false", "hit 1 a 1 9 109 30 21", "hit 1 b 1 5 109 25 21", "hit 1 a 2 7 90 25 14", "hit 1 b 2 5 99 20 14",
            "hit 1 a 3 5 103 20 9", "hit 1 b 3 5 108 15 9", "hit 1 a 4 5 106 15 4", "hit 1 b 4 6 110 9 4", "hit 1 a 5 5 103 9 0",
            "ko 1 b", "end 1 a 9 0 1 0 false",
        ])
        XCTAssertEqual(hitInfo(enhanced).first { $0.attacker == .a && $0.number == 2 }?.attackerMoves, [.first])
    }

    func testIronWallHalvesTheFirstHitTaken() {
        XCTAssertEqual(BattleMoves.primary(for: "1003"), .ironWall)
        let events = roundOne(lead("1003"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 3 109 27 30", "hit 1 a 1 5 90 27 25", "hit 1 b 2 5 99 22 25", "hit 1 a 2 5 103 22 20",
            "hit 1 b 3 5 108 17 20", "hit 1 a 3 5 106 17 15", "hit 1 b 4 6 110 11 15", "hit 1 a 4 5 103 11 10", "hit 1 b 5 5 95 6 10",
            "hit 1 a 5 5 95 6 5", "heal 1 b 3 6 8", "end 1 b 6 8 0 1 false",
        ])
        let hits = hitInfo(events)
        XCTAssertEqual(hits.first { $0.attacker == .b && $0.number == 1 }?.defenderMoves, [.ironWall])
        XCTAssertEqual(hits.first { $0.attacker == .b && $0.number == 2 }?.defenderMoves, [])
        // Enhanced: the first two hits.
        XCTAssertEqual(roundOne(lead("1003", level: 5), lead("1006")).map(describe), [
            "start 1 b true", "hit 1 b 1 3 109 27 30", "hit 1 a 1 5 90 27 25", "hit 1 b 2 2 99 25 25", "hit 1 a 2 5 103 25 20",
            "hit 1 b 3 5 108 20 20", "hit 1 a 3 5 106 20 15", "hit 1 b 4 6 110 14 15", "hit 1 a 4 5 103 14 10", "hit 1 b 5 5 95 9 10",
            "hit 1 a 5 5 95 9 5", "heal 1 b 3 9 8", "end 1 a 9 8 1 0 false",
        ])
    }

    func testRecoverHealsAStandingCardUpToItsMaximum() {
        XCTAssertEqual(BattleMoves.primary(for: "1006"), .recover)
        // Knocked out: no recovery.
        XCTAssertEqual(roundOne(lead("1006"), lead("1009")).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 9 108 11 20", "hit 1 a 3 5 106 11 15", "hit 1 b 4 6 110 5 15", "hit 1 a 4 5 103 5 10", "hit 1 b 5 5 95 0 10",
            "ko 1 a", "end 1 b 0 10 0 1 false",
        ])
        // Enhanced (8) but only 5 short of the maximum: heals 5.
        XCTAssertEqual(roundOne(lead("1006", level: 10, stats(0, 9, 0, 0)), lead("1009")).map(describe), [
            "start 1 b true", "hit 1 b 1 1 109 29 30", "hit 1 a 1 5 90 29 25", "hit 1 b 2 1 99 28 25", "hit 1 a 2 5 103 28 20",
            "hit 1 b 3 1 108 27 20", "hit 1 a 3 5 106 27 15", "hit 1 b 4 1 110 26 15", "hit 1 a 4 5 103 26 10", "hit 1 b 5 1 95 25 10",
            "hit 1 a 5 5 95 25 5", "heal 1 a 5 30 5", "end 1 a 30 5 1 0 false",
        ])
    }

    func testChargeHitsHarderOnTheThirdHit() {
        XCTAssertEqual(BattleMoves.primary(for: "1009"), .charge)
        let events = roundOne(lead("1009"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 8 106 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ])
        XCTAssertEqual(hitInfo(events).filter { $0.attacker == .a && !$0.attackerMoves.isEmpty }.map(\.number), [3])
        // Enhanced: the fifth too.
        let enhanced = roundOne(lead("1009", level: 5), lead("1006"))
        XCTAssertEqual(enhanced.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 8 106 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 8 95 4 0", "ko 1 b", "end 1 a 4 0 1 0 false",
        ])
        XCTAssertEqual(hitInfo(enhanced).filter { $0.attacker == .a && $0.attackerMoves == [.charge] }.map(\.number), [3, 5])
    }

    func testCounterStrikesBackThreeTimesARound() {
        XCTAssertEqual(BattleMoves.primary(for: "1000"), .counter)
        XCTAssertEqual(roundOne(lead("1006"), lead("1000")).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "reflect 1 b 1 24 25", "hit 1 b 2 5 99 19 25",
            "hit 1 a 2 5 103 19 20", "reflect 1 b 1 18 20", "hit 1 b 3 5 108 13 20", "hit 1 a 3 5 106 13 15", "reflect 1 b 1 12 15",
            "hit 1 b 4 6 110 6 15", "hit 1 a 4 5 103 6 10", "hit 1 b 5 5 95 1 10", "hit 1 a 5 5 95 1 5", "heal 1 a 3 4 5",
            "end 1 b 4 5 0 1 false",
        ])
        // Enhanced: 2 a time.
        XCTAssertEqual(roundOne(lead("1006"), lead("1000", level: 5)).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "reflect 1 b 2 23 25", "hit 1 b 2 5 99 18 25",
            "hit 1 a 2 5 103 18 20", "reflect 1 b 2 16 20", "hit 1 b 3 5 108 11 20", "hit 1 a 3 5 106 11 15", "reflect 1 b 2 9 15",
            "hit 1 b 4 6 110 3 15", "hit 1 a 4 5 103 3 10", "hit 1 b 5 5 95 0 10", "ko 1 a", "end 1 b 0 10 0 1 false",
        ])
        // A strike back can knock the attacker out, and the round ends there.
        XCTAssertEqual(roundOne(lead("1009"), lead("1000", level: 3, stats(2, 0, 0, 0)), seed: 12).map(describe), [
            "start 1 b true", "hit 1 b 1 9 99 21 30", "hit 1 a 1 5 92 21 25", "reflect 1 b 1 20 25", "hit 1 b 2 9 99 11 25",
            "hit 1 a 2 5 106 11 20", "reflect 1 b 1 10 20", "hit 1 b 3 9 101 1 20", "hit 1 a 3 8 100 1 12", "reflect 1 b 1 0 12",
            "ko 1 a", "end 1 b 0 12 0 1 false",
        ])
    }

    func testPierceIgnoresSomeDefence() {
        // The floor at 守 0 can not be reached by a valid deck (守 is never below its base of 10), so it is the
        // arithmetic's guard only; these are the cases a deck can reach.
        XCTAssertEqual(BattleMoves.primary(for: "1014"), .pierce)
        let events = roundOne(lead("1014"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 6 103 20 19",
            "hit 1 b 3 5 108 15 19", "hit 1 a 3 6 106 15 13", "hit 1 b 4 6 110 9 13", "hit 1 a 4 6 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ])
        XCTAssertEqual(Set(hitInfo(events).filter { $0.attacker == .a }.map(\.attackerMoves)), [[.pierce]])
        // Enhanced against a defensive card (守 18 → 15); its enhanced 回氣 heals 8.
        XCTAssertEqual(roundOne(lead("1014", level: 5), lead("1006", level: 5, stats(0, 4, 0, 0))).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 2 90 25 28", "hit 1 b 2 5 99 20 28", "hit 1 a 2 3 103 20 25",
            "hit 1 b 3 5 108 15 25", "hit 1 a 3 3 106 15 22", "hit 1 b 4 6 110 9 22", "hit 1 a 4 3 103 9 19", "hit 1 b 5 5 95 4 19",
            "hit 1 a 5 2 95 4 17", "heal 1 b 8 4 25", "end 1 b 4 25 0 1 false",
        ])
    }

    func testComboAddsASixthHit() {
        XCTAssertEqual(BattleMoves.primary(for: "1002"), .combo)
        let events = roundOne(lead("1002"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 5 106 15 15", "hit 1 b 4 6 110 9 15", "hit 1 a 4 5 103 9 10", "hit 1 b 5 5 95 4 10",
            "hit 1 a 5 5 95 4 5", "hit 1 a 6 3 103 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ])
        XCTAssertEqual(hitInfo(events).last?.attackerMoves, [.combo])
        XCTAssertEqual(roundOne(lead("1002", level: 5), lead("1006", level: 5, stats(0, 0, 4, 0))).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 54", "hit 1 a 1 5 90 25 49", "hit 1 b 2 5 99 20 49", "hit 1 a 2 5 103 20 44",
            "hit 1 b 3 5 108 15 44", "hit 1 a 3 5 106 15 39", "hit 1 b 4 6 110 9 39", "hit 1 a 4 5 103 9 34", "hit 1 b 5 5 95 4 34",
            "hit 1 a 5 5 95 4 29", "hit 1 a 6 8 103 4 21", "heal 1 b 8 4 29", "end 1 b 4 29 0 1 false",
        ])
    }

    func testSturdyAddsHP() throws {
        XCTAssertEqual(BattleMoves.primary(for: "1005"), .sturdy)
        let events = roundOne(lead("1005"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 29 30", "hit 1 a 1 5 90 29 25", "hit 1 b 2 5 99 24 25", "hit 1 a 2 5 103 24 20",
            "hit 1 b 3 5 108 19 20", "hit 1 a 3 5 106 19 15", "hit 1 b 4 6 110 13 15", "hit 1 a 4 5 103 13 10", "hit 1 b 5 5 95 8 10",
            "hit 1 a 5 5 95 8 5", "heal 1 b 3 8 8", "end 1 b 8 8 0 1 false",
        ])
        XCTAssertEqual(try XCTUnwrap(fighters(events, round: 1)).a.maxHP, 34)
        XCTAssertEqual(try XCTUnwrap(fighters(roundOne(lead("1005", level: 5), lead("1006")), round: 1)).a.maxHP, 40)
    }

    func testLastStandHitsHarderAtHalfHP() {
        XCTAssertEqual(BattleMoves.primary(for: "1008"), .lastStand)
        let events = roundOne(lead("1008"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 7 106 15 13", "hit 1 b 4 6 110 9 13", "hit 1 a 4 6 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 6 95 4 1", "heal 1 b 3 4 4", "end 1 a 4 4 1 0 true",
        ])
        XCTAssertEqual(hitInfo(events).filter { $0.attacker == .a && $0.attackerMoves == [.lastStand] }.map(\.number), [3, 4, 5],
                       "From 15 of 30 HP")
    }

    func testIntimidateSoftensEveryHitTaken() {
        XCTAssertEqual(BattleMoves.primary(for: "1007"), .intimidate)
        let events = roundOne(lead("1006"), lead("1007"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 4 90 25 26", "hit 1 b 2 5 99 20 26", "hit 1 a 2 5 103 20 21",
            "hit 1 b 3 5 108 15 21", "hit 1 a 3 5 106 15 16", "hit 1 b 4 6 110 9 16", "hit 1 a 4 5 103 9 11", "hit 1 b 5 5 95 4 11",
            "hit 1 a 5 4 95 4 7", "heal 1 a 3 7 7", "end 1 a 7 7 1 0 true",
        ])
        XCTAssertEqual(Set(hitInfo(events).filter { $0.attacker == .a }.map(\.defenderMoves)), [[.intimidate]])
        XCTAssertEqual(roundOne(lead("1006"), lead("1007", level: 5)).map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 4 90 25 26", "hit 1 b 2 5 99 20 26", "hit 1 a 2 4 103 20 22",
            "hit 1 b 3 5 108 15 22", "hit 1 a 3 4 106 15 18", "hit 1 b 4 6 110 9 18", "hit 1 a 4 4 103 9 14", "hit 1 b 5 5 95 4 14",
            "hit 1 a 5 4 95 4 10", "heal 1 a 3 7 10", "end 1 b 7 10 0 1 false",
        ])
    }

    func testSteadyFixesTheRollWithoutShiftingTheDraws() {
        XCTAssertEqual(BattleMoves.primary(for: "1001"), .steady)
        let events = roundOne(lead("1001"), lead("1006"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 6 110 25 24", "hit 1 b 2 5 99 20 24", "hit 1 a 2 6 110 20 18",
            "hit 1 b 3 5 108 15 18", "hit 1 a 3 6 110 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ])
        XCTAssertEqual(hitInfo(events).filter { $0.attacker == .a && $0.attackerMoves == [.steady] }.map(\.number), [1, 2, 3])
        // The other side's rolls are the ones it would have had against a card without 穩定.
        let without = roundOne(lead("1009"), lead("1006"))
        let rolls = { (list: [BattleEvent]) -> [Int] in
            list.compactMap { (event) -> Int? in
                guard case let .hit(_, attacker, _, _, _, roll, _, _, _, _) = event, attacker == .b else { return nil }
                return roll
            }
        }
        XCTAssertEqual(rolls(events), rolls(without))
        XCTAssertEqual(rolls(events), [109, 99, 108, 110, 95])
        // Enhanced: every own roll 110, every roll against it 90.
        let enhanced = roundOne(lead("1001", level: 5), lead("1006"))
        XCTAssertEqual(enhanced.map(describe), [
            "start 1 b true", "hit 1 b 1 5 90 25 30", "hit 1 a 1 6 110 25 24", "hit 1 b 2 5 90 20 24", "hit 1 a 2 6 110 20 18",
            "hit 1 b 3 5 90 15 18", "hit 1 a 3 6 110 15 12", "hit 1 b 4 5 90 10 12", "hit 1 a 4 6 110 10 6", "hit 1 b 5 5 90 5 6",
            "hit 1 a 5 6 110 5 0", "ko 1 b", "end 1 a 5 0 1 0 false",
        ])
        XCTAssertEqual(Set(hitInfo(enhanced).filter { $0.attacker == .b }.map(\.defenderMoves)), [[.steady]])
    }

    func testInsightCancelsTheOpponentsMoves() throws {
        // 看破 against 厚實: the 厚實 is cancelled before the stats, so no extra HP.
        let events = roundOne(lead("1015"), lead("1005"))
        XCTAssertEqual(events.map(describe), [
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 5 106 15 15", "hit 1 b 4 6 110 9 15", "hit 1 a 4 5 103 9 10", "hit 1 b 5 5 95 4 10",
            "hit 1 a 5 5 95 4 5", "end 1 b 4 5 0 1 false",
        ])
        let pair = try XCTUnwrap(fighters(events, round: 1))
        XCTAssertEqual(pair.a.moves, [.insight])
        XCTAssertEqual(pair.b.moves, [])
        XCTAssertEqual(pair.b.cancelled, [.sturdy])
        XCTAssertEqual(pair.b.maxHP, 30)
        // 看破 never cancels 看破.
        XCTAssertEqual(BattleMoves.primary(for: "1024"), .insight)
        let both = try XCTUnwrap(fighters(roundOne(lead("1015"), lead("1024")), round: 1))
        XCTAssertEqual(both.a.moves, [.insight])
        XCTAssertEqual(both.b.moves, [.insight])
        XCTAssertEqual(both.b.cancelled, [])
    }

    // MARK: Invalid decks

    func testInvalidDecksAreRefused() {
        let good = Battle.demoDeckA
        XCTAssertTrue(Battle.isValid(good))
        XCTAssertFalse(Battle.isValid(Array(good.prefix(4))), "Four cards")
        XCTAssertFalse(Battle.isValid(good + [DeckCard(code: "00881", order: 5, series: .theme)]), "Six cards")
        var cards = good
        cards[1].code = "0050"
        XCTAssertFalse(Battle.isValid(cards), "The same card twice")
        cards = good
        cards[1].order = 1
        XCTAssertFalse(Battle.isValid(cards), "The same place twice")
        XCTAssertFalse(Battle.isValid(good.map { (card) -> DeckCard in var c = card; c.order -= 1; return c }), "Places 0–4")
        cards = good
        cards[0].level = 3
        cards[0].alloc = stats(1, 1, 0, 0)
        XCTAssertTrue(Battle.isValid(cards), "Level 3 has 2 points to hand out")
        cards[0].alloc = stats(1, 1, 1, 0)
        XCTAssertFalse(Battle.isValid(cards), "More points than the level gives")
        cards[0].alloc = stats(-1, 2, 0, 0)
        XCTAssertFalse(Battle.isValid(cards), "A negative stat")
        cards[0].level = 10
        cards[0].alloc = stats(Int.max, Int.max, 0, 0)
        XCTAssertFalse(Battle.isValid(cards), "Huge numbers are refused, not a crash")
        cards = good
        cards[0].level = 9
        cards[0].lv10 = .move
        XCTAssertFalse(Battle.isValid(cards), "A level-10 choice below level 10")
        cards[0].level = 10
        XCTAssertTrue(Battle.isValid(cards))
        cards[0].level = 11
        cards[0].lv10 = nil
        XCTAssertFalse(Battle.isValid(cards), "Level 11")
        cards[0].level = 0
        XCTAssertFalse(Battle.isValid(cards), "Level 0")
        for code in ["0050.TW", "abc", "", "0050b", "1234567"] {
            cards = good
            cards[0].code = code
            XCTAssertFalse(Battle.isValid(cards), code)
        }
        cards = good
        cards[2].level = 0
        XCTAssertNil(Battle.simulate(deckA: good, deckB: cards, seed: 1))
        XCTAssertNil(Battle.simulate(deckA: cards, deckB: good, seed: 1))
    }

    // MARK: Seeds and the wire format

    func testSeedIsSixteenLowercaseHexCharacters() {
        XCTAssertEqual(Battle.seed(hex: "0123456789abcdef"), 0x0123456789abcdef)
        XCTAssertEqual(Battle.seed(hex: "0000000000000000"), 0)
        XCTAssertEqual(Battle.seed(hex: "ffffffffffffffff"), UInt64.max)
        for bad in ["0123456789ABCDEF", "0123456789abcde", "0123456789abcdef0", "0123456789abcdeg", "", "+123456789abcdef", " 123456789abcdef"] {
            XCTAssertNil(Battle.seed(hex: bad), bad)
        }
        XCTAssertEqual(Battle.hex(0), "0000000000000000")
        XCTAssertEqual(Battle.hex(0x0123456789abcdef), "0123456789abcdef")
        XCTAssertEqual(Battle.hex(UInt64.max), "ffffffffffffffff")
        XCTAssertEqual(Battle.hex(0xabc), "0000000000000abc")
        for value: UInt64 in [0, 1, 42, 0xdeadbeef, UInt64.max] { XCTAssertEqual(Battle.seed(hex: Battle.hex(value)), value) }
    }

    func testDeckCardWireFormat() throws {
        let card = DeckCard(code: "00878", order: 2, series: .highDividend, level: 3, alloc: stats(1, 0, 1, 0))
        let data = try JSONEncoder().encode(card)
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        XCTAssertEqual(Set(object.keys), ["code", "order", "series", "level", "alloc"], "No fund figure, and no lv10 when there is none")
        XCTAssertEqual(object["series"] as? String, "highDividend")
        let alloc = try XCTUnwrap(object["alloc"] as? [String: Any])
        XCTAssertEqual(Set(alloc.keys), ["atk", "def", "hp", "spd"])
        XCTAssertEqual(try JSONDecoder().decode(DeckCard.self, from: data), card)

        let ten = DeckCard(code: "0050", order: 1, series: .marketCap, level: 10, lv10: .boost)
        XCTAssertEqual(try JSONDecoder().decode(DeckCard.self, from: JSONEncoder().encode(ten)), ten)

        let withNull = #"{"code":"0050","order":1,"series":"bond","level":1,"alloc":{"atk":0,"def":0,"hp":0,"spd":0},"lv10":null}"#
        XCTAssertNil(try JSONDecoder().decode(DeckCard.self, from: Data(withNull.utf8)).lv10)
        let shortAlloc = #"{"code":"0050","order":1,"series":"theme","level":2,"alloc":{"atk":1}}"#
        let decoded = try JSONDecoder().decode(DeckCard.self, from: Data(shortAlloc.utf8))
        XCTAssertEqual(decoded.alloc, stats(1, 0, 0, 0), "A missing stat reads as 0")
        XCTAssertEqual(decoded.series, .theme)

        let chinese = #"{"code":"0050","order":1,"series":"市值型","level":1,"alloc":{}}"#
        XCTAssertThrowsError(try JSONDecoder().decode(DeckCard.self, from: Data(chinese.utf8)), "The wire uses the English keys")
        let unknownChoice = #"{"code":"0050","order":1,"series":"bond","level":10,"alloc":{},"lv10":"both"}"#
        XCTAssertThrowsError(try JSONDecoder().decode(DeckCard.self, from: Data(unknownChoice.utf8)))
        let noLevel = #"{"code":"0050","order":1,"series":"bond","alloc":{}}"#
        XCTAssertThrowsError(try JSONDecoder().decode(DeckCard.self, from: Data(noLevel.utf8)))
        for s in DexSeries.allCases { XCTAssertEqual(DexSeries(key: s.key), s) }
        XCTAssertNil(DexSeries(key: "marketcap"))
    }

    func testBattleRecordReadsWithoutSeen() throws {
        let record = Battle.demoRecord(now: Date(timeIntervalSince1970: 1_800_000_000))
        let data = try JSONEncoder().encode(record)
        var object = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        object["seen"] = nil
        let older = try JSONSerialization.data(withJSONObject: object)
        let decoded = try JSONDecoder().decode(BattleRecord.self, from: older)
        XCTAssertEqual(decoded, record)
        XCTAssertFalse(decoded.seen)
    }

    // MARK: No fund data reaches a battle (design 4.2, spec 5.4)

    func testChangingEveryOfficialFigureChangesNoBattle() throws {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let codesA = Battle.demoDeckA.map(\.code), codesB = Battle.demoDeckB.map(\.code)
        var me = GameState(), them = GameState()
        for code in codesA { me.collected[code] = now }
        for code in codesB { them.collected[code] = now }
        me.trainingLedger["train|demo"] = 500
        them.trainingLedger["train|demo"] = 500
        for code in codesA.prefix(3) {
            for _ in 0..<4 { XCTAssertNil(me.levelUp(code: code)) }
            XCTAssertNil(me.allocate(code: code, stat: .atk))
        }
        XCTAssertNil(them.levelUp(code: codesB[0]))

        // Two very different sets of official figures for the same ten funds.
        let funds = (codesA + codesB).map { Fund(id: $0, name: "測試", strategy: .saving) }
        var low = DexFacts(), high = DexFacts()
        for (i, fund) in funds.enumerated() {
            low.feeRate[fund.id] = 0.1 + Double(i) / 100
            high.feeRate[fund.id] = 2.0 - Double(i) / 100
            low.aum[fund.id] = Double(i + 1)
            high.aum[fund.id] = Double(1000 - i)
            low.yield[fund.id] = Double(i)
            high.yield[fund.id] = Double(20 - i)
            low.volatility[fund.id] = Double(i)
            high.volatility[fund.id] = Double(30 - i)
            low.listed[fund.id] = Date(timeIntervalSince1970: Double(i) * 86_400 * 365)
            high.listed[fund.id] = Date(timeIntervalSince1970: Double(20 - i) * 86_400 * 365)
        }
        XCTAssertNotEqual(funds.map { Dex.stats(for: $0, among: funds, facts: low) },
                          funds.map { Dex.stats(for: $0, among: funds, facts: high) }, "The dex cards do change")

        // The decks are built from the code, the series and the training only.
        let deckA = Battle.demoDeckA.map { me.deckCard(code: $0.code, order: $0.order, series: $0.series) }
        let deckB = Battle.demoDeckB.map { them.deckCard(code: $0.code, order: $0.order, series: $0.series) }
        XCTAssertTrue(Battle.isValid(deckA))
        XCTAssertTrue(Battle.isValid(deckB))
        XCTAssertEqual(deckA[0].level, 5)
        XCTAssertEqual(deckA[0].alloc, stats(1, 0, 0, 0))
        // `simulate` takes the decks and the seed and nothing else, so whichever figures the dex shows, the battle is
        // the one the decks and seed give.
        let seed: UInt64 = 0x0123456789abcdef
        let withLow = try XCTUnwrap(Battle.simulate(deckA: deckA, deckB: deckB, seed: seed))
        let withHigh = try XCTUnwrap(Battle.simulate(deckA: deckA, deckB: deckB, seed: seed))
        XCTAssertEqual(withLow, withHigh)
        // Untrained cards are exactly reference battle 1's, whatever the funds' figures.
        var fresh = GameState()
        for code in codesA { fresh.collected[code] = now }
        XCTAssertEqual(Battle.demoDeckA.map { fresh.deckCard(code: $0.code, order: $0.order, series: $0.series) }, Battle.demoDeckA)
        // The wire format has no room for a fund figure.
        for card in deckA + deckB {
            let object = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(card)) as? [String: Any])
            XCTAssertTrue(Set(object.keys).isSubset(of: ["code", "order", "series", "level", "alloc", "lv10"]))
        }
    }

    func testDisclaimerSaysItIsAGame() {
        XCTAssertTrue(Battle.disclaimer.contains("遊戲規則"))
        XCTAssertTrue(Battle.disclaimer.contains("不是評分或推薦"))
    }
}
