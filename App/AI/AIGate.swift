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
        case .ask: return "直接用問的，看懂自己的持股、類型占比與配息"
        case .checkup: return "看看集中度、成分重疊、費用與配息月份"
        case .explainDividend: return "把官方配息公告說成白話，用語一併解釋"
        case .narrative: return "存股獸把這個月的怪獸月報寫成一段小故事"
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
        let names: [String] = ["怪獸會員全部"] + allCases.map(\.short) + AIDocTool.allCases.map(\.short)
        return names.joined(separator: MemberTools.separator)
    }
}

/// Words every AI screen shares.
enum AICopy {
    /// Under every answer. Shown by the app, never left to the model to write.
    static let disclaimer = "內容僅供參考，不構成投資建議"
    /// What happens to what is sent (the same as the privacy policy's AI section).
    static let privacy = "按下送出後，上面列出的資料會經由我們的伺服器交給 AI 服務產生回覆；回覆不會被保存，也不會拿去訓練模型。"
    /// For a tool that needs a sign-in first.
    static let signIn = "AI 助手需要先登入帳號（設定 › 帳號與雲端備份）。"
}

/// The door of every 會員＋AI screen: the tool itself for a 會員＋AI subscriber (or `--demo-ai`), otherwise what the
/// tool does and the way to the plan. Unlike `MemberLock` there is no sample beneath: an AI answer is never faked,
/// and 怪獸會員前 7 天全開 does not open these (each answer costs a model call).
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
        if membership.hasAI {
            content()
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
                Text("AI 的回答只解釋觀念與你自己的紀錄，不推薦買賣。").skinFont(.body(11)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
        }
    }
}
