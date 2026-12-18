import SwiftUI
import StoreKit

/// The App Store product ids of the paid plans. Neither design document names them yet (2026-11-11 文件第 7 節 lists
/// the plans and D10 leaves the yearly price open), so they live here, in one place, until App Store Connect has them.
enum MembershipProducts {
    static let pocketMonthly = "tw.sonia.etftogo.member.pocket.monthly"
    /// 會員＋AI (spec 2026-11-11 §7, decided 2026-12-06): everything 怪獸會員 has, plus the AI tools (`AITool`). Its
    /// subscriber is a member too (`all`), and the Edge Function `etftogo-ai` checks this product's signed transaction.
    static let aiMonthly = "tw.sonia.etftogo.member.ai.monthly"
    /// 年繳 (使用者 2026-12-07, docs/2026-12-07-membership-pricing.md): 怪獸會員 NT$1,290 and 會員＋AI NT$2,990 a year in
    /// Taiwan, in the same subscription group as the monthly plans (Scripts/asc_app.py `yearly` adds them).
    static let pocketYearly = "tw.sonia.etftogo.member.pocket.yearly"
    static let aiYearly = "tw.sonia.etftogo.member.ai.yearly"
    /// 怪獸會員's two periods, and 會員＋AI's (both open the AI tools; `etftogo-ai` takes either).
    static let pocket = [pocketMonthly, pocketYearly]
    static let ai = [aiMonthly, aiYearly]
    /// The plans billed once a year.
    static let yearly = [pocketYearly, aiYearly]
    /// Every plan that makes a member.
    static let all = [pocketMonthly, aiMonthly, pocketYearly, aiYearly]
    /// The plans this build offers for sale; only their prices are asked of the App Store. A plan whose product the App
    /// Store does not return is simply not offered (`MembershipStore.aiOnSale`, `MembershipStore.yearlyOnSale`).
    static let sold = [pocketMonthly, aiMonthly, pocketYearly, aiYearly]
}

/// What a plan's price slot says.
enum PlanPrice {
    /// The price the App Store screenshots show for 怪獸會員 where StoreKit has no product to ask (the CI simulator): the
    /// one set for Taiwan in App Store Connect (使用者 2026-12-07: NT$150 a month, was 120). Only `--demo-store` ever
    /// shows it.
    static let demoStore = "NT$150 / 月"
    /// 會員＋AI's price in the same pictures (`--demo-ai-plan`): the one set for Taiwan in App Store Connect
    /// (PRODUCTION_CHECKLIST.md §I step 5).
    static let demoStoreAI = "NT$390 / 月"
    /// The two yearly plans in the same pictures (使用者 2026-12-07: NT$1,290 and NT$2,990 a year).
    static let demoStoreYearly = "NT$1,290 / 年"
    static let demoStoreAIYearly = "NT$2,990 / 年"
    /// `product` is the App Store's own price and period, nil until it has answered. Without one a real launch shows
    /// 「…」 while asking and 「—」 after; `--demo-store` shows the screenshots' price (`demoPrice`, the plan's own)
    /// instead.
    static func text(product: String?, loading: Bool, demoStore: Bool, demoPrice: String = Self.demoStore) -> String {
        if let product { return product }
        if demoStore { return demoPrice }
        return loading ? "…" : "—"
    }
}

/// Prices from the App Store and whether this Apple ID has a membership. Prices are never written into the app: until
/// the App Store answers, a plan shows 「—」 and 「再試一次」.
@MainActor final class MembershipStore: ObservableObject {
    static let shared = MembershipStore()
    @Published private(set) var products: [String: Product] = [:]
    @Published private(set) var loading = false
    /// The App Store did not answer, or answered without the plans.
    @Published private(set) var failed = false
    /// A purchase is in progress (the App Store's sheet, or its answer): the rating sheet waits (`ReviewPrompt`).
    @Published private(set) var purchasing = false
    /// The paid plans this Apple ID holds, current and not refunded (StoreKit's own record of its purchases).
    @Published private(set) var owned: Set<String> = []
    /// 「先用基本版」 was chosen on this phone (owner, 2026-12-19): the plan page no longer takes the lobby's place; the
    /// member tools and themes still wait for a plan.
    static let basicKey = "member.basic"
    @Published private(set) var basicChosen = UserDefaults.standard.bool(forKey: MembershipStore.basicKey)

    func chooseBasic() {
        UserDefaults.standard.set(true, forKey: Self.basicKey)
        basicChosen = true
    }
    var isMember: Bool { !owned.isEmpty }
    /// The plans the held subscriptions renew into (the App Store's renewal info, `autoRenewPreference`): a plan
    /// bought here that starts at the next renewal (月繳 ↔ 年繳, 會員＋AI → 怪獸會員) is in it before it is in `owned`.
    @Published private(set) var renewsTo: Set<String> = []
    /// `--ui-testing --demo-member` (or `--demo-store`, which implies it): every member feature open without a purchase
    /// (UI tests, screenshots).
    var demoMember = MembershipStore.demoMember(from: ProcessInfo.processInfo.arguments)
    /// Whether this person may use a member feature. Reads `owned` and `open`, so views observing the store redraw on
    /// a change. The one gate: 前 7 天全開 opens every member feature through it, exactly as a membership does.
    func has(_ feature: MemberFeature) -> Bool { isMember || demoMember || openNow || developer }
    nonisolated static func demoMember(from args: [String]) -> Bool { DemoArguments.has("--demo-member", in: args) }
    /// 開發者帳號 (`DeveloperAccess`): the signed-in account is on the server's developer list and its switch is on.
    /// Every member tool, skin and AI tool open and never the paywall, as for a 會員＋AI member, so the developer can
    /// test everything (owner 2026-12-09). The AI server checks the same list itself (etftogo-ai `developerSubscription`).
    @Published var developer = false {
        // Switched off (or signed out): a member skin worn till now is judged like anyone else's.
        didSet { if oldValue && !developer && answered { checkWornSkin() } }
    }
    /// Neither a 7 days' note nor its banner: a member, the demo member or a developer.
    var seesAsMember: Bool { isMember || demoMember || developer }

    // MARK: 會員＋AI

    /// This Apple ID holds 會員＋AI.
    var isAIMember: Bool { !owned.isDisjoint(with: MembershipProducts.ai) }
    /// `--ui-testing --demo-ai`: the AI tools open, answering with `AIClient.demo`'s samples. Not implied by
    /// `--demo-store` (screenshots of the AI tools are taken on purpose, never by accident).
    var demoAI = MembershipStore.demoAI(from: ProcessInfo.processInfo.arguments)
    nonisolated static func demoAI(from args: [String]) -> Bool { DemoArguments.has("--demo-ai", in: args) }
    /// Whether the AI tools open. 前 7 天全開 does not open them: each answer is a paid model call, and the
    /// server asks for the 會員＋AI subscription itself (or finds the account on the developer list).
    var hasAI: Bool { isAIMember || demoAI || developer }
    /// 前 7 天的 AI 試用 (owner, 2026-12-19: 10 answers in all during the 7 days, counted by the server,
    /// Backend/supabase/20261219_etftogo_ai_trial.sql): the AI screens open and the server says when the 10 are spent.
    var aiTrial: Bool { openNow && !hasAI }
    /// The App Store has one of 會員＋AI's products (and so its price) for this storefront.
    var aiOnSale: Bool { MembershipProducts.ai.contains { products[$0] != nil } }
    /// The App Store has at least one yearly plan for this storefront: the 會員 page then offers 月繳／年繳.
    var yearlyOnSale: Bool { MembershipProducts.yearly.contains { products[$0] != nil } }
    /// `--ui-testing --demo-store --demo-ai-plan`: the 會員＋AI plan card shows at its screenshot price although
    /// StoreKit has no product in the CI simulator: the picture App Review asks for on the subscription
    /// (Scripts/asc_app.py `subscription`). Never on a real launch.
    var demoAIPlan = MembershipStore.demoAIPlan(from: ProcessInfo.processInfo.arguments)
    nonisolated static func demoAIPlan(from args: [String]) -> Bool {
        DemoArguments.has("--demo-ai-plan", in: args) && DemoArguments.has("--demo-store", in: args)
    }

    // MARK: 新訂戶第一個月 (`MemberPage.introCopy`)

    /// The products whose introductory offer this Apple ID can still take, as the App Store says
    /// (`Product.SubscriptionInfo.isEligibleForIntroOffer`), among those that have one. Empty until it has answered,
    /// so the page shows the regular price until it is sure; asked again after every change of membership.
    @Published private(set) var introEligible: Set<String> = []
    /// `--ui-testing --demo-store --demo-intro`: the monthly plan cards show the screenshot offers
    /// (`MemberPage.demoIntros`) although StoreKit has no product in the CI simulator. Never on a real launch.
    var demoIntro = MembershipStore.demoIntro(from: ProcessInfo.processInfo.arguments)
    nonisolated static func demoIntro(from args: [String]) -> Bool {
        DemoArguments.has("--demo-intro", in: args) && DemoArguments.has("--demo-store", in: args)
    }
    /// This person may be shown `id`'s introductory offer: the App Store says they can take it, and they hold no plan
    /// (someone who already subscribes is never a new subscriber).
    func canTakeIntro(_ id: String) -> Bool { !isMember && introEligible.contains(id) }
    /// Counts `readIntroEligibility` runs, so one overtaken by a newer run drops its answer.
    private var introReads = 0

    /// Asks the App Store, product by product, whether this Apple ID can take each introductory offer there is.
    private func readIntroEligibility() async {
        let current = products
        guard !current.isEmpty else { return }
        introReads += 1
        let read = introReads
        var eligible: Set<String> = []
        for (id, product) in current {
            guard let info = product.subscription, info.introductoryOffer != nil else { continue }
            if await info.isEligibleForIntroOffer { eligible.insert(id) }
        }
        guard read == introReads else { return }
        introEligible = eligible
    }

    /// The 會員＋AI plan card is on the 會員 page: on sale, or already held (to show 「目前方案」).
    var showsAIPlan: Bool { aiOnSale || isAIMember || demoAIPlan }
    /// The ways into the AI tools (工具箱, 會員, a fund's 配息 page, 怪獸月報) are shown: they lead to a tool or to a plan
    /// that can be bought, never to a dead end.
    var showsAITools: Bool { aiOnSale || hasAI }

    @Published var message: String?
    private var updates: Task<Void, Never>?
    /// One App Store request at a time: a second caller waits for the first instead of clearing the spinner early.
    private var loadTask: Task<Void, Never>?
    /// The player's level, for the level skins a non-member may still wear; set at launch.
    var level: () -> Int = { 1 }
    /// The ids of the achievements unlocked, for the skins an achievement opens (收成); set at launch.
    var achievements: () -> Set<String> = { [] }
    /// Where the 「會員已到期」 notice goes (the root toast); set at launch.
    var onLapse: (String) -> Void = { _ in }
    /// The skin store whose worn skin is checked; the app's own outside tests.
    var skins: SkinStore?
    /// Off in UI tests, which wear member skins with `--skin` and no purchase, and in the unit-test host (the tests
    /// switch it on for their own store).
    var checksWornSkin = !ProcessInfo.processInfo.arguments.contains("--ui-testing")
        && ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil
    static let lapseNotice = "會員到期了，我先把外觀換回黑金囉"

    // MARK: 前 7 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md)

    /// The 7 days on this phone (`MemberOpenDays.forLaunch`); tests set their own.
    var memberOpen: MemberOpenDays { didSet { refreshOpen() } }
    /// Where the 7 days stand, refreshed at launch, on each return to the front, when a day turns and when they end.
    @Published private(set) var open: MemberOpenInfo = .off
    /// The 7 days are running right now (checked against the clock too, so a gate read between two refreshes is never
    /// open past their end).
    var openNow: Bool { open.active && (open.end.map { memberOpen.date < $0 } ?? false) }
    /// 全部外觀主題 are a member's, and so the 7 days'.
    var wearsMemberSkins: Bool { isMember || openNow || developer }
    private var openTurn: Task<Void, Never>?

    /// UI tests: StoreKit's answer is not waited for before the paywall (the simulator may never give one), as the
    /// lobby's banner and the 會員 page's do not wait for it either. Tests set it.
    var paywallSkipsAnswer = ProcessInfo.processInfo.arguments.contains("--ui-testing")

    /// The whole app is behind the paywall (`PaywallView`, in place of the lobby): this phone's 7 days have a start and
    /// are over, judged by the same clock as `openNow` so it turns on the moment that turns off, even between two
    /// refreshes, the clock is not behind the start, and this is neither a member (a lapsed or refunded one is locked
    /// too) nor the demo member, once StoreKit has answered (a member never sees it flash; UI tests do not wait).
    /// Never with the days off (no start: the Keychain not readable yet or refusing the start, UI tests without
    /// `--member-open`, the unit-test host): the member tools stay closed and the rest works. Reads `open`, `owned`
    /// and `answered`, so views observing the store redraw on a change.
    var paywalled: Bool {
        guard !basicChosen, !isMember, !demoMember, !developer, answered || paywallSkipsAnswer, let end = open.end, !open.clockBehind else { return false }
        return open.ended || memberOpen.date >= end
    }

    init(memberOpen: MemberOpenDays = .forLaunch()) {
        self.memberOpen = memberOpen
        open = memberOpen.info()
        scheduleOpenTurn()
    }

    /// Reads the 7 days again: the lobby's 「還剩 N 天」 follows the day, and at their end the app goes behind the
    /// paywall; a 外觀主題 worn during them then goes back to 黑金, with a notice of its own.
    func refreshOpen() {
        let was = open.active
        open = memberOpen.info()
        if isMember { memberOpen.quietForMember() }
        scheduleOpenTurn()
        if was && !open.active && answered { checkWornSkin() }
    }

    /// A member tool opened during the 7 days by someone who is not a member: kept on the device.
    func noteUse(_ feature: MemberFeature) {
        guard openNow, !seesAsMember else { return }
        memberOpen.noteUse(feature)
    }

    /// Wakes at the next moment the 7 days change: the next day's start, or their end.
    private func scheduleOpenTurn() {
        openTurn?.cancel()
        guard open.active, let start = open.start else { openTurn = nil; return }
        let next = start.addingTimeInterval(Double(open.day) * MemberOpenInfo.dayLength)
        let wait = max(1, next.timeIntervalSince(memberOpen.date))
        openTurn = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            guard !Task.isCancelled else { return }
            self?.refreshOpen()
        }
    }

    /// A 7 days' note (day 1's or the last day's) would really come up on this launch once the lobby is free, so it
    /// holds back the rating prompt (`LaunchPrompt`). Neither needs the App Store's price.
    var memberOpenNoteWaiting: Bool { memberOpen.due(member: seesAsMember) != nil }

    /// Reads the prices and the membership, and follows purchases made elsewhere (renewals, Ask to Buy, refunds).
    func start() async {
        if updates == nil {
            updates = Task { [weak self] in
                for await result in Transaction.updates {
                    if case .verified(let transaction) = result { await transaction.finish() }
                    await self?.refreshMembership()
                }
            }
        }
        await refreshMembership()
        if products.isEmpty { await loadProducts() }
    }

    func loadProducts() async {
        if let loadTask { await loadTask.value; return }
        let task = Task { await self.fetchProducts() }
        loadTask = task
        await task.value
        loadTask = nil
        // The renewals and the offers' eligibility are asked through a product, so only once there is one.
        await readRenewals()
        await readIntroEligibility()
    }

    private func fetchProducts() async {
        loading = true; failed = false
        defer { loading = false }
        do {
            let found = try await Product.products(for: MembershipProducts.sold)
            products = Dictionary(found.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            // Only 怪獸會員 missing is a failure worth 「再試一次」: without 會員＋AI's products its card is just left off,
            // and without the yearly ones the page offers 月繳 alone.
            failed = !MembershipProducts.pocket.contains { products[$0] != nil }
        } catch {
            failed = true
        }
    }

    /// What the held subscriptions renew into, from the group's status (any of its products gives the whole group's),
    /// and the 年繳續訂提醒 that follows from it (`YearlyRenewalReminder`: a plan in good standing that renews into a
    /// yearly one, at the end of its current period). Left as it was when the App Store cannot be asked.
    private func readRenewals() async {
        guard let info = products.values.first(where: { $0.subscription != nil })?.subscription else { return }
        renewalReads += 1
        let read = renewalReads
        // A newer read started while this one waited for the App Store: its answer is the one that counts.
        guard let statuses = try? await info.status, read == renewalReads else { return }
        var next: Set<String> = []
        var renewals: [YearlyRenewalReminder.Renewal] = []
        for status in statuses {
            guard case .verified(let renewal) = status.renewalInfo, renewal.willAutoRenew,
                  let id = renewal.autoRenewPreference, MembershipProducts.all.contains(id) else { continue }
            next.insert(id)
            if status.state == .subscribed, case .verified(let transaction) = status.transaction,
               transaction.revocationDate == nil, let end = transaction.expirationDate {
                renewals.append(YearlyRenewalReminder.Renewal(product: id, date: end))
            }
        }
        renewsTo = next
        await YearlyRenewalReminder.sync(YearlyRenewalReminder.pick(renewals)) { [weak self] in self?.renewalReads == read }
    }

    /// Counts `readRenewals` runs, so one overtaken by a newer run drops its answer.
    private var renewalReads = 0

    func refreshMembership() async {
        var held: Set<String> = []
        for await result in Transaction.currentEntitlements {
            if case .verified(let transaction) = result, MembershipProducts.all.contains(transaction.productID), transaction.revocationDate == nil {
                held.insert(transaction.productID)
            }
        }
        apply(held)
        await readRenewals()
        // A purchase, a refund or a lapse can change who is a new subscriber.
        await readIntroEligibility()
    }

    /// StoreKit's answer about this Apple ID. Only now, never before the first answer (members would flash to black-gold
    /// at every launch), is the worn skin checked: one the player may no longer wear goes back to black-gold, with a
    /// notice (final review I1).
    func apply(_ held: Set<String>) {
        owned = held
        answered = true
        if isMember { memberOpen.quietForMember() }
        checkWornSkin()
    }

    /// StoreKit has answered at least once since launch. Until then a member looks like anyone else, so nothing about
    /// the 7 days is said yet, and the paywall waits.
    @Published private(set) var answered = false
    /// The records cannot be read yet (a launch in the background on a locked phone); set at launch. `level` then
    /// reads 1 whatever the player has reached, so the worn skin is not judged until `recordsRead`.
    var recordsLocked: () -> Bool = { false }

    /// The records have been read after a launch on a locked phone: the worn skin is judged now, on the real level,
    /// if StoreKit has answered (when it has not, its answer does it).
    func recordsRead() {
        if answered { checkWornSkin() }
    }

    private func checkWornSkin() {
        guard checksWornSkin, !recordsLocked() else { return }
        let wardrobe = skins ?? SkinStore.shared, worn = wardrobe.skin
        guard wardrobe.takeOffLocked(level: level(), member: wearsMemberSkins, achievements: achievements()) else { return }
        // The 7 days' own notice only for the take-off their end caused: a skin a membership would keep on, taken off
        // after the end, the first time, for someone never a member (`takeSkinBackAtEnd`). Any other: the lapse's.
        let atEnd = !isMember && Skins.isUnlocked(worn, level: level(), member: true, achievements: []) && memberOpen.takeSkinBackAtEnd()
        onLapse(atEnd ? MemberOpenCopy.skinNotice : Self.lapseNotice)
    }

    /// The App Store's own purchase sheet. Decided for v1 (ENTITLEMENT-SERVER): membership is what StoreKit's verified
    /// transactions on this device say (`refreshMembership`), with no server confirmation; a server check (2026-11-11
    /// 文件 5.5) would only be added if the cloud ever had member-only data to guard. The anonymous install id goes with it as the `appAccountToken` (2026-11-22 產品工作站 design): Apple echoes it back
    /// in its subscription notifications, so 退訂紀錄 can show which version a cancellation came from. It is only a random
    /// number kept on this phone, so it goes also with 「傳送匿名使用統計」 off.
    ///
    /// `buy` is SwiftUI's `\.purchase` action from the screen that asks, which Apple recommends over
    /// `Product.purchase(options:)` in SwiftUI apps: it presents the App Store sheet from that screen's own window
    /// (App Review 2026-12-16 tested on an iPad, where this iPhone app runs in a compatibility window).
    func purchase(_ id: String, using buy: PurchaseAction? = nil) async {
        guard let product = products[id] else { return }
        purchasing = true
        // The App Store sheet makes the scene inactive with the app behind it: no App 上鎖 cover flashing there.
        AppLock.shared.beginSystemPrompt()
        defer {
            purchasing = false
            AppLock.shared.endSystemPrompt()
        }
        do {
            let options = UsageInstall.purchaseOptions()
            let result: Product.PurchaseResult
            if let buy {
                result = try await buy(product, options: options)
            } else {
                result = try await product.purchase(options: options)
            }
            switch result {
            case .success(.verified(let transaction)):
                await transaction.finish()
                // Meta's Subscribe: a purchase made here has succeeded (`MetaEvents`). Renewals,
                // restores and entitlement syncs never pass through this case, so they never send it.
                MetaEvents.subscribe(price: product.price, currency: product.priceFormatStyle.currencyCode, productID: product.id)
                await refreshMembership()
                // A change that starts at the next renewal leaves the old plan held: say it went through.
                if let notice = MemberPage.changeNotice(bought: id, owned: owned) { message = notice }
            case .success(.unverified):
                message = "這筆購買我還沒確認到，等一下按「恢復購買」再試一次。"
            case .pending: message = "購買還在等確認，好了我就自動幫你打開。"
            case .userCancelled: break
            @unknown default: break
            }
        } catch {
            message = "這次沒買成，等一下再試一次。"
        }
    }

    func restore() async {
        // An earlier purchase's message would otherwise hide this restore's answer.
        message = nil
        do {
            AppLock.shared.beginSystemPrompt()
            defer { AppLock.shared.endSystemPrompt() }
            try await AppStore.sync()
        } catch StoreKitError.userCancelled {
            return  // The person closed the App Store sign-in themselves: nothing to report.
        } catch {
            message = "恢復購買沒成功，等一下再試一次。"
        }
        await refreshMembership()
        if !isMember && message == nil { message = "這個 Apple ID 沒有找到會員方案喔。" }
    }
}

/// 會員 (spec 5.10, redesigned 使用者 2026-12-07: design/redesign/4-member.png, priced by
/// docs/2026-12-07-membership-pricing.md): the mascot and 怪獸會員, 前 7 天全開 while it runs, 怪獸會員幫你做什麼,
/// 月繳／年繳, the plan cards, the table of what each plan has, and the main button with the renewal line, restore,
/// terms and privacy. 外觀主題 opens from 怪獸會員幫你做什麼's 外觀 row, since membership is what unlocks the skins; members
/// find their tools further down. The pieces' words and sums are in `MemberPage`.
///
/// `lockedOut` (`PaywallView`, after the 7 days, docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md):
/// the same page with the paywall's card on top, no 7 days' banner, no tool lists and no way into 外觀主題, and a
/// section 「帳號與資料」 with the account (登出, 刪除帳號, 管理訂閱: guideline 5.1.1(v)) and the backup.
struct MemberView: View {
    @ObservedObject private var membership = MembershipStore.shared
    @ObservedObject private var skins = SkinStore.shared
    @Environment(\.skin) private var skin
    @Environment(\.purchase) private var buy
    @State private var plan: Plan
    /// 月繳 or 年繳 (年繳 first; `--demo-monthly` opens on 月繳).
    @State private var period: MemberPage.Period
    /// The person chose a plan or a period themselves: the plan the Apple ID holds no longer moves the selection.
    @State private var picked = false
    /// The App Store's 管理訂閱 sheet is up (MANAGE-SUB).
    @State private var managing = false
    private static let demoStore = DemoArguments.has("--demo-store", in: ProcessInfo.processInfo.arguments)
    /// UI tests: StoreKit's answer is not waited for before the 7 days' banner (the simulator may never give one).
    private static let uiTesting = ProcessInfo.processInfo.arguments.contains("--ui-testing")
    /// The width of each of the table's plan columns.
    private static let columnWidth: CGFloat = 46
    /// Apple's standard licence agreement, the terms auto-renewing plans are sold under until the app has its own.
    static let terms = URL(string: "https://www.apple.com/legal/internet-services/itunes/dev/stdeula/")!
    /// The privacy policy, linked beside 條款 (guideline 3.1.2 asks for both on a subscription screen).
    static let privacy = URL(string: "https://investtogo.pocketjoystudio.com/privacy/")!

    /// The paywall (`PaywallView`): the app is locked until a plan is bought.
    private let lockedOut: Bool

    /// `initialPlan` .ai when opened from an AI tool's 「看看會員＋AI」 (`AppRoute.memberAI`); `lockedOut` for the
    /// paywall (`PaywallView`).
    init(initialPlan: Plan = .pocket, lockedOut: Bool = false) {
        _plan = State(initialValue: initialPlan)
        _period = State(initialValue: MemberPage.initialPeriod(ProcessInfo.processInfo.arguments))
        self.lockedOut = lockedOut
    }

    /// The paid plans (there is no free plan: after the 7 days the app needs one of them).
    enum Plan: String, CaseIterable, Identifiable {
        case pocket, ai
        var id: String { rawValue }
        var title: String {
            switch self {
            case .pocket: return "怪獸會員"
            case .ai: return "會員＋AI"
            }
        }
        /// Only what this build delivers (ruling R33): 怪獸會員 only what membership really gates: the tools listed on
        /// this page (`MemberTools`) and the skins (`Skins.isUnlocked`). Read out as a plan card's hint.
        var detail: String {
            switch self {
            case .pocket: return MemberTools.planLine
            case .ai: return AITool.planLine
            }
        }
        /// Not for sale yet: no price, no buy button. 會員＋AI is sold since its tools are in the app (`Upcoming.aiPlan`).
        var comingSoon: Bool { self == .ai && !Upcoming.aiPlan }
        /// The plans there are. 會員＋AI only when `aiOffered` (the App Store has its product, or the Apple ID holds
        /// it), so a storefront without it shows 怪獸會員 alone with no 「—」 price and no dead button. With
        /// `Upcoming.visible` everything written is listed.
        static func shown(upcoming: Bool = Upcoming.visible, aiOffered: Bool = false) -> [Plan] {
            if upcoming { return allCases }
            return allCases.filter { !$0.comingSoon && ($0 != .ai || aiOffered) }
        }
        /// The monthly product (the plan as first sold).
        var product: String? { product(.monthly) }
        /// The plan's product for 月繳 or 年繳.
        func product(_ period: MemberPage.Period) -> String? {
            switch (self, period) {
            case (.pocket, .monthly): return MembershipProducts.pocketMonthly
            case (.pocket, .yearly): return MembershipProducts.pocketYearly
            case (.ai, .monthly): return MembershipProducts.aiMonthly
            case (.ai, .yearly): return MembershipProducts.aiYearly
            }
        }
        /// Both periods' products.
        var products: [String] {
            switch self {
            case .pocket: return MembershipProducts.pocket
            case .ai: return MembershipProducts.ai
            }
        }
    }

    var body: some View {
        page
            .toolbar(.hidden, for: .navigationBar)
            .task { await membership.start() }
            .manageSubscriptionsSheet(isPresented: $managing)
            .onChange(of: managing) { _, open in
                // A cancellation or a change of plan made in the sheet shows here as soon as it closes.
                if !open { Task { await membership.refreshMembership() } }
            }
            // A member opens on the plan they hold, so 「目前方案」 is what they see first.
            .onChange(of: membership.owned, initial: true) { _, held in selectHeld(held) }
            .alert("怪獸會員", isPresented: Binding(get: { membership.message != nil }, set: { if !$0 { membership.message = nil } })) {
                Button("知道了", role: .cancel) { membership.message = nil }
            } message: { Text(membership.message ?? "") }
    }

    private var page: some View {
        ScrollViewReader { proxy in
            content
                .onAppear {
                    // The store pictures: 月繳／年繳 and the plan cards at the top, clear of the main button's block.
                    // After a moment, as a scroll view that has not laid out yet does not move (SkinCarousel).
                    guard Self.plansFirst else { return }
                    let target = Self.plansAnchor
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { proxy.scrollTo(target, anchor: .top) }
                }
        }
        // Scrolled that far, the section above the plans shows through the status bar; in the store pictures the
        // page's own colour covers it (a zero-height inset whose background reaches up into the safe area).
        .safeAreaInset(edge: .top, spacing: 0) {
            if Self.plansFirst { Color.clear.frame(height: 0).background(Palette.page) }
        }
    }

    /// `MemberPage.showsPlansFirst`: the store pictures open with the plans at the top.
    private static let plansFirst = MemberPage.showsPlansFirst(ProcessInfo.processInfo.arguments)
    /// The scroll target of 月繳／年繳 and the plan cards.
    private static let plansAnchor = "member-plans"

    private var content: some View {
        Page {
            header
            if lockedOut {
                paywallCard
                basicEntry
            } else {
                openBanner
            }
            perks
            if membership.showsAIPlan { aiPerks }
            VStack(alignment: .leading, spacing: 12) {
                if showsPeriods { periodSwitch }
                planCards
                if MemberPage.showsRetry(failed: membership.failed, loading: membership.loading, demoStore: Self.demoStore) {
                    Button { Task { await membership.loadProducts() } } label: { Text("再試一次") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: 3))
                        .frame(maxWidth: .infinity)
                        .accessibilityIdentifier("member-retry")
                }
            }
            .id(Self.plansAnchor)
            compareTable
            if lockedOut {
                accountSection
            } else {
                if membership.seesAsMember || membership.openNow { toolList }
                if membership.showsAITools { aiToolList }
            }
        }
        // The main button, its price and renewal line and the links stay on screen above the bottom bar (spec 5.10).
        .safeAreaInset(edge: .bottom, spacing: 0) { footer }
    }

    // MARK: Header and the 7 days

    private var header: some View {
        HStack(alignment: .center, spacing: 14) {
            // The mascot breathes and hops on the skin's own clock, and stands still with Reduce Motion.
            MascotMotion().frame(width: 90, height: 90)
            VStack(alignment: .leading, spacing: 6) {
                Text("怪獸會員").skinFont(.title(30)).skinForeground(\.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(MemberPage.subtitle).skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                if membership.isMember {
                    SkinTag(Self.tag(member: true, open: nil, ai: membership.isAIMember))
                }
            }
            Spacer(minLength: 0)
        }
    }

    /// 前 7 天全開 while it runs for someone who is not a member. The app's own days, not an App Store trial.
    @ViewBuilder private var openBanner: some View {
        if let line = MemberPage.openBanner(membership.open, open: membership.openNow, member: membership.isMember,
                                            demoMember: membership.demoMember || membership.developer, answered: membership.answered || Self.uiTesting) {
            SkinCard {
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "gift.fill").font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(accentText)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(line).skinFont(.title(14)).skinForeground(\.ink)
                            .fixedSize(horizontal: false, vertical: true)
                        if let end = membership.open.end {
                            Text(MemberPage.openEnds(MemberOpenCopy.endText(end))).skinFont(.body(11)).skinForeground(\.sub)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    Spacer(minLength: 0)
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("member-open-days")
        }
    }

    /// The line under 怪獸會員 for a member (the 7 days have their own banner): a member's, the 7 days' while they run
    /// (前 7 天全開), else the plan's own.
    static func tag(member: Bool, open: MemberOpenInfo?, ai: Bool = false) -> String {
        if member && ai { return "你是會員＋AI！外觀主題隨你換" }
        if member { return "你是怪獸會員！外觀主題隨你換" }
        if let end = open?.end { return "全開中・\(MemberOpenCopy.endText(end)) 結束" }
        return "看懂・規劃・回顧"
    }

    /// 「先用基本版」 under the paywall's card (owner, 2026-12-19): the records, the holdings, the dividends and the
    /// reminders stay free; the member tools and themes wait for a plan.
    private var basicEntry: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button { membership.chooseBasic() } label: { Text(MemberOpenCopy.basic) }
                .buttonStyle(SkinButtonStyle(primary: false))
                .accessibilityIdentifier("member-basic")
            Text(MemberOpenCopy.basicNote).skinFont(.body(11)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The paywall's card (`lockedOut`): the 7 days are over, a plan brings the app back, nothing is lost.
    private var paywallCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 6) {
                Text(membership.memberOpen.wasMember ? MemberOpenCopy.paywallLapsedTitle : MemberOpenCopy.paywallTitle).skinFont(.title(18)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                Text(MemberOpenCopy.paywallLead(ai: membership.showsAIPlan)).skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("member-paywall-card")
    }

    /// 帳號與資料 on the paywall (`lockedOut`): the account (登出, 刪除帳號 and 管理訂閱 must stay within reach, guideline
    /// 5.1.1(v)) and the backup, so nothing is held hostage.
    private var accountSection: some View {
        SkinSection(MemberPage.dataTitle) {
            NavigationLink(value: AppRoute.account) {
                SkinLinkLabel(icon: "person.crop.circle.fill", title: MemberPage.accountRow, subtitle: MemberPage.accountLine)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("member-paywall-account")
            SkinDivider(seed: 51)
            NavigationLink(value: AppRoute.backup) {
                SkinLinkLabel(icon: "square.and.arrow.up", title: MemberPage.backupRow, subtitle: MemberPage.backupLine)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("member-paywall-backup")
        }
    }

    // MARK: 怪獸會員幫你做什麼

    /// The skin's accent for a title on a card, or its ink where the accent would not read (`MemberPage.accentText`).
    private var accentText: Color { Color(rgb: MemberPage.accentText(skin.colors)) }

    private var perks: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: MemberPage.perksTitle)
            ForEach(MemberPage.perks(themes: ThemeCount.count)) { perk in
                // On the paywall 外觀 is only said: 外觀主題 would be a way past it.
                if perk.id == MemberPage.skinsPerk && !lockedOut {
                    skinsPerk(perk)
                } else {
                    perkRow(perk, trailing: nil)
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("member-perk-\(perk.id)")
                }
            }
        }
    }

    private func perkRow(_ perk: MemberPage.Perk, trailing: String?) -> some View {
        SkinCard {
            HStack(spacing: 12) {
                Image(systemName: perk.symbol).font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(accentText)
                    .frame(width: 26)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(perk.title).skinFont(.title(15)).foregroundStyle(accentText)
                    Text(perk.line).skinFont(.body(12)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 4)
                if let trailing {
                    Text(trailing).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
                    Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
                }
            }
            .frame(minHeight: 36)
        }
    }

    /// 會員＋AI：怪獸會員全部，再加這 7 個 AI 幫手: every AI tool in one plain line, on the same cards as 怪獸會員's perks.
    private var aiPerks: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: MemberPage.aiPerksTitle)
            ForEach(MemberPage.aiPerks()) { perk in
                perkRow(perk, trailing: nil)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("member-ai-perk-\(perk.id)")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("member-ai-perks")
    }

    /// 外觀: the way to 外觀主題, with the skin worn now.
    private func skinsPerk(_ perk: MemberPage.Perk) -> some View {
        NavigationLink(value: AppRoute.skins) {
            perkRow(perk, trailing: "目前：\(skins.skin.name)").contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityHint("打開外觀主題")
        .accessibilityIdentifier("member-skins")
    }

    // MARK: 月繳／年繳 and the plans

    /// The App Store sells a yearly plan here, or this Apple ID holds one (or the store pictures).
    private var showsPeriods: Bool {
        MemberPage.showsPeriods(yearlyOnSale: membership.yearlyOnSale || !membership.owned.isDisjoint(with: MembershipProducts.yearly),
                                demoStore: Self.demoStore)
    }
    private var shownPeriod: MemberPage.Period { showsPeriods ? period : .monthly }

    private var periodSwitch: some View {
        SkinSegmented(MemberPage.Period.allCases, selection: periodChoice, look: .filled,
                      title: { MemberPage.periodTitle($0, save: savePercent, introBadge: monthlyIntroBadge) },
                      identifier: { "member-period-\($0.rawValue)" })
    }

    private var periodChoice: Binding<MemberPage.Period> {
        Binding(get: { period }, set: { period = $0; picked = true })
    }

    /// 「省 X%」 for the chosen plan, from its two App Store prices; nil unless both are known.
    private var savePercent: Int? {
        guard let monthly = chosen.product(.monthly).flatMap({ quote($0) }),
              let yearly = chosen.product(.yearly).flatMap({ quote($0) }) else { return nil }
        return MemberPage.savePercent(monthly: monthly.price, yearly: yearly.price)
    }

    /// 「首月半價」 on the 月繳 segment: the chosen plan's monthly product has an introductory offer this person can take
    /// (`MemberPage.introBadge`), nil otherwise and while that plan is held.
    private var monthlyIntroBadge: String? {
        guard let id = chosen.product(.monthly), !chosen.products.contains(where: { membership.owned.contains($0) }),
              let inputs = introInputs(id) else { return nil }
        return MemberPage.introBadge(regular: inputs.regular, offer: inputs.offer, eligible: inputs.eligible)
    }

    /// The App Store's price for a product (the screenshots' under `--demo-store`), nil until it has answered.
    private func quote(_ id: String) -> MemberPage.Quote? {
        if let product = membership.products[id] {
            let style = product.priceFormatStyle
            return MemberPage.Quote(display: product.displayPrice, price: product.price, currency: style.currencyCode,
                                    period: Self.period(product), format: { $0.formatted(style) })
        }
        return Self.demoStore ? MemberPage.demoQuotes[id] : nil
    }

    /// What the page says about `id`'s introductory offer, nil unless this person can take one (`MemberPage.introCopy`):
    /// the App Store's own offer and answer, or under `--demo-store --demo-intro` the screenshots'.
    private func intro(_ id: String?, plan: String) -> MemberPage.IntroCopy? {
        guard let id, let inputs = introInputs(id) else { return nil }
        return MemberPage.introCopy(plan: plan, regular: inputs.regular, offer: inputs.offer, eligible: inputs.eligible)
    }

    /// A product's regular price, its introductory offer and whether this person can take it: the App Store's own, or
    /// under `--demo-store --demo-intro` the screenshots'. nil when there is nothing to judge.
    private func introInputs(_ id: String) -> (regular: MemberPage.Quote, offer: MemberPage.IntroOffer?, eligible: Bool)? {
        guard let regular = quote(id) else { return nil }
        if let product = membership.products[id] {
            return (regular, Self.introOffer(product.subscription?.introductoryOffer), membership.canTakeIntro(id))
        }
        guard Self.demoStore, membership.demoIntro else { return nil }
        return (regular, MemberPage.demoIntros[id], true)
    }

    /// StoreKit's offer in the page's terms: its price text, how it is paid, its period in months and how many.
    static func introOffer(_ offer: Product.SubscriptionOffer?) -> MemberPage.IntroOffer? {
        guard let offer else { return nil }
        let mode: MemberPage.IntroOffer.Mode
        if offer.paymentMode == .payAsYouGo {
            mode = .payAsYouGo
        } else if offer.paymentMode == .payUpFront {
            mode = .payUpFront
        } else if offer.paymentMode == .freeTrial {
            mode = .freeTrial
        } else {
            mode = .other
        }
        let months: Int?
        switch offer.period.unit {
        case .month: months = offer.period.value
        case .year: months = offer.period.value * 12
        default: months = nil
        }
        return MemberPage.IntroOffer(display: offer.displayPrice, mode: mode, months: months, periodCount: offer.periodCount,
                                     price: offer.price)
    }

    /// The product a plan's card and the main button sell now.
    private func offer(_ item: Plan) -> String? {
        guard let monthly = item.product(.monthly), let yearly = item.product(.yearly) else { return nil }
        let available = membership.products[yearly] != nil || membership.owned.contains(yearly) || Self.demoStore
        return MemberPage.offer(monthly: monthly, yearly: yearly, period: shownPeriod, yearlyAvailable: available)
    }

    private var planCards: some View {
        let items = Plan.shown(aiOffered: membership.showsAIPlan)
        return HStack(alignment: .top, spacing: 10) {
            ForEach(items) { item in planCard(item, paired: items.count > 1) }
        }
        // Both cards as tall as the taller one.
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private func planCard(_ item: Plan, paired: Bool) -> some View {
        if item.comingSoon { comingSoonCard(item) } else { sellableCard(item, paired: paired) }
    }

    /// A plan not for sale yet (`Plan.comingSoon`): a plain card with 「即將推出」, never selectable and never sold. Only
    /// drawn with `Upcoming.visible`.
    private func comingSoonCard(_ item: Plan) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(item.title).skinFont(.title(15)).skinForeground(\.sub)
            SkinTag("即將推出")
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(PlanBackground(selected: false).opacity(0.6))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("member-plan-\(item.rawValue)")
    }

    private func sellableCard(_ item: Plan, paired: Bool) -> some View {
        let selected = chosen == item
        let id = offer(item)
        let held = item.products.contains { membership.owned.contains($0) }
        let offerCopy = held ? nil : intro(id, plan: item.title)
        // 選中的反白: the chosen card is filled with the main colour, its text in whichever of page or ink reads on it.
        let text = selected ? skin.onFill(skin.colors.accent) : skin.color(\.ink)
        let detail = selected ? skin.onFill(skin.colors.accent) : skin.color(\.sub)
        return Button { plan = item; picked = true; Haptics.tick() } label: {
            VStack(alignment: .leading, spacing: 6) {
                if held { SkinTag("目前方案") } else if item == .pocket && paired { SkinTag("推薦") }
                Text(item.title).skinFont(.title(15)).foregroundStyle(text)
                if let offerCopy {
                    introPrice(offerCopy).foregroundStyle(text)
                } else {
                    price(id).foregroundStyle(text)
                }
                if let line = perMonthLine(id) {
                    Text(line).skinFont(.body(11)).foregroundStyle(detail).fixedSize(horizontal: false, vertical: true)
                }
                if paired {
                    Text(MemberPage.planNote(ai: item == .ai)).skinFont(.body(11)).foregroundStyle(detail)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(PlanBackground(selected: selected))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityHint(item.detail)
        .accessibilityIdentifier("member-plan-\(item.rawValue)")
    }

    /// The App Store's price and period; 「…」 while asking and 「—」 after, read out as what they mean.
    @ViewBuilder private func price(_ id: String?) -> some View {
        if let id, let quote = quote(id) {
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(quote.display).skinFont(.big(24)).lineLimit(1).minimumScaleFactor(0.6)
                Text("/ \(quote.period)").skinFont(.body(12)).lineLimit(1)
            }
            .accessibilityElement(children: .combine)
        } else {
            Text(PlanPrice.text(product: nil, loading: membership.loading, demoStore: false))
                .skinFont(.big(24))
                .accessibilityLabel(membership.loading ? "價格讀取中" : "價格暫時讀不到")
        }
    }

    /// An introductory offer on its plan card: 「新訂戶第一個月」, the amount billed now as the largest figure, and right
    /// under it, in the card's own text colour and not the faded one, the full renewal price (App Store: the amount
    /// billed is the most prominent price, and the renewal price is shown clearly and prominently).
    private func introPrice(_ copy: MemberPage.IntroCopy) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(copy.lead).skinFont(.title(12)).fixedSize(horizontal: false, vertical: true)
            Text(copy.price).skinFont(.big(24)).lineLimit(1).minimumScaleFactor(0.6)
            Text(copy.renewal).skinFont(.body(13)).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }

    /// 「一年，約每月 108 元」 under a yearly price.
    private func perMonthLine(_ id: String?) -> String? {
        guard let id, MembershipProducts.yearly.contains(id), let quote = quote(id) else { return nil }
        return MemberPage.perMonth(quote)
    }

    // MARK: What each plan has

    private var compareTable: some View {
        let showsAI = membership.showsAIPlan
        let rows = MemberPage.rows(showsAI: showsAI)
        return VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: MemberPage.compareTitle(showsAI: showsAI))
            SkinCard {
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        Spacer(minLength: 0)
                        ForEach(MemberPage.columns(showsAI: showsAI), id: \.self) { name in
                            Text(name).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
                                .frame(width: Self.columnWidth)
                        }
                    }
                    .padding(.bottom, 4)
                    .accessibilityHidden(true)
                    ForEach(Array(rows.enumerated()), id: \.offset) { index, row in
                        if index > 0 { SkinDivider(seed: UInt64(index + 40)) }
                        compareRow(row, showsAI: showsAI, index: index)
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("member-compare")
    }

    private func compareRow(_ row: MemberPage.CompareRow, showsAI: Bool, index: Int) -> some View {
        HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title).skinFont(.body(13)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                if let detail = row.detail {
                    Text(detail).skinFont(.body(11)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            CompareMark(on: row.pocket).frame(width: Self.columnWidth)
            if showsAI { CompareMark(on: row.ai).frame(width: Self.columnWidth) }
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(MemberPage.speech(row, showsAI: showsAI))
        .accessibilityIdentifier("member-compare-\(index)")
    }

    // MARK: The main button

    private var footer: some View {
        VStack(spacing: 2) {
            Button { if let id = offer(chosen) { Task { await membership.purchase(id, using: buy) } } } label: { Text(buyTitle) }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 7, stretch: true))
                .disabled(buyDisabled)
                .accessibilityIdentifier("member-buy")
            Text(finePrint).skinFont(.body(11)).skinForeground(\.sub)
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity)
                .padding(.top, 6)
                .accessibilityIdentifier("member-renews")
            if membership.isMember {
                SkinButton("管理訂閱", primary: false) { managing = true }
                    .accessibilityIdentifier("member-manage")
            }
            HStack(spacing: 6) {
                Button { Task { await membership.restore() } } label: { Text("恢復購買").frame(minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityIdentifier("member-restore")
                Text("·").accessibilityHidden(true)
                Link(destination: Self.terms) { Text("條款").frame(minWidth: 44, minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityIdentifier("member-terms")
                Text("·").accessibilityHidden(true)
                Link(destination: Self.privacy) { Text("隱私權").frame(minWidth: 44, minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityIdentifier("member-privacy")
                Text("·").accessibilityHidden(true)
                Text("隨時可取消")
            }
            .skinFont(.mono(12)).skinForeground(\.sub)
        }
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .frame(maxWidth: .infinity)
        .background(skin.color(\.page))
    }

    /// The plan the buttons act on: the selected one, or 怪獸會員 while 會員＋AI is selected but not on the page.
    private var chosen: Plan {
        if plan == .ai && !membership.showsAIPlan { return .pocket }
        return plan
    }
    /// The Apple ID already holds the very product the button would buy.
    private var ownsOffer: Bool { offer(chosen).map { membership.owned.contains($0) } ?? false }
    /// The product the button would buy is already bought and starts at the next renewal (`MembershipStore.renewsTo`).
    /// Only while a plan is held: in billing retry `renewsTo` still names the lapsed product, which must stay buyable.
    private var offerPending: Bool { membership.isMember && !ownsOffer && (offer(chosen).map { membership.renewsTo.contains($0) } ?? false) }
    /// The chosen product's introductory offer, when this person can take it and the button would buy it.
    private var chosenIntro: MemberPage.IntroCopy? {
        guard !ownsOffer, !offerPending else { return nil }
        return intro(offer(chosen), plan: chosen.title)
    }
    private var buyTitle: String {
        let yearly = offer(chosen).map { MembershipProducts.yearly.contains($0) } ?? false
        return MemberPage.buyTitle(plan: chosen.title, yearly: yearly, owned: ownsOffer, pending: offerPending, intro: chosenIntro)
    }
    private var buyDisabled: Bool {
        guard let id = offer(chosen) else { return true }
        // The store pictures show the button as a buyer sees it; tapping it there does nothing (no product to buy).
        return ownsOffer || offerPending || (membership.products[id] == nil && !Self.demoStore)
    }
    private var finePrint: String {
        MemberPage.finePrint(plan: chosen.title, price: offer(chosen).flatMap { quote($0) }?.slot, intro: chosenIntro)
    }

    /// Opens on the plan and period this Apple ID holds, until the person picks one themselves. Coming from an AI tool
    /// (`initialPlan` .ai), a 怪獸會員 subscriber stays on 會員＋AI.
    private func selectHeld(_ held: Set<String>) {
        guard !picked, let id = MemberPage.heldProduct(held) else { return }
        let tier: Plan = MembershipProducts.ai.contains(id) ? .ai : .pocket
        if plan != .ai || tier == .ai { plan = tier }
        if plan == tier { period = MembershipProducts.yearly.contains(id) ? .yearly : .monthly }
    }

    // MARK: Tools

    /// 會員＋AI 工具: each tool with its pitch; one with a screen opens it (to its lock card for a non-subscriber), and
    /// 白話解讀 says where it lives. 說明書重點 and 語音記帳 (`AIDocTool`) follow, as on the plan line.
    private var aiToolList: some View {
        SkinSection("會員＋AI 工具", subtitle: membership.hasAI ? "點一下就打開" : "訂閱會員＋AI 就能用") {
            ForEach(Array(AITool.allCases.enumerated()), id: \.element) { index, tool in
                if index > 0 { SkinDivider(seed: UInt64(index + 20)) }
                aiToolRow(tool)
            }
            ForEach(Array(AIDocTool.allCases.enumerated()), id: \.element) { index, tool in
                SkinDivider(seed: UInt64(index + 30))
                aiDocToolRow(tool)
            }
        }
        .accessibilityIdentifier("member-ai-tools")
    }

    /// One of 說明書重點 and 語音記帳: always a screen to open (its gate shows the plan to a non-subscriber).
    private func aiDocToolRow(_ tool: AIDocTool) -> some View {
        NavigationLink(value: tool.route) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(tool.title).skinFont(.title(15)).skinForeground(\.ink)
                    Text(tool.pitch).skinFont(.body(11)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
            }
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("member-ai-tool-\(tool.rawValue)")
    }

    @ViewBuilder private func aiToolRow(_ tool: AITool) -> some View {
        let label = HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(tool.title).skinFont(.title(15)).skinForeground(\.ink)
                Text(tool.route() == nil ? "\(tool.pitch)；在 ETF 的「配息」頁按「白話解讀」" : tool.pitch)
                    .skinFont(.body(11)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 8)
            if tool.route() != nil { Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true) }
        }
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(Rectangle())
        if let route = tool.route() {
            NavigationLink(value: route) { label }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isButton)
                .accessibilityIdentifier("member-ai-tool-\(tool.rawValue)")
        } else {
            label
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("member-ai-tool-\(tool.rawValue)")
        }
    }

    /// 怪獸會員工具 (MEMBER-PAGE-TOOLS): during the 7 days and for members, every tool with its pitch, each opening it.
    private var toolList: some View {
        SkinSection("怪獸會員工具", subtitle: "點一下就打開") {
            ForEach(Array(MemberTools.listed.enumerated()), id: \.element) { index, feature in
                if index > 0 { SkinDivider(seed: UInt64(index)) }
                toolRow(feature)
            }
        }
        .accessibilityIdentifier("member-tools")
    }

    @ViewBuilder private func toolRow(_ feature: MemberFeature) -> some View {
        if let route = MemberTools.route(feature) {
            NavigationLink(value: route) {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(feature.title).skinFont(.title(15)).skinForeground(\.ink)
                        Text(feature.pitch).skinFont(.body(11)).skinForeground(\.sub)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 8)
                    Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
                }
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("member-tool-\(feature.rawValue)")
        }
    }

    // MARK: Plan details

    static let detailSeparator = "・"

    /// A plan's detail cut after a 「・」 into `count` lines (two or three) whose longest is as short as can be; the
    /// detail whole when it has too few parts to cut.
    static func detailLines(_ detail: String, count: Int) -> [String] {
        let terms = detail.components(separatedBy: detailSeparator)
        guard (2...3).contains(count), terms.count >= count else { return [detail] }
        func line(_ range: Range<Int>) -> String {
            terms[range].joined(separator: detailSeparator) + (range.upperBound < terms.count ? detailSeparator : "")
        }
        var best = [detail], width = Int.max
        for first in 1..<terms.count {
            let seconds = count == 2 ? [terms.count] : Array((first + 1)..<terms.count)
            for second in seconds {
                let lines = count == 2 ? [line(0..<first), line(first..<second)] : [line(0..<first), line(first..<second), line(second..<terms.count)]
                let longest = lines.map(\.count).max() ?? 0
                if longest < width { best = lines; width = longest }
            }
        }
        return best
    }

    /// 「月」, 「年」, 「3 個月」…: the billing period as the App Store states it, never assumed.
    static func period(_ product: Product) -> String {
        guard let period = product.subscription?.subscriptionPeriod else { return "次" }
        let unit: String
        switch period.unit {
        case .day: unit = "天"
        case .week: unit = "週"
        case .month: unit = period.value == 1 ? "月" : "個月"
        case .year: unit = "年"
        @unknown default: unit = "期"
        }
        return period.value == 1 ? unit : "\(period.value) \(unit)"
    }
}

/// The 怪獸會員 tools that have a screen in this build, in `MemberFeature` order, and where each opens. The 會員 page
/// lists them and 怪獸會員's plan line is made from them, so the two cannot drift apart (MEMBER-PAGE-TOOLS).
enum MemberTools {
    /// The screen a feature opens; nil would keep it off the list and off the plan line. 價值分析 lives on each fund's
    /// 詳情, so its route is a page to choose the fund; 成分股反查 and 產業分布 open their own screens (the same ones
    /// 找 ETF's 反查股票 and 持股透視's 產業分布 tab show).
    static func route(_ feature: MemberFeature) -> AppRoute? {
        switch feature {
        case .overlap: return .exposure
        case .activeTracking: return .activeTracking
        case .scenarios: return .combo
        case .goalPlanner: return .goalPlanner
        case .report: return .report
        case .backtest: return .backtest
        case .priceAlerts: return .priceAlerts
        case .valueAnalysis: return .valueAnalysis
        case .reverseLookup: return .stockLookup
        case .industry: return .industry
        }
    }

    /// The feature's name on the plan line, shorter than its title.
    static func short(_ feature: MemberFeature) -> String {
        switch feature {
        case .overlap: return "成分重疊"
        case .activeTracking: return "主動式追蹤"
        case .scenarios: return "多情境試算"
        case .goalPlanner: return "目標反推"
        case .report: return "月報年報"
        case .backtest: return "回測"
        case .priceAlerts: return "到價提醒"
        case .valueAnalysis: return "價值分析"
        case .reverseLookup: return "成分股反查"
        case .industry: return "產業分布"
        }
    }

    static var listed: [MemberFeature] { MemberFeature.allCases.filter { route($0) != nil } }

    /// The same 「・」 as `MemberView.detailSeparator`, where the card cuts the line (kept here too: the view's statics
    /// belong to the main actor).
    static let separator = "・"

    /// 怪獸會員's line: the listed tools, then the skins.
    static var planLine: String {
        (listed.map(short) + ["全部外觀主題"]).joined(separator: separator)
    }
}

/// A plan card: the skin's card; the chosen one filled with the main colour (反白).
private struct PlanBackground: View {
    @Environment(\.skin) private var skin
    let selected: Bool
    var body: some View {
        let fill = selected ? skin.color(\.accent) : skin.color(\.card)
        switch skin.style.button {
        case .hex:
            RoundedRectangle(cornerRadius: 22).fill(fill)
        case .pixelBlock:
            Rectangle().fill(fill).hardShadow(skin.extra(2, or: \.line))
        case .paperStitch:
            RoundedRectangle(cornerRadius: 14).fill(fill).paperShadow()
                .overlay(StitchSeam(color: selected ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 14, inset: 5, lineWidth: 1.5))
        case .sketchBox:
            SketchBoxShape(seed: 11, overshoot: false).fill(fill)
                .overlay(SketchBoxShape(seed: 11).stroke(selected ? skin.color(\.ink) : skin.color(\.line), style: StrokeStyle(lineWidth: selected ? 2.5 : 1.5, lineCap: .round)))
        }
    }
}

/// A mark in the table of what each plan has: a tick in an accent circle (an accent block in pixel, a hand-drawn ring
/// in sketch) where the plan has it, a short dash where it does not. The row's label reads it out, so the mark itself
/// is hidden.
private struct CompareMark: View {
    @Environment(\.skin) private var skin
    let on: Bool

    var body: some View {
        Group { if on { tick } else { dash } }
            .frame(width: 20, height: 20)
            .accessibilityHidden(true)
    }

    @ViewBuilder private var tick: some View {
        let stroke = StrokeStyle(lineWidth: 2.2, lineCap: .round, lineJoin: .round)
        let mark = skin.onFill(skin.colors.accent)
        switch skin.style.button {
        case .hex, .paperStitch:
            ZStack {
                Circle().fill(skin.color(\.accent))
                TickShape().stroke(mark, style: stroke).padding(2)
            }
        case .pixelBlock:
            ZStack {
                Rectangle().fill(skin.color(\.accent))
                TickShape().stroke(mark, style: stroke).padding(2)
            }
        case .sketchBox:
            ZStack {
                SketchCircleShape(seed: 5).fill(skin.color(\.accent))
                SketchCircleShape(seed: 5).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.6, lineCap: .round))
                SketchTickShape().stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2.2, lineCap: .round)).padding(3)
            }
        }
    }

    @ViewBuilder private var dash: some View {
        switch skin.style.button {
        case .pixelBlock:
            Rectangle().fill(skin.color(\.dim)).frame(width: 10, height: 3)
        case .sketchBox:
            SketchLineShape(seed: 9).stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 2, lineCap: .round)).frame(width: 12, height: 4)
        case .hex, .paperStitch:
            Capsule().fill(skin.color(\.dim)).frame(width: 10, height: 2.5)
        }
    }
}
