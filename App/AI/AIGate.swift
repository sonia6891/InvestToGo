import SwiftUI

/// The 會員＋AI tools this build has, in the order the 會員 page and 工具箱 list them. The plan card's line is made
/// from them, so the page never promises a tool that is not here.
enum AITool: String, CaseIterable, Identifiable {
    case ask, checkup, explainDividend, narrative
    var id: String { rawValue }

    var title: String {
        switch self {
        case .ask: return "問怪獸"
        case .checkup: return "組合體檢"
        case .explainDividend: return "配息公告白話解讀"
        case .narrative: return "怪獸戰報"
        }
    }

    var pitch: String {
        switch self {
        case .ask: return "持股、配息有什麼不懂，直接問我"
        case .checkup: return "幫你看買得會不會太集中、有沒有重複"
        case .explainDividend: return "配息公告講成你聽得懂的話"
        case .narrative: return "每個月幫你寫一篇存股小故事"
        }
    }

    /// The name on the plan line, shorter than the title.
    var short: String {
        switch self {
        case .ask: return "問怪獸"
        case .checkup: return "組合體檢"
        case .explainDividend: return "配息白話解讀"
        case .narrative: return "怪獸戰報"
        }
    }

    /// Where the tool opens. 白話解讀 has no screen of its own: it opens from a fund's 配息 page.
    func route(now: Date = Date()) -> AppRoute? {
        switch self {
        case .ask: return .askPocket
        case .checkup: return .checkup
        case .explainDividend: return nil
        case .narrative: return .pocketNarrative(YearMonth(now).previous())
        }
    }

    /// 會員＋AI's line on its plan card: everything 怪獸會員 has, then the AI tools, 說明書重點 and 語音記帳 included
    /// (`AIDocTool`), so the plan names every tool it opens.
    static var planLine: String {
        // Typed up front so the chained `+` has one overload to pick.
        let names: [String] = ["怪獸會員全部功能"] + allCases.map(\.short) + AIDocTool.allCases.map(\.short)
        return names.joined(separator: MemberTools.separator)
    }
}

/// Words every AI screen shares.
enum AICopy {
    /// Under every answer. Shown by the app, never left to the model to write.
    static let disclaimer = "我說的僅供參考，不是投資建議喔"
    /// What happens to what is sent (the same as the privacy policy's AI section).
    static let privacy = "問完我就忘光光，也不會拿去訓練 AI。"
    /// For a tool that needs a sign-in first.
    static let signIn = "先登入帳號我才能幫你喔（設定 › 帳號與雲端備份）。"
}

/// 用 AI 之前的同意 (owner, 2026-12-19; App Review Guideline 5.1.2(i): say which third-party AI gets the data and ask
/// first). Shown before the other 會員＋AI tools. Voice questions have their own opt-in in privacy settings.
/// These tools never send data until the person agrees.
enum AIConsent {
    /// Kept on this phone only.
    static let key = "ai.consent"
    static let title = "用 AI 之前，先跟你說一聲"
    static let lines = [
        "你按送出的內容，會經過我們的伺服器，交給 Anthropic 的 Claude 來回答。",
        "語音記帳說完就送出。「問怪獸」的語音提問可以在「隱私與安全」另外開啟。",
        "不含你的帳號、電子郵件或姓名，不會被保存，也不會拿去訓練 AI。",
    ]
    static let agree = "我同意，開始用"
    static let note = "不同意就不會送出任何東西。細節在設定 › 隱私與安全。"

    /// Whether to ask now. UI tests open the AI screens straight away (`--ui-testing --demo-ai`), so they are not
    /// asked unless they pass `--ai-consent`.
    static func needed(agreed: Bool, arguments: [String] = ProcessInfo.processInfo.arguments) -> Bool {
        if agreed { return false }
        return !arguments.contains("--ui-testing") || arguments.contains("--ai-consent")
    }
}

/// The consent card, then `content` once agreed (`AIGate`, `AIDocGate`).
struct AIConsentGate<Content: View>: View {
    @AppStorage(AIConsent.key) private var agreed = false
    private let content: () -> Content

    init(@ViewBuilder content: @escaping () -> Content) {
        self.content = content
    }

    var body: some View {
        if AIConsent.needed(agreed: agreed) {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    Text(AIConsent.title).skinFont(.title(18)).skinForeground(\.ink)
                        .fixedSize(horizontal: false, vertical: true)
                    ForEach(AIConsent.lines, id: \.self) { line in
                        Text("・" + line).skinFont(.body(13)).skinForeground(\.ink)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Button { agreed = true } label: { Text(AIConsent.agree) }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: 7))
                        .accessibilityIdentifier("ai-consent-agree")
                    Text(AIConsent.note).skinFont(.body(11)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("ai-consent")
        } else {
            content()
        }
    }
}

/// The door of every 會員＋AI screen: the tool itself for a 會員＋AI subscriber (or `--demo-ai`), otherwise what the
/// tool does and the way to the plan. Unlike `MemberLock` there is no sample beneath: an AI answer is never faked,
/// and 前 7 天全開 does not open these (each answer costs a model call).
struct AIGate<Content: View>: View {
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    let tool: AITool
    private let content: () -> Content

    init(_ tool: AITool, @ViewBuilder content: @escaping () -> Content) {
        self.tool = tool
        self.content = content
    }

    var body: some View {
        if membership.hasAI || membership.aiTrial {
            // AskPocketView checks its voice permission on tap and again before sending.
            if tool == .ask {
                content()
            } else {
                AIConsentGate(content: content)
            }
        } else {
            lockCard
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("ai-lock-\(tool.rawValue)")
        }
    }

    private var lockCard: some View {
        SkinCard {
            VStack(spacing: 10) {
                MemberCrown().frame(width: 36, height: 36)
                Text("會員＋AI 專屬").skinFont(.mono(12)).skinForeground(\.sub)
                Text(tool.title).skinFont(.title(20)).skinForeground(\.ink)
                Text(tool.pitch).skinFont(.body(13)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                if membership.aiOnSale {
                    Button { navigation.push(.memberAI) } label: { Text("看看會員＋AI") }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: 7))
                        .accessibilityIdentifier("ai-lock-open")
                }
                Text("我只解釋觀念和你自己的紀錄，不會叫你買或賣喔。").skinFont(.body(11)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
        }
    }
}
