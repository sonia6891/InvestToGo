import SwiftUI

/// 分割 questions on this phone (Android `SplitQuestions`): which ones were answered, and the price a question is judged
/// on. The answers stay in `UserDefaults` under `doneKey` and are never synced (not in `SyncSettings.all`): a converted
/// holding is not asked about on any phone anyway (`SplitAdjust.preSplit`).
enum SplitQuestions {
    /// The answered keys, one per line (`SplitQuestion.dismissKey`, `tradesKey`).
    static let doneKey = "splitQuestions.done"

    /// The latest NT$ price of `symbol` and its day, as the holdings list prices it (`store.quote`).
    @MainActor static func price(_ store: PortfolioStore, _ symbol: String) -> (price: Double, day: String)? {
        guard let quote = store.quote(symbol), quote.isTWD, quote.price > 0 else { return nil }
        return (quote.price, quote.date)
    }

    /// The question 怪獸 shows now, one holding at a time; nil when there is none.
    @MainActor static func current(_ store: PortfolioStore, splits: [SplitEvent], done: String) -> SplitQuestion? {
        SplitAdjust.first(store.data.holdings, splits: splits, today: DataChecks.day(), dismissed: SplitAdjust.keys(done)) { price(store, $0) }
    }

    /// 「幫我換算」: the holding (and, the first time for its code at its broker, the earlier trades) in the new unit, saved
    /// like any edit so it syncs; then the question is kept as answered. Throws the save's failure.
    @MainActor static func convert(_ store: PortfolioStore, _ question: SplitQuestion, defaults: UserDefaults = .standard) throws {
        let done = defaults.string(forKey: doneKey)
        guard let latest = price(store, question.holding.symbol) else { return }
        let trades = !SplitAdjust.keys(done).contains(question.tradesKey)
        try store.commit(SplitAdjust.apply(store.data, question, price: latest.price, trades: trades))
        defaults.set(SplitAdjust.adding(done, question.dismissKey, question.tradesKey), forKey: doneKey)
    }

    /// 「我記的已經是分割後的股數」: this holding is not asked about this split again on this phone.
    static func keep(_ question: SplitQuestion, defaults: UserDefaults = .standard) {
        defaults.set(SplitAdjust.adding(defaults.string(forKey: doneKey), question.dismissKey), forKey: doneKey)
    }
}

/// 怪獸's card for a holding recorded before an ETF split (Android `SplitQuestionCard`): what happened, the shares and
/// the cost per unit before and after, 「幫我換算」 and 「我記的已經是分割後的股數」. One holding at a time; nothing shows
/// when no holding needs it.
struct SplitQuestionCard: View {
    @EnvironmentObject var store: PortfolioStore
    @ObservedObject private var splits = RecentSplits.shared
    @AppStorage(SplitQuestions.doneKey) private var done = ""
    @State private var error: String?

    var body: some View {
        if let question = SplitQuestions.current(store, splits: splits.events, done: done) {
            SkinCard {
                VStack(alignment: .leading, spacing: 6) {
                    Text(question.title).skinFont(.title(14)).skinForeground(\.ink)
                    Text(question.message).skinFont(.body(13)).skinForeground(\.ink)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("pocket-split-text")
                    if let error {
                        Text(error).skinFont(.body(12)).foregroundStyle(Palette.red)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    VStack(spacing: 8) {
                        Button(question.convertTitle) { convert(question) }
                            .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(question.convertTitle), stretch: true))
                            .accessibilityIdentifier("pocket-split-convert")
                        Button(question.keepTitle) {
                            SplitQuestions.keep(question)
                            error = nil
                        }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(question.keepTitle), stretch: true))
                        .accessibilityIdentifier("pocket-split-keep")
                    }
                    .padding(.top, 4)
                }
            }
        }
    }

    private func convert(_ question: SplitQuestion) {
        do {
            try SplitQuestions.convert(store, question)
            error = nil
        } catch let failure {
            error = failure.localizedDescription
        }
    }
}
