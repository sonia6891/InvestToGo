import Foundation

// 每日一題 (contract §A.13): one question a Taipei day, the same for everyone, from a bank of 90 that comes round
// every 90 days. The questions teach ideas and words (除息, 內扣費用, 折溢價…); none names a fund or an issuer, says
// which fund is better, or quotes a figure that law changes (rates, thresholds). Answering earns a training point,
// right or wrong.

struct QuizQuestion: Codable, Equatable, Identifiable {
    /// "q001" … "q090".
    let id: String
    /// One of `DailyQuiz.topics`.
    let topic: String
    let question: String
    /// Exactly four.
    let choices: [String]
    /// The right choice's index, 0…3.
    let answer: Int
    let explain: String
}

struct QuizBank: Codable {
    let version: Int
    let questions: [QuizQuestion]
}

/// The question answered today. JSON keys day, id, choice, correct.
struct QuizAnswer: Codable, Equatable {
    var day: String
    var id: String
    var choice: Int
    var correct: Bool
}

struct QuizResult: Equatable {
    let correct: Bool
    /// Training points it earned (1, or 0 when today's point was already in the ledger).
    let points: Int
    let question: QuizQuestion
}

enum DailyQuiz {
    /// The bundled bank (quiz-bank.json), sorted by id; empty when the file can not be read (the widget does not
    /// bundle it).
    static let bank: [QuizQuestion] = {
        guard let url = CoreBundle.bundle.url(forResource: "quiz-bank", withExtension: "json"),
              let bytes = try? Data(contentsOf: url),
              let value = try? JSONDecoder().decode(QuizBank.self, from: bytes) else { return [] }
        return value.questions.sorted { $0.id < $1.id }
    }()

    /// The topic keys, ten questions each.
    static let topics = ["dividend", "fees", "price", "index", "dca", "risk", "bond", "trading", "special"]

    /// Taipei days since 2026-01-01 (day 0); 2026-12-06 is 339, and a day before the epoch is negative.
    static func dayNumber(_ now: Date) -> Int {
        let calendar = GameRules.taipei
        guard let epoch = calendar.date(from: DateComponents(year: 2026, month: 1, day: 1)) else { return 0 }
        return calendar.dateComponents([.day], from: epoch, to: calendar.startOfDay(for: now)).day ?? 0
    }

    /// The day's question: the bank in id order, one a day, starting over after the last. Nil when the bank is empty.
    static func question(for now: Date, bank: [QuizQuestion] = DailyQuiz.bank) -> QuizQuestion? {
        guard !bank.isEmpty else { return nil }
        let n = dayNumber(now), count = bank.count
        return bank[((n % count) + count) % count]
    }

    static func topicLabel(_ topic: String) -> String {
        switch topic {
        case "dividend": return "配息與除息"
        case "fees": return "費用"
        case "price": return "淨值與市價"
        case "index": return "指數與成分股"
        case "dca": return "定期定額"
        case "risk": return "風險與分散"
        case "bond": return "債券 ETF"
        case "trading": return "交易規則"
        case "special": return "槓桿與反向"
        default: return "ETF 小知識"
        }
    }
}

extension GameState {
    /// Today's answer, nil when today's question has not been answered.
    func quizAnswer(now: Date) -> QuizAnswer? {
        guard let lastQuiz, lastQuiz.day == Self.day(now) else { return nil }
        return lastQuiz
    }

    /// Answers today's question from the bundled bank. Nil, and nothing changes, unless `id` is today's question,
    /// `choice` is 0…3 and today's question has not been answered yet.
    mutating func answerQuiz(id: String, choice: Int, now: Date) -> QuizResult? {
        answerQuiz(id: id, choice: choice, now: now, bank: DailyQuiz.bank)
    }

    /// The same from a given bank (tests). Right or wrong, the day's training point is earned once.
    mutating func answerQuiz(id: String, choice: Int, now: Date, bank: [QuizQuestion]) -> QuizResult? {
        guard let question = DailyQuiz.question(for: now, bank: bank), question.id == id,
              (0...3).contains(choice), choice < question.choices.count,
              quizAnswer(now: now) == nil else { return nil }
        let day = Self.day(now)
        let correct = choice == question.answer
        lastQuiz = QuizAnswer(day: day, id: id, choice: choice, correct: correct)
        let points = earnTraining(Training.key(.quiz, day), Training.Source.quiz.points)
        return QuizResult(correct: correct, points: points, question: question)
    }
}
