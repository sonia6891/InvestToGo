import SwiftUI

// 「打開我的券商」 (使用者 2026-12-07: beside 「＋ 記一筆本月定投」 in the lobby, so the month reads open the broker → buy →
// come back → 記一筆).
//
// THE RULE, for every later change here. Why (the owner's broker research of 2026-12-07, kept here because the
// research note itself is not in the repo):
// - Only a licensed broker may take an order (證券交易法第 44 條); no Taiwan broker offers a third-party app a public
//   order API, and a broker's order service inside a partner app is the broker's own application to the exchange.
// - 金管會 FinTechSpace 監理門診 FAQ (「一、證券下單」, page updated 2026-11-10,
//   https://www.fintechspace.com.tw/zh-hant/regulatoryclinicfaq_cat/%E4%B8%80%E8%AD%89%E5%88%B8%E4%B8%8B%E5%96%AE/):
//   charging (directly or not) while suggesting which ETF to buy, or a fair price, may count as running an unlicensed
//   投顧, a crime; a paid app that both suggests funds and routes people to orders or account opening is the riskiest
//   case. Brokers may not pay unreasonable commissions or use non-broker staff to solicit, so even 「推薦開戶拿獎金」
//   needs a broker's compliance sign-off.
// So this button ONLY opens the person's own broker app (its App Store page, where iOS shows 「打開」 when it is
// installed). It never places an order, never passes a fund, an amount or anything else to the broker, takes no money
// and no referral fee from any broker, never ranks or highlights a broker (the list is in a fixed alphabetical order,
// `BrokerApps.all`), and never sits next to any 「推薦」 wording. Deep links into an order screen, partner offers and
// 「推薦開戶」 are all out until the owner has first asked, free of charge, FinTechSpace's 監理門診 or 證期局 (the
// research's step 5: 「做任何下單或導流功能之前，先免費問」).

/// A broker's own trading app, as the picker lists it.
struct BrokerApp: Identifiable, Equatable {
    /// Stable and plain ASCII: what is remembered (`BrokerApps.chosenKey`) and the picker row's identifier.
    let key: String
    /// The broker, as people call it.
    let name: String
    /// The app's name on the App Store, so the person recognises the one they use.
    let app: String
    /// The App Store id (digits only), checked by hand against apps.apple.com/tw on 2026-12-07.
    let appStoreID: String
    /// `name` in Hanyu Pinyin, lower case without spaces: the list's order (`BrokerApps.all`).
    let pinyin: String

    var id: String { key }

    /// The app's page in the Taiwan App Store. iOS shows 「打開」 there when the app is installed and 「取得」 when it is not,
    /// so one extra tap opens it. Nothing else travels: no fund, no amount, no query at all.
    var url: URL? { URL(string: "https://apps.apple.com/tw/app/id\(appStoreID)") }
}

/// The brokers 「打開我的券商」 can open, and the one this phone remembers. No custom URL scheme is tried for any of them:
/// none could be verified from a broker's own published documentation on 2026-12-07, and a guessed scheme that opens the
/// wrong thing (or nothing) is worse than one extra tap on the App Store page. Adding one later means verifying it,
/// trying it with `UIApplication.canOpenURL` and listing it under LSApplicationQueriesSchemes in project.yml.
enum BrokerApps {
    /// The remembered broker's `key` (a synced setting, `SyncSettings.all`); absent until one is picked.
    static let chosenKey = "brokerApp.chosen"

    /// Every broker in Hanyu Pinyin order of its name (第一金 di… first, 中國信託 zhong… last), none first on purpose
    /// and none highlighted: this list must never read as a recommendation (see THE RULE above).
    static let all: [BrokerApp] = entries.sorted { $0.pinyin < $1.pinyin }

    /// Each id verified on 2026-12-07: the page https://apps.apple.com/tw/app/id<ID> is titled 《<app>》App - App Store,
    /// and Apple's lookup names the broker as the seller. Left out: 元富證券 merged into 台新證券 on 2026-04-06 (its 好富投
    /// app is listed under 台新證券, beside 台新's own Woojii, which the merged broker runs in parallel); 富邦 e01 is PC
    /// software, not an iPhone app, so 富邦證券 opens its current app, 富邦 AI PRO.
    private static let entries: [BrokerApp] = [
        BrokerApp(key: "pocket", name: "口袋證券", app: "口袋台股", appStoreID: "1606477393", pinyin: "koudai"),
        BrokerApp(key: "yuanta", name: "元大證券", app: "投資先生", appStoreID: "1382114621", pinyin: "yuanda"),
        BrokerApp(key: "fubon", name: "富邦證券", app: "富邦 AI PRO", appStoreID: "6751573234", pinyin: "fubang"),
        BrokerApp(key: "cathay", name: "國泰證券", app: "國泰證券", appStoreID: "1228503534", pinyin: "guotai"),
        BrokerApp(key: "sinopac", name: "永豐金證券", app: "大戶投", appStoreID: "1551600164", pinyin: "yongfengjin"),
        BrokerApp(key: "kgi", name: "凱基證券", app: "凱基隨身e策略", appStoreID: "1473914290", pinyin: "kaiji"),
        BrokerApp(key: "capital", name: "群益證券", app: "群益贏家Pro", appStoreID: "6740768117", pinyin: "qunyi"),
        BrokerApp(key: "taishin-haofutou", name: "台新證券（原元富）", app: "好富投", appStoreID: "6467850526", pinyin: "taixinyuanyuanfu"),
        BrokerApp(key: "taishin-woojii", name: "台新證券", app: "台新Woojii", appStoreID: "6445851114", pinyin: "taixin"),
        BrokerApp(key: "esun", name: "玉山證券", app: "玉山證券", appStoreID: "6447715787", pinyin: "yushan"),
        BrokerApp(key: "ctbc", name: "中國信託證券", app: "中信亮點", appStoreID: "1411101548", pinyin: "zhongguoxintuo"),
        BrokerApp(key: "mega", name: "兆豐證券", app: "兆豐行動VIP", appStoreID: "368177361", pinyin: "zhaofeng"),
        BrokerApp(key: "president", name: "統一證券", app: "統一e指發", appStoreID: "340815996", pinyin: "tongyi"),
        BrokerApp(key: "first", name: "第一金證券", app: "移動贏家", appStoreID: "372954566", pinyin: "diyijin"),
        BrokerApp(key: "huanan", name: "華南永昌證券", app: "華南永昌綜合證券", appStoreID: "403185365", pinyin: "huanan"),
    ]

    /// The broker with this key, if it is still listed (a key from a newer build, or a broker taken off, is none).
    static func broker(_ key: String) -> BrokerApp? { all.first { $0.key == key } }

    /// What a tap on 「打開我的券商」 does.
    enum Tap: Equatable {
        /// Ask 「你用哪一家券商？」 first.
        case pick
        /// Open this page.
        case open(URL)
    }

    /// The remembered broker's page, or the picker when none is remembered.
    static func tap(chosen: String) -> Tap {
        if let url = broker(chosen)?.url { return .open(url) }
        return .pick
    }

    /// The remembered broker, if any.
    static func chosen(in defaults: UserDefaults = .standard) -> BrokerApp? {
        broker(defaults.string(forKey: chosenKey) ?? "")
    }

    /// Remembers `broker`.
    static func remember(_ broker: BrokerApp, in defaults: UserDefaults = .standard) {
        defaults.set(broker.key, forKey: chosenKey)
    }

    /// A row of 「你用哪一家券商？」 was tapped: a broker is remembered; nil (「其他（不記住）」) only closes the picker and
    /// leaves whichever broker was remembered as it was (the brief: 其他 「simply closes」).
    static func picked(_ broker: BrokerApp?, in defaults: UserDefaults = .standard) {
        if let broker { remember(broker, in: defaults) }
    }

    /// `--ui-testing --reset` starts as a fresh install: no broker remembered.
    static func reset(_ arguments: [String], defaults: UserDefaults = .standard) {
        guard arguments.contains("--ui-testing"), arguments.contains("--reset") else { return }
        defaults.removeObject(forKey: chosenKey)
    }

    // The picker's words, kept here so a test can hold them to THE RULE (no 「推薦」 anywhere near the button).
    static let buttonTitle = "打開我的券商"
    static let pickerTitle = "你用哪一家券商？"
    static let pickerNote = "選了以後，按「打開我的券商」就會直接打開它；沒裝的話會先到 App Store。存股獸只幫你打開券商的 App，不會幫你下單，也不會把任何資料交給券商。"
    static let otherTitle = "其他（不記住）"
    static let changeTitle = "換一家券商"
    static let settingsTitle = "我的券商 App"
    static let settingsNote = "大廳的「打開我的券商」只會打開你自己的券商 App，下單在券商的 App 裡完成，回來再記一筆。"

    /// Every word the feature shows, for the test.
    static var shownWords: [String] {
        [buttonTitle, pickerTitle, pickerNote, otherTitle, changeTitle, settingsTitle, settingsNote] + all.flatMap { [$0.name, $0.app] }
    }
}

/// 「打開我的券商」 under the big 記一筆 button: smaller, in the skin's secondary button, so it never competes with 記一筆.
/// A tap opens the remembered broker's app, or asks which one first (`picking`); a long press offers 「換一家券商」.
/// See THE RULE at the top of this file before changing what it does.
struct OpenBrokerButton: View {
    @Environment(\.skin) private var skin
    @Environment(\.openURL) private var openURL
    @AppStorage(BrokerApps.chosenKey) private var chosen = ""
    /// The lobby shows 「你用哪一家券商？」 while this is true (and treats it like its other sheets).
    @Binding var picking: Bool

    init(picking: Binding<Bool>) { _picking = picking }

    var body: some View {
        let hint: String = BrokerApps.broker(chosen).map { "打開\($0.name)的 App，下單後回來記一筆" } ?? "先選你用的券商"
        Button { tap() } label: {
            HStack(spacing: 6) {
                Image(systemName: "arrow.up.forward.app").accessibilityHidden(true)
                Text(BrokerApps.buttonTitle).lineLimit(1)
            }
        }
        .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of(BrokerApps.buttonTitle)))
        .contextMenu {
            Button { picking = true } label: { Label(BrokerApps.changeTitle, systemImage: "arrow.left.arrow.right") }
        }
        .accessibilityLabel(BrokerApps.buttonTitle)
        .accessibilityHint(hint)
        .accessibilityAction(named: BrokerApps.changeTitle) { picking = true }
        .accessibilityIdentifier("lobby-open-broker")
    }

    private func tap() {
        ConfirmFeedback.confirm(skin)
        switch BrokerApps.tap(chosen: chosen) {
        case .pick: picking = true
        case .open(let url): openURL(url)
        }
    }
}

/// 「你用哪一家券商？」: every broker in the fixed alphabetical order (`BrokerApps.all`), none set apart, and 「其他（不記住）」.
/// `onPick` gets the broker tapped, or nil for 其他; a broker is remembered here (其他 changes nothing,
/// `BrokerApps.picked`), and the caller decides whether to open it (the lobby does, 設定 does not).
struct BrokerPickerSheet: View {
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss
    @AppStorage(BrokerApps.chosenKey) private var chosen = ""
    let onPick: (BrokerApp?) -> Void

    init(onPick: @escaping (BrokerApp?) -> Void) { self.onPick = onPick }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(BrokerApps.pickerNote).skinFont(.body(13)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                    SkinSection {
                        ForEach(Array(BrokerApps.all.enumerated()), id: \.element.key) { index, broker in
                            if index > 0 { SkinDivider(seed: SkinSeed.of(broker.key)) }
                            row(broker)
                        }
                        SkinDivider(seed: SkinSeed.of("other"))
                        Button { pick(nil) } label: {
                            Text(BrokerApps.otherTitle).skinFont(.body(15)).skinForeground(\.ink)
                                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("只關掉，不記住也不更改券商")
                        .accessibilityIdentifier("broker-pick-other")
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 16)
            }
            .background(skin.color(\.page).ignoresSafeArea())
            .navigationTitle(BrokerApps.pickerTitle).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("取消") { dismiss() }.tint(skin.color(\.accent)).accessibilityIdentifier("broker-pick-cancel")
                }
            }
        }
        .accessibilityIdentifier("broker-picker")
    }

    /// One broker: its name, and its app's name under it; a ✓ on the one remembered now.
    private func row(_ broker: BrokerApp) -> some View {
        let current = broker.key == chosen
        return Button { pick(broker) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(broker.name).skinFont(.body(15)).skinForeground(\.ink)
                    Text(broker.app).skinFont(.body(12)).skinForeground(\.sub)
                }
                Spacer(minLength: 8)
                if current {
                    Image(systemName: "checkmark").font(.body.weight(.semibold)).skinForeground(\.ink).accessibilityHidden(true)
                }
            }
            .padding(.vertical, 6)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(broker.name)，\(broker.app)")
        .accessibilityValue(current ? "目前的券商" : "")
        .accessibilityAddTraits(current ? .isSelected : [])
        .accessibilityIdentifier("broker-pick-\(broker.key)")
    }

    private func pick(_ broker: BrokerApp?) {
        // Every `@AppStorage(BrokerApps.chosenKey)` (the lobby's button, 設定's row, the ✓ here) follows UserDefaults.
        BrokerApps.picked(broker)
        dismiss()
        onPick(broker)
    }
}
