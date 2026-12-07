import SwiftUI
import XCTest
@testable import ETFToGo

/// The lobby's small objects beside the numeral (`LobbyShortcut`) and the mascot's line (`LobbyGreeting`).
final class LobbyShortcutTests: XCTestCase {
    func testEveryShortcutStandsInExactlyOneColumn() {
        let placed = LobbyShortcut.left + LobbyShortcut.right
        XCTAssertEqual(placed.count, LobbyShortcut.allCases.count)
        XCTAssertEqual(Set(placed), Set(LobbyShortcut.allCases))
        XCTAssertEqual(LobbyShortcut.left.count, LobbyShortcut.right.count, "成就 stands above the left column: four objects there, three on the right")
        XCTAssertEqual(LobbyShortcut.left, [.dex, .battle, .reminders], "對戰 sits beside 圖鑑, where its cards come from")
    }

    func testColumnsFitInsideTheNumeralZone() {
        // The left column is the tallest: 成就 and three objects.
        let column = 4 * LobbyShortcut.objectHeight + 3 * LobbyShortcut.spacing + 8
        XCTAssertLessThanOrEqual(column, LobbyStage.height)
        XCTAssertLessThan(LobbyStage.mascot + LobbyStage.footing, LobbyStage.height, "the mascot stands inside its zone")
    }

    /// 使用者 2026-12-07: the mascot stood on the pedestal's front rim and looked about to fall off.
    func testTheMascotsFeetStandInTheMiddleOfThePedestalTop() {
        let soles = LobbyStage.footing + LobbyStage.mascot * LobbyStage.feetRise
        XCTAssertEqual(soles, LobbyStage.topMiddle, accuracy: 0.5, "the soles touch the middle of the top face, front to back")
        let feet = LobbyStage.mascot * (LobbyStage.feetMiddle - 0.5) + LobbyStage.mascotShift
        XCTAssertEqual(feet, 0, accuracy: 0.5, "the feet stand over the middle, left to right")
        let front = LobbyStage.pedestalLift + LobbyStage.pedestalDepth
        XCTAssertGreaterThan(soles - front, LobbyStage.pedestalTop / 3, "well behind the front rim")
    }

    /// Standing higher, the mascot must still end inside its zone at the top of its hop: the coin shop's preview clips
    /// the stage to its card, and in the lobby the horns would reach the row above.
    func testTheMascotStaysInsideTheZoneThroughItsHop() {
        let highest = stride(from: 0.0, to: MascotPose.cycle, by: 0.005).map { time -> CGFloat in
            let pose = MascotPose.at(time)
            return LobbyStage.footing + LobbyStage.mascot * pose.scaleY + pose.lift
        }.max() ?? 0
        XCTAssertLessThanOrEqual(highest, LobbyStage.height)
    }

    func testTheDexAndBattleBelongToFindAndTheRestToTools() {
        XCTAssertEqual(LobbyShortcut.dex.route, .dexBook)
        XCTAssertEqual(LobbyShortcut.battle.route, .battleHome)
        XCTAssertEqual(LobbyShortcut.dex.parent, .find)
        XCTAssertEqual(LobbyShortcut.battle.parent, .find)
        for item in LobbyShortcut.allCases where item != .dex && item != .battle { XCTAssertEqual(item.parent, .tools, "\(item)") }
    }

    /// LOBBY-BAR-TITLE: each object's screen opens on its own, and the bar names that screen, never 「找 ETF」 or 「工具」.
    func testEachObjectsScreenNamesItselfOnTheBar() {
        let expected: [LobbyShortcut: String] = [.dex: "圖鑑", .battle: "對戰", .reminders: "提醒中心", .notices: "通知中心",
                                                 .report: "口袋月報", .member: "會員"]
        for item in LobbyShortcut.allCases { XCTAssertEqual(item.route.barTitle, expected[item], "\(item)") }
        XCTAssertEqual(AppRoute.settings.barTitle, "設定")
        XCTAssertEqual(AppRoute.skins.barTitle, "外觀主題")
    }

    func testSpokenNamesSayWhatIsNew() {
        XCTAssertEqual(LobbyShortcut.spoken(.notices, count: 0), "通知中心")
        XCTAssertEqual(LobbyShortcut.spoken(.notices, count: 3), "通知中心，3 則未讀")
        XCTAssertEqual(LobbyShortcut.spoken(.battle, count: 1), "卡牌對戰，1 場新對戰")
        XCTAssertEqual(LobbyShortcut.spoken(.dex, count: 2), "我的圖鑑，2 個新項目")
        XCTAssertEqual(LobbyShortcut.spoken(.reminders, count: -1), "提醒中心")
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
