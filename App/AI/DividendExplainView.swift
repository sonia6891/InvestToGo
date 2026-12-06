import SwiftUI

/// 配息公告白話解讀 (會員＋AI), opened from 「白話解讀」 on a fund's 配息 page: the exchanges' notices for that fund (the
/// same ones the page lists) go to the model, which explains them in plain words. Nothing of the person's own pocket
/// is sent.
struct DividendExplainView: View {
    let code: String

    var body: some View {
        Page {
            ToolPageHeader(code: "AI×DIV", title: "配息白話解讀", subtitle: "把官方配息公告說成白話")
            AIGate(.explainDividend) { DividendExplainContent(code: code) }
            AIDisclaimer()
        }
        .navigationTitle("配息白話解讀").navigationBarTitleDisplayMode(.inline)
    }
}

private struct DividendExplainContent: View {
    @EnvironmentObject private var store: PortfolioStore
    let code: String
    @State private var result: AIDividendExplanation?
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?

    private var input: AIDividendInput? {
        AIDividendInput.make(code: code, name: store.dexFund(code).name, frequency: store.official.frequency(code),
                             list: store.official.list(code))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if let input {
                if let result { ExplanationView(result: result) }
                if working { AIWorking() }
                if let failure { AIErrorCard(error: failure) { run(input) } }
                if result == nil {
                    Button { run(input) } label: { Text("解讀這份公告") }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("解讀這份公告"), stretch: true))
                        .disabled(working)
                        .accessibilityIdentifier("explain-run")
                }
                AISendPreview(lines: input.lines)
                AIUsageLine(usage: usage, kind: .explainDividend)
            } else {
                Text("這檔還沒有官方配息公告可以解讀。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func run(_ input: AIDividendInput) {
        guard !working else { return }
        working = true
        failure = nil
        let client = AIClient.live
        Task {
            do {
                let answer = try await client.explainDividend(input)
                result = answer.output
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

private struct ExplanationView: View {
    let result: AIDividendExplanation

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            AIAnswerCard(result.headline) {
                ForEach(result.points, id: \.self) { point in
                    Text("・" + point).skinFont(.body(13)).skinForeground(\.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            if !result.terms.isEmpty {
                SkinSection("用語說明") {
                    ForEach(Array(result.terms.enumerated()), id: \.offset) { index, term in
                        if index > 0 { SkinDivider(seed: UInt64(index)) }
                        VStack(alignment: .leading, spacing: 3) {
                            Text(term.term).skinFont(.title(15)).skinForeground(\.ink)
                            Text(term.meaning).skinFont(.body(12)).skinForeground(\.sub)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.vertical, 6)
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("explain-result")
    }
}
