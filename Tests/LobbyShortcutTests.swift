import SwiftUI
import XCTest
@testable import ETFToGo

/// The screens the lobby opens on their own (`LobbyShortcut`), the bottom bar and 「我的常用」 (`DockItem`), and the stage.
final class LobbyShortcutTests: XCTestCase {
    /// 使用者 2026-12-13: both sides of the mascot are clear, so nothing stands beside it; it still fits its zone.
    func testTheMascotStandsInsideItsZone() {
        XCTAssertLessThan(LobbyStage.mascot + LobbyStage.footing, LobbyStage.height, "the mascot stands inside its zone")
        XCTAssertLessThan(LobbyBubble.top + LobbyBubble.height, LobbyStage.height / 4, "the line over the head stays at the top")
    }

    /// The film's podium (black-gold) stands where the drum stood: the middle of its top face at the drum's, so the
    /// mascot's soles land on it the same way; its foot stays inside the zone.
    func testThePodiumsTopFaceMeetsTheMascotsSoles() {
        let middle = LobbyStage.podiumLift + LobbyStage.podiumHeight * LobbyStage.podiumTopMiddle
        XCTAssertEqual(middle, LobbyStage.topMiddle, accuracy: 0.01)
        XCTAssertGreaterThanOrEqual(LobbyStage.podiumLift, 0)
        XCTAssertEqual(LobbyStage.podiumHeight, LobbyStage.pedestalWidth * 166 / 810, accuracy: 0.01)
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
        let expected: [LobbyShortcut: String] = [.dex: "圖鑑", .battle: "對戰", .notices: "通知中心", .member: "訂閱方案"]
        for item in LobbyShortcut.allCases { XCTAssertEqual(item.route.barTitle, expected[item], "\(item)") }
        XCTAssertEqual(AppRoute.settings.barTitle, "設定")
        XCTAssertEqual(AppRoute.skins.barTitle, "外觀主題")
        // 提醒 and 月報 left the lobby (使用者 2026-12-07); their screens still name themselves from 怪獸 and 工具.
        XCTAssertEqual(AppRoute.reminders.barTitle, "提醒中心")
        XCTAssertEqual(AppRoute.report.barTitle, "怪獸月報")
    }

    func testSpokenNamesSayWhatIsNew() {
        XCTAssertEqual(LobbyShortcut.spoken(.notices, count: 0), "通知中心")
        XCTAssertEqual(LobbyShortcut.spoken(.notices, count: 3), "通知中心，3 則未讀")
        XCTAssertEqual(LobbyShortcut.spoken(.battle, count: 1), "卡牌對戰，1 場新對戰")
        XCTAssertEqual(LobbyShortcut.spoken(.dex, count: 2), "我的圖鑑，2 個新項目")
        XCTAssertEqual(LobbyShortcut.spoken(.member, count: -1), "訂閱方案・外觀主題")
    }

    func testTitlesAreShortAndDistinct() {
        let titles = LobbyShortcut.allCases.map(\.title)
        XCTAssertEqual(Set(titles).count, titles.count)
        XCTAssertTrue(titles.allSatisfy { $0.count == 2 })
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
        XCTAssertEqual(LobbyStage.fit(width: 335), 1, "iPhone SE")
        XCTAssertEqual(LobbyStage.fit(width: 390), 1)
        XCTAssertEqual(LobbyStage.fit(width: 280), 280 / (LobbyStage.pedestalWidth + 20), accuracy: 1e-6)
        XCTAssertLessThan(LobbyStage.fit(width: 280), 1)
        XCTAssertGreaterThanOrEqual(LobbyStage.fit(width: 150), 0.7)
        for width in stride(from: CGFloat(220), through: 400, by: 10) {
            XCTAssertLessThanOrEqual((LobbyStage.pedestalWidth + 20) * LobbyStage.fit(width: width), max(width, (LobbyStage.pedestalWidth + 20) * 0.7) + 0.001)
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

    // MARK: Bottom bar and 我的常用 (使用者 2026-12-13)

    /// The tools come first and the game after them (「我們不是遊戲，只是看起來很像遊戲的存股」): the bar opens on the four
    /// features, then the tools, and 對戰, 金幣商店 and 外觀主題 only further along.
    func testTheBarPutsTheToolsFirst() {
        let bar = DockItem.bar(showsAI: true)
        XCTAssertEqual(Array(bar.prefix(4)), [.find, .dividends, .pocket, .tools])
        XCTAssertEqual(Array(bar[4..<8]), [.ai, .compare, .reminders, .goal])
        for game in [DockItem.battle, .shop, .skins] { XCTAssertGreaterThanOrEqual(bar.firstIndex(of: game) ?? 0, 12, "\(game)") }
        XCTAssertEqual(Set(bar).count, bar.count)
        XCTAssertEqual(bar.count, DockItem.allCases.count)
    }

    func testAIHelperShowsOnlyWhenTheAIToolsLeadSomewhere() {
        XCTAssertFalse(DockItem.bar(showsAI: false).contains(.ai))
        XCTAssertTrue(DockItem.bar(showsAI: true).contains(.ai))
        XCTAssertEqual(DockItem.favorites("ai,dex", showsAI: false), [.dex])
        XCTAssertEqual(DockItem.favorites("ai,dex", showsAI: true), [.ai, .dex])
    }

    func testFavoritesReadBackAsStored() {
        XCTAssertEqual(DockItem.favorites(nil, showsAI: false), [.dex, .compare, .divcal, .achievements], "the approved mock's four")
        XCTAssertEqual(DockItem.favorites(nil, showsAI: true), [.ai, .dex, .compare, .divcal, .achievements], "AI 助手 first where it leads somewhere")
        XCTAssertEqual(DockItem.favorites("", showsAI: false), [], "an emptied list stays empty")
        XCTAssertEqual(DockItem.favorites("battle,gone,battle,find", showsAI: false), [.battle, .find], "unknown ids and repeats dropped")
        let nine = DockItem.allCases.prefix(9).map(\.rawValue).joined(separator: ",")
        XCTAssertEqual(DockItem.favorites(nine, showsAI: true).count, DockItem.maxFavorites)
        let list: [DockItem] = [.shop, .dex, .goal]
        XCTAssertEqual(DockItem.favorites(DockItem.encode(list), showsAI: false), list)
    }

    func testDroppingAnItemPutsItWhereItWasLetGo() {
        let list: [DockItem] = [.dex, .compare, .divcal]
        XCTAssertEqual(DockItem.inserting(.battle, before: nil, in: list), [.dex, .compare, .divcal, .battle])
        XCTAssertEqual(DockItem.inserting(.battle, before: .compare, in: list), [.dex, .battle, .compare, .divcal])
        XCTAssertEqual(DockItem.inserting(.divcal, before: .dex, in: list), [.divcal, .dex, .compare], "moved, not doubled")
        let full = Array(DockItem.allCases.prefix(DockItem.maxFavorites))
        XCTAssertEqual(DockItem.inserting(.backup, before: nil, in: full), full, "no ninth")
        XCTAssertEqual(DockItem.inserting(full[3], before: full[0], in: full).first, full[3], "a full list still reorders")
    }

    /// Every item opens a real screen: the features zoom in, the lobby's own screens name themselves on the bar, the
    /// rest open inside their feature.
    func testEveryItemOpensItsScreen() {
        XCTAssertEqual(DockItem.find.target, .feature(.find))
        XCTAssertEqual(DockItem.achievements.target, .feature(.achievements))
        XCTAssertEqual(DockItem.dex.target, .lobby(.dexBook))
        XCTAssertEqual(DockItem.battle.target, .lobby(.battleHome))
        XCTAssertEqual(DockItem.member.target, .lobby(.member))
        XCTAssertEqual(DockItem.skins.target, .lobby(.skins))
        XCTAssertEqual(DockItem.divcal.target, .inside(.dividends, .dividendCalendar))
        XCTAssertEqual(DockItem.compare.target, .inside(.tools, .comparison))
        for item in DockItem.allCases {
            if case .lobby(let route) = item.target { XCTAssertNotEqual(route.barTitle, "大廳", "\(item)") }
        }
        XCTAssertEqual(Set(DockItem.allCases.map(\.title)).count, DockItem.allCases.count, "distinct names")
        XCTAssertTrue(DockItem.allCases.allSatisfy { $0.title.count <= 5 }, "short enough for the bar")
    }

    /// Every 3D dock picture is in the asset catalogue, each item its own picture.
    func testEveryItemHasItsOwnTile() {
        let tiles = DockItem.allCases.map(\.tile)
        XCTAssertEqual(Set(tiles).count, tiles.count)
        for tile in tiles { XCTAssertNotNil(UIImage(named: tile), tile) }
        XCTAssertNotNil(UIImage(named: "Dock/podium"))
    }

    func testFloatingIconsRiseAndSinkGently() {
        for step in 0..<200 {
            let t = Double(step) * 0.05, up = FloatingIcon<EmptyView>.rise(t, phase: 0)
            XCTAssertGreaterThanOrEqual(up, -1e-9); XCTAssertLessThanOrEqual(up, 1 + 1e-9)
            XCTAssertEqual(up, FloatingIcon<EmptyView>.rise(t + 0.02, phase: 0), accuracy: 0.05, "no jump")
        }
        XCTAssertEqual(FloatingIcon<EmptyView>.rise(0, phase: 0), FloatingIcon<EmptyView>.rise(FloatingIcon<EmptyView>.period, phase: 0), accuracy: 1e-9)
        XCTAssertLessThanOrEqual(FloatingIcon<EmptyView>.lift, 6, "a hover, not a hop")
    }

    /// 使用者 2026-12-13 (the nav redesign): 每日簽到 and 每日一題 moved from the lobby's 每日 card to 對戰's page, so the
    /// card's red dot moved to 對戰 in the bar: the battles not looked at yet, and one while today's check-in waits.
    func testTheBattleDotCountsNewBattlesAndAWaitingCheckIn() {
        let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 12, day: 13, hour: 9))!
        let tomorrow = GameRules.taipei.date(byAdding: .day, value: 1, to: now)!
        var game = GameState()
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: now, recordsReady: true)[.battle], 1,
                       "today's check-in waits")
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: now, recordsReady: false)[.battle], 0,
                       "records not read yet: the game reads as empty, so no dot for the check-in")
        game.checkIn(now: now)
        XCTAssertEqual(DockItem.badges(achievements: 2, game: game, now: now, recordsReady: true), [.achievements: 2, .battle: 0])
        let record = BattleRecord(id: "b1", playedAt: now, mySide: .a, opponent: "對手", deckA: Battle.demoDeckA,
                                  deckB: Battle.demoDeckB, seed: Battle.demoSeed, winner: .a, winsA: 3, winsB: 1)
        game.recordBattle(record, now: now)
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: now, recordsReady: true)[.battle], 1, "a new battle")
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: tomorrow, recordsReady: true)[.battle], 2,
                       "a new battle and a new day's check-in")
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: tomorrow, recordsReady: false)[.battle], 1,
                       "the battle still counts while the check-in does not")
        game.markBattleSeen("b1")
        XCTAssertEqual(DockItem.badges(achievements: 0, game: game, now: now, recordsReady: true)[.battle], 0, "looked at")
        XCTAssertEqual(DockItem.badges(achievements: -3, game: game, now: now, recordsReady: true)[.achievements], 0)
    }

    func testTheBarsPageFollowsTheScroll() {
        XCTAssertEqual(LobbyDockBar.page(offset: 0, pageWidth: 300, pages: 5), 0)
        XCTAssertEqual(LobbyDockBar.page(offset: 310, pageWidth: 300, pages: 5), 1)
        XCTAssertEqual(LobbyDockBar.page(offset: 5000, pageWidth: 300, pages: 5), 4)
        XCTAssertEqual(LobbyDockBar.page(offset: -40, pageWidth: 300, pages: 5), 0)
    }
}
