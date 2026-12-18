import SwiftUI

/// The 會員＋AI tools that read what the person brings (a prospectus PDF, a spoken sentence), beside I1's `AITool`.
/// They are listed in 工具箱's AI 助手 group after `AITool`'s. 集保 PDF 匯入 is not one of them: its own rules read the
/// statement for everyone, and only its fallback asks the AI (inside its screen, for 會員＋AI).
enum AIDocTool: String, CaseIterable, Identifiable {
    case prospectus, voice
    var id: String { rawValue }

    var title: String {
        switch self {
        case .prospectus: return "說明書重點"
        case .voice: return "語音記帳"
        }
    }

    var pitch: String {
        switch self {
        case .prospectus: return "公開說明書太長，我幫你挑重點"
        case .voice: return "用講的記帳，不用一格一格填"
        }
    }

    /// The name on a plan line, as `AITool.short`.
    var short: String { title }

    var route: AppRoute {
        switch self {
        case .prospectus: return .prospectus
        case .voice: return .voiceEntry
        }
    }
}

/// The door of 說明書重點 and 語音記帳, as `AIGate` is for I1's tools: the tool for a 會員＋AI subscriber (or
/// `--demo-ai`), otherwise what it does and the way to the plan. Nothing is shown beneath: an AI answer is never faked.
struct AIDocGate<Content: View>: View {
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    let tool: AIDocTool
    private let content: () -> Content

    init(_ tool: AIDocTool, @ViewBuilder content: @escaping () -> Content) {
        self.tool = tool
        self.content = content
    }

    var body: some View {
        if membership.hasAI || membership.aiTrial {
            AIConsentGate(content: content)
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
                Text("我只整理你給我的內容，不會叫你買或賣喔。").skinFont(.body(11)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
        }
    }
}

// MARK: - UI tests and screenshots

extension AIClient {
    /// The client of 說明書重點, 集保 PDF 匯入 and 語音記帳: `live`, except under `--ui-testing --demo-ai`, where these
    /// three kinds get fixed samples that say they are samples (`AIDemoAnswers` has none of them) and every other kind
    /// is `demo`'s.
    @MainActor static var docs: AIClient {
        guard MembershipStore.demoAI(from: ProcessInfo.processInfo.arguments) else { return live }
        let base = demo
        return AIClient(token: base.token, entitlement: base.entitlement, send: { body, token in
            let kind = (try? JSONDecoder().decode(DocsDemoKind.self, from: body))?.kind ?? ""
            if let json = AIDocsDemo.json(for: kind) { return (200, Data(json.utf8)) }
            return try await base.send(body, token)
        })
    }
}

private struct DocsDemoKind: Decodable { let kind: String }

/// The canned answers of `AIClient.docs` under `--demo-ai`, each marked 「（示意回覆）」 so a screenshot never passes
/// for a real reading.
enum AIDocsDemo {
    static func json(for kind: String) -> String? {
        let mark = AIDemoAnswers.mark
        let usage = #""usage":{"month":"2026-12","used":1,"cap":20}"#
        switch kind {
        case AIKind.prospectus.rawValue:
            return #"{"kind":"prospectus","output":{"summary":"\#(mark)這是示意用的整理，不是你選的檔案的內容。","sections":[{"title":"投資目標","body":"以追蹤指數的表現為目標。"},{"title":"追蹤指數","body":"示意用的指數。"},{"title":"配息政策","body":"文件寫明的配息頻率與評價方式。"}],"fees":[{"item":"經理費","value":"示意"}],"risks":["成分集中在某些產業時，漲跌會比較大。"]},\#(usage)}"#
        case AIKind.pdfHoldings.rawValue:
            return #"{"kind":"pdf_holdings","output":{"lots":[{"code":"0050","name":"元大台灣50","shares":1000,"unitCost":0,"date":""}],"notes":["\#(mark)集保對帳單沒有成本，請自己填入。"]},\#(usage)}"#
        case AIKind.voiceEntry.rawValue:
            return #"{"kind":"voice_entry","output":{"action":"buy","code":"0050","name":"元大台灣50","shares":100,"price":0,"amount":15000,"date":"","note":"\#(mark)請確認股數與金額。"},\#(usage)}"#
        default:
            return nil
        }
    }
}
