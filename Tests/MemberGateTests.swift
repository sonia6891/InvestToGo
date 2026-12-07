import XCTest
@testable import ETFToGo

final class MemberGateTests: XCTestCase {
    func testDemoMemberNeedsUITesting() {
        XCTAssertFalse(MembershipStore.demoMember(from: ["--demo-member"]))
        XCTAssertTrue(MembershipStore.demoMember(from: ["--ui-testing", "--demo-member"]))
    }

    @MainActor func testHasFollowsMembership() {
        let store = MembershipStore()
        store.demoMember = false
        store.apply([])
        XCTAssertFalse(store.has(.backtest))
        store.apply([MembershipProducts.pocketMonthly])
        XCTAssertTrue(store.has(.backtest))
    }

    @MainActor func testDemoMemberWinsOverStoreKit() {
        let store = MembershipStore()
        store.apply([])
        store.demoMember = true
        XCTAssertTrue(store.has(.backtest))
    }

    /// MEMBER-PAGE-TOOLS: 會員 lists only the tools that have a screen to open, and the plan card says the same list,
    /// so a feature added to `MemberFeature` before its screen exists is neither promised nor shown.
    @MainActor func testMemberToolsListOnlyWhatOpens() {
        XCTAssertEqual(MemberTools.listed, MemberFeature.allCases, "Every 口袋會員 tool has a screen now")
        XCTAssertEqual(MemberTools.route(.scenarios), AppRoute.combo)
        XCTAssertEqual(MemberTools.route(.overlap), AppRoute.exposure)
        // The research screens (spec 11-11 P4, P5): 產業分布 and 成分股反查 open their own pages, 價值分析 a page to
        // choose the fund whose 詳情 opens on its 價值 tab.
        XCTAssertEqual(MemberTools.route(.industry), AppRoute.industry)
        XCTAssertEqual(MemberTools.route(.valueAnalysis), AppRoute.valueAnalysis)
        XCTAssertEqual(MemberTools.route(.reverseLookup), AppRoute.stockLookup)
        XCTAssertEqual(MemberTools.planLine, "成分重疊・主動式追蹤・多情境試算・目標反推・月報年報・回測・到價提醒・價值分析・成分股反查・產業分布・全部外觀主題")
        XCTAssertEqual(MemberView.Plan.pocket.detail, MemberTools.planLine)
        for feature in MemberFeature.allCases { XCTAssertFalse(MemberTools.short(feature).isEmpty) }
    }

    // MARK: 會員＋AI

    /// `--demo-ai` opens the AI tools only in UI tests, and the App Store screenshots' `--demo-store` never implies it.
    func testDemoAINeedsUITestingAndIsNeverImplied() {
        XCTAssertFalse(MembershipStore.demoAI(from: ["--demo-ai"]))
        XCTAssertTrue(MembershipStore.demoAI(from: ["--ui-testing", "--demo-ai"]))
        XCTAssertFalse(MembershipStore.demoAI(from: ["--ui-testing", "--demo-store"]))
        XCTAssertFalse(MembershipStore.demoAI(from: ["--ui-testing", "--demo-member"]))
    }

    /// 口袋會員 (and 口袋會員前 7 天全開) do not open the AI tools; 會員＋AI opens them and every 口袋會員 tool too.
    @MainActor func testOnlyTheAIPlanOpensTheAITools() {
        let store = MembershipStore()
        store.demoMember = false
        store.demoAI = false
        store.apply([])
        XCTAssertFalse(store.hasAI)
        store.apply([MembershipProducts.pocketMonthly])
        XCTAssertFalse(store.isAIMember)
        XCTAssertFalse(store.hasAI)
        store.apply([MembershipProducts.aiMonthly])
        XCTAssertTrue(store.isAIMember)
        XCTAssertTrue(store.hasAI)
        XCTAssertTrue(store.isMember, "A 會員＋AI subscriber is a member")
        XCTAssertTrue(store.has(.backtest))
        XCTAssertTrue(store.showsAIPlan, "The plan held is shown as 目前方案")
        XCTAssertTrue(store.showsAITools)
        store.apply([])
        store.demoAI = true
        XCTAssertTrue(store.hasAI)
        XCTAssertTrue(store.showsAITools)
    }

    /// 會員＋AI is on sale with its tools in the app, but listed only where the App Store has its product (or the Apple
    /// ID holds it): no 「—」 price and no dead button.
    @MainActor func testTheAIPlanIsListedOnlyWhenOffered() {
        XCTAssertFalse(MemberView.Plan.ai.comingSoon)
        XCTAssertEqual(MemberView.Plan.shown(upcoming: false, aiOffered: false), [.free, .pocket])
        XCTAssertEqual(MemberView.Plan.shown(upcoming: false, aiOffered: true), [.free, .pocket, .ai])
        XCTAssertEqual(MemberView.Plan.shown(upcoming: true), MemberView.Plan.allCases)
        XCTAssertEqual(MemberView.Plan.ai.detail, AITool.planLine)
        XCTAssertEqual(MemberView.Plan.ai.product, MembershipProducts.aiMonthly)
        XCTAssertEqual(MembershipProducts.sold, [MembershipProducts.pocketMonthly, MembershipProducts.aiMonthly,
                                                 MembershipProducts.pocketYearly, MembershipProducts.aiYearly])
        XCTAssertTrue(MembershipProducts.all.contains(MembershipProducts.aiMonthly))
        XCTAssertTrue(MembershipProducts.all.contains(MembershipProducts.aiYearly))
        XCTAssertEqual(MemberView.tag(member: true, open: nil, ai: true), "你是會員＋AI・全部外觀主題已解鎖")
    }
}
