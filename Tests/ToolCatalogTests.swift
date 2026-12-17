import UIKit
import XCTest
@testable import ETFToGo

/// 工具箱's icons (`ToolCatalog`, the 2026-12-13 redesign): five headings in order, every tool once, the crown where
/// design/nav-redesign marks 怪獸會員, and a picture for every skin.
final class ToolCatalogTests: XCTestCase {
    private var all: [ToolEntry] { ToolCatalog.sections(showsAI: true).flatMap(\.entries) }

    func testTheFiveHeadingsInOrder() {
        let shown = ToolCatalog.sections(showsAI: true)
        XCTAssertEqual(shown.map(\.title), ["試算", "研究比較", "提醒與紀錄", "AI 助手", "資料與設定"])
        XCTAssertEqual(shown.map(\.code), ToolCatalog.order)
    }

    /// AI 助手 only when its tools lead somewhere (`MembershipStore.showsAITools`); the rest stay.
    func testAIHeadingFollowsShowsAITools() {
        let without = ToolCatalog.sections(showsAI: false)
        XCTAssertEqual(without.map(\.title), ["試算", "研究比較", "提醒與紀錄", "資料與設定"])
        XCTAssertFalse(without.flatMap(\.entries).contains { $0.plan == .ai })
        XCTAssertEqual(without.flatMap(\.entries).count + ToolCatalog.ai().entries.count, all.count)
    }

    /// Every way in the old page had is still here (the UI tests tap several of these ids), each once.
    func testEveryToolOnceWithItsOldId() {
        let ids = all.map(\.id)
        XCTAssertEqual(ids.count, Set(ids).count, "no id twice")
        let expected: Set<String> = [
            "tool-dca", "tool-goal", "tool-combo", "tool-plan", "tool-goal-planner", "tool-backtest",
            "tool-fees", "tool-value", "tool-exposure", "tool-industry", "tool-stock-lookup", "tool-active-tracking", "tool-watchlist",
            "tool-reminders", "tool-price-alerts", "tool-report", "tool-broker", "tool-trades", "tool-notices", "tool-coin-shop",
            "tool-ai-ask", "tool-ai-checkup", "tool-ai-narrative", "tool-ai-prospectus", "tool-ai-voice",
            "tool-backup", "tool-holdings-pdf", "tool-connection", "tool-settings", "tool-member",
        ]
        XCTAssertEqual(Set(ids), expected)
        XCTAssertEqual(Set(all.map(\.route)).count, all.count, "no screen twice")
        XCTAssertEqual(Set(all.map(\.title)).count, all.count, "no name twice")
    }

    /// 配息白話解讀 opens from a fund's 配息 page: no icon of its own.
    func testAIToolsWithoutAScreenHaveNoIcon() {
        XCTAssertFalse(all.contains { $0.id == "tool-ai-explainDividend" })
        XCTAssertEqual(ToolCatalog.ai().entries.map(\.id), ["tool-ai-ask", "tool-ai-checkup", "tool-ai-narrative", "tool-ai-prospectus", "tool-ai-voice"])
    }

    /// 👑 in the redesign's list: the crown on these, 會員＋AI's tools crowned too, and none on the others (組合試算 and
    /// 持股透視 are only partly for members: no crown).
    func testCrownsMatchTheDesign() {
        let member: Set<String> = ["tool-goal-planner", "tool-backtest", "tool-value", "tool-industry", "tool-stock-lookup",
                                   "tool-active-tracking", "tool-price-alerts", "tool-report"]
        XCTAssertEqual(Set(all.filter { $0.plan == .member }.map(\.id)), member)
        XCTAssertTrue(ToolCatalog.ai().entries.allSatisfy { $0.plan == .ai && $0.crowned })
        XCTAssertEqual(Set(all.filter(\.crowned).map(\.id)), member.union(ToolCatalog.ai().entries.map(\.id)))
        XCTAssertEqual(all.filter(\.highlight).map(\.id), ["tool-member"], "only 訂閱方案・外觀主題 in the main colour")
    }

    func testEachToolIsUnderItsHeading() {
        let shown = Dictionary(uniqueKeysWithValues: ToolCatalog.sections(showsAI: true).map { ($0.code, $0.entries.map(\.id)) })
        XCTAssertEqual(shown["SIMULATE"], ["tool-dca", "tool-goal", "tool-combo", "tool-plan", "tool-goal-planner", "tool-backtest"])
        XCTAssertEqual(shown["RESEARCH"], ["tool-fees", "tool-value", "tool-exposure", "tool-industry", "tool-stock-lookup", "tool-active-tracking", "tool-watchlist"])
        XCTAssertEqual(shown["RECORDS"], ["tool-reminders", "tool-price-alerts", "tool-report", "tool-broker", "tool-trades", "tool-notices", "tool-coin-shop"])
        XCTAssertEqual(shown["DATA"], ["tool-backup", "tool-holdings-pdf", "tool-connection", "tool-settings", "tool-member"])
    }

    /// What VoiceOver hears names the plan, since the crown itself is hidden from it.
    func testSpokenNamesThePlan() {
        let entries = Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0) })
        XCTAssertEqual(entries["tool-dca"]?.spoken, "定期定額試算")
        XCTAssertEqual(entries["tool-backtest"]?.spoken, "回測，怪獸會員")
        XCTAssertEqual(entries["tool-ai-ask"]?.spoken, "問怪獸，會員＋AI")
    }

    func testThreeToARowTwoAtAccessibilitySizes() {
        XCTAssertEqual(ToolCatalog.columns(accessibility: false), 3)
        XCTAssertEqual(ToolCatalog.columns(accessibility: true), 2)
    }

    /// The black-gold skin's 3D objects and every other skin's own object are in the app.
    func testEveryPictureExists() {
        for entry in all {
            XCTAssertTrue(entry.tile.hasPrefix("Dock/tile_"), entry.id)
            XCTAssertNotNil(UIImage(named: entry.tile), "\(entry.id): \(entry.tile)")
            for skin in Skins.all {
                XCTAssertNotNil(UIImage(named: skin.art.image(entry.art)), "\(entry.id) in \(skin.id)")
            }
        }
    }
}
