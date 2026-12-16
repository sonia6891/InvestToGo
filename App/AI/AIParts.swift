import SwiftUI

/// 「內容僅供參考，不構成投資建議」 under every AI screen: written by the app, never by the model.
struct AIDisclaimer: View {
    var body: some View {
        Text(AICopy.disclaimer)
            .skinFont(.mono(11)).skinForeground(\.sub)
            .frame(maxWidth: .infinity, alignment: .center)
            .multilineTextAlignment(.center)
            .accessibilityIdentifier("ai-disclaimer")
    }
}

/// 「會送出的資料」: every line the request will carry, shown before the person sends it, with what happens to it.
/// `controls` sits under the lines (a switch that leaves amounts out, say).
struct AISendPreview<Controls: View>: View {
    let lines: [String]
    private let controls: Controls

    init(lines: [String], @ViewBuilder controls: () -> Controls) {
        self.lines = lines
        self.controls = controls()
    }

    var body: some View {
        SkinSection("會送出的資料", subtitle: "只有這些，按送出才會傳", footer: AICopy.privacy) {
            VStack(alignment: .leading, spacing: 6) {
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    Text("・" + line).skinFont(.body(12)).skinForeground(\.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
                controls
            }
            .padding(.vertical, 6)
        }
        .accessibilityIdentifier("ai-send-preview")
    }
}

extension AISendPreview where Controls == EmptyView {
    init(lines: [String]) { self.init(lines: lines) { EmptyView() } }
}

/// While the model writes.
struct AIWorking: View {
    @Environment(\.skin) private var skin
    var body: some View {
        HStack(spacing: 10) {
            ProgressView().tint(skin.color(\.accent))
            Text("存股獸想一想…").skinFont(.body(13)).skinForeground(\.sub)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("ai-working")
    }
}

/// What went wrong, and the one thing to do about it: the plan, the account, or 「再試一次」.
struct AIErrorCard: View {
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    let error: AIError
    let retry: () -> Void

    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(error.localizedDescription).skinFont(.body(13)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                action
            }
        }
        .accessibilityIdentifier("ai-error")
    }

    @ViewBuilder private var action: some View {
        switch error {
        case .notMember:
            if membership.aiOnSale {
                SkinButton("看看會員＋AI") { navigation.push(.memberAI) }
            }
        case .notSignedIn:
            NavigationLink(value: AppRoute.account) { Text("前往帳號") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("前往帳號")))
        case .limitReached, .shared, .tooLarge, .badRequest, .refused:
            EmptyView()
        case .notOpen, .offline, .interrupted, .failed:
            SkinButton("再試一次", primary: false, action: retry)
        }
    }
}

/// 「本月已用 3／20 次」: the count an answer came back with, or, before any answer, this month's count of `kind` asked
/// for once when the screen opens (nothing shown when signed out or the service can not be reached).
struct AIUsageLine: View {
    let usage: AIUsageCount?
    var kind: AIKind? = nil
    @State private var opened: AIUsageCount?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let shown = usage ?? opened {
                Text("本月已用 \(shown.used)／\(shown.cap) 次").skinFont(.mono(11)).skinForeground(\.sub)
                    .accessibilityIdentifier("ai-usage")
            }
        }
        .task {
            guard usage == nil, opened == nil, let kind else { return }
            let client = AIClient.live
            opened = (try? await client.usage())?.count(kind)
        }
    }
}

/// One answer block: a title, then the body in the card.
struct AIAnswerCard<Content: View>: View {
    let title: String
    private let content: Content
    init(_ title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }
    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                Text(title).skinFont(.title(17)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                content
            }
        }
    }
}
