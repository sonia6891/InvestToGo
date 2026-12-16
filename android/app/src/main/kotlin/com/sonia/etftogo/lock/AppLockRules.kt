package com.sonia.etftogo.lock

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow

// App 上鎖 (iPhone App/Lock/AppLockRules.swift, docs/superpowers/specs/2026-11-22-app-lock-design.md): the pure rules,
// apart from the Keystore, BiometricPrompt and the screens, so they are unit tested (app/src/test/.../lock/AppLockRulesTest).

/** The app passcode: six digits from the lock's own number pad. */
object Passcode {
    const val length = 6

    /** Six ASCII digits; full-width digits (a pasted string) are not the pad's. */
    fun isValid(code: String): Boolean {
        val bytes = code.toByteArray(Charsets.UTF_8)
        return bytes.size == length && bytes.all { it in 0x30..0x39 }
    }
}

/**
 * 圖案密碼 (快速登入, iPhone `LockPattern`): a line through the dots of a 3×3 grid, numbered 0–8 row by row. At least
 * four dots, each once. Passing straight over a dot not yet used takes it in (0 → 2 also takes 1), so what is drawn and
 * what is checked are the same. Kept like the passcode: as a salted hash of its dots as digits ("0148").
 */
object LockPattern {
    const val side = 3
    const val minimum = 4

    fun isValid(dots: List<Int>): Boolean =
        dots.size in minimum..side * side && dots.toSet().size == dots.size && dots.all { it in 0 until side * side }

    fun code(dots: List<Int>): String = dots.joinToString("")

    /** The dot exactly halfway between two dots (0 and 2 → 1, 0 and 8 → 4), if there is one. */
    fun between(a: Int, b: Int): Int? {
        val ar = a / side; val ac = a % side; val br = b / side; val bc = b % side
        if ((ar + br) % 2 != 0 || (ac + bc) % 2 != 0) return null
        val middle = (ar + br) / 2 * side + (ac + bc) / 2
        return if (middle == a || middle == b) null else middle
    }

    /** [dots] with [next] added: first the unused dot it passes straight over, then [next]. Unchanged when [next] is in it. */
    fun adding(next: Int, dots: List<Int>): List<Int> {
        if (next !in 0 until side * side || next in dots) return dots
        val result = dots.toMutableList()
        val last = dots.lastOrNull()
        if (last != null) between(last, next)?.let { if (it !in dots) result += it }
        result += next
        return result
    }
}

/**
 * The only form the passcode is ever kept in: a salted, stretched SHA-256, sealed by the Android Keystore in
 * `noBackupFilesDir` (iPhone: the Keychain, this device only). Never in SharedPreferences, backups or exports.
 */
@Serializable
data class PasscodeHash(val salt: List<Int>, val digest: List<Int>, val rounds: Int) {
    /** Compared in constant time. */
    fun matches(code: String): Boolean {
        val candidate = digest(code, salt.bytes(), maxOf(rounds, 1))
        val stored = digest.bytes()
        if (candidate.size != stored.size || stored.isEmpty()) return false
        var difference = 0
        for (i in candidate.indices) difference = difference or (candidate[i].toInt() xor stored[i].toInt())
        return difference == 0
    }

    companion object {
        /** SHA-256 applied this many times (iPhone `PasscodeHash.defaultRounds`). */
        const val defaultRounds = 1_000

        fun make(code: String, salt: ByteArray = newSalt(), rounds: Int = defaultRounds): PasscodeHash =
            PasscodeHash(salt.ints(), digest(code, salt, rounds).ints(), rounds)

        /** 16 bytes from the system's secure random source. */
        fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

        fun digest(code: String, salt: ByteArray, rounds: Int): ByteArray {
            var value = sha256(salt + code.toByteArray(Charsets.UTF_8))
            for (i in 1 until rounds) value = sha256(value + salt)
            return value
        }

        private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
        private fun ByteArray.ints(): List<Int> = map { it.toInt() and 0xFF }
        private fun List<Int>.bytes(): ByteArray = ByteArray(size) { this[it].toByte() }
    }
}

/**
 * Wrong passcodes in a row (iPhone `PasscodeBackoff`): five block attempts for 30 s, and each later block is twice the
 * one before (at most an hour). A block counts five new wrong tries after it ends; tries during a block are not counted.
 * The right code (or any unlock) starts over. Kept across launches, so quitting the app does not end a block.
 */
@Serializable
data class PasscodeBackoff(val misses: Int = 0, val blocks: Int = 0, val blockedUntilMillis: Long? = null) {
    private val currentBlock: Duration get() = length(blocks)

    /** Time left in the block; never more than the block's own length, should the clock have been set back. */
    fun remaining(now: Instant): Duration {
        val until = blockedUntilMillis ?: return Duration.ZERO
        val left = Duration.ofMillis(until - now.toEpochMilli())
        return if (left.isNegative) Duration.ZERO else minOf(left, currentBlock)
    }

    fun isBlocked(now: Instant): Boolean = remaining(now) > Duration.ZERO

    /** A wrong passcode; ignored during a block. The new state, and whether this try started a block. */
    fun recordWrong(now: Instant): Pair<PasscodeBackoff, Boolean> {
        if (isBlocked(now)) return this to false
        val missed = misses + 1
        if (missed < triesPerBlock) return copy(misses = missed) to false
        val count = blocks + 1
        return PasscodeBackoff(0, count, now.toEpochMilli() + length(count).toMillis()) to true
    }

    /** The clock was set back past the block's start: the block ends at most its own length from now. */
    fun settle(now: Instant): PasscodeBackoff {
        val until = blockedUntilMillis ?: return this
        return if (until - now.toEpochMilli() > currentBlock.toMillis()) copy(blockedUntilMillis = now.toEpochMilli() + currentBlock.toMillis()) else this
    }

    companion object {
        const val triesPerBlock = 5
        val firstBlock: Duration = Duration.ofSeconds(30)
        val longestBlock: Duration = Duration.ofHours(1)

        /** The length of the `n`th block (1-based). */
        fun length(n: Int): Duration {
            if (n <= 0) return Duration.ZERO
            val seconds = firstBlock.seconds * 2.0.pow(min(n, 30) - 1)
            return Duration.ofSeconds(minOf(seconds, longestBlock.seconds.toDouble()).toLong())
        }
    }
}

object AppLockRules {
    /** Back from the background after more than this, the app locks again. */
    val grace: Duration = Duration.ofSeconds(60)

    /**
     * Whether the lock screen comes up: on every cold launch, and on a return from the background after more than
     * [grace] (`away`: null when it never went to the background). A negative time away means the clock was set back:
     * locked, rather than trusted.
     */
    fun shouldLock(lockOn: Boolean, coldLaunch: Boolean, away: Duration?): Boolean {
        if (!lockOn) return false
        if (coldLaunch) return true
        if (away == null) return false
        return away > grace || away.isNegative
    }

    /**
     * Under `--ui-testing` the lock is off unless `--lock` is passed; with it, the passcode is 123456 (and biometrics are
     * unavailable). null: the lock starts off. Outside UI tests `--lock` means nothing.
     */
    fun uiTestPasscode(arguments: List<String>): String? =
        if ("--ui-testing" in arguments && "--lock" in arguments) "123456" else null

    /** With `--lock`, `--lock-pattern` also turns on a 圖案密碼: the top row and down the right side (0-1-2-5-8). */
    fun uiTestPattern(arguments: List<String>): List<Int>? =
        if (uiTestPasscode(arguments) != null && "--lock-pattern" in arguments) listOf(0, 1, 2, 5, 8) else null

    /** The wait left in a block, rounded up: 「30 秒」, 「1 分 30 秒」, 「2 分鐘」. */
    fun waitText(left: Duration): String {
        val total = maxOf(ceil(left.toMillis() / 1000.0).toInt(), 1)
        if (total < 60) return "$total 秒"
        val minutes = total / 60
        val rest = total % 60
        return if (rest == 0) "$minutes 分鐘" else "$minutes 分 $rest 秒"
    }
}

/**
 * Entering a new passcode twice, after the current one when changing it (or turning the lock off, which asks only for
 * the current one). The current code is checked by the lock itself (with its back-off); this only says what is asked
 * next (iPhone `PasscodeSetup`).
 */
data class PasscodeSetup(val step: Step, private val first: String? = null) {
    enum class Step { CURRENT, NEW, CONFIRM }

    sealed class Outcome {
        /** The next entry is asked for. */
        data object Next : Outcome()
        /** The two entries differ: start again from the first. */
        data object Mismatch : Outcome()
        /** Both entries agree on this passcode. */
        data class Finished(val passcode: String) : Outcome()
    }

    fun currentAccepted(): PasscodeSetup = if (step == Step.CURRENT) copy(step = Step.NEW) else this

    fun enter(code: String): Pair<PasscodeSetup, Outcome> = when (step) {
        Step.CURRENT -> this to Outcome.Next
        Step.NEW -> copy(step = Step.CONFIRM, first = code) to Outcome.Next
        Step.CONFIRM -> if (code == first) this to Outcome.Finished(code) else PasscodeSetup(Step.NEW) to Outcome.Mismatch
    }

    companion object {
        fun start(askingCurrent: Boolean) = PasscodeSetup(if (askingCurrent) Step.CURRENT else Step.NEW)
    }
}
