import XCTest
@testable import PocketCore

/// 本月任務's monthly 試試○○ slot (nav redesign 2026-12-13): the pick, how it holds through the month, when the slot
/// goes away, and the quest's reward.
final class TryQuestTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int = 15) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }
    private let december = YearMonth(year: 2026, month: 12)
    private var questXP: Int { GameRules.xp[.questDone] ?? 0 }

    /// Someone past the newbie card: one month of 定期定額 on record.
    private func player() -> GameState {
        var game = GameState()
        game.dcaMonths = [YearMonth(year: 2026, month: 10)]
        return game
    }

    func testTheSameMonthAlwaysGivesTheSamePick() {
        let game = player()
        let pick = Quests.tryFeature(december, game: game)
        XCTAssertNotNil(pick)
        for _ in 0..<5 { XCTAssertEqual(Quests.tryFeature(december, game: game), pick) }
        XCTAssertEqual(Quests.tryFeature(YearMonth(year: 2026, month: 12), game: player()), pick, "nothing but the month and the game")
    }

    func testThePickRotatesMonthByMonth() {
        let game = player()
        var month = YearMonth(year: 2026, month: 1)
        var picks: [TryFeature] = []
        for _ in 0..<TryFeature.allCases.count {
            picks.append(Quests.tryFeature(month, game: game)!)
            month = month.next()
        }
        // With nothing opened yet, a year of months goes once through the whole list, across the year's end too.
        XCTAssertEqual(Set(picks), Set(TryFeature.allCases))
        XCTAssertNotEqual(Quests.tryFeature(YearMonth(year: 2026, month: 12), game: game),
                          Quests.tryFeature(YearMonth(year: 2027, month: 1), game: game))
    }

    func testNewbiesKeepTheSetUpCard() {
        let newbie = GameState()
        XCTAssertNil(Quests.tryFeature(december, game: newbie))
        XCTAssertEqual(Quests.lobby(december, game: newbie), Quests.forMonth(december, habit: .dca, isNewbie: true))
    }

    func testTheLobbyListsTheThreeThenTheTryQuest() throws {
        var game = player()
        game.habit = .dividends
        let list = Quests.lobby(december, game: game)
        XCTAssertEqual(Array(list.prefix(3)), Quests.forMonth(december, habit: .dividends, isNewbie: false))
        XCTAssertEqual(list.count, 4)
        let extra = try XCTUnwrap(list.last)
        XCTAssertEqual(extra.id, "try")
        XCTAssertEqual(extra.trigger, .featureTried)
        XCTAssertEqual(extra.feature, Quests.tryFeature(december, game: game))
        XCTAssertEqual(extra.title, extra.feature?.questTitle)
        XCTAssertTrue(Quests.forMonth(december, habit: .dividends, isNewbie: false).allSatisfy { $0.feature == nil })
    }

    func testOpeningThePickFinishesTheQuestOnceForTheUsualReward() throws {
        var game = player()
        let pick = try XCTUnwrap(Quests.tryFeature(december, game: game))
        let quest = Quests.trying(pick)
        XCTAssertFalse(game.isDone(quest, in: december))
        let before = game.xp, training = game.trainingEarned

        XCTAssertEqual(game.noteTried(pick, now: date(2026, 12, 3)), [.questDone])
        XCTAssertTrue(game.isDone(quest, in: december))
        XCTAssertEqual(game.xp, before + questXP, "the same experience as any other quest")
        XCTAssertEqual(game.trainingEarned, training + Training.Source.quest.points, "and the same training points")
        XCTAssertEqual(game.featuresTried[pick.rawValue], "2026-12")

        // Opened again: nothing more, and the pick stays put all month, now ticked.
        XCTAssertEqual(game.noteTried(pick, now: date(2026, 12, 20)), [])
        XCTAssertEqual(game.xp, before + questXP)
        XCTAssertEqual(Quests.tryFeature(december, game: game), pick)
        let shown = try XCTUnwrap(Quests.tryQuest(december, game: game))
        XCTAssertTrue(game.isDone(shown, in: december))
        XCTAssertFalse(game.isDone(quest, in: december.next()), "a monthly quest counts only in its month")
    }

    func testAnotherFeatureIsRememberedButDoesNotFinishTheQuest() throws {
        var game = player()
        let pick = try XCTUnwrap(Quests.tryFeature(december, game: game))
        let other = try XCTUnwrap(TryFeature.allCases.first { $0 != pick })
        let before = game.xp
        XCTAssertEqual(game.noteTried(other, now: date(2026, 12, 5)), [])
        XCTAssertEqual(game.xp, before)
        XCTAssertFalse(game.isDone(Quests.trying(pick), in: december))
        XCTAssertEqual(Quests.tryFeature(december, game: game), pick, "opening something else this month keeps the pick")
        XCTAssertEqual(game.featuresTried[other.rawValue], "2026-12")
        // From next month on it is no longer new.
        XCTAssertTrue(game.triedBefore(other, december.next()))
        XCTAssertFalse(game.triedBefore(other, december))
    }

    func testTheFirstMonthOpenedIsKept() {
        var game = player()
        _ = game.noteTried(.battle, now: date(2026, 11))
        _ = game.noteTried(.battle, now: date(2026, 12))
        XCTAssertEqual(game.featuresTried[TryFeature.battle.rawValue], "2026-11")
    }

    func testFeaturesUsedBeforeAreSkipped() {
        var game = player()
        let keep = TryFeature.comparison
        for feature in TryFeature.allCases where feature != keep { game.featuresTried[feature.rawValue] = "2026-11" }
        XCTAssertEqual(Quests.tryFeature(december, game: game), keep, "the one feature not opened yet")
        XCTAssertEqual(Quests.tryFeature(december.next(), game: game), keep)
        // November itself: those were first opened in November, so they were still new then.
        XCTAssertEqual(Quests.tryFeature(YearMonth(year: 2026, month: 11), game: game),
                       Quests.tryFeature(YearMonth(year: 2026, month: 11), game: player()))
    }

    func testOnceEverythingHasBeenUsedTheSlotGoesAway() {
        var game = player()
        for feature in TryFeature.allCases { game.featuresTried[feature.rawValue] = "2026-06" }
        XCTAssertNil(Quests.tryFeature(december, game: game))
        XCTAssertNil(Quests.tryQuest(december, game: game))
        XCTAssertEqual(Quests.lobby(december, game: game).count, 3)
        let before = game
        XCTAssertEqual(game.noteTried(.calculator, now: date(2026, 12)), [], "nothing to finish")
        XCTAssertEqual(game, before, "and nothing to write")
    }

    func testAMonthThatCanNotBeReadCountsAsUsed() {
        var game = player()
        game.featuresTried[TryFeature.goal.rawValue] = "someday"
        XCTAssertTrue(game.triedBefore(.goal, december))
        game.featuresTried["a-feature-from-a-later-build"] = "2026-01"
        XCTAssertNotNil(Quests.tryFeature(december, game: game), "an unknown name changes nothing")
    }

    func testALookBoughtInAnEarlierMonthMeansTheShopIsKnown() {
        var game = player()
        game.cosmetics["frame-test"] = CosmeticPurchase(price: 10, at: date(2026, 11))
        XCTAssertTrue(game.triedBefore(.coinShop, december))
        XCTAssertFalse(game.triedBefore(.coinShop, YearMonth(year: 2026, month: 11)), "bought that same month: still new then")
        XCTAssertFalse(game.triedBefore(.calculator, december))
    }

    func testNamesAreDistinctAndReadWell() {
        let titles = TryFeature.allCases.map(\.title)
        XCTAssertEqual(Set(titles).count, titles.count)
        XCTAssertEqual(TryFeature.battle.questTitle, "試試對戰")
        XCTAssertEqual(TryFeature.combo.questTitle, "試試 ETF 組合試算")
        XCTAssertTrue(TryFeature.allCases.allSatisfy { $0.questTitle.hasPrefix("試試") && !$0.title.isEmpty })
        XCTAssertFalse(titles.contains { $0.contains("免費") })
    }

    func testTriedFeaturesSurviveSavingAndOlderFilesReadAsNone() throws {
        var game = player()
        game.featuresTried = ["battle": "2026-11"]
        let data = try JSONEncoder().encode(game)
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: data).featuresTried, ["battle": "2026-11"])
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: Data("{}".utf8)).featuresTried, [:])
    }

    func testSyncKeepsTheEarlierMonthFromEitherPhone() throws {
        var a = player(), b = player()
        a.featuresTried = ["battle": "2026-12", "goal": "2026-10"]
        b.featuresTried = ["battle": "2026-09", "combo": "2026-11"]
        let merged = try XCTUnwrap(SyncMerge.game(a, b))
        XCTAssertEqual(merged.featuresTried, ["battle": "2026-09", "goal": "2026-10", "combo": "2026-11"])
    }

    func testTheLobbySnapshotCountsTheTryQuestOnceDone() throws {
        var game = player()
        let pick = try XCTUnwrap(Quests.tryFeature(december, game: game))
        let now = date(2026, 12, 8)
        XCTAssertFalse(LobbySnapshot.of(game, records: Portfolio(), now: now).quests.contains("try"))
        _ = game.noteTried(pick, now: now)
        XCTAssertTrue(LobbySnapshot.of(game, records: Portfolio(), now: now).quests.contains("try"))
    }
}
