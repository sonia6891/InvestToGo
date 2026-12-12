package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.CoreResources
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// 每日一題 (contract §A.13): one question a Taipei day, the same for everyone, from a bank of 90 that comes round
// every 90 days. The questions teach ideas and words; none names a fund or an issuer, says which fund is better, or
// quotes a figure that law changes. Answering earns a training point, right or wrong.

@Serializable
data class QuizQuestion(
    /** "q001" … "q090". */
    @Required val id: String,
    /** One of `DailyQuiz.topics`. */
    @Required val topic: String,
    @Required val question: String,
    /** Exactly four. */
    @Required val choices: List<String>,
    /** The right choice's index, 0…3. */
    @Required val answer: Int,
    @Required val explain: String,
)

@Serializable
data class QuizBank(@Required val version: Int, @Required val questions: List<QuizQuestion>)

/** The question answered today. JSON keys day, id, choice, correct. */
@Serializable
data class QuizAnswer(
    @Required val day: String,
    @Required val id: String,
    @Required val choice: Int,
    @Required val correct: Boolean,
)

data class QuizResult(
    val correct: Boolean,
    /** Training points it earned (1, or 0 when today's point was already in the ledger). */
    val points: Int,
    val question: QuizQuestion,
)

object DailyQuiz {
    /** The bundled bank (quiz-bank.json), sorted by id; empty when the file can not be read. */
    val bank: List<QuizQuestion> by lazy {
        try {
            CoreJson.decode(QuizBank.serializer(), CoreResources.read("quiz-bank.json")).questions.sortedBy { it.id }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** The topic keys, ten questions each. */
    val topics = listOf("dividend", "fees", "price", "index", "dca", "risk", "bond", "trading", "special")

    /** Taipei days since 2026-01-01 (day 0); 2026-12-06 is 339, and a day before the epoch is negative. */
    fun dayNumber(now: Instant): Int =
        ChronoUnit.DAYS.between(LocalDate.of(2026, 1, 1), now.atZone(GameRules.taipei).toLocalDate()).toInt()

    /** The day's question: the bank in id order, one a day, starting over after the last. Null when the bank is empty. */
    fun question(now: Instant, bank: List<QuizQuestion> = DailyQuiz.bank): QuizQuestion? {
        if (bank.isEmpty()) return null
        return bank[Math.floorMod(dayNumber(now), bank.size)]
    }

    fun topicLabel(topic: String): String = when (topic) {
        "dividend" -> "配息與除息"
        "fees" -> "費用"
        "price" -> "淨值與市價"
        "index" -> "指數與成分股"
        "dca" -> "定期定額"
        "risk" -> "風險與分散"
        "bond" -> "債券 ETF"
        "trading" -> "交易規則"
        "special" -> "槓桿與反向"
        else -> "ETF 小知識"
    }
}

/** Today's answer, null when today's question has not been answered. */
fun GameState.quizAnswer(now: Instant): QuizAnswer? = lastQuiz?.takeIf { it.day == gameDay(now) }

/**
 * Answers today's question (from the bundled bank unless one is given). Null, and nothing changes, unless `id` is
 * today's question, `choice` is 0…3 and today's question has not been answered yet. Right or wrong, the day's
 * training point is earned once.
 */
fun GameState.answerQuiz(id: String, choice: Int, now: Instant, bank: List<QuizQuestion> = DailyQuiz.bank): Pair<GameState, QuizResult?> {
    val question = DailyQuiz.question(now, bank)
    if (question == null || question.id != id || choice !in 0..3 || choice >= question.choices.size || quizAnswer(now) != null) {
        return this to null
    }
    val day = gameDay(now)
    val correct = choice == question.answer
    val (game, points) = copy(lastQuiz = QuizAnswer(day, id, choice, correct))
        .earnTraining(Training.key(Training.Source.QUIZ, day), Training.Source.QUIZ.points)
    return game to QuizResult(correct, points, question)
}
