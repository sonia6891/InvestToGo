import Foundation
import StoreKit

/// 年底限定｜新訂戶首月半價 (使用者 2026-12-13): a small card in the lobby, and a line in 通知中心, from now to the end of
/// 2026-12-31 in Taiwan, about the monthly plans' App Store introductory offer (`MemberPage.introCopy`). Shown only to
/// someone who could really take it: no plan held, the App Store has the offer and says this Apple ID can take it.
/// The prices are always the App Store's own (`Product.displayPrice`, `Product.SubscriptionOffer.displayPrice`); only
/// the UI tests' `--demo-xmas` path uses the store pictures' (`MemberPage.demoQuotes`, `MemberPage.demoIntros`). A tap
/// opens 會員; the card's ✕ hides it on this phone for the rest of the campaign (`dismissedKey`).
struct HolidayIntroNotice: Equatable {
    /// 「年底限定｜新訂戶首月半價」.
    let title: String
    /// 「怪獸會員第一個月 NT$75，之後每月 NT$150」.
    let line: String

    /// This campaign. A dismissal stores it, so it never hides a later one.
    static let campaign = "xmas-2026"
    /// Where the lobby remembers the ✕ (`UserDefaults`, through `@AppStorage`): the campaign it was tapped on.
    static let dismissedKey = "holidayIntroDismissed"
    /// Its line in 通知中心 (`AppNotice.all`); not an 「app-」 id, so it counts as unread for everyone who sees it.
    static let noticeID = "promo-xmas-2026-intro"
    static let noticeDay = "2026-12-13"
    /// The plan the card speaks of.
    static let plan = "怪獸會員"
    static let product = MembershipProducts.pocketMonthly

    /// The first moment after the campaign: 2027-01-01 00:00 in Taiwan, i.e. the end of 2026-12-31 there.
    static let end: Date = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Taipei") ?? TimeZone(secondsFromGMT: 8 * 3600)!
        return calendar.date(from: DateComponents(year: 2027, month: 1, day: 1, hour: 0, minute: 0, second: 0))!
    }()

    /// The campaign is running at `now`.
    static func inWindow(_ now: Date) -> Bool { now < end }

    /// The ✕ was tapped during this campaign.
    static func dismissed(_ stored: String) -> Bool { stored == campaign }

    /// The card's words, or nil: outside the campaign, dismissed, for someone who holds a plan, or whenever the 會員
    /// page itself would not show the offer (`words`).
    static func of(now: Date, dismissed stored: String, member: Bool, regular: MemberPage.Quote?,
                   offer: MemberPage.IntroOffer?, eligible: Bool) -> HolidayIntroNotice? {
        guard inWindow(now), !dismissed(stored), !member else { return nil }
        return words(regular: regular, offer: offer, eligible: eligible)
    }

    /// The words alone, under the very conditions the 會員 page shows the offer on its plan card (`MemberPage.introCopy`:
    /// eligible, one month or more paid as you go, a monthly plan). The title takes the page's own hint
    /// (`MemberPage.introBadge`): 「首月半價」 only when the App Store's first month is exactly half the regular one.
    static func words(regular: MemberPage.Quote?, offer: MemberPage.IntroOffer?, eligible: Bool) -> HolidayIntroNotice? {
        guard let regular, let offer,
              MemberPage.introCopy(plan: plan, regular: regular, offer: offer, eligible: eligible) != nil,
              let badge = MemberPage.introBadge(regular: regular, offer: offer, eligible: eligible) else { return nil }
        let span = offer.periodCount == 1 ? "第一個月" : "前 \(offer.periodCount) 個月每月"
        let hint = badge.hasPrefix("新訂戶") ? badge : "新訂戶\(badge)"
        return HolidayIntroNotice(title: "年底限定｜\(hint)",
                                  line: "\(plan)\(span) \(offer.display)，之後每月 \(regular.display)")
    }

    /// `--ui-testing --demo-store --demo-intro --demo-xmas`: the card shows with the store pictures' offer whatever
    /// the date (`MembershipStore.demoIntro` needs the first three).
    static func demo(from args: [String]) -> Bool { DemoArguments.has("--demo-xmas", in: args) }
    /// Any other UI-test launch never shows it, whatever StoreKit says: the lobby the tests check stays as it was.
    static func uiTesting(_ args: [String]) -> Bool { args.contains("--ui-testing") }

    /// `--ui-testing --reset`: a ✕ tapped in an earlier UI test is forgotten, so every launch starts with the card.
    static func reset(_ args: [String], defaults: UserDefaults = .standard) {
        guard args.contains("--ui-testing"), args.contains("--reset") else { return }
        defaults.removeObject(forKey: dismissedKey)
    }
}

@MainActor extension HolidayIntroNotice {
    /// What the card says on this phone now, or nil: the App Store's product, offer and answer
    /// (`MembershipStore.canTakeIntro`), or under `--demo-xmas` the store pictures'.
    static func current(_ membership: MembershipStore, now: Date, dismissed stored: String,
                        arguments: [String] = ProcessInfo.processInfo.arguments) -> HolidayIntroNotice? {
        if uiTesting(arguments) {
            guard demo(from: arguments), membership.demoIntro, !dismissed(stored) else { return nil }
            return words(regular: MemberPage.demoQuotes[product], offer: MemberPage.demoIntros[product], eligible: true)
        }
        guard let item = membership.products[product] else { return nil }
        let regular = MemberPage.Quote(display: item.displayPrice, price: item.price,
                                       currency: item.priceFormatStyle.currencyCode, period: MemberView.period(item))
        return of(now: now, dismissed: stored, member: membership.isMember, regular: regular,
                  offer: MemberView.introOffer(item.subscription?.introductoryOffer), eligible: membership.canTakeIntro(product))
    }
}
