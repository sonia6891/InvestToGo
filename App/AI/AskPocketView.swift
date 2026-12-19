import SwiftUI

/// The shared gate still enforces access. The mic opens privacy settings only when needed.
struct AskPocketView: View {
    var body: some View {
        AIGate(.ask) { AskPocketChat() }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { Palette.page.ignoresSafeArea() }
            .navigationTitle("問怪獸").navigationBarTitleDisplayMode(.inline)
    }
}

/// The rules of a 問怪獸 request, kept out of the view so tests can read them.
enum AskPocket {
    /// The longest voice question, in UTF-16 units as the server counts (LIMITS.askQuestion).
    static let questionLimit = 500
    /// The most turns sent (LIMITS.askTurns).
    static let turnLimit = 11
    /// An earlier answer sent back is cut to this (LIMITS.askReply; the server never returns a longer one).
    static let replyLimit = 1_200
    /// All the turns sent together (LIMITS.askConversation).
    static let conversationLimit = 6_000

    /// The turns sent, the same way the server keeps them (`conversation` in Backend/supabase/functions/etftogo-ai/
    /// plans.ts), so it never cuts what was sent: the last 11, each cut to its limit, the oldest dropped while all of
    /// them pass 6,000, and none kept before the person's first question.
    static func history(_ messages: [AIChatMessage]) -> [AIChatMessage] {
        var recent = messages.suffix(turnLimit).map { message -> AIChatMessage in
            var message = message
            let limit = message.role == .user ? questionLimit : replyLimit
            message.content = AIText.prefix(message.content, utf16: limit).trimmingCharacters(in: .whitespacesAndNewlines)
            return message
        }.filter { !$0.content.isEmpty }
        var total = recent.reduce(0) { $0 + $1.content.utf16.count }
        while total > conversationLimit, !recent.isEmpty { total -= recent.removeFirst().content.utf16.count }
        while recent.first?.role == .assistant { recent.removeFirst() }
        return recent
    }

    static let voiceKey = "ai.ask.voiceAllowed"
    static let amountsKey = "ai.ask.includeAmounts"

    static func question(_ transcript: String, final: Bool, allowed: Bool) -> String? {
        guard allowed, final else { return nil }
        let words = AIText.prefix(transcript.trimmingCharacters(in: .whitespacesAndNewlines), utf16: questionLimit)
        guard words.contains(where: { $0.isLetter || $0.isNumber }) else { return nil }
        return words
    }
}

/// Shared by Settings and the privacy sheet opened by the first microphone tap.
/// Opting into automatic voice submission does not grant permission to other AI tools.
struct AskVoicePrivacy: View {
    @AppStorage(AskPocket.voiceKey) private var allowed = false
    @AppStorage(AskPocket.amountsKey) private var amounts = false
    private let onAgree: (() -> Void)?

    init(onAgree: (() -> Void)? = nil) {
        self.onAgree = onAgree
    }

    var body: some View {
        Card {
            VStack(alignment: .leading, spacing: 10) {
                Text("問怪獸・語音提問").skinFont(.title(17)).skinForeground(\.ink)
                Group {
                    Text("點麥克風開始說，說完再點一下。Apple 會把語音轉成文字，手機支援時會在手機上辨識。存股獸不會保存錄音，也不會把錄音傳到我們的伺服器。")
                    Text("辨識完成後，問題、這次的對話、ETF 代號、名稱、類型、股數、占比和近一年配息筆數，會自動透過我們的伺服器交給 Anthropic 的 Claude 回答。")
                    Text("我們不會另外提供你的帳號、姓名或電子郵件，也不會保存問答或拿去訓練 AI。請別在問題裡說出個人資料。")
                }
                .skinFont(.body(14)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
                Toggle("附上成本、市值和配息金額", isOn: $amounts)
                    .toggleStyle(.skin)
                    .accessibilityIdentifier("ask-amounts")
                if let onAgree {
                    Button("同意並開始說") {
                        allowed = true
                        onAgree()
                    }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: 7, stretch: true))
                    .accessibilityIdentifier("ask-agree")
                } else {
                    Toggle("允許問怪獸傳送上述資料", isOn: $allowed)
                        .toggleStyle(.skin)
                        .accessibilityIdentifier("ask-allow")
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("privacy-ask")
    }
}

private struct AskPocketChat: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.scenePhase) private var phase
    @Environment(\.skin) private var skin
    @AppStorage(AskPocket.voiceKey) private var allowed = false
    @AppStorage(AskPocket.amountsKey) private var amounts = false
    @StateObject private var ears = VoiceRecognizer(transcriptLimit: AskPocket.questionLimit)
    @State private var showPrivacy = false
    @State private var startAfterConsent = false
    @State private var starting: Task<Void, Never>?
    @State private var messages: [AIChatMessage] = []
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    @State private var missed = false

    private var pocket: AIPocketContext {
        AIPocketContext.make(holdings: store.data.holdings.filter { store.isETF($0.symbol) }, dividends: store.data.dividends,
                             fund: { store.fund(for: $0) }, value: { store.marketValue(of: $0) }, amounts: amounts, now: Date())
            .fitted()
    }

    var body: some View {
        VStack(spacing: 16) {
            if !messages.isEmpty { conversation }
            if working {
                AIWorking()
            } else if messages.isEmpty {
                // Keep the stop target under the same finger as the transcript grows.
                Color.clear.frame(maxHeight: .infinity).accessibilityHidden(true)
                microphone
                VStack(spacing: 12) { feedback }
                    .frame(maxHeight: .infinity, alignment: .top)
            } else {
                microphone
                feedback
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .sheet(isPresented: $showPrivacy, onDismiss: {
            guard startAfterConsent else { return }
            startAfterConsent = false
            start()
        }) {
            NavigationStack {
                Page {
                    AskVoicePrivacy {
                        startAfterConsent = true
                        showPrivacy = false
                    }
                }
                .navigationTitle("隱私與安全").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showPrivacy = false }
                    }
                }
            }
        }
        .onChange(of: ears.state) { old, state in
            guard (old == .listening || old == .finishing), state == .idle, phase == .active else { return }
            guard let question = AskPocket.question(ears.transcript, final: ears.receivedFinal, allowed: allowed) else {
                missed = true
                return
            }
            messages.append(AIChatMessage(role: .user, content: question))
            ask()
        }
        .onChange(of: allowed) { _, enabled in
            if !enabled { cancelListening() }
        }
        .onChange(of: phase) { _, new in
            if new == .background || (new == .inactive && (ears.state == .listening || ears.state == .finishing)) {
                cancelListening()
            }
        }
        .onDisappear { cancelListening() }
    }

    private var conversation: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    ForEach(messages) { message in
                        ChatBubble(message: message).id(message.id)
                    }
                    if messages.last?.role == .assistant { AIDisclaimer() }
                    if let usage { AIUsageLine(usage: usage) }
                    if let failure { AIErrorCard(error: failure) { ask() } }
                }
            }
            .onChange(of: messages.last?.id) { _, id in
                if let id { proxy.scrollTo(id, anchor: .top) }
            }
        }
    }

    private var microphone: some View {
        let listening = ears.state == .listening
        let waiting = ears.state == .finishing || starting != nil
        let size: CGFloat = messages.isEmpty ? 120 : 72
        return Button {
            if listening {
                ears.stop()
            } else if allowed {
                start()
            } else {
                showPrivacy = true
            }
        } label: {
            ZStack {
                Circle().fill(skin.color(\.accent))
                if waiting {
                    ProgressView().tint(skin.onFill(skin.colors.accent))
                } else {
                    Image(systemName: listening ? "stop.fill" : "mic.fill")
                        .font(.system(size: size * 0.42, weight: .medium))
                        .foregroundStyle(skin.onFill(skin.colors.accent))
                        .contentTransition(.symbolEffect(.replace))
                }
            }
            .frame(width: size, height: size)
            .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .disabled(waiting)
        .accessibilityLabel(waiting ? "請稍候" : listening ? "說完，送出問題" : "開始語音提問")
        .accessibilityIdentifier("ask-mic")
    }

    @ViewBuilder private var feedback: some View {
        if ears.state == .listening {
            Text(ears.transcript.isEmpty ? "我在聽，說完再點一下" : ears.transcript)
                .skinFont(.body(16)).skinForeground(\.ink)
                .lineLimit(3).truncationMode(.head)
                .multilineTextAlignment(.center)
        } else if case .blocked(let reason) = ears.state {
            if reason == VoiceCopy.microphoneDenied || reason == VoiceCopy.speechDenied {
                Text("請在 iPhone 設定裡允許存股獸使用麥克風和語音辨識。")
                    .skinFont(.body(14)).skinForeground(\.sub)
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    Link("前往設定", destination: url).skinForeground(\.accent)
                }
            } else {
                Text("現在無法使用語音，請稍後再試。").skinFont(.body(14)).skinForeground(\.sub)
            }
        } else if missed {
            Text("沒聽到，請再說一次。").skinFont(.body(14)).skinForeground(\.sub)
        }
    }

    private func start() {
        guard allowed, !working, starting == nil, phase != .background else { return }
        missed = false
        if failure != nil {
            // A fresh question replaces the failed turn. Only an explicit retry can resend it.
            if messages.last?.role == .user { messages.removeLast() }
            failure = nil
        }
        starting = Task { @MainActor in
            await ears.start(hints: ["ETF", "配息", "持股", "除息"])
            if !Task.isCancelled { starting = nil }
        }
    }

    private func cancelListening() {
        startAfterConsent = false
        starting?.cancel()
        starting = nil
        ears.cancel()
    }

    private func ask() {
        guard allowed, !working, messages.last?.role == .user else { return }
        working = true
        failure = nil
        let history = AskPocket.history(messages)
        let context = pocket
        let client = AIClient.live
        Task {
            do {
                let answer = try await client.ask(history, pocket: context)
                messages.append(AIChatMessage(role: .assistant, content: answer.output.reply))
                if let count = answer.usage { usage = count }
            } catch let caught as AIError {
                failure = caught
            } catch {
                failure = .failed
            }
            working = false
        }
    }
}

/// One turn: the person's in the page colour with the skin's rim, the answer on the skin's card.
private struct ChatBubble: View {
    @Environment(\.skin) private var skin
    let message: AIChatMessage

    var body: some View {
        if message.role == .user {
            HStack {
                Spacer(minLength: 48)
                Text(message.content).skinFont(.body(14)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .modifier(SkinSlotFrame(filled: true, fill: skin.color(\.page), cornerRadius: 14))
            }
            .accessibilityIdentifier("ask-question")
        } else {
            SkinCard {
                Text(message.content).skinFont(.body(14)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)
            }
            .accessibilityIdentifier("ask-answer")
        }
    }
}
