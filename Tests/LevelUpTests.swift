import XCTest
@testable import ETFToGo

/// The LEVEL×UP moment remembers where the numeral rolls from.
final class LevelUpTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!

    func testMomentRemembersPreviousLevel() {
        var game = GameState()
        game.celebratedLevel = 3
        let moment = LevelUp.moment(game, level: 5, now: now)
        XCTAssertEqual(moment.from, 3)
        XCTAssertEqual(moment.level, 5)
    }

    /// A 怪獸會員 wears every skin already: no line about one opening or still to come, and nothing to put on.
    func testMembersHearNothingAboutSkins() {
        let game = GameState()
        let sketch = Skins.named("sketch")
        XCTAssertEqual(LevelUp.rewards(game, level: 5).last, "解鎖「\(sketch.name)」外觀主題")
        XCTAssertEqual(LevelUp.rewards(game, level: 3).last, "LV.5 解鎖「\(sketch.name)」外觀主題，還差 2 級")
        for level in [3, 5, 10] {
            XCTAssertFalse(LevelUp.rewards(game, level: level, member: true).contains { $0.contains("外觀主題") }, "LV.\(level)")
        }
        XCTAssertEqual(LevelUp.rewards(game, level: 5, member: true), ["金幣 +0"])
    }

    /// The level that opens a skin offers 「去換上」; the screen drops the skin line for a member even when the moment
    /// was built without knowing.
    func testMomentOffersTheSkinItOpens() {
        let game = GameState()
        let moment = LevelUp.moment(game, level: 5, now: now)
        XCTAssertEqual(moment.unlockedSkin, "sketch")
        XCTAssertEqual(moment.skinLine, moment.rewards.last)
        XCTAssertEqual(moment.shown(member: false), moment.rewards)
        XCTAssertEqual(moment.shown(member: true), Array(moment.rewards.dropLast()))
        XCTAssertNil(LevelUp.moment(game, level: 6, now: now).unlockedSkin, "LV.6 opens no skin")
        XCTAssertNotNil(LevelUp.moment(game, level: 6, now: now).skinLine, "LV.6 still tells of LV.10")
        let member = LevelUp.moment(game, level: 5, now: now, member: true)
        XCTAssertNil(member.unlockedSkin)
        XCTAssertNil(member.skinLine)
        XCTAssertEqual(member.shown(member: true), member.rewards)
        XCTAssertEqual(LevelUp.skinUnlocked(at: 10)?.id, "voxel")
        XCTAssertEqual(LevelUp.skinUnlocked(at: 5)?.id, "sketch")
        XCTAssertNil(LevelUp.skinUnlocked(at: 1))
        // LV.10 itself opens voxel; only past it is there nothing left to announce.
        XCTAssertNotNil(LevelUp.skinLine(level: 10))
        XCTAssertNil(LevelUp.skinLine(level: 11), "Past the last level skin there is nothing to announce")
    }

    /// With the records, the reason's streak is the lobby's: this month's only buy deleted takes the month off.
    func testReasonStreakFollowsTheRecords() {
        var game = GameState()
        let lastMonth = GameRules.taipei.date(byAdding: .month, value: -1, to: now)!
        _ = game.recordDCA(on: lastMonth)
        _ = game.recordDCA(on: now)
        XCTAssertEqual(LevelUp.reason(game, now: now), "連續定投 2 個月")
        XCTAssertEqual(LevelUp.reason(game, now: now, records: Portfolio()), "連續定投 1 個月")
        XCTAssertEqual(LevelUp.moment(game, level: 2, now: now, records: Portfolio()).reason, "連續定投 1 個月")
    }

    func testFromIsNeverAboveOneBelowTheNewLevelOrBelowOne() {
        XCTAssertEqual(LevelUp.from(celebrated: 5, level: 5), 4, "A stale celebrated level rolls from level - 1")
        XCTAssertEqual(LevelUp.from(celebrated: 0, level: 3), 1)
        XCTAssertEqual(LevelUp.from(celebrated: 1, level: 1), 1)
    }
}
