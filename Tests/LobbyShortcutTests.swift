import SwiftUI
import XCTest
@testable import ETFToGo

/// The lobby's small objects beside the numeral (`LobbyShortcut`) and the mascot's line (`LobbyGreeting`).
final class LobbyShortcutTests: XCTestCase {
    func testEveryShortcutStandsInExactlyOneColumn() {
        let placed = LobbyShortcut.left + LobbyShortcut.right
        XCTAssertEqual(placed.count, LobbyShortcut.allCases.count)
        XCTAssertEqual(Set(placed), Set(LobbyShortcut.allCases))
        XCTAssertEqual(LobbyShortcut.left.count + 1, LobbyShortcut.right.count, "成就 stands above the left column")
    }

    func testColumnsFitInsideTheNumeralZone() {
        let column = 3 * LobbyShortcut.objectHeight + 2 * LobbyShortcut.spacing + 8
        XCTAssertLessThanOrEqual(column, LobbyStage.height)
        XCTAssertLessThan(LobbyStage.mascot + LobbyStage.footing, LobbyStage.height, "the mascot stands inside its zone")
    }

    func testTheDexOpensUnderFindAndTheRestUnderTools() {
        XCTAssertEqual(LobbyShortcut.dex.route, .dexBook)
        XCTAssertEqual(LobbyShortcut.dex.parent, .find)
        for item in LobbyShortcut.allCases where item != .dex { XCTAssertEqual(item.parent, .tools, "\(item)") }
    }

    func testTitlesAreShortAndDistinct() {
        let titles = LobbyShortcut.allCases.map(\.title)
        XCTAssertEqual(Set(titles).count, titles.count)
        XCTAssertTrue(titles.allSatisfy { $0.count == 2 })
        let icons = LobbyShortcut.allCases.map(\.icon)
        XCTAssertEqual(Set(icons).count, icons.count, "each has its own picture")
    }

    func testTheyPopInAfterTheBigObjectsOneByOne() {
        let big = [Feature.find, .dividends, .pocket, .tools].map(LobbyOpening.delay).max() ?? 0
        let delays = (LobbyShortcut.left + LobbyShortcut.right).map(\.openingDelay)
        XCTAssertGreaterThan(LobbyShortcut.firstDelay, big)
        XCTAssertGreaterThan(delays[0], LobbyShortcut.firstDelay)
        XCTAssertEqual(delays, delays.sorted())
        XCTAssertEqual(Set(delays).count, delays.count)
    }

    func testSparklesStayInsideTheStage() {
        for spot in LobbyStage.sparkles {
            XCTAssertLessThan(abs(spot.x) + spot.size / 2, 150)
            XCTAssertLessThan(abs(spot.y) + spot.size / 2, LobbyStage.height / 2)
        }
        XCTAssertFalse(LobbySparkle().path(in: CGRect(x: 0, y: 0, width: 12, height: 12)).isEmpty)
        XCTAssertFalse(LobbyRays().path(in: CGRect(x: 0, y: 0, width: 300, height: 270)).isEmpty)
    }

    func testStageMotionIsGentleAndLoops() {
        XCTAssertEqual(LobbyStage.raysAngle(0), 0)
        XCTAssertEqual(LobbyStage.raysAngle(LobbyStage.raysTurn / 2), 180, accuracy: 0.0001)
        XCTAssertEqual(LobbyStage.raysAngle(LobbyStage.raysTurn + 1), LobbyStage.raysAngle(1), accuracy: 0.0001)
        for index in LobbyStage.sparkles.indices {
            for step in 0..<400 {
                let now = Double(step) * 0.05, glow = LobbyStage.twinkle(index, now)
                XCTAssertGreaterThanOrEqual(glow, 0.45 - 1e-9)
                XCTAssertLessThanOrEqual(glow, 1 + 1e-9)
                XCTAssertEqual(glow, LobbyStage.twinkle(index, now + 0.02), accuracy: 0.05, "no jump")
            }
        }
        XCTAssertNotEqual(LobbyStage.twinkle(0, 1), LobbyStage.twinkle(1, 1), "each on its own beat")
    }

    func testBlackGoldShardsStepBackBehindTheStage() {
        XCTAssertGreaterThan(SkinDecor.softRays, 0.1)
        XCTAssertLessThan(SkinDecor.softRays, 0.4)
        XCTAssertFalse(SkinDecor(page: .lobby).soft, "the skin picker keeps the full drawing")
        XCTAssertTrue(SkinDecor(page: .lobby, drifts: false, soft: true).soft, "the lobby asks for the quiet drawing")
    }

    func testTheStageShrinksOnlyOnNarrowScreens() {
        XCTAssertEqual(LobbyStage.fit(width: 362), 1)
        XCTAssertEqual(LobbyStage.fit(width: 390), 1)
        XCTAssertLessThan(LobbyStage.fit(width: 280), 0.8)
        XCTAssertGreaterThanOrEqual(LobbyStage.fit(width: 200), 0.7)
        for width in stride(from: CGFloat(270), through: 400, by: 10) {
            XCTAssertLessThanOrEqual(LobbyStage.mascot * LobbyStage.fit(width: width), width - 2 * LobbyShortcut.column + 20.001)
        }
    }

    func testReadNoticesStillShowingAreNeverDropped() {
        let old = Set((0..<400).map { "z-old-\($0)" })
        let stored = Set(AppNotice.stored(old.union(["alert-1", "app-2026-10-16"]), live: ["alert-1", "app-2026-10-16", "new"]).split(separator: ",").map(String.init))
        XCTAssertTrue(stored.isSuperset(of: ["alert-1", "app-2026-10-16"]))
        XCTAssertFalse(stored.contains("new"), "unread stays unread")
        XCTAssertEqual(stored.count, 300)
        XCTAssertEqual(AppNotice.stored(["b", "a"], live: []), "a,b")
    }

    func testBadgeTextCountsUpToNine() {
        XCTAssertNil(LobbyShortcut.badgeText(0))
        XCTAssertNil(LobbyShortcut.badgeText(-1))
        XCTAssertEqual(LobbyShortcut.badgeText(1), "1")
        XCTAssertEqual(LobbyShortcut.badgeText(9), "9")
        XCTAssertEqual(LobbyShortcut.badgeText(10), "9+")
    }

    func testLevelTitleGrowsWithTheLevel() {
        XCTAssertEqual(LevelTitle.of(0), "存股新手")
        XCTAssertEqual(LevelTitle.of(1), "存股新手")
        XCTAssertEqual(LevelTitle.of(4), "存股新手")
        XCTAssertEqual(LevelTitle.of(5), "存股學員")
        XCTAssertEqual(LevelTitle.of(19), "存股好手")
        XCTAssertEqual(LevelTitle.of(20), "存股達人")
        XCTAssertEqual(LevelTitle.of(99), "存股大師")
        XCTAssertEqual(LevelTitle.steps.map(\.from), LevelTitle.steps.map(\.from).sorted())
    }

    func testGreetingFollowsTheQuests() {
        XCTAssertEqual(LobbyGreeting.line(done: 3, total: 3, newbie: false), "本月任務都完成了，真棒！")
        XCTAssertEqual(LobbyGreeting.line(done: 0, total: 3, newbie: true), "今天開始，一起存股吧！")
        XCTAssertEqual(LobbyGreeting.line(done: 1, total: 3, newbie: true), "本月還有 2 個任務，一起完成吧！")
        XCTAssertEqual(LobbyGreeting.line(done: 0, total: 3, newbie: false), "本月還有 3 個任務，一起完成吧！")
        XCTAssertEqual(LobbyGreeting.line(done: 0, total: 0, newbie: false), "今天也來看看口袋吧！")
    }
}
