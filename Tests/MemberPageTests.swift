import XCTest
@testable import ETFToGo

/// The 會員 page's words and sums (使用者 2026-12-07: design/redesign/4-member.png, priced by
/// docs/2026-12-07-membership-pricing.md).
final class MemberPageTests: XCTestCase {
    // MARK: 月繳／年繳

    /// 「省 X%」 is 1 − yearly ÷ (12 × monthly), rounded down: NT$1,290 against NT$150 a month saves 28.33%, NT$2,990
    /// against NT$390 saves 36.1% (使用者 2026-12-07; the old 990 against 120 saved 31.25%).
    func testSavePercentIsRoundedDown() {
        XCTAssertEqual(MemberPage.savePercent(monthly: 150, yearly: 1290), 28)
        XCTAssertEqual(MemberPage.savePercent(monthly: 120, yearly: 990), 31)
        XCTAssertEqual(MemberPage.savePercent(monthly: 390, yearly: 2990), 36)
        XCTAssertNil(MemberPage.savePercent(monthly: 100, yearly: 1199), "Under 1% rounds down to nothing")
        XCTAssertNil(MemberPage.savePercent(monthly: 100, yearly: 1200), "A year at twelve months saves nothing")
        XCTAssertNil(MemberPage.savePercent(monthly: 100, yearly: 1500), "Nor does a dearer year")
        XCTAssertNil(MemberPage.savePercent(monthly: 0, yearly: 1290))
        XCTAssertNil(MemberPage.savePercent(monthly: 150, yearly: 0))
    }

    func testPeriodTitles() {
        XCTAssertEqual(MemberPage.periodTitle(.yearly, save: 28), "年繳 省 28%")
        XCTAssertEqual(MemberPage.periodTitle(.yearly, save: nil), "年繳", "Nothing to compare: no figure")
        XCTAssertEqual(MemberPage.periodTitle(.monthly, save: 28), "月繳")
        XCTAssertEqual(MemberPage.Period.allCases, [.monthly, .yearly])
    }

    /// 年繳 first; `--demo-monthly` (only with `--ui-testing`) opens on 月繳 for App Review's monthly picture.
    func testThePageOpensOnYearly() {
        XCTAssertEqual(MemberPage.initialPeriod([]), .yearly)
        XCTAssertEqual(MemberPage.initialPeriod(["--demo-monthly"]), .yearly, "Never without --ui-testing")
        XCTAssertEqual(MemberPage.initialPeriod(["--ui-testing", "--demo-monthly"]), .monthly)
        XCTAssertEqual(MemberPage.initialPeriod(["--ui-testing", "--demo-store"]), .yearly)
    }

    /// The switch only where a yearly plan is sold (or in the store pictures).
    func testTheSwitchNeedsAYearlyPlan() {
        XCTAssertFalse(MemberPage.showsPeriods(yearlyOnSale: false, demoStore: false))
        XCTAssertTrue(MemberPage.showsPeriods(yearlyOnSale: true, demoStore: false))
        XCTAssertTrue(MemberPage.showsPeriods(yearlyOnSale: false, demoStore: true))
    }

    /// The store pictures are a plain launch and a screenshot (native-ui.yml), so they open with the plan cards at the
    /// top, clear of the main button's block; a real launch opens on the mascot.
    func testTheStorePicturesOpenOnThePlans() {
        XCTAssertTrue(MemberPage.showsPlansFirst(["--ui-testing", "--demo-store", "--open", "member"]))
        XCTAssertTrue(MemberPage.showsPlansFirst(["--ui-testing", "--demo-store", "--demo-ai-plan", "--open", "memberAI"]))
        XCTAssertFalse(MemberPage.showsPlansFirst(["--ui-testing", "--open", "member"]))
        XCTAssertFalse(MemberPage.showsPlansFirst(["--demo-store"]), "Never without --ui-testing")
        XCTAssertFalse(MemberPage.showsPlansFirst([]))
    }

    /// 「再試一次」 is for a real launch the App Store did not answer; the store pictures show their own prices instead.
    func testRetryIsNeverInTheStorePictures() {
        XCTAssertTrue(MemberPage.showsRetry(failed: true, loading: false, demoStore: false))
        XCTAssertFalse(MemberPage.showsRetry(failed: true, loading: true, demoStore: false), "Not while asking again")
        XCTAssertFalse(MemberPage.showsRetry(failed: false, loading: false, demoStore: false))
        XCTAssertFalse(MemberPage.showsRetry(failed: true, loading: false, demoStore: true), "Not in the store pictures")
    }

    /// A card sells its yearly product only when 年繳 is chosen and that product is on sale; otherwise its monthly one.
    func testTheOfferFallsBackToMonthly() {
        let pocket = (MembershipProducts.pocketMonthly, MembershipProducts.pocketYearly)
        XCTAssertEqual(MemberPage.offer(monthly: pocket.0, yearly: pocket.1, period: .yearly, yearlyAvailable: true), pocket.1)
        XCTAssertEqual(MemberPage.offer(monthly: pocket.0, yearly: pocket.1, period: .yearly, yearlyAvailable: false), pocket.0)
        XCTAssertEqual(MemberPage.offer(monthly: pocket.0, yearly: pocket.1, period: .monthly, yearlyAvailable: true), pocket.0)
    }

    /// The page opens on the plan held: 會員＋AI before 怪獸會員, 年繳 before 月繳.
    func testTheHeldPlan() {
        XCTAssertNil(MemberPage.heldProduct([]))
        XCTAssertEqual(MemberPage.heldProduct([MembershipProducts.pocketMonthly]), MembershipProducts.pocketMonthly)
        XCTAssertEqual(MemberPage.heldProduct([MembershipProducts.pocketMonthly, MembershipProducts.pocketYearly]),
                       MembershipProducts.pocketYearly)
        XCTAssertEqual(MemberPage.heldProduct([MembershipProducts.pocketYearly, MembershipProducts.aiMonthly]),
                       MembershipProducts.aiMonthly)
        XCTAssertEqual(MemberPage.heldProduct([MembershipProducts.aiMonthly, MembershipProducts.aiYearly]),
                       MembershipProducts.aiYearly)
    }

    @MainActor func testEachPlanHasAMonthlyAndAYearlyProduct() {
        XCTAssertEqual(MemberView.Plan.allCases, [.pocket, .ai], "Paid plans only: there is no free plan")
        XCTAssertEqual(MemberView.Plan.pocket.product(.monthly), MembershipProducts.pocketMonthly)
        XCTAssertEqual(MemberView.Plan.pocket.product(.yearly), MembershipProducts.pocketYearly)
        XCTAssertEqual(MemberView.Plan.ai.product(.yearly), MembershipProducts.aiYearly)
        XCTAssertEqual(MemberView.Plan.pocket.product, MembershipProducts.pocketMonthly, "The monthly one, as before")
        XCTAssertEqual(MemberView.Plan.ai.products, [MembershipProducts.aiMonthly, MembershipProducts.aiYearly])
        XCTAssertEqual(MemberView.Plan.pocket.products, MembershipProducts.pocket)
        XCTAssertEqual(Set(MembershipProducts.yearly), [MembershipProducts.pocketYearly, MembershipProducts.aiYearly])
        XCTAssertTrue(MembershipProducts.yearly.allSatisfy { $0.hasSuffix(".yearly") })
        XCTAssertEqual(Set(MembershipProducts.all), Set(MembershipProducts.pocket + MembershipProducts.ai))
    }

    /// Either 會員＋AI product opens the AI tools; either 怪獸會員 product makes a member without them.
    @MainActor func testYearlyProductsCountLikeMonthlyOnes() {
        let store = MembershipStore()
        store.demoMember = false
        store.demoAI = false
        store.apply([MembershipProducts.pocketYearly])
        XCTAssertTrue(store.isMember)
        XCTAssertFalse(store.isAIMember)
        XCTAssertFalse(store.hasAI)
        store.apply([MembershipProducts.aiYearly])
        XCTAssertTrue(store.isMember)
        XCTAssertTrue(store.isAIMember)
        XCTAssertTrue(store.hasAI)
        XCTAssertTrue(store.has(.backtest))
        store.apply([])
        XCTAssertFalse(store.isMember)
    }

    // MARK: Prices

    /// 「一年，約每月 N 元」: a year's price over 12, to the dollar.
    func testPerMonthLine() {
        let pocket = MemberPage.Quote(display: "NT$1,290", price: 1290, currency: "TWD", period: "年")
        XCTAssertEqual(MemberPage.perMonth(pocket), "一年，約每月 108 元", "107.5 rounds to 108")
        let ai = MemberPage.Quote(display: "NT$2,990", price: 2990, currency: "TWD", period: "年")
        XCTAssertEqual(MemberPage.perMonth(ai), "一年，約每月 249 元")
        let dollars = MemberPage.Quote(display: "$29.99", price: Decimal(string: "29.99")!, currency: "USD", period: "年")
        XCTAssertNil(MemberPage.perMonth(dollars), "Another currency needs its own format")
        var formatted = dollars
        formatted.format = { "US$\($0)" }
        XCTAssertEqual(MemberPage.perMonth(formatted)?.hasPrefix("一年，約每月 US$2.49"), true)
    }

    /// The store pictures' prices are the ones set for Taiwan, and match the price slots used before.
    func testDemoQuotes() {
        let quotes = MemberPage.demoQuotes
        XCTAssertEqual(quotes[MembershipProducts.pocketMonthly]?.slot, PlanPrice.demoStore)
        XCTAssertEqual(quotes[MembershipProducts.aiMonthly]?.slot, PlanPrice.demoStoreAI)
        XCTAssertEqual(quotes[MembershipProducts.pocketYearly]?.slot, PlanPrice.demoStoreYearly)
        XCTAssertEqual(quotes[MembershipProducts.aiYearly]?.slot, PlanPrice.demoStoreAIYearly)
        XCTAssertEqual(Set(quotes.keys), Set(MembershipProducts.all))
        XCTAssertTrue(quotes.values.allSatisfy { $0.currency == "TWD" })
        let save = MemberPage.savePercent(monthly: quotes[MembershipProducts.pocketMonthly]!.price,
                                          yearly: quotes[MembershipProducts.pocketYearly]!.price)
        XCTAssertEqual(save, 28, "The pricing document's 省 28% (NT$1,290 against 12 × NT$150)")
        let saveAI = MemberPage.savePercent(monthly: quotes[MembershipProducts.aiMonthly]!.price,
                                            yearly: quotes[MembershipProducts.aiYearly]!.price)
        XCTAssertEqual(saveAI, 36)
        XCTAssertEqual(quotes[MembershipProducts.pocketMonthly]?.slot, "NT$150 / 月")
        XCTAssertEqual(quotes[MembershipProducts.pocketYearly]?.slot, "NT$1,290 / 年")
        XCTAssertEqual(quotes[MembershipProducts.pocketYearly].flatMap(MemberPage.perMonth), "一年，約每月 108 元")
    }

    // MARK: The button and its fine print

    /// A purchase named by plan and period. There is no App Store trial, so never 「免費試用」.
    func testBuyTitle() {
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: true, owned: false), "訂閱怪獸會員・年繳")
        XCTAssertEqual(MemberPage.buyTitle(plan: "會員＋AI", yearly: false, owned: false), "訂閱會員＋AI・月繳")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: true, owned: true), "目前方案")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: true, owned: false, pending: true), "下期起改為怪獸會員・年繳",
                       "Already bought, from the next renewal")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: true, owned: true, pending: true), "目前方案")
        for yearly in [true, false] {
            XCTAssertFalse(MemberPage.buyTitle(plan: "怪獸會員", yearly: yearly, owned: false).contains("試用"))
        }
    }

    /// 月繳 → 年繳 (and 會員＋AI → 怪獸會員) start at the next renewal, so StoreKit still holds the old plan after the
    /// purchase: the page says the change went through. A new member, an upgrade, or the plan already held: nothing.
    func testChangeNotice() {
        XCTAssertEqual(MemberPage.changeNotice(bought: MembershipProducts.pocketYearly, owned: [MembershipProducts.pocketMonthly]),
                       "已改成怪獸會員・年繳，下一期開始生效；這一期照舊。")
        XCTAssertEqual(MemberPage.changeNotice(bought: MembershipProducts.aiMonthly, owned: [MembershipProducts.aiYearly]),
                       "已改成會員＋AI・月繳，下一期開始生效；這一期照舊。")
        XCTAssertEqual(MemberPage.changeNotice(bought: MembershipProducts.pocketMonthly, owned: [MembershipProducts.aiMonthly]),
                       "已改成怪獸會員・月繳，下一期開始生效；這一期照舊。")
        XCTAssertNil(MemberPage.changeNotice(bought: MembershipProducts.pocketYearly, owned: []), "A new member")
        XCTAssertNil(MemberPage.changeNotice(bought: MembershipProducts.aiMonthly, owned: [MembershipProducts.aiMonthly]),
                     "An upgrade is held at once")
        XCTAssertNil(MemberPage.changeNotice(bought: "tw.sonia.etftogo.other", owned: [MembershipProducts.pocketMonthly]))
    }

    /// Price, period and auto-renewal beside the purchase (App Review 3.1.2).
    func testFinePrint() {
        XCTAssertEqual(MemberPage.finePrint(plan: "怪獸會員", price: "NT$1,290 / 年"), "怪獸會員 NT$1,290 / 年。" + MemberOpenCopy.renews)
        XCTAssertEqual(MemberPage.finePrint(plan: "怪獸會員", price: nil), MemberOpenCopy.renews, "No price yet: the renewal line alone")
    }

    // MARK: 前 3 天全開

    func testOpenBannerSaysTheRealDaysLeft() {
        let day2 = MemberOpenInfo(start: Date(), active: true, ended: false, day: 2, daysLeft: 2)
        XCTAssertEqual(MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: true),
                       "新朋友前 3 天，全部功能打開・還剩 2 天")
        let day3 = MemberOpenInfo(start: Date(), active: true, ended: false, day: 3, daysLeft: 1)
        XCTAssertEqual(MemberPage.openBanner(day3, open: true, member: false, demoMember: false, answered: true)?.hasSuffix("還剩 1 天"), true)
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: true, demoMember: false, answered: true), "Not for members")
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: false, demoMember: true, answered: true), "Not in the store pictures")
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: false), "Not before StoreKit answers")
        XCTAssertNil(MemberPage.openBanner(day2, open: false, member: false, demoMember: false, answered: true))
        XCTAssertNil(MemberPage.openBanner(.off, open: true, member: false, demoMember: false, answered: true), "Not outside the 3 days")
        let banner = MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: true) ?? ""
        XCTAssertFalse(banner.contains("試用"), "It is not an App Store trial")
        XCTAssertFalse(banner.contains("免費"), "There is no free version to name")
        XCTAssertEqual(MemberPage.openEnds("12/14 20:00"), "到 12/14 20:00 結束；不用綁卡，到期後要訂閱才能繼續使用。",
                       "No card, and a plan is needed afterwards")
    }

    // MARK: 怪獸會員幫你做什麼

    @MainActor func testPerks() {
        XCTAssertEqual(MemberPage.perksTitle, "怪獸會員幫你做什麼", "No free version to compare with: not 會員多了什麼")
        let perks = MemberPage.perks(themes: 5)
        XCTAssertEqual(perks.map(\.title), ["看懂", "規劃", "回顧", "提醒", "外觀"])
        XCTAssertEqual(Set(perks.map(\.id)).count, perks.count)
        XCTAssertEqual(perks.last?.id, MemberPage.skinsPerk, "外觀 is the row that opens 外觀主題")
        XCTAssertEqual(perks.last?.line, "5 款主題全部解鎖")
        // The same name as the table's row and the tool list: 成分重疊, not the mock's 持股重疊.
        XCTAssertEqual(perks.first { $0.id == "alerts" }?.line, "到價通知；看成分重疊、產業分布")
        XCTAssertTrue(MemberPage.compareRows.contains { $0.title.contains(MemberTools.short(.overlap)) })
        XCTAssertFalse(perks.contains { $0.line.contains("持股重疊") })
        XCTAssertTrue(perks.allSatisfy { !$0.symbol.isEmpty && !$0.line.isEmpty })
    }

    // MARK: What each plan has (no free plan)

    /// Every locked 怪獸會員 feature is in exactly one row, so the table says what is really locked.
    func testTheTableCoversEveryLockedFeatureOnce() {
        let features = MemberPage.compareRows.flatMap(\.features)
        XCTAssertEqual(features.count, Set(features).count, "No feature twice")
        XCTAssertEqual(Set(features), Set(MemberFeature.allCases))
        for row in MemberPage.compareRows where !row.features.isEmpty {
            XCTAssertTrue(row.pocket && row.ai, "\(row.title) comes with both paid plans")
        }
        XCTAssertTrue(MemberPage.compareRows.allSatisfy { !$0.pocket || $0.ai }, "會員＋AI has everything 怪獸會員 has")
        let basics = MemberPage.compareRows.first
        XCTAssertEqual(basics?.title, "基本功能", "Named as what both plans have, not a bare list that reads like a free tier")
        XCTAssertEqual(basics?.detail, "記帳・配息・圖鑑・對戰")
        XCTAssertEqual(basics.map { $0.pocket && $0.ai }, true, "both plans have what every user used to have")
        XCTAssertEqual(MemberPage.compareRows.count, 8, "As short as the approved mock's table")
    }

    /// 主動式追蹤, 多情境試算, 價值分析 and 成分股反查 share one row, named under it.
    func testTheResearchToolsShareARow() throws {
        let research = try XCTUnwrap(MemberPage.compareRows.first { $0.title == "更多研究工具" })
        XCTAssertEqual(research.features, [.activeTracking, .scenarios, .valueAnalysis, .reverseLookup])
        XCTAssertEqual(research.detail, "主動式追蹤・多情境試算・價值分析・成分股反查")
        XCTAssertEqual(MemberPage.speech(research, showsAI: false),
                       "更多研究工具，主動式追蹤・多情境試算・價值分析・成分股反查：怪獸會員有")
        XCTAssertTrue(MemberPage.compareRows.filter { $0.detail != nil }.allSatisfy { !$0.detail!.isEmpty })
    }

    /// Without 會員＋AI on the page (not on sale here), nothing on the table names it or what only it has.
    func testTheTableWithoutTheAIPlan() {
        let rows = MemberPage.rows(showsAI: false)
        XCTAssertEqual(rows.count, MemberPage.compareRows.count - 1)
        XCTAssertTrue(rows.allSatisfy { $0.pocket })
        XCTAssertEqual(MemberPage.columns(showsAI: false), ["怪獸"])
        XCTAssertEqual(MemberPage.compareTitle(showsAI: false), "怪獸會員有什麼")
        for row in rows {
            let words = row.title + MemberPage.speech(row, showsAI: false)
            XCTAssertFalse(words.contains("會員＋AI") || words.contains("AI"), words)
        }
        XCTAssertEqual(MemberPage.rows(showsAI: true), MemberPage.compareRows)
        XCTAssertEqual(MemberPage.columns(showsAI: true), ["怪獸", "＋AI"])
        XCTAssertEqual(MemberPage.compareTitle(showsAI: true), "兩種方案比一比")
    }

    func testRowsAreReadOut() {
        let row = MemberPage.compareRows[1]
        XCTAssertEqual(MemberPage.speech(row, showsAI: true), "回測・目標反推：怪獸會員有，會員＋AI 有")
        XCTAssertEqual(MemberPage.speech(row, showsAI: false), "回測・目標反推：怪獸會員有")
        let aiOnly = MemberPage.compareRows[MemberPage.compareRows.count - 1]
        XCTAssertEqual(MemberPage.speech(aiOnly, showsAI: true), "AI 問怪獸・白話解讀・語音記帳：怪獸會員沒有，會員＋AI 有")
    }

    /// After the 3 days there is no free version: the page never names one.
    func testNoFreePlanIsNamed() {
        XCTAssertEqual(MemberPage.subtitle, "讓存股看得懂、算得準、回得了頭")
        for showsAI in [true, false] {
            XCTAssertFalse(MemberPage.columns(showsAI: showsAI).contains { $0.contains("免費") })
            XCTAssertFalse(MemberPage.compareTitle(showsAI: showsAI).contains("免費"))
            for row in MemberPage.rows(showsAI: showsAI) {
                XCTAssertFalse(MemberPage.speech(row, showsAI: showsAI).contains("免費"), row.title)
            }
        }
    }

    /// The paywall's 「帳號與資料」: 刪除帳號 stays within reach (guideline 5.1.1(v)), and so does the backup.
    func testThePaywallKeepsTheAccountAndTheBackup() {
        XCTAssertEqual(MemberPage.dataTitle, "帳號與資料")
        XCTAssertEqual(MemberPage.accountRow, "帳號")
        XCTAssertEqual(MemberPage.accountLine, "登出、刪除帳號、管理訂閱")
        XCTAssertEqual(MemberPage.backupRow, "匯出備份")
        XCTAssertEqual(MemberPage.backupLine, "把你的紀錄存成備份檔")
    }

    // MARK: Colours

    /// An accent title reads on every skin's card: the accent where it is 3:1 or better, else the ink (手繪's yellow).
    func testAccentTextReadsOnEveryCard() {
        for skin in Skins.all {
            let colour = MemberPage.accentText(skin.colors)
            XCTAssertGreaterThanOrEqual(contrastRatio(colour, skin.colors.card), 3, skin.id)
        }
        let sketch = Skins.all.first { $0.id == "sketch" }
        XCTAssertNotNil(sketch)
        XCTAssertEqual(sketch.map { MemberPage.accentText($0.colors) }, sketch?.colors.ink, "手繪's yellow highlighter is too light on paper")
        let blackgold = Skins.all.first { $0.id == "blackgold" }
        XCTAssertNotNil(blackgold)
        XCTAssertEqual(blackgold.map { MemberPage.accentText($0.colors) }, blackgold?.colors.accent)
    }
}
