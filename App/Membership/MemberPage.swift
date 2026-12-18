import Foundation

// The 會員 page's words and sums (使用者 2026-12-07: design/redesign/4-member.png, priced by
// docs/2026-12-07-membership-pricing.md, which wins where the two differ). Kept out of `MemberView` so they are plain
// functions, off the main actor, that Tests/MemberPageTests.swift reads directly.

enum MemberPage {
    /// 月繳 or 年繳. The pricing document chooses 年繳 first: yearly subscribers stay about three times as long.
    enum Period: String, CaseIterable, Identifiable {
        case monthly, yearly
        var id: String { rawValue }
        var title: String { self == .monthly ? "月繳" : "年繳" }
    }

    static let subtitle = "讓我幫你把存股顧好！"

    /// The paywall's 「帳號與資料」 (`MemberView(lockedOut: true)`): the account and the backup stay within reach.
    static let dataTitle = "帳號與資料"
    static let accountRow = "帳號"
    static let accountLine = "登出、刪除帳號、管理訂閱"
    static let backupRow = "匯出備份"
    static let backupLine = "把你的紀錄存成備份檔"

    /// `--ui-testing --demo-monthly`: the page opens on 月繳 (App Review's picture of the monthly 會員＋AI plan).
    static func initialPeriod(_ arguments: [String]) -> Period {
        DemoArguments.has("--demo-monthly", in: arguments) ? .monthly : .yearly
    }

    /// The switch is there only when the App Store has a yearly plan for this storefront (or the store pictures, or
    /// the Apple ID already holds one); otherwise the page offers 月繳 alone, as before 年繳 existed.
    static func showsPeriods(yearlyOnSale: Bool, demoStore: Bool) -> Bool { yearlyOnSale || demoStore }

    /// The product a plan card sells: the yearly one when 年繳 is chosen and that plan has a yearly price here, else
    /// the monthly one, so a plan the App Store sells only by the month is never shown without a price.
    static func offer(monthly: String, yearly: String, period: Period, yearlyAvailable: Bool) -> String {
        period == .yearly && yearlyAvailable ? yearly : monthly
    }

    /// The store pictures (`--demo-store`: store-member.png, review-member-ai.png, review-member-ai-yearly.png, taken
    /// by a plain launch without scrolling) open with 月繳／年繳 and the plan cards at the top of the page: App Review
    /// asks for the plan being sold to be in its picture, and the main button's block would cover the cards where
    /// the page first opens.
    static func showsPlansFirst(_ arguments: [String]) -> Bool { DemoArguments.has("--demo-store", in: arguments) }

    /// 「再試一次」 under the plan cards: only when the App Store did not answer and is not being asked again. The store
    /// pictures (`--demo-store`) show the screenshots' prices in place of the App Store's (`PlanPrice.text`), so the CI
    /// simulator, which has no products to ask, does not put a failure into them.
    static func showsRetry(failed: Bool, loading: Bool, demoStore: Bool) -> Bool { failed && !loading && !demoStore }

    /// The plan this Apple ID holds, to open the page on (會員＋AI before 怪獸會員, 年繳 before 月繳).
    static func heldProduct(_ owned: Set<String>) -> String? {
        [MembershipProducts.aiYearly, MembershipProducts.aiMonthly, MembershipProducts.pocketYearly, MembershipProducts.pocketMonthly]
            .first { owned.contains($0) }
    }

    // MARK: Prices

    /// A price as the page shows it: the App Store's own text and number, its currency and billing period.
    struct Quote {
        /// 「NT$1,290」, `Product.displayPrice`.
        var display: String
        var price: Decimal
        /// ISO 4217, 「TWD」.
        var currency: String
        /// 「月」, 「年」 (`MemberView.period`).
        var period: String
        /// Writes an amount in the product's own currency format; nil for the store pictures (always TWD).
        var format: ((Decimal) -> String)? = nil
        /// What a price slot says: 「NT$1,290 / 年」.
        var slot: String { "\(display) / \(period)" }
    }

    /// The store pictures' prices (`--demo-store`), the ones set for Taiwan in App Store Connect (使用者 2026-12-07:
    /// 怪獸會員 NT$150 a month and NT$1,290 a year, was 120 / 990). A real launch never shows them: StoreKit's products
    /// always win.
    static var demoQuotes: [String: Quote] {
        [MembershipProducts.pocketMonthly: Quote(display: "NT$150", price: 150, currency: "TWD", period: "月"),
         MembershipProducts.aiMonthly: Quote(display: "NT$390", price: 390, currency: "TWD", period: "月"),
         MembershipProducts.pocketYearly: Quote(display: "NT$1,290", price: 1290, currency: "TWD", period: "年"),
         MembershipProducts.aiYearly: Quote(display: "NT$2,990", price: 2990, currency: "TWD", period: "年")]
    }

    /// 「省 X%」 beside 年繳: what a year costs against twelve months, 1 − yearly ÷ (12 × monthly), rounded down. nil
    /// when either price is missing or a year saves nothing.
    static func savePercent(monthly: Decimal, yearly: Decimal) -> Int? {
        guard monthly > 0, yearly > 0 else { return nil }
        var saved = (1 - yearly / (monthly * 12)) * 100
        var floored = Decimal()
        NSDecimalRound(&floored, &saved, 0, .down)
        let percent = NSDecimalNumber(decimal: floored).intValue
        return percent > 0 ? percent : nil
    }

    /// The switch's titles: 「月繳」, 「年繳 省 28%」 (or 「年繳」 when there is nothing to compare), and 「月繳 首月半價」
    /// when the monthly plan has an introductory offer this person can take (`introBadge`), so someone the page opens
    /// on 年繳 for still sees it.
    static func periodTitle(_ period: Period, save: Int?, introBadge: String? = nil) -> String {
        if period == .monthly, let introBadge { return "\(period.title) \(introBadge)" }
        guard period == .yearly, let save else { return period.title }
        return "\(period.title) 省 \(save)%"
    }

    /// Under a yearly price: 「一年，約每月 108 元」 in Taiwan dollars (rounded to the dollar), the product's own currency
    /// format elsewhere. nil when it cannot be written.
    static func perMonth(_ quote: Quote) -> String? {
        let month = quote.price / 12
        if quote.currency == "TWD" {
            var exact = month
            var rounded = Decimal()
            NSDecimalRound(&rounded, &exact, 0, .plain)
            return "一年付一次，平均每月 \(NSDecimalNumber(decimal: rounded).intValue) 元"
        }
        guard let format = quote.format else { return nil }
        return "一年付一次，平均每月 \(format(month))"
    }

    /// The main button: a purchase named by plan and period (there is no App Store trial: 前 7 天全開 is the app's own
    /// and needs no button), 「目前方案」 when the Apple ID already holds that very product, or 「下期起改為…」 when it
    /// is already bought and starts at the next renewal (`pending`). With an introductory offer this person can take
    /// (`intro`), the offer's own words: 「第一個月 NT$75・訂閱怪獸會員」.
    static func buyTitle(plan: String, yearly: Bool, owned: Bool, pending: Bool = false, intro: IntroCopy? = nil) -> String {
        let period = yearly ? Period.yearly.title : Period.monthly.title
        if owned { return "目前方案" }
        if pending { return "下期起改為\(plan)・\(period)" }
        return intro?.button ?? "訂閱\(plan)・\(period)"
    }

    /// After a purchase the App Store accepted: what to say when the plan bought is not yet the one held. 月繳 ↔ 年繳 of
    /// the same plan (one group level, Scripts/asc_app.py `yearly`) and 會員＋AI → 怪獸會員 take effect at the next
    /// renewal, so StoreKit still reports the old plan and the page would otherwise look as if nothing happened. nil
    /// when the plan bought is held now (a new member, or an upgrade, which is immediate) or nothing is held.
    static func changeNotice(bought: String, owned: Set<String>) -> String? {
        guard !owned.contains(bought), !owned.isEmpty, MembershipProducts.all.contains(bought) else { return nil }
        let plan = MembershipProducts.ai.contains(bought) ? "會員＋AI" : "怪獸會員"
        let period = MembershipProducts.yearly.contains(bought) ? Period.yearly.title : Period.monthly.title
        return "改好了！下一期開始換成\(plan)・\(period)，這一期照舊。"
    }

    /// Under the button (App Review 3.1.2: price, period and auto-renewal beside the purchase): the chosen plan's price
    /// and the renewal line the 會員 page has always had; with an introductory offer, the offer and the price after it.
    static func finePrint(plan: String, price: String?, intro: IntroCopy? = nil) -> String {
        if let intro { return intro.finePrint }
        guard let price else { return MemberOpenCopy.renews }
        return "\(plan) \(price)。\(MemberOpenCopy.renews)"
    }

    // MARK: 新訂戶第一個月 (App Store introductory offer)

    // 使用者 2026-12-13: new subscribers pay half for the first month of either monthly plan (怪獸會員 NT$75, then
    // NT$150; 會員＋AI NT$195, then NT$390), set up in App Store Connect as an introductory offer (pay as you go, one
    // month). The yearly plans have none, and 前 7 天全開 stays the app's own. The page never writes the offer's price:
    // it reads it from StoreKit (`Product.SubscriptionInfo.introductoryOffer`), and shows it only to someone the App
    // Store says can take it (`isEligibleForIntroOffer`); anyone else sees the regular price exactly as before.

    /// An App Store introductory offer, as the page reads it from `Product.SubscriptionOffer`.
    struct IntroOffer: Equatable {
        enum Mode: Equatable { case payAsYouGo, payUpFront, freeTrial, other }
        /// 「NT$75」, `Product.SubscriptionOffer.displayPrice`: what each offer period costs.
        var display: String
        var mode: Mode
        /// One offer period in months (`Product.SubscriptionOffer.period`); nil when it is not whole months.
        var months: Int?
        /// How many offer periods (`Product.SubscriptionOffer.periodCount`).
        var periodCount: Int
        /// What each offer period costs, as a number (`Product.SubscriptionOffer.price`); nil when not known.
        var price: Decimal? = nil
    }

    /// What the page says about an offer this person can take.
    struct IntroCopy: Equatable {
        /// Over the price on the plan card: 「新訂戶第一個月」.
        let lead: String
        /// The amount billed now, the card's largest figure (App Store: the amount billed is the most prominent price).
        let price: String
        /// Right under it, as clear: the full renewal price (App Store: shown clearly and prominently).
        let renewal: String
        /// The main button.
        let button: String
        /// Under the button, with the renewal line.
        let finePrint: String
    }

    /// The offer's words for a plan whose regular price is `regular`, or nil, so the page shows exactly what it shows
    /// without one: no offer, a person the App Store says cannot take it, a yearly plan (none is offered), or an offer
    /// this page does not describe (anything but whole months paid as you go: a free trial or a price paid up front
    /// stays the App Store sheet's to explain, and the page keeps to the regular price).
    static func introCopy(plan: String, regular: Quote, offer: IntroOffer?, eligible: Bool) -> IntroCopy? {
        guard eligible, let offer, offer.mode == .payAsYouGo, offer.months == 1, offer.periodCount >= 1,
              regular.period == "月", !offer.display.isEmpty else { return nil }
        let span = offer.periodCount == 1 ? "第一個月" : "前 \(offer.periodCount) 個月每月"
        return IntroCopy(lead: "新訂戶\(span)",
                         price: offer.display,
                         renewal: "之後每月 \(regular.display)，可隨時取消",
                         button: "\(span) \(offer.display)・訂閱\(plan)",
                         finePrint: "\(plan) 新訂戶\(span) \(offer.display)，之後每月 \(regular.display)。\(MemberOpenCopy.renews)")
    }

    /// The small hint on the 月繳 segment, under the same conditions as `introCopy` (nil whenever it is nil): 「首月半價」
    /// when a single first month costs exactly half the regular month, 「首月優惠」 for any other single first month, and
    /// 「新訂戶優惠」 for an offer over several months. Worked out from the App Store's own prices, never assumed.
    static func introBadge(regular: Quote, offer: IntroOffer?, eligible: Bool) -> String? {
        guard let offer, introCopy(plan: "", regular: regular, offer: offer, eligible: eligible) != nil else { return nil }
        guard offer.periodCount == 1 else { return "新訂戶優惠" }
        if let price = offer.price, price > 0, price * 2 == regular.price { return "首月半價" }
        return "首月優惠"
    }

    /// The store pictures' offers (`--demo-store --demo-intro`): half the monthly screenshot prices, as set in App
    /// Store Connect (使用者 2026-12-13). A real launch never shows them: StoreKit's products always win.
    static var demoIntros: [String: IntroOffer] {
        [MembershipProducts.pocketMonthly: IntroOffer(display: "NT$75", mode: .payAsYouGo, months: 1, periodCount: 1, price: 75),
         MembershipProducts.aiMonthly: IntroOffer(display: "NT$195", mode: .payAsYouGo, months: 1, periodCount: 1, price: 195)]
    }

    // MARK: 前 7 天全開

    /// The banner while the app's own 7 days run for someone who is not a member (it is not an App Store trial: no
    /// card, nothing charged). nil before StoreKit has answered (a member would see it flash), for members and the
    /// store pictures, and outside the 7 days.
    static func openBanner(_ info: MemberOpenInfo, open: Bool, member: Bool, demoMember: Bool, answered: Bool) -> String? {
        guard open, info.active, info.daysLeft > 0, !member, !demoMember, answered else { return nil }
        return "新朋友前 \(MemberOpenInfo.days) 天我全部打開・還剩 \(info.daysLeft) 天"
    }

    /// The banner's second line: when the 7 days end, that no card is bound, and that a plan is needed afterwards.
    static func openEnds(_ end: String) -> String { "可以用到 \(end)。不用綁卡，時間到之後會員工具要訂閱，記帳可以繼續免費用。" }

    // MARK: 怪獸會員幫你做什麼

    /// The perks' heading. The approved mock's 「會員多了什麼」 compared with a free version, which is gone since the 3
    /// days end in the paywall (2026-12-08), so it says what the plan does instead.
    static let perksTitle = "怪獸會員，我能幫你做這些"

    struct Perk: Identifiable, Equatable {
        let id: String
        /// SF Symbol.
        let symbol: String
        let title: String
        let line: String
    }

    /// The 外觀 row, which opens 外觀主題.
    static let skinsPerk = "skins"

    /// What a membership adds, said as what it does for someone saving in ETFs (pricing document, 開始收費前 2).
    static func perks(themes: Int) -> [Perk] {
        [Perk(id: "understand", symbol: "chart.line.uptrend.xyaxis", title: "看懂", line: "如果以前就每月定投，現在會有多少？（回測）"),
         Perk(id: "plan", symbol: "target", title: "規劃", line: "想存到目標，每月該投多少？（目標反推）"),
         Perk(id: "review", symbol: "calendar", title: "回顧", line: "每月、每年我幫你整理成績單（月報年報）"),
         // The mock's 持股重疊 is the app's 成分重疊, as in the table below and `MemberTools.short`.
         Perk(id: "alerts", symbol: "bell", title: "提醒", line: "到價了我叫你，還能看成分重疊、產業分布"),
         Perk(id: skinsPerk, symbol: "paintpalette", title: "外觀", line: "\(themes) 款外觀隨你換")]
    }

    // MARK: 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手

    /// 會員＋AI's own perks (the owner, 2026-12-18: 「AI 的功能列出來的太弱了」, then no monthly counts and one plain
    /// line each): every AI tool with its pitch, as 怪獸會員's perks. Shown wherever the page offers 會員＋AI.
    /// The one line on each plan's card that says how the two differ (owner, 2026-12-19: people could not tell them apart).
    static func planNote(ai: Bool) -> String { ai ? "怪獸會員全部，再加 7 個 AI 幫手" : "全部工具和外觀主題" }

    static let aiPerksTitle = "會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手"

    /// 集保 PDF 幫讀 is the import's AI fallback, so it has no pitch of its own.
    static let pdfPerkLine = "集保對帳單匯不進來時，我幫你讀"

    static func aiPerks() -> [Perk] {
        [Perk(id: AIKind.ask.rawValue, symbol: "bubble.left.and.bubble.right.fill", title: AITool.ask.title, line: AITool.ask.pitch),
         Perk(id: AIKind.checkup.rawValue, symbol: "stethoscope", title: AITool.checkup.title, line: AITool.checkup.pitch),
         Perk(id: AIKind.voiceEntry.rawValue, symbol: "mic.fill", title: AIDocTool.voice.title, line: AIDocTool.voice.pitch),
         Perk(id: AIKind.explainDividend.rawValue, symbol: "text.bubble.fill", title: AITool.explainDividend.title,
              line: AITool.explainDividend.pitch),
         Perk(id: AIKind.prospectus.rawValue, symbol: "doc.text.magnifyingglass", title: AIDocTool.prospectus.title,
              line: AIDocTool.prospectus.pitch),
         Perk(id: AIKind.pdfHoldings.rawValue, symbol: "tray.and.arrow.down.fill", title: "集保 PDF 幫讀", line: pdfPerkLine),
         Perk(id: AIKind.narrative.rawValue, symbol: "sparkles", title: AITool.narrative.title, line: AITool.narrative.pitch)]
    }

    // MARK: What each plan has (there is no free plan: after the 7 days the app needs one of these)

    struct CompareRow: Equatable {
        let title: String
        let pocket: Bool
        let ai: Bool
        /// The 怪獸會員 features the row stands for (`MemberLock`), so the table says what is really locked.
        let features: [MemberFeature]
        /// A smaller second line naming what the row holds, for a row whose title is a group (基本功能, 更多研究工具).
        var detail: String? = nil
    }

    /// Every 怪獸會員 feature is in exactly one row (Tests/MemberPageTests.swift checks it against `MemberFeature`).
    /// The mock's 持股重疊 is the app's 成分重疊. The first row is 基本功能, which both plans have (with no free version a
    /// row of bare 記帳・配息 read like one); 主動式追蹤, 多情境試算, 價值分析 and 成分股反查 are locked too and share
    /// one row, 更多研究工具, so the table stays as short as the approved mock's (design/redesign/4-member.png).
    static let compareRows: [CompareRow] = [
        CompareRow(title: "基本功能", pocket: true, ai: true, features: [], detail: "記帳・配息・圖鑑・對戰"),
        CompareRow(title: "回測・目標反推", pocket: true, ai: true, features: [.backtest, .goalPlanner]),
        CompareRow(title: "月報年報", pocket: true, ai: true, features: [.report]),
        CompareRow(title: "到價提醒", pocket: true, ai: true, features: [.priceAlerts]),
        CompareRow(title: "成分重疊・產業分布", pocket: true, ai: true, features: [.overlap, .industry]),
        CompareRow(title: "更多研究工具", pocket: true, ai: true,
                   features: [.activeTracking, .scenarios, .valueAnalysis, .reverseLookup],
                   detail: "主動式追蹤・多情境試算・價值分析・成分股反查"),
        CompareRow(title: "全部外觀主題", pocket: true, ai: true, features: []),
        CompareRow(title: "7 個 AI 幫手", pocket: false, ai: true, features: [],
                   detail: "問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳・PDF 幫讀"),
    ]

    /// The rows shown: without 會員＋AI on the page, nothing only it has.
    static func rows(showsAI: Bool) -> [CompareRow] {
        showsAI ? compareRows : compareRows.filter { $0.pocket }
    }

    static func columns(showsAI: Bool) -> [String] { showsAI ? ["怪獸", "＋AI"] : ["怪獸"] }

    /// Two paid plans are compared; with 怪獸會員 alone the table says what it has.
    static func compareTitle(showsAI: Bool) -> String { showsAI ? "兩種方案比一比" : "怪獸會員有什麼" }

    /// What VoiceOver reads for a row: 「AI 問怪獸・白話解讀・語音記帳：怪獸會員沒有，會員＋AI 有」, and a group's
    /// contents after its title: 「基本功能，記帳・配息・圖鑑・對戰：…」.
    static func speech(_ row: CompareRow, showsAI: Bool) -> String {
        func say(_ has: Bool) -> String { has ? "有" : "沒有" }
        var parts = ["怪獸會員\(say(row.pocket))"]
        if showsAI { parts.append("會員＋AI \(say(row.ai))") }
        let name = row.detail.map { "\(row.title)，\($0)" } ?? row.title
        return "\(name)：" + parts.joined(separator: "，")
    }

    // MARK: Colours

    /// The colour of an accent title on a card: the skin's accent where it reads as large bold text (WCAG 3:1 on the
    /// card), else its ink (sketch's highlighter yellow on white paper).
    static func accentText(_ colors: SkinColors) -> UInt32 {
        contrastRatio(colors.accent, colors.card) >= 3 ? colors.accent : colors.ink
    }
}
