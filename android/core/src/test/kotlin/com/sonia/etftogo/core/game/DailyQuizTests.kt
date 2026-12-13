package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.charCount
import com.sonia.etftogo.core.support.swiftTrimAll
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 每日一題 (contract §A.13): the bank's rules, the day's question, one answer a day, and a training point right or wrong. */
class DailyQuizTests {
    private fun date(y: Int, m: Int, d: Int, hour: Int = 12, minute: Int = 0): Instant = taipei(y, m, d, hour, minute)

    /** Words a question must never say: advice, and the issuers' names (the bank teaches ideas, never a fund). */
    private val forbidden = listOf("推薦", "比較好", "最好", "必買", "元大", "國泰", "富邦", "群益", "復華", "中信", "永豐", "凱基",
        "第一金", "新光", "台新", "野村", "兆豐", "街口", "貝萊德", "摩根", "安聯", "合庫",
        "富蘭克林", "聯博", "路博邁", "瀚亞", "元富", "國票")

    private fun question(id: String, answer: Int) =
        QuizQuestion(id = id, topic = "dividend", question = "Question $id", choices = listOf("A", "B", "C", "D"), answer = answer, explain = "Why")

    // The bank

    @Test fun bankHasNinetyQuestionsTenATopic() {
        val bank = DailyQuiz.bank
        assertEquals(90, bank.size)
        assertEquals((1..90).map { "q%03d".format(Locale.ROOT, it) }, bank.map { it.id })
        val byTopic = bank.groupBy { it.topic }
        assertEquals(DailyQuiz.topics.toSet(), byTopic.keys)
        assertEquals(9, DailyQuiz.topics.size)
        for (topic in DailyQuiz.topics) {
            assertEquals(10, byTopic[topic]?.size, topic)
            assertNotEquals(DailyQuiz.topicLabel("unknown"), DailyQuiz.topicLabel(topic), topic)
        }
    }

    @Test fun everyQuestionFollowsTheRules() {
        val code = Regex("[0-9]{4,6}[A-Z]?")
        for (q in DailyQuiz.bank) {
            assertEquals(4, q.choices.size, q.id)
            assertEquals(4, q.choices.toSet().size, "${q.id}: four different choices")
            assertTrue(q.choices.all { it.swiftTrimAll().isNotEmpty() }, q.id)
            assertTrue(q.answer in 0..3, q.id)
            assertFalse(q.question.swiftTrimAll().isEmpty(), q.id)
            assertFalse(q.explain.swiftTrimAll().isEmpty(), q.id)
            assertTrue(q.question.charCount <= 60, q.id)
            assertTrue(q.choices.all { it.charCount <= 20 }, q.id)
            assertTrue(q.explain.charCount <= 80, q.id)
            val text = (listOf(q.question, q.explain) + q.choices).joinToString("\n")
            assertNull(code.find(text), "${q.id} names no fund code")
            for (word in forbidden) assertFalse(text.contains(word), "${q.id}: $word")
        }
    }

    @Test fun rightAnswersAreSpreadOut() {
        val counts = DailyQuiz.bank.groupingBy { it.answer }.eachCount()
        for (index in 0..3) {
            assertTrue((counts[index] ?: 0) in 15..30, "Answer $index is right ${counts[index] ?: 0} times")
        }
    }

    // The day's question

    @Test fun dayNumbersCountTaipeiDaysFromNewYear2026() {
        assertEquals(0, DailyQuiz.dayNumber(date(2026, 1, 1, hour = 0)))
        assertEquals(339, DailyQuiz.dayNumber(date(2026, 12, 6)))
        assertEquals(339, DailyQuiz.dayNumber(date(2026, 12, 6, hour = 23, minute = 59)))
        assertEquals(340, DailyQuiz.dayNumber(date(2026, 12, 7, hour = 0, minute = 1)))
        assertEquals(365, DailyQuiz.dayNumber(date(2027, 1, 1)))
        assertEquals(-1, DailyQuiz.dayNumber(date(2025, 12, 31)))
    }

    @Test fun theDaysQuestionGoesRoundTheBank() {
        assertEquals("q070", DailyQuiz.question(date(2026, 12, 6))?.id)
        assertEquals("q071", DailyQuiz.question(date(2026, 12, 7))?.id)
        assertEquals("q006", DailyQuiz.question(date(2027, 1, 1))?.id)
        assertEquals("q090", DailyQuiz.question(date(2025, 12, 31))?.id)
        assertNull(DailyQuiz.question(date(2026, 12, 6), bank = emptyList()))
        // Ninety days in a row ask all ninety, each once.
        val start = date(2026, 12, 6)
        val ids = (0 until 90).mapNotNull { offset ->
            DailyQuiz.question(start.atZone(GameRules.taipei).plusDays(offset.toLong()).toInstant())?.id
        }
        assertEquals(90, ids.size)
        assertEquals(90, ids.toSet().size)
    }

    // Answering

    @Test fun oneAnswerADayRightOrWrongEarnsAPoint() {
        val now = date(2026, 12, 6)
        val today = assertNotNull(DailyQuiz.question(now))
        val wrong = (today.answer + 1) % 4
        var g = GameState()
        assertNull(g.quizAnswer(now))
        val result = g.answerQuiz(today.id, wrong, now).let { (next, r) -> g = next; assertNotNull(r) }
        assertFalse(result.correct)
        assertEquals(1, result.points, "A wrong answer still earns the day's point")
        assertEquals(today, result.question)
        assertEquals(mapOf("train|quiz|2026-12-06" to 1), g.trainingLedger)
        assertEquals(QuizAnswer(day = "2026-12-06", id = today.id, choice = wrong, correct = false), g.quizAnswer(now))
        // Once a day: the right answer afterwards changes nothing.
        val before = g
        g.answerQuiz(today.id, today.answer, date(2026, 12, 6, hour = 23)).let { (next, r) -> g = next; assertNull(r) }
        assertEquals(before.lastQuiz, g.lastQuiz)
        assertEquals(before.trainingLedger, g.trainingLedger)
        // The next day is a new question.
        val tomorrow = date(2026, 12, 7)
        assertNull(g.quizAnswer(tomorrow))
        val next = assertNotNull(DailyQuiz.question(tomorrow))
        assertNotEquals(today.id, next.id)
        val second = g.answerQuiz(next.id, next.answer, tomorrow).let { (n, r) -> g = n; assertNotNull(r) }
        assertTrue(second.correct)
        assertEquals(1, second.points)
        assertEquals(2, g.trainingEarned)
        assertEquals("2026-12-07", g.lastQuiz?.day)
    }

    @Test fun onlyTodaysQuestionAndARealChoice() {
        val now = date(2026, 12, 6)
        val today = assertNotNull(DailyQuiz.question(now))
        var g = GameState()
        g.answerQuiz("q001", 0, now).let { (next, r) -> g = next; assertNull(r, "Not today's question") }
        g.answerQuiz(today.id, 4, now).let { (next, r) -> g = next; assertNull(r) }
        g.answerQuiz(today.id, -1, now).let { (next, r) -> g = next; assertNull(r) }
        assertNull(g.lastQuiz)
        assertTrue(g.trainingLedger.isEmpty())
        g.answerQuiz("q001", 0, now, bank = emptyList()).let { (next, r) -> g = next; assertNull(r, "No bank, no question") }
    }

    @Test fun answersFromAGivenBank() {
        val bank = listOf(question("q001", answer = 2), question("q002", answer = 0), question("q003", answer = 3))
        val now = date(2026, 12, 6) // day 339: 339 % 3 = 0
        var g = GameState()
        assertEquals("q001", DailyQuiz.question(now, bank)?.id)
        val right = g.answerQuiz("q001", 2, now, bank).let { (next, r) -> g = next; assertNotNull(r) }
        assertTrue(right.correct)
        assertEquals(true, g.lastQuiz?.correct)
        // A point already in the ledger for the day (another phone answered, say) is not paid again.
        var synced = GameState(trainingLedger = mapOf("train|quiz|2026-12-06" to 1))
        val again = synced.answerQuiz("q001", 1, now, bank).let { (next, r) -> synced = next; assertNotNull(r) }
        assertFalse(again.correct)
        assertEquals(0, again.points)
        assertEquals(1, synced.trainingEarned)
    }

    @Test fun answerJSONKeys() {
        val answer = QuizAnswer(day = "2026-12-06", id = "q070", choice = 1, correct = true)
        val data = CoreJson.json.encodeToString(QuizAnswer.serializer(), answer)
        val obj = CoreJson.json.parseToJsonElement(data).jsonObject
        assertEquals(setOf("day", "id", "choice", "correct"), obj.keys)
        assertEquals(answer, CoreJson.decode(QuizAnswer.serializer(), data))
    }
}
