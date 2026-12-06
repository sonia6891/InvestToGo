import XCTest
@testable import PocketCore

/// 每日一題 (contract §A.13): the bank's rules, the day's question, one answer a day, and a training point right or wrong.
final class DailyQuizTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int, hour: Int = 12, minute: Int = 0) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: hour, minute: minute))!
    }

    /// Words a question must never say: advice, and the issuers' names (the bank teaches ideas, never a fund).
    private let forbidden = ["推薦", "比較好", "最好", "必買", "元大", "國泰", "富邦", "群益", "復華", "中信", "永豐", "凱基",
                             "第一金", "新光", "台新", "野村", "兆豐", "街口", "貝萊德", "摩根", "安聯", "合庫",
                             "富蘭克林", "聯博", "路博邁", "瀚亞", "元富", "國票"]

    private func question(_ id: String, answer: Int) -> QuizQuestion {
        QuizQuestion(id: id, topic: "dividend", question: "Question \(id)", choices: ["A", "B", "C", "D"], answer: answer, explain: "Why")
    }

    // MARK: The bank

    func testBankHasNinetyQuestionsTenATopic() {
        let bank = DailyQuiz.bank
        XCTAssertEqual(bank.count, 90)
        XCTAssertEqual(bank.map(\.id), (1...90).map { String(format: "q%03d", $0) })
        let byTopic = Dictionary(grouping: bank, by: \.topic)
        XCTAssertEqual(Set(byTopic.keys), Set(DailyQuiz.topics))
        XCTAssertEqual(DailyQuiz.topics.count, 9)
        for topic in DailyQuiz.topics {
            XCTAssertEqual(byTopic[topic]?.count, 10, topic)
            XCTAssertNotEqual(DailyQuiz.topicLabel(topic), DailyQuiz.topicLabel("unknown"), topic)
        }
    }

    func testEveryQuestionFollowsTheRules() {
        for q in DailyQuiz.bank {
            XCTAssertEqual(q.choices.count, 4, q.id)
            XCTAssertEqual(Set(q.choices).count, 4, "\(q.id): four different choices")
            XCTAssertTrue(q.choices.allSatisfy { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }, q.id)
            XCTAssertTrue((0...3).contains(q.answer), q.id)
            XCTAssertFalse(q.question.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, q.id)
            XCTAssertFalse(q.explain.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, q.id)
            XCTAssertLessThanOrEqual(q.question.count, 60, q.id)
            XCTAssertTrue(q.choices.allSatisfy { $0.count <= 20 }, q.id)
            XCTAssertLessThanOrEqual(q.explain.count, 80, q.id)
            let text = ([q.question, q.explain] + q.choices).joined(separator: "\n")
            XCTAssertNil(text.range(of: "[0-9]{4,6}[A-Z]?", options: .regularExpression), "\(q.id) names no fund code")
            for word in forbidden { XCTAssertFalse(text.contains(word), "\(q.id): \(word)") }
        }
    }

    func testRightAnswersAreSpreadOut() {
        let counts = Dictionary(grouping: DailyQuiz.bank, by: \.answer).mapValues(\.count)
        for index in 0...3 {
            XCTAssertTrue((15...30).contains(counts[index] ?? 0), "Answer \(index) is right \(counts[index] ?? 0) times")
        }
    }

    // MARK: The day's question

    func testDayNumbersCountTaipeiDaysFromNewYear2026() {
        XCTAssertEqual(DailyQuiz.dayNumber(date(2026, 1, 1, hour: 0)), 0)
        XCTAssertEqual(DailyQuiz.dayNumber(date(2026, 12, 6)), 339)
        XCTAssertEqual(DailyQuiz.dayNumber(date(2026, 12, 6, hour: 23, minute: 59)), 339)
        XCTAssertEqual(DailyQuiz.dayNumber(date(2026, 12, 7, hour: 0, minute: 1)), 340)
        XCTAssertEqual(DailyQuiz.dayNumber(date(2027, 1, 1)), 365)
        XCTAssertEqual(DailyQuiz.dayNumber(date(2025, 12, 31)), -1)
    }

    func testTheDaysQuestionGoesRoundTheBank() {
        XCTAssertEqual(DailyQuiz.question(for: date(2026, 12, 6))?.id, "q070")
        XCTAssertEqual(DailyQuiz.question(for: date(2026, 12, 7))?.id, "q071")
        XCTAssertEqual(DailyQuiz.question(for: date(2027, 1, 1))?.id, "q006")
        XCTAssertEqual(DailyQuiz.question(for: date(2025, 12, 31))?.id, "q090")
        XCTAssertNil(DailyQuiz.question(for: date(2026, 12, 6), bank: []))
        // Ninety days in a row ask all ninety, each once.
        let start = date(2026, 12, 6)
        let ids = (0..<90).compactMap { offset in
            GameRules.taipei.date(byAdding: .day, value: offset, to: start).flatMap { DailyQuiz.question(for: $0)?.id }
        }
        XCTAssertEqual(ids.count, 90)
        XCTAssertEqual(Set(ids).count, 90)
    }

    // MARK: Answering

    func testOneAnswerADayRightOrWrongEarnsAPoint() throws {
        let now = date(2026, 12, 6)
        let today = try XCTUnwrap(DailyQuiz.question(for: now))
        let wrong = (today.answer + 1) % 4
        var g = GameState()
        XCTAssertNil(g.quizAnswer(now: now))
        let result = try XCTUnwrap(g.answerQuiz(id: today.id, choice: wrong, now: now))
        XCTAssertFalse(result.correct)
        XCTAssertEqual(result.points, 1, "A wrong answer still earns the day's point")
        XCTAssertEqual(result.question, today)
        XCTAssertEqual(g.trainingLedger, ["train|quiz|2026-12-06": 1])
        XCTAssertEqual(g.quizAnswer(now: now), QuizAnswer(day: "2026-12-06", id: today.id, choice: wrong, correct: false))
        // Once a day: the right answer afterwards changes nothing.
        let before = g
        XCTAssertNil(g.answerQuiz(id: today.id, choice: today.answer, now: date(2026, 12, 6, hour: 23)))
        XCTAssertEqual(g.lastQuiz, before.lastQuiz)
        XCTAssertEqual(g.trainingLedger, before.trainingLedger)
        // The next day is a new question.
        let tomorrow = date(2026, 12, 7)
        XCTAssertNil(g.quizAnswer(now: tomorrow))
        let next = try XCTUnwrap(DailyQuiz.question(for: tomorrow))
        XCTAssertNotEqual(next.id, today.id)
        let second = try XCTUnwrap(g.answerQuiz(id: next.id, choice: next.answer, now: tomorrow))
        XCTAssertTrue(second.correct)
        XCTAssertEqual(second.points, 1)
        XCTAssertEqual(g.trainingEarned, 2)
        XCTAssertEqual(g.lastQuiz?.day, "2026-12-07")
    }

    func testOnlyTodaysQuestionAndARealChoice() throws {
        let now = date(2026, 12, 6)
        let today = try XCTUnwrap(DailyQuiz.question(for: now))
        var g = GameState()
        XCTAssertNil(g.answerQuiz(id: "q001", choice: 0, now: now), "Not today's question")
        XCTAssertNil(g.answerQuiz(id: today.id, choice: 4, now: now))
        XCTAssertNil(g.answerQuiz(id: today.id, choice: -1, now: now))
        XCTAssertNil(g.lastQuiz)
        XCTAssertTrue(g.trainingLedger.isEmpty)
        XCTAssertNil(g.answerQuiz(id: "q001", choice: 0, now: now, bank: []), "No bank, no question")
    }

    func testAnswersFromAGivenBank() throws {
        let bank = [question("q001", answer: 2), question("q002", answer: 0), question("q003", answer: 3)]
        let now = date(2026, 12, 6)   // day 339: 339 % 3 = 0
        var g = GameState()
        XCTAssertEqual(DailyQuiz.question(for: now, bank: bank)?.id, "q001")
        let right = try XCTUnwrap(g.answerQuiz(id: "q001", choice: 2, now: now, bank: bank))
        XCTAssertTrue(right.correct)
        XCTAssertEqual(g.lastQuiz?.correct, true)
        // A point already in the ledger for the day (another phone answered, say) is not paid again.
        var synced = GameState()
        synced.trainingLedger["train|quiz|2026-12-06"] = 1
        let again = try XCTUnwrap(synced.answerQuiz(id: "q001", choice: 1, now: now, bank: bank))
        XCTAssertFalse(again.correct)
        XCTAssertEqual(again.points, 0)
        XCTAssertEqual(synced.trainingEarned, 1)
    }

    func testAnswerJSONKeys() throws {
        let answer = QuizAnswer(day: "2026-12-06", id: "q070", choice: 1, correct: true)
        let data = try JSONEncoder().encode(answer)
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        XCTAssertEqual(Set(object.keys), ["day", "id", "choice", "correct"])
        XCTAssertEqual(try JSONDecoder().decode(QuizAnswer.self, from: data), answer)
    }
}
