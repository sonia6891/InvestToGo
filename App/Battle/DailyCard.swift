import SwiftUI

/// The lobby's 每日 card (contract 2026-12-06 §C.6, §D.3): today's check-in with the week's seven dots, and 每日一題.
/// Opening the app is the check-in (RootView does it, §D.7), so the card normally only shows it done; the button is for
/// a day that began while the app stayed open. With `onBattle` (the lobby's, 使用者 2026-12-07 lobby redesign: two
/// objects a side, so 對戰 left the left column) its header also holds 「對戰」, beside the training points it spends,
/// with a red dot for battles not looked at yet.
struct DailyCard: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var quiz = false
    private let onBattle: (() -> Void)?

    init(onBattle: (() -> Void)? = nil) { self.onBattle = onBattle }

    private var game: GameState { store.data.game ?? GameState() }

    var body: some View {
        let now = Date()
        let current = game
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                header(current)
                checkInRow(current.checkedIn(on: GameState.day(now)))
                streakRow(current.checkInStreak(now: now))
                SkinDivider(seed: 11)
                quizRow(current.quizAnswer(now: now))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("daily-card")
        .sheet(isPresented: $quiz) { DailyQuizSheet() }
    }

    private func header(_ current: GameState) -> some View {
        HStack(alignment: .center, spacing: 8) {
            Text("每日").skinFont(.title(17))
            Spacer(minLength: 8)
            Text("訓練點 \(current.trainingBalance)")
                .skinFont(.mono(13)).foregroundStyle(skin.color(\.accent))
                .lineLimit(1).minimumScaleFactor(0.8)
                .accessibilityIdentifier("daily-training")
            if let onBattle { battleButton(current.unseenBattles, action: onBattle) }
        }
    }

    /// 對戰, opened straight from the lobby (`LobbyShortcut.battle`); the red dot counts battles not looked at yet.
    private func battleButton(_ unseen: Int, action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(LobbyShortcut.battle.title) }
            .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("對戰")))
            .overlay(alignment: .topTrailing) {
                if let badge = LobbyShortcut.badgeText(unseen) {
                    LobbyBadge(badge).offset(x: 6, y: -2).accessibilityHidden(true)
                }
            }
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
            .accessibilityLabel(LobbyShortcut.spoken(.battle, count: unseen))
            .accessibilityIdentifier("lobby-battle")
    }

    @ViewBuilder private func checkInRow(_ checked: Bool) -> some View {
        if checked {
            Text("今天已簽到 +\(Training.Source.checkin.points)")
                .skinFont(.body(14))
                .accessibilityIdentifier("daily-checkin")
        } else {
            Button(action: checkIn) { Text("簽到 +\(Training.Source.checkin.points)") }
                .buttonStyle(SkinButtonStyle(primary: true, horizontal: 18, seed: SkinSeed.of("簽到")))
                .disabled(store.recordsLocked)
                .accessibilityIdentifier("daily-checkin")
        }
    }

    /// Seven dots: day 7 fills them (and earns the streak bonus), day 8 starts a new row.
    private func streakRow(_ streak: Int) -> some View {
        let filled = Training.streakDots(streak)
        let note: String = streak > 0 ? "連續 \(streak) 天" : "連續 7 天再 +\(Training.Source.streak7.points)"
        let spoken: String = streak > 0 ? "連續簽到 \(streak) 天" : "還沒有連續簽到"
        return HStack(spacing: 6) {
            ForEach(0..<7, id: \.self) { index in
                Circle()
                    .fill(index < filled ? skin.color(\.accent) : skin.color(\.line))
                    .frame(width: 10, height: 10)
            }
            Spacer(minLength: 8)
            Text(note).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken)
        .accessibilityIdentifier("daily-streak")
    }

    @ViewBuilder private func quizRow(_ answer: QuizAnswer?) -> some View {
        if let answer {
            HStack(spacing: 8) {
                Text(answer.correct ? "每日一題：今天答對了" : "每日一題：今天答過了")
                    .skinFont(.body(14))
                    .accessibilityIdentifier("daily-quiz-done")
                Spacer(minLength: 8)
                Button { quiz = true } label: { Text("看解析") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("看解析")))
                    .accessibilityIdentifier("daily-quiz-review")
            }
        } else {
            HStack(spacing: 8) {
                Button { quiz = true } label: { Text("每日一題") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("每日一題")))
                    .disabled(DailyQuiz.bank.isEmpty)
                    .accessibilityIdentifier("daily-quiz-open")
                Spacer(minLength: 8)
                Text("答對答錯都 +\(Training.Source.quiz.points)").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
            }
        }
    }

    private func checkIn() {
        do {
            try store.updateGame { _ = $0.checkIn(now: Date()) }
        } catch {
            store.message = error.localizedDescription
        }
    }
}

/// 每日一題 (contract §A.13): today's question and its four choices, then right or wrong and why. Right or wrong, the
/// day's training point is earned once; the questions teach ideas and never say one fund is better than another.
struct DailyQuizSheet: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss
    /// The day the question is for: fixed while the sheet is open, so midnight does not swap it while it is read.
    @State private var opened = Date()
    /// The answer just given (its points); the choice and whether it was right are read from the saved progress.
    @State private var result: QuizResult?
    @State private var problem: String?

    init() {}

    private var question: QuizQuestion? { DailyQuiz.question(for: opened) }
    private var saved: QuizAnswer? { (store.data.game ?? GameState()).quizAnswer(now: opened) }
    private static let letters = ["A", "B", "C", "D"]

    var body: some View {
        NavigationStack {
            Page {
                if let question {
                    let answer: QuizAnswer? = saved?.id == question.id ? saved : nil
                    questionCard(question)
                    choiceList(question, answer: answer)
                    if let answer { resultCard(question, answer: answer) }
                } else {
                    BattleErrorCard("今天的題目讀不到，請更新 App 後再試。")
                }
                if let problem { BattleErrorCard(problem) }
                Button { dismiss() } label: { Text("關閉") }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("關閉"), stretch: true))
                    .accessibilityIdentifier("quiz-close")
            }
            .navigationTitle("每日一題").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
        }
        .presentationDetents([.large])
        .silencesScrollTop()
    }

    private func questionCard(_ question: QuizQuestion) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                SkinTag(DailyQuiz.topicLabel(question.topic))
                // The bank's text (quiz-bank.json) is drawn in the system font, like the dex character names: its
                // many rare characters would push the subset skin fonts over their size gate (Scripts/subset_fonts.py).
                Text(question.question)
                    .font(.headline)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("quiz-question")
            }
        }
    }

    private func choiceList(_ question: QuizQuestion, answer: QuizAnswer?) -> some View {
        VStack(spacing: 10) {
            ForEach(question.choices.indices, id: \.self) { index in
                choiceButton(index, question: question, answer: answer)
            }
        }
    }

    private func choiceButton(_ index: Int, question: QuizQuestion, answer: QuizAnswer?) -> some View {
        let letter = Self.letters[min(max(index, 0), Self.letters.count - 1)]
        let picked = answer?.choice == index
        let right = answer != nil && index == question.answer
        let rim: Color? = right ? skin.color(\.accent) : (picked ? skin.color(\.dim) : nil)
        return Button { choose(index, question: question) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text(letter).skinFont(.mono(15)).foregroundStyle(skin.color(\.accent))
                Text(question.choices[index])
                    .font(.subheadline)
                    .foregroundStyle(skin.color(\.ink))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if right {
                    SkinTag("答案")
                } else if picked {
                    SkinTag("你選的")
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .skinSlotFrame(filled: picked || right, rim: rim, seed: SkinSeed.of("quiz-choice-\(index)"))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(answer != nil)
        .accessibilityIdentifier("quiz-choice-\(index)")
    }

    private func resultCard(_ question: QuizQuestion, answer: QuizAnswer) -> some View {
        let letter = Self.letters[min(max(question.answer, 0), Self.letters.count - 1)]
        return SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                Text(answer.correct ? "答對了！" : "答錯了，正確答案是 \(letter)").skinFont(.title(18))
                Text(question.explain)
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
                if let points = result?.points, points > 0 {
                    Text("+\(points) 訓練點").skinFont(.title(15)).foregroundStyle(skin.color(\.accent))
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("quiz-result")
    }

    private func choose(_ index: Int, question: QuizQuestion) {
        var outcome: QuizResult?
        do {
            // Answered for the day it is now: after midnight the question has changed and nothing is saved.
            try store.updateGame { outcome = $0.answerQuiz(id: question.id, choice: index, now: Date()) }
            if let outcome {
                result = outcome
                problem = nil
            } else {
                opened = Date()
                problem = "題目已經換成新的一題了，請再選一次。"
            }
        } catch {
            problem = error.localizedDescription
        }
    }
}
