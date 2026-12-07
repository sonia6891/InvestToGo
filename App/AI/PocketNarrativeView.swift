import SwiftUI

/// 怪獸戰報 (會員＋AI): a month's 怪獸月報 card, told back as a short story by 存股獸. Only the card's own figures go
/// (what the person did and received, never what the pocket is worth); the dividend sum only with 包含領息金額 on.
/// The 費用比較 estimate is left out, so the story never sets one fund against another.
struct PocketNarrativeView: View {
    @State private var month: YearMonth

    init(month: YearMonth) {
        _month = State(initialValue: month)
    }

    var body: some View {
        Page {
            ToolPageHeader(code: "AI×STORY", title: "怪獸戰報", subtitle: "存股獸把一個月的怪獸月報寫成小故事")
            AIGate(.narrative) { NarrativeContent(month: $month) }
            AIDisclaimer()
        }
        .navigationTitle("怪獸戰報").navigationBarTitleDisplayMode(.inline)
    }
}

private struct NarrativeContent: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Binding var month: YearMonth
    /// Starts as 怪獸月報's 顯示領息金額, so someone who hides the amount there is not asked to send it here.
    @State private var includeDividends = UserDefaults.standard.object(forKey: ReportSettings.showDividendsKey) as? Bool ?? true
    /// The stories written while the screen is open, by month; gone when it closes.
    @State private var stories: [YearMonth: AINarrative] = [:]
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    /// Read once, so the months do not move under the reader.
    @State private var now = Date()

    private var input: AINarrativeInput {
        let card = PocketReport.make(.month(month), portfolio: store.data, now: now, showDividends: includeDividends)
        return AINarrativeInput.make(card, showDividends: includeDividends)
    }

    var body: some View {
        let input = self.input
        VStack(alignment: .leading, spacing: 16) {
            stepper
            if let story = stories[month] {
                AIAnswerCard(story.title) {
                    Text(story.story).skinFont(.body(14)).skinForeground(\.ink)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                }
                .accessibilityIdentifier("narrative-story")
            }
            if working { AIWorking() }
            if let failure { AIErrorCard(error: failure) { run(input) } }
            Button { run(input) } label: { Text(stories[month] == nil ? "寫這個月的戰報" : "換一個寫法") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("寫這個月的戰報"), stretch: true))
                .disabled(working)
                .accessibilityIdentifier("narrative-run")
            AISendPreview(lines: input.lines) {
                Toggle("包含領息金額", isOn: $includeDividends)
                    .toggleStyle(.skin)
                    .accessibilityIdentifier("narrative-dividends")
                    .padding(.top, 4)
            }
            AIUsageLine(usage: usage, kind: .narrative)
        }
    }

    /// 「‹ 2026 年 10 月 ›」, as 怪獸月報's: back to the first month with a record, forward to the last that ended.
    private var stepper: some View {
        let earliest = PocketReport.earliestMonth(store.data, now: now)
        let canGoBack = earliest.map { $0 < month } ?? false
        let canGoForward = month < YearMonth(now).previous()
        return HStack(spacing: 12) {
            Button { month = month.previous(); failure = nil } label: {
                Image(systemName: "chevron.left").frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .disabled(!canGoBack || working).accessibilityLabel("上一個月").accessibilityIdentifier("narrative-previous")
            Text(ReportPeriod.month(month).title(now: now)).skinFont(.title(17)).monospacedDigit().foregroundStyle(skin.color(\.ink))
                .frame(maxWidth: .infinity).accessibilityIdentifier("narrative-period")
            Button { month = month.next(); failure = nil } label: {
                Image(systemName: "chevron.right").frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .disabled(!canGoForward || working).accessibilityLabel("下一個月").accessibilityIdentifier("narrative-next")
        }
        .buttonStyle(.plain).foregroundStyle(skin.color(\.accent))
    }

    private func run(_ input: AINarrativeInput) {
        guard !working else { return }
        working = true
        failure = nil
        let shown = month
        let client = AIClient.live
        Task {
            do {
                let answer = try await client.narrative(input)
                stories[shown] = answer.output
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
