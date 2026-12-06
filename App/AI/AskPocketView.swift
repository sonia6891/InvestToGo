import SwiftUI

/// 問口袋 (會員＋AI): a chat about the person's own pocket. Before anything is sent, 「會送出的資料」 lists every line
/// the request carries; amounts can be left out. The conversation lives only on this screen and is gone when it closes.
struct AskPocketView: View {
    var body: some View {
        Page {
            ToolPageHeader(code: "AI×ASK", title: "問口袋", subtitle: "問問自己的持股、類型占比和配息")
            AIGate(.ask) { AskPocketChat() }
            AIDisclaimer()
        }
        .navigationTitle("問口袋").navigationBarTitleDisplayMode(.inline)
    }
}

/// The rules of a 問口袋 request, kept out of the view so tests can read them.
enum AskPocket {
    /// The longest question the box takes.
    static let questionLimit = 500
    /// The turns sent: the last 12, starting with one of the person's (the server refuses a reply as the first turn).
    static func history(_ messages: [AIChatMessage]) -> [AIChatMessage] {
        var recent = Array(messages.suffix(12))
        while recent.first?.role == .assistant { recent.removeFirst() }
        return recent
    }
    /// Ready-made questions for an empty conversation: about concepts and the person's own records, never a pick.
    static let suggestions = ["我的口袋哪一類占比最高？", "近一年的配息集中在哪幾個月？", "什麼是市值型 ETF？"]
}

private struct AskPocketChat: View {
    @EnvironmentObject private var store: PortfolioStore
    @State private var messages: [AIChatMessage] = []
    @State private var draft = ""
    /// 包含金額: on, the cost, value and dividend sums go too; off, only codes, shares and shares of the whole.
    @State private var amounts = true
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    @FocusState private var typing: Bool

    private var pocket: AIPocketContext {
        AIPocketContext.make(holdings: store.data.holdings.filter { store.isETF($0.symbol) }, dividends: store.data.dividends,
                             fund: { store.fund(for: $0) }, value: { store.marketValue(of: $0) }, amounts: amounts, now: Date())
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if store.data.holdings.isEmpty {
                Text("口袋裡還沒有持股紀錄，可以先問觀念，例如「什麼是除息？」。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            }
            ForEach(messages) { message in ChatBubble(message: message) }
            if working { AIWorking() }
            if let failure { AIErrorCard(error: failure) { ask() } }
            composer
            if messages.isEmpty { suggestions }
            AISendPreview(lines: pocket.lines) {
                Toggle("包含金額", isOn: $amounts)
                    .toggleStyle(.skin)
                    .accessibilityIdentifier("ask-amounts")
                    .padding(.top, 4)
            }
            AIUsageLine(usage: usage, kind: .ask)
        }
    }

    private var composer: some View {
        VStack(alignment: .leading, spacing: 8) {
            SkinField("問問你的口袋…", text: $draft, identifier: "ask-field", focus: $typing, doneBar: false)
                .submitLabel(.send)
                .onSubmit(send)
            Button(action: send) { Text("送出") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("送出"), stretch: true))
                .disabled(working || draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                .accessibilityIdentifier("ask-send")
        }
    }

    private var suggestions: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("可以這樣問").skinFont(.body(12)).skinForeground(\.sub)
            ForEach(AskPocket.suggestions, id: \.self) { question in
                SkinChip(question, selected: false) { draft = question }
            }
        }
    }

    private func send() {
        let question = String(draft.trimmingCharacters(in: .whitespacesAndNewlines).prefix(AskPocket.questionLimit))
        guard !question.isEmpty, !working else { return }
        messages.append(AIChatMessage(role: .user, content: question))
        draft = ""
        typing = false
        ask()
    }

    /// Sends the conversation as it stands (its last turn is the person's); also 「再試一次」 after a failure.
    private func ask() {
        guard !working, messages.last?.role == .user else { return }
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
