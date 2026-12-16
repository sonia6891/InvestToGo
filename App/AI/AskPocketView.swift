import SwiftUI

/// 問怪獸 (會員＋AI): a chat about the person's own pocket. Before anything is sent, 「會送出的資料」 lists every line
/// the request carries; amounts can be left out. The conversation lives only on this screen and is gone when it closes.
struct AskPocketView: View {
    var body: some View {
        Page {
            ToolPageHeader(code: "AI×ASK", title: "問怪獸", subtitle: "問問自己的持股、類型占比和配息")
            AIGate(.ask) { AskPocketChat() }
            AIDisclaimer()
        }
        .navigationTitle("問怪獸").navigationBarTitleDisplayMode(.inline)
    }
}

/// The rules of a 問怪獸 request, kept out of the view so tests can read them.
enum AskPocket {
    /// The longest question the box takes, in UTF-16 units as the server counts (LIMITS.askQuestion).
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
    /// Ready-made questions for an empty conversation: about concepts and the person's own records, never a pick.
    static let suggestions = ["我的怪獸哪一類占比最高？", "近一年的配息集中在哪幾個月？", "什麼是市值型 ETF？"]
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

    /// As it is sent: within the server's limit, the smallest funds counted rather than listed when there are many.
    private var pocket: AIPocketContext {
        AIPocketContext.make(holdings: store.data.holdings.filter { store.isETF($0.symbol) }, dividends: store.data.dividends,
                             fund: { store.fund(for: $0) }, value: { store.marketValue(of: $0) }, amounts: amounts, now: Date())
            .fitted()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if store.data.holdings.isEmpty {
                Text("怪獸裡還沒有持股紀錄，可以先問觀念，例如「什麼是除息？」。").skinFont(.body(13)).skinForeground(\.sub)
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
            SkinField("問問你的怪獸…", text: $draft, identifier: "ask-field", focus: $typing, doneBar: false)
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
        let question = AIText.prefix(draft.trimmingCharacters(in: .whitespacesAndNewlines), utf16: AskPocket.questionLimit)
            .trimmingCharacters(in: .whitespacesAndNewlines)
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
                // A question the AI would not answer, or one too long, is taken back into the field to reword: left in
                // the conversation, it would be sent again with every later question (and refused again).
                if caught == .refused || caught == .tooLarge, messages.last?.role == .user {
                    let taken = messages.removeLast()
                    if draft.isEmpty { draft = taken.content }
                }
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
