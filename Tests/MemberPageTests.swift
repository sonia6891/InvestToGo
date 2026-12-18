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
        XCTAssertEqual(MemberPage.perMonth(pocket), "一年付一次，平均每月 108 元", "107.5 rounds to 108")
        let ai = MemberPage.Quote(display: "NT$2,990", price: 2990, currency: "TWD", period: "年")
        XCTAssertEqual(MemberPage.perMonth(ai), "一年付一次，平均每月 249 元")
        let dollars = MemberPage.Quote(display: "$29.99", price: Decimal(string: "29.99")!, currency: "USD", period: "年")
        XCTAssertNil(MemberPage.perMonth(dollars), "Another currency needs its own format")
        var formatted = dollars
        formatted.format = { "US$\($0)" }
        XCTAssertEqual(MemberPage.perMonth(formatted)?.hasPrefix("一年付一次，平均每月 US$2.49"), true)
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
        XCTAssertEqual(quotes[MembershipProducts.pocketYearly].flatMap(MemberPage.perMonth), "一年付一次，平均每月 108 元")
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
                       "改好了！下一期開始換成怪獸會員・年繳，這一期照舊。")
        XCTAssertEqual(MemberPage.changeNotice(bought: MembershipProducts.aiMonthly, owned: [MembershipProducts.aiYearly]),
                       "改好了！下一期開始換成會員＋AI・月繳，這一期照舊。")
        XCTAssertEqual(MemberPage.changeNotice(bought: MembershipProducts.pocketMonthly, owned: [MembershipProducts.aiMonthly]),
                       "改好了！下一期開始換成怪獸會員・月繳，這一期照舊。")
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

    // MARK: 新訂戶第一個月 (App Store introductory offer, 使用者 2026-12-13)

    private let pocketMonthly = MemberPage.Quote(display: "NT$150", price: 150, currency: "TWD", period: "月")
    private let aiMonthly = MemberPage.Quote(display: "NT$390", price: 390, currency: "TWD", period: "月")
    private let pocketYearly = MemberPage.Quote(display: "NT$1,290", price: 1290, currency: "TWD", period: "年")
    private let half = MemberPage.IntroOffer(display: "NT$75", mode: .payAsYouGo, months: 1, periodCount: 1)

    /// Eligible, with the offer: the offer as the largest figure, and the full renewal price right under it.
    func testIntroCopyForAnEligibleNewSubscriber() {
        let copy = MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: half, eligible: true)
        XCTAssertEqual(copy?.lead, "新訂戶第一個月")
        XCTAssertEqual(copy?.price, "NT$75")
        XCTAssertEqual(copy?.renewal, "之後每月 NT$150，可隨時取消")
        XCTAssertEqual(copy?.button, "第一個月 NT$75・訂閱怪獸會員")
        XCTAssertEqual(copy?.finePrint, "怪獸會員 新訂戶第一個月 NT$75，之後每月 NT$150。" + MemberOpenCopy.renews)

        let ai = MemberPage.introCopy(plan: "會員＋AI", regular: aiMonthly,
                                      offer: MemberPage.IntroOffer(display: "NT$195", mode: .payAsYouGo, months: 1, periodCount: 1),
                                      eligible: true)
        XCTAssertEqual(ai?.button, "第一個月 NT$195・訂閱會員＋AI")
        XCTAssertEqual(ai?.renewal, "之後每月 NT$390，可隨時取消")
    }

    /// Not eligible, no offer, or a yearly plan: nothing, so the page is exactly as it was.
    func testNoIntroCopyWithoutAnOfferThisPersonCanTake() {
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: half, eligible: false), "Not eligible")
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: nil, eligible: true), "No offer")
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: nil, eligible: false))
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketYearly, offer: half, eligible: true), "The yearly plans have none")
    }

    /// Only whole months paid as you go are described; anything else keeps the regular price on the page.
    func testIntroCopyOnlyForMonthsPaidAsYouGo() {
        for mode in [MemberPage.IntroOffer.Mode.freeTrial, .payUpFront, .other] {
            var offer = half
            offer.mode = mode
            XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: offer, eligible: true), "\(mode)")
        }
        var weeks = half
        weeks.months = nil
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: weeks, eligible: true), "Weeks or days")
        var twoMonthPeriod = half
        twoMonthPeriod.months = 2
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: twoMonthPeriod, eligible: true))
        var none = half
        none.periodCount = 0
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: none, eligible: true))
        var three = half
        three.periodCount = 3
        let copy = MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: three, eligible: true)
        XCTAssertEqual(copy?.lead, "新訂戶前 3 個月每月")
        XCTAssertEqual(copy?.button, "前 3 個月每月 NT$75・訂閱怪獸會員")
    }

    /// The button says the offer only when it would buy it; a plan held or bought for the next renewal wins.
    func testBuyTitleAndFinePrintWithAnOffer() {
        let copy = MemberPage.introCopy(plan: "怪獸會員", regular: pocketMonthly, offer: half, eligible: true)
        XCTAssertNotNil(copy)
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: false, owned: false, intro: copy), "第一個月 NT$75・訂閱怪獸會員")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: false, owned: false, intro: nil), "訂閱怪獸會員・月繳",
                       "Without an offer: exactly as before")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: false, owned: true, intro: copy), "目前方案")
        XCTAssertEqual(MemberPage.buyTitle(plan: "怪獸會員", yearly: false, owned: false, pending: true, intro: copy), "下期起改為怪獸會員・月繳")
        XCTAssertEqual(MemberPage.finePrint(plan: "怪獸會員", price: "NT$150 / 月", intro: copy),
                       "怪獸會員 新訂戶第一個月 NT$75，之後每月 NT$150。" + MemberOpenCopy.renews)
        XCTAssertEqual(MemberPage.finePrint(plan: "怪獸會員", price: "NT$150 / 月", intro: nil), "怪獸會員 NT$150 / 月。" + MemberOpenCopy.renews)
        for text in [copy?.lead, copy?.renewal, copy?.button, copy?.finePrint].compactMap({ $0 }) {
            XCTAssertFalse(text.contains("免費"), text)
            XCTAssertFalse(text.contains("試用"), text)
        }
    }

    /// The store pictures' offers are half the monthly screenshot prices; the yearly plans have none.
    func testDemoIntros() {
        let intros = MemberPage.demoIntros
        XCTAssertEqual(Set(intros.keys), [MembershipProducts.pocketMonthly, MembershipProducts.aiMonthly])
        XCTAssertEqual(intros[MembershipProducts.pocketMonthly]?.display, "NT$75")
        XCTAssertEqual(intros[MembershipProducts.aiMonthly]?.display, "NT$195")
        let quotes = MemberPage.demoQuotes
        let copy = MemberPage.introCopy(plan: "怪獸會員", regular: quotes[MembershipProducts.pocketMonthly]!,
                                        offer: intros[MembershipProducts.pocketMonthly], eligible: true)
        XCTAssertEqual(copy?.renewal, "之後每月 NT$150，可隨時取消")
        XCTAssertNil(MemberPage.introCopy(plan: "怪獸會員", regular: quotes[MembershipProducts.pocketYearly]!,
                                          offer: intros[MembershipProducts.pocketYearly], eligible: true))
    }

    /// The hint on the 月繳 segment: only when the offer would be shown, and worked out from the App Store's prices.
    func testIntroBadgeOnTheMonthlySegment() {
        var priced = half
        priced.price = 75
        XCTAssertEqual(MemberPage.introBadge(regular: pocketMonthly, offer: priced, eligible: true), "首月半價")
        XCTAssertEqual(MemberPage.periodTitle(.monthly, save: 28, introBadge: "首月半價"), "月繳 首月半價")
        XCTAssertEqual(MemberPage.periodTitle(.yearly, save: 28, introBadge: "首月半價"), "年繳 省 28%", "Only on 月繳")
        XCTAssertEqual(MemberPage.periodTitle(.monthly, save: 28, introBadge: nil), "月繳", "Without an offer: as before")

        XCTAssertNil(MemberPage.introBadge(regular: pocketMonthly, offer: priced, eligible: false), "Not eligible")
        XCTAssertNil(MemberPage.introBadge(regular: pocketMonthly, offer: nil, eligible: true), "No offer")
        XCTAssertNil(MemberPage.introBadge(regular: pocketYearly, offer: priced, eligible: true), "Yearly")
        var trial = priced
        trial.mode = .freeTrial
        XCTAssertNil(MemberPage.introBadge(regular: pocketMonthly, offer: trial, eligible: true), "An offer the page does not describe")

        var other = priced
        other.price = 99
        XCTAssertEqual(MemberPage.introBadge(regular: pocketMonthly, offer: other, eligible: true), "首月優惠", "Not exactly half")
        XCTAssertEqual(MemberPage.introBadge(regular: pocketMonthly, offer: half, eligible: true), "首月優惠", "No number to compare")
        var three = priced
        three.periodCount = 3
        XCTAssertEqual(MemberPage.introBadge(regular: pocketMonthly, offer: three, eligible: true), "新訂戶優惠")

        let quotes = MemberPage.demoQuotes, intros = MemberPage.demoIntros
        for id in [MembershipProducts.pocketMonthly, MembershipProducts.aiMonthly] {
            XCTAssertEqual(MemberPage.introBadge(regular: quotes[id]!, offer: intros[id], eligible: true), "首月半價", id)
        }
    }

    /// `--demo-intro` only with `--demo-store` and `--ui-testing`.
    func testDemoIntroFlag() {
        XCTAssertTrue(MembershipStore.demoIntro(from: ["--ui-testing", "--demo-store", "--demo-intro"]))
        XCTAssertFalse(MembershipStore.demoIntro(from: ["--ui-testing", "--demo-intro"]), "Only with --demo-store")
        XCTAssertFalse(MembershipStore.demoIntro(from: ["--demo-store", "--demo-intro"]), "Never without --ui-testing")
        XCTAssertFalse(MembershipStore.demoIntro(from: ["--ui-testing", "--demo-store"]))
    }

    // MARK: 前 7 天全開

    func testOpenBannerSaysTheRealDaysLeft() {
        let day2 = MemberOpenInfo(start: Date(), active: true, ended: false, day: 2, daysLeft: 6)
        XCTAssertEqual(MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: true),
                       "新朋友前 7 天我全部打開・還剩 6 天")
        let day7 = MemberOpenInfo(start: Date(), active: true, ended: false, day: 7, daysLeft: 1)
        XCTAssertEqual(MemberPage.openBanner(day7, open: true, member: false, demoMember: false, answered: true)?.hasSuffix("還剩 1 天"), true)
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: true, demoMember: false, answered: true), "Not for members")
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: false, demoMember: true, answered: true), "Not in the store pictures")
        XCTAssertNil(MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: false), "Not before StoreKit answers")
        XCTAssertNil(MemberPage.openBanner(day2, open: false, member: false, demoMember: false, answered: true))
        XCTAssertNil(MemberPage.openBanner(.off, open: true, member: false, demoMember: false, answered: true), "Not outside the 7 days")
        let banner = MemberPage.openBanner(day2, open: true, member: false, demoMember: false, answered: true) ?? ""
        XCTAssertFalse(banner.contains("試用"), "It is not an App Store trial")
        XCTAssertFalse(banner.contains("免費"), "There is no free version to name")
        XCTAssertEqual(MemberPage.openEnds("12/14 20:00"), "可以用到 12/14 20:00。不用綁卡，時間到之後會員工具要訂閱，記帳可以繼續免費用。",
                       "No card, and a plan is needed afterwards")
    }

    // MARK: 怪獸會員幫你做什麼

    @MainActor func testPerks() {
        XCTAssertEqual(MemberPage.perksTitle, "怪獸會員，我能幫你做這些", "No free version to compare with: not 會員多了什麼")
        let perks = MemberPage.perks(themes: 5)
        XCTAssertEqual(perks.map(\.title), ["看懂", "規劃", "回顧", "提醒", "外觀"])
        XCTAssertEqual(Set(perks.map(\.id)).count, perks.count)
        XCTAssertEqual(perks.last?.id, MemberPage.skinsPerk, "外觀 is the row that opens 外觀主題")
        XCTAssertEqual(perks.last?.line, "5 款外觀隨你換")
        // The same name as the table's row and the tool list: 成分重疊, not the mock's 持股重疊.
        XCTAssertEqual(perks.first { $0.id == "alerts" }?.line, "到價了我叫你，還能看成分重疊、產業分布")
        XCTAssertTrue(MemberPage.compareRows.contains { $0.title.contains(MemberTools.short(.overlap)) })
        XCTAssertFalse(perks.contains { $0.line.contains("持股重疊") })
        XCTAssertTrue(perks.allSatisfy { !$0.symbol.isEmpty && !$0.line.isEmpty })
    }

    /// 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手 (the owner 2026-12-18: the AI tools were listed too weakly; then no monthly counts): every AI
    /// tool once, each in its own pitch, and nothing it does not do.
    @MainActor func testAIPerksListEveryTool() {
        let perks = MemberPage.aiPerks()
        XCTAssertEqual(MemberPage.aiPerksTitle, "會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手")
        XCTAssertEqual(perks.count, AIKind.allCases.count)
        XCTAssertEqual(Set(perks.map(\.id)), Set(AIKind.allCases.map(\.rawValue)), "Every AI tool, once")
        XCTAssertEqual(perks.map(\.title), ["問怪獸", "組合體檢", "語音記帳", "配息公告白話解讀", "說明書重點", "集保 PDF 幫讀", "怪獸戰報"])
        XCTAssertEqual(perks.first?.line, "持股、配息有什麼不懂，直接問我")
        XCTAssertEqual(perks.first { $0.id == AIKind.checkup.rawValue }?.line, AITool.checkup.pitch, "The card says what the tool's own pitch says")
        XCTAssertTrue(perks.allSatisfy { !$0.symbol.isEmpty && !$0.line.isEmpty })
        XCTAssertFalse(perks.contains { $0.line.contains("推薦") || $0.line.contains("建議") }, "No tool picks what to buy")
        XCTAssertFalse(perks.contains { $0.line.contains("每月") }, "No monthly counts on the cards")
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
        XCTAssertEqual(MemberPage.speech(aiOnly, showsAI: true), "7 個 AI 幫手，問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳・PDF 幫讀：怪獸會員沒有，會員＋AI 有")
    }

    /// After the 7 days there is no free version: the page never names one.
    func testNoFreePlanIsNamed() {
        XCTAssertEqual(MemberPage.subtitle, "讓我幫你把存股顧好！")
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
