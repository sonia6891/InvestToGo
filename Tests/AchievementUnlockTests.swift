import XCTest
import SwiftUI
import UIKit
@testable import ETFToGo

/// ACH-UNLOCK and ACH-DETAILS: what the unlock moment says, the lobby's red dot, the wall's groups and the badge's
/// sheet, and that each draws in every skin.
final class AchievementUnlockTests: XCTestCase {
    private let now = GameRules.taipei.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12))!

    /// The moment lists what the catalogue knows, once each, in catalog order, whatever order the ids came in.
    func testUnlockItemsKeepCatalogOrderOnce() {
        let items = AchievementUnlock.items(["battleFirst", "dcaPunchCard", "nope", "dcaPunchCard"])
        XCTAssertEqual(items.map(\.id), ["dcaPunchCard", "battleFirst"])
        XCTAssertEqual(AchievementUnlock.headline(items), "2 個新成就")
        XCTAssertEqual(AchievementUnlock.headline(Array(items.prefix(1))), "定期定額打卡")
        XCTAssertEqual(AchievementUnlock.announcement(items), "解鎖成就：定期定額打卡、第一場對戰")
        XCTAssertTrue(AchievementUnlock.items(["nope"]).isEmpty, "An id from another build is skipped")
        XCTAssertEqual(AchievementUnlock.headline([]), "新成就", "Never 「0 個新成就」")
    }

    /// The root view's moment: known ids in catalog order, and none at all for ids no catalogue knows.
    func testMomentComesOnlyForKnownAchievements() {
        XCTAssertEqual(AchievementUnlockMoment.of(["battleFirst", "nope", "dcaPunchCard"])?.ids, ["dcaPunchCard", "battleFirst"])
        XCTAssertEqual(AchievementUnlockMoment.of(["dcaPunchCard"])?.id, "dcaPunchCard")
        XCTAssertNil(AchievementUnlockMoment.of([]))
        XCTAssertNil(AchievementUnlockMoment.of(["nope"]))
    }

    /// The red dot counts badges on the wall unlocked after the last visit, and nothing else.
    func testUnseenCountsWallUnlocksAfterTheLastVisit() {
        var game = GameState()
        game.unlocked["dcaPunchCard"] = now.addingTimeInterval(-60)
        XCTAssertEqual(AchievementSeen.unseen(game, seenAt: now), 0, "Unlocked before the visit: seen")
        game.unlocked["battleFirst"] = now.addingTimeInterval(60)
        game.unlocked["dexCollector"] = now.addingTimeInterval(120)
        XCTAssertEqual(AchievementSeen.unseen(game, seenAt: now), 2)
        game.unlocked["checkupDone"] = now.addingTimeInterval(60)
        game.unlocked["retiredInAnotherBuild"] = now.addingTimeInterval(60)
        XCTAssertEqual(AchievementSeen.unseen(game, seenAt: now), 3, "Only badges on the wall count; 體檢完成 is on it now")
    }

    /// The first launch with the dot starts from then; a visit clears it; the date outlives the object.
    @MainActor func testSeenStartsFromFirstLaunchAndClearsOnVisit() throws {
        let suite = "AchievementUnlockTests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        addTeardownBlock { UserDefaults.standard.removePersistentDomain(forName: suite) }

        let seen = AchievementSeen(defaults: defaults, now: now)
        XCTAssertEqual(seen.seenAt, now)
        XCTAssertNotNil(defaults.object(forKey: AchievementSeen.key) as? Date, "The baseline is saved at once")
        var game = GameState()
        game.unlocked["dcaPunchCard"] = now.addingTimeInterval(-3600)
        XCTAssertEqual(seen.count(game), 0, "Unlocked before the dot existed: not new")
        game.unlocked["battleFirst"] = now.addingTimeInterval(60)
        XCTAssertEqual(seen.count(game), 1)

        let visit = now.addingTimeInterval(120)
        seen.visited(now: visit)
        XCTAssertEqual(seen.count(game), 0, "Visiting the wall clears the dot")

        let later = AchievementSeen(defaults: defaults, now: now.addingTimeInterval(86_400))
        XCTAssertEqual(later.seenAt.timeIntervalSince1970, visit.timeIntervalSince1970, accuracy: 0.001,
                       "A new launch reads the saved visit rather than starting over")
        game.unlocked["battleFirstWin"] = visit.addingTimeInterval(60)
        XCTAssertEqual(later.count(game), 1)
    }

    /// The wall: 存股習慣, 圖鑑, 對戰, every badge in exactly one, each group in catalog order.
    func testWallGroupsHabitsDexAndBattles() {
        let wall = Achievements.shown()
        let groups = AchievementGroup.of(wall)
        XCTAssertEqual(groups.map(\.title), ["存股習慣", "圖鑑", "對戰"])
        let grouped = groups.flatMap { $0.items.map(\.id) }
        XCTAssertEqual(grouped.count, wall.count, "No badge is in two groups")
        XCTAssertEqual(Set(grouped), Set(wall.map(\.id)), "Every badge on the wall is in a group")
        guard groups.count == 3 else { return }
        let habits = groups[0].items.map(\.id), dex = groups[1].items.map(\.id), battle = groups[2].items.map(\.id)
        XCTAssertTrue(habits.contains("dcaPunchCard"))
        XCTAssertTrue(habits.contains("checkupDone"), "組合體檢 is in the app: on the wall")
        XCTAssertEqual(dex.first, "dexCollector")
        XCTAssertTrue(dex.dropFirst().allSatisfy { $0.hasPrefix("dexSeries") }, "\(dex)")
        XCTAssertEqual(battle, Achievements.battleIDs)
        XCTAssertEqual(groups.last?.items.last?.id, "battleWins10")
        XCTAssertTrue(AchievementGroup.of([]).isEmpty, "An empty group is left out")
    }

    func testRemainingSaysWhatIsLeft() {
        XCTAssertEqual(AchievementDetailSheet.remaining(progress: 3, goal: 12), "還差 9")
        XCTAssertEqual(AchievementDetailSheet.remaining(progress: 12, goal: 12), "已達標，下次打開成就就會解鎖。")
        XCTAssertEqual(AchievementDetailSheet.remaining(progress: 15, goal: 12), "已達標，下次打開成就就會解鎖。")
    }

    /// The sheet shows the wall's numbers: progress clamped to the goal, and the day it was reached.
    @MainActor func testDetailSheetClampsProgressAndCarriesTheDate() throws {
        let punch = try XCTUnwrap(Achievements.all.first { $0.id == "dcaPunchCard" })
        var game = GameState()
        var month = YearMonth(year: 2026, month: 11)
        for _ in 0..<14 { game.dcaMonths.insert(month); month = month.previous() }
        let open = AchievementDetailSheet(item: punch, game: game, records: Portfolio(), now: now)
        XCTAssertEqual(open.goal, 12)
        XCTAssertEqual(open.progress, 12, "Fourteen months show as 12 / 12, never past the goal")
        XCTAssertNil(open.unlockedAt)
        game.unlocked["dcaPunchCard"] = now
        XCTAssertEqual(AchievementDetailSheet(item: punch, game: game, records: Portfolio(), now: now).unlockedAt, now)
        XCTAssertEqual(AchievementDetailSheet(item: punch, game: GameState(), records: Portfolio(), now: now).progress, 0)
    }

    /// The battle badges carry objects of their own rather than the fallback badge.
    @MainActor func testBattleBadgesHaveTheirOwnObjects() {
        XCTAssertEqual(AchievementsView.art("battleFirst"), .goal)
        XCTAssertEqual(AchievementsView.art("battleFirstWin"), .badge)
        XCTAssertEqual(AchievementsView.art("battleAllSeries"), .achievements)
        XCTAssertEqual(AchievementsView.art("battleWins10"), .crown)
        XCTAssertEqual(AchievementsView.art("nope"), .badge)
    }

    /// The moment (one and several), the sheet (reached and not) and the badge (unlocked and locked) draw in every
    /// skin: the locked stage and the bar are each skin's own.
    @MainActor func testUnlockMomentSheetAndBadgeRenderInEverySkin() throws {
        let punch = try XCTUnwrap(Achievements.all.first { $0.id == "dcaPunchCard" })
        var reached = GameState()
        reached.unlocked["dcaPunchCard"] = now
        for skin in Skins.all {
            for ids in [["dcaPunchCard"], ["dcaPunchCard", "battleFirst", "dexCollector"]] {
                render(AchievementUnlockView(ids: ids, onDone: {}, onOpenWall: {}).frame(width: 390, height: 844),
                       skin, "\(skin.id) unlock ×\(ids.count)")
            }
            render(AchievementDetailSheet(item: punch, game: reached, records: Portfolio(), now: now).frame(width: 390, height: 640),
                   skin, "\(skin.id) sheet reached")
            render(AchievementDetailSheet(item: punch, game: GameState(), records: Portfolio(), now: now).frame(width: 390, height: 640),
                   skin, "\(skin.id) sheet locked")
            render(AchievementBadge(item: punch, date: now, progress: 12, goal: 12).frame(width: 110), skin, "\(skin.id) badge unlocked")
            render(AchievementBadge(item: punch, date: nil, progress: 3, goal: 12).frame(width: 110), skin, "\(skin.id) badge locked")
        }
    }

    @MainActor private func render<V: View>(_ view: V, _ skin: Skin, _ name: String) {
        let renderer = ImageRenderer(content: view.environment(\.skin, skin))
        renderer.scale = 1
        XCTAssertNotNil(renderer.uiImage, "\(name) did not render")
    }
}
