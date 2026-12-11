import XCTest
@testable import PocketCore

/// What a finished battle pays and keeps (design 4.6, contract §A.14): once per battle, three trained battles and five
/// paid wins a Taipei day, coins without experience, the history of 50, and the series won with.
final class BattleRewardTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int, hour: Int = 12, minute: Int = 0) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: hour, minute: minute))!
    }
    private var now: Date { date(2026, 12, 6) }

    private func record(_ id: String, won: Bool = true, playedAt: Date? = nil, mySide: BattleSide = .a,
                        deck: [DeckCard] = Battle.demoDeckA, kind: BattleKind = .cloud) -> BattleRecord {
        let winner: BattleSide = won ? mySide : mySide.other
        return BattleRecord(id: id, playedAt: playedAt ?? now, mySide: mySide, opponent: "對手",
                            deckA: mySide == .a ? deck : Battle.demoDeckB, deckB: mySide == .a ? Battle.demoDeckB : deck,
                            seed: Battle.demoSeed, winner: winner, winsA: winner == .a ? 3 : 1, winsB: winner == .b ? 3 : 1, kind: kind)
    }

    /// Five cards, `count` of them of `series` and the rest one each of the other series in turn, so no other series
    /// reaches three.
    private func deck(_ count: Int, of series: DexSeries) -> [DeckCard] {
        let others = DexSeries.allCases.filter { $0 != series }
        return (0..<5).map {
            DeckCard(code: String(3000 + $0), order: $0 + 1, series: $0 < count ? series : others[($0 - count) % others.count])
        }
    }

    func testABattleIsPaidOnce() {
        var g = GameState()
        XCTAssertEqual(g.recordBattle(record("b1"), now: now), BattleReward(new: true, coins: 10, training: 1))
        XCTAssertEqual(g.recordBattle(record("b1"), now: now), BattleReward(new: false, coins: 0, training: 0),
                       "The same battle again (a second fetch, another device) pays nothing")
        XCTAssertEqual(g.battleHistory.map(\.id), ["b1"])
        XCTAssertEqual(g.counter(.battlePlayed), 1)
        XCTAssertEqual(g.counter(.battleWon), 1)
        XCTAssertEqual(g.coins, 10)
        XCTAssertEqual(g.trainingEarned, 1)
    }

    func testWinsPayCoinsButNoExperience() {
        var g = GameState()
        g.recordBattle(record("b1"), now: now)
        g.recordBattle(record("b2", won: false), now: now)
        XCTAssertEqual(g.coins, 10, "A loss pays no coins")
        XCTAssertEqual(g.xp, 0, "Battling is never a shortcut to levels")
        XCTAssertTrue(g.xpByMonth.isEmpty)
        XCTAssertNil(g.levelUpDue)
        XCTAssertEqual(g.counter(.battlePlayed), 2)
        XCTAssertEqual(g.counter(.battleWon), 1)
    }

    func testThreeTrainedBattlesADay() {
        var g = GameState()
        let today = (1...4).map { g.recordBattle(record("t\($0)", won: $0 % 2 == 0), now: now).training }
        XCTAssertEqual(today, [1, 1, 1, 0], "Won or lost, the first three of the day")
        XCTAssertEqual(g.trainingLedger.keys.filter { $0.hasPrefix("train|battle|2026-12-06|") }.count, 3)
        // The day is the day it is recorded (Taipei), not the day it was played.
        let late = g.recordBattle(record("t5", playedAt: date(2026, 12, 6, hour: 23)), now: date(2026, 12, 7, hour: 0, minute: 5))
        XCTAssertEqual(late.training, 1)
        XCTAssertNotNil(g.trainingLedger["train|battle|2026-12-07|t5"])
        XCTAssertEqual(g.trainingEarned, 4)
    }

    func testFivePaidWinsADay() {
        var g = GameState()
        let coins = (1...6).map { g.recordBattle(record("w\($0)"), now: now).coins }
        XCTAssertEqual(coins, [10, 10, 10, 10, 10, 0])
        XCTAssertEqual(g.coins, 50)
        XCTAssertEqual(g.counter(.battleWon), 6, "Every win still counts toward the achievements")
        XCTAssertEqual(g.recordBattle(record("w7"), now: date(2026, 12, 7)).coins, 10, "A new Taipei day")
        XCTAssertEqual(g.coins, 60)
    }

    func testHistoryKeepsTheNewestFifty() {
        var g = GameState()
        let start = date(2026, 10, 1)
        for i in 0..<60 {
            g.recordBattle(record(String(format: "b%02d", i), playedAt: start.addingTimeInterval(Double(i) * 3600)), now: now)
        }
        XCTAssertEqual(g.battleHistory.count, Battle.historyLimit)
        XCTAssertEqual(g.battleHistory.first?.id, "b59", "Newest first")
        XCTAssertEqual(g.battleHistory.last?.id, "b10")
        XCTAssertEqual(g.counter(.battlePlayed), 60, "Counted even when the record is gone from the list")
        // A battle that left the list is still not paid again.
        XCTAssertFalse(g.recordBattle(record("b00", playedAt: start), now: now).new)
        XCTAssertEqual(g.battleHistory.count, Battle.historyLimit)
        // An older battle recorded late goes to its place, and the oldest one drops.
        g.recordBattle(record("old", playedAt: start.addingTimeInterval(-3600)), now: now)
        XCTAssertNil(g.battleHistory.first { $0.id == "old" }, "Older than all fifty kept")
        g.recordBattle(record("mid", playedAt: start.addingTimeInterval(30 * 3600 + 60)), now: now)
        XCTAssertNotNil(g.battleHistory.first { $0.id == "mid" })
        XCTAssertEqual(g.battleHistory.last?.id, "b11")
        XCTAssertEqual(g.battleHistory.map(\.playedAt), g.battleHistory.map(\.playedAt).sorted(by: >))
    }

    func testWinsWithThreeCardsOfASeriesCount() {
        var g = GameState()
        g.recordBattle(record("s1", deck: deck(3, of: .bond)), now: now)
        XCTAssertEqual(g.battleWonSeries, ["bond"])
        g.recordBattle(record("s2", deck: deck(2, of: .highDividend)), now: now)
        XCTAssertEqual(g.battleWonSeries, ["bond"], "Two cards are not enough")
        g.recordBattle(record("s3", won: false, deck: deck(5, of: .highDividend)), now: now)
        XCTAssertEqual(g.battleWonSeries, ["bond"], "Only a win")
        // My deck is the side I played.
        g.recordBattle(record("s4", mySide: .b, deck: deck(4, of: .theme)), now: now)
        XCTAssertEqual(g.battleWonSeries, ["bond", "theme"])
        g.recordBattle(record("s5", deck: deck(3, of: .highDividend)), now: now)
        g.recordBattle(record("s6", deck: deck(3, of: .marketCap)), now: now)
        XCTAssertEqual(g.battleWonSeries, Set(DexSeries.allCases.map(\.key)))
        XCTAssertTrue(g.refreshAchievements(Portfolio(), now: now).contains("battleAllSeries"))
    }

    func testBattleAchievementsFollowTheCounters() {
        var g = GameState()
        g.recordBattle(record("l1", won: false), now: now)
        var fresh = g.refreshAchievements(Portfolio(), now: now)
        XCTAssertTrue(fresh.contains("battleFirst"))
        XCTAssertFalse(fresh.contains("battleFirstWin"))
        for i in 1...10 { g.recordBattle(record("w\(i)"), now: date(2026, 12, i)) }
        fresh = g.refreshAchievements(Portfolio(), now: now)
        XCTAssertTrue(fresh.contains("battleFirstWin"))
        XCTAssertTrue(fresh.contains("battleWins10"))
    }

    func testUnseenBattlesAndMarkingThemSeen() {
        var g = GameState()
        g.recordBattle(record("a1"), now: now)
        g.recordBattle(record("a2", playedAt: date(2026, 12, 6, hour: 13)), now: now)
        var seenAlready = record("a3", playedAt: date(2026, 12, 6, hour: 14))
        seenAlready.seen = true
        g.recordBattle(seenAlready, now: now)
        XCTAssertEqual(g.unseenBattles, 2)
        g.markBattleSeen("a1")
        XCTAssertEqual(g.unseenBattles, 1)
        g.markBattleSeen("a1")
        g.markBattleSeen("missing")
        XCTAssertEqual(g.unseenBattles, 1)
        XCTAssertEqual(g.battleHistory.filter { !$0.seen }.map(\.id), ["a2"])
    }

    func testRecordHelpers() {
        let mine = record("x", won: true, mySide: .b, deck: deck(3, of: .bond))
        XCTAssertTrue(mine.won)
        XCTAssertEqual(mine.myDeck, deck(3, of: .bond))
        XCTAssertFalse(record("y", won: false).won)
        XCTAssertEqual(record("z").myDeck, Battle.demoDeckA)
    }

    func testDemoBattleIsReferenceBattleOne() throws {
        let demo = Battle.demoRecord(now: now)
        XCTAssertEqual(demo.id, "demo-battle")
        XCTAssertEqual(demo.opponent, "小存")
        XCTAssertEqual(demo.mySide, .a)
        XCTAssertEqual(demo.playedAt, now)
        XCTAssertEqual(demo.seed, Battle.demoSeed)
        XCTAssertEqual(demo.deckA, Battle.demoDeckA)
        XCTAssertEqual(demo.deckB, Battle.demoDeckB)
        XCTAssertEqual(demo.winner, .a)
        XCTAssertEqual(demo.winsA, 3)
        XCTAssertEqual(demo.winsB, 2)
        XCTAssertFalse(demo.seen)
        XCTAssertTrue(demo.won)
        XCTAssertTrue(Battle.isValid(demo.deckA))
        XCTAssertTrue(Battle.isValid(demo.deckB))
        // The stored result is what the decks and seed replay to.
        let seed = try XCTUnwrap(Battle.seed(hex: demo.seed))
        let replay = try XCTUnwrap(Battle.simulate(deckA: demo.deckA, deckB: demo.deckB, seed: seed))
        XCTAssertEqual(replay.winner, demo.winner)
        XCTAssertEqual(replay.winsA, demo.winsA)
        XCTAssertEqual(replay.winsB, demo.winsB)
    }

    func testBattleStateSurvivesASaveAndOlderSaves() throws {
        var g = GameState()
        g.recordBattle(record("r1"), now: now)
        var back = try JSONDecoder().decode(GameState.self, from: JSONEncoder().encode(g))
        XCTAssertEqual(back.battleHistory, g.battleHistory)
        XCTAssertEqual(back.battleWonSeries, g.battleWonSeries)
        XCTAssertEqual(back.trainingLedger, g.trainingLedger)
        XCTAssertFalse(back.recordBattle(record("r1"), now: now).new)
        let old = try JSONDecoder().decode(GameState.self, from: Data(#"{"xp":40}"#.utf8))
        XCTAssertTrue(old.battleHistory.isEmpty)
        XCTAssertTrue(old.battleWonSeries.isEmpty)
        XCTAssertEqual(old.unseenBattles, 0)
    }

    func testOldRecordReadsAsCloud() throws {
        let json = #"{"id":"b1","playedAt":0,"mySide":"a","opponent":"對手","deckA":[],"deckB":[],"seed":"0123456789abcdef","winner":"a","winsA":3,"winsB":1}"#
        let r = try JSONDecoder().decode(BattleRecord.self, from: Data(json.utf8))
        XCTAssertEqual(r.kind, .cloud)
    }

    func testUnknownKindReadsAsCloud() throws {
        let json = #"{"id":"b1","playedAt":0,"mySide":"a","opponent":"對手","deckA":[],"deckB":[],"seed":"0123456789abcdef","winner":"a","winsA":3,"winsB":1,"kind":"teleport"}"#
        let r = try JSONDecoder().decode(BattleRecord.self, from: Data(json.utf8))
        XCTAssertEqual(r.kind, .cloud)
    }

    func testFaceToFaceKindRoundTrips() throws {
        let r = record("f1", kind: .faceToFace)
        let back = try JSONDecoder().decode(BattleRecord.self, from: JSONEncoder().encode(r))
        XCTAssertEqual(back.kind, .faceToFace)
    }

    func testFaceToFaceSharesTheDailyTrainingCap() {
        var g = GameState()
        for i in 0..<Battle.trainedBattlesPerDay { g.recordBattle(record("c\(i)"), now: now) }
        let reward = g.recordBattle(record("f1", kind: .faceToFace), now: now)
        XCTAssertTrue(reward.new)
        XCTAssertEqual(reward.training, 0)
    }

    func testFaceToFaceSharesTheDailyCoinCap() {
        var g = GameState()
        for i in 0..<Battle.paidWinsPerDay { g.recordBattle(record("c\(i)"), now: now) }
        let reward = g.recordBattle(record("f1", kind: .faceToFace), now: now)
        XCTAssertTrue(reward.new)
        XCTAssertEqual(reward.coins, 0)
    }
}
