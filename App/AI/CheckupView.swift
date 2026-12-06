import SwiftUI

/// 組合體檢 (會員＋AI): the phone works out the pocket's shares, published fees, overlaps and ex-dividend months
/// (`AICheckupFacts`), shows them under 「會送出的資料」, and the model turns them into plain observations by topic. No
/// score, no ranking, no 「該調整成…」. A finished checkup counts toward 體檢完成.
struct CheckupView: View {
    var body: some View {
        Page {
            ToolPageHeader(code: "AI×CHECK", title: "組合體檢", subtitle: "集中度、成分重疊、費用和配息月份，一次看懂")
            AIGate(.checkup) { CheckupContent() }
            AIDisclaimer()
        }
        .navigationTitle("組合體檢").navigationBarTitleDisplayMode(.inline)
    }
}

private struct CheckupContent: View {
    @EnvironmentObject private var store: PortfolioStore
    @State private var result: AICheckupResult?
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?

    /// Shares only (no dollar amount), the bundled fee table, the saved holdings lists and the exchanges' notices; within
    /// the server's limit, the smallest funds counted rather than listed when there are many.
    private var facts: AICheckupFacts {
        let now = Date()
        let pocket = AIPocketContext.make(holdings: store.data.holdings.filter { store.isETF($0.symbol) }, dividends: [],
                                          fund: { store.fund(for: $0) }, value: { store.marketValue(of: $0) },
                                          amounts: false, now: now)
        return AICheckupFacts.make(pocket: pocket, fee: { AnnualFeeCatalog.bundled?.records[$0]?.total },
                                   components: { store.data.components?[$0] },
                                   distributions: { store.official.list($0) }, now: now)
            .fitted()
    }

    var body: some View {
        let facts = self.facts
        VStack(alignment: .leading, spacing: 16) {
            if facts.funds.isEmpty {
                Text("先在口袋記下持有的 ETF，就能做組合體檢。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                if let result { CheckupResultView(result: result) }
                if working { AIWorking() }
                if let failure { AIErrorCard(error: failure) { run(facts) } }
                Button { run(facts) } label: { Text(result == nil ? "開始體檢" : "再體檢一次") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("開始體檢"), stretch: true))
                    .disabled(working)
                    .accessibilityIdentifier("checkup-run")
                AISendPreview(lines: facts.lines)
                AIUsageLine(usage: usage, kind: .checkup)
            }
        }
    }

    private func run(_ facts: AICheckupFacts) {
        guard !working else { return }
        working = true
        failure = nil
        let client = AIClient.live
        Task {
            do {
                let answer = try await client.checkup(facts)
                result = answer.output
                if let count = answer.usage { usage = count }
                // 體檢完成 (spec 6.5): a checkup the model answered.
                try? store.updateGame { $0.count(.checkup) }
            } catch let caught as AIError {
                failure = caught
            } catch {
                failure = .failed
            }
            working = false
        }
    }
}

/// The summary, then each observation under its topic, in a fixed order.
private struct CheckupResultView: View {
    let result: AICheckupResult
    private static let order: [AICheckupResult.Topic] = [.concentration, .overlap, .fees, .dividendTiming, .other]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !result.summary.isEmpty {
                Text(result.summary).skinFont(.body(14)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
            }
            ForEach(Self.order, id: \.rawValue) { topic in
                ForEach(result.observations.filter { $0.kind == topic }, id: \.self) { observation in
                    AIAnswerCard(observation.title) {
                        SkinTag(topic.title)
                        Text(observation.body).skinFont(.body(13)).skinForeground(\.ink)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("checkup-result")
    }
}
