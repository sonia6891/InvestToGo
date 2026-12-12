package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.Serializable

/**
 * 暱稱規則 (contract 2026-12-06 §C.2, iPhone `NicknameRules`): the same folding, characters, length and word list as the
 * server (etftogo.nickname_fold / nickname_key / nickname_problem), so the sheet can say what is wrong while the person
 * types. The server checks again and has the final say. Everything works code point by code point, as the SQL does.
 * The words live in App/Battle/nickname-blocklist.json (copied into the app's assets); [load] reads them.
 */
object NicknameRules {
    enum class Problem { NICKNAME_CHARS, NICKNAME_LENGTH, NICKNAME_BLOCKED }

    const val minLength = 2
    const val maxLength = 10

    @Serializable
    data class Blocklist(val version: Int = 1, val contains: List<String> = emptyList(), val exact: List<String> = emptyList())

    /** The bundled list; empty until [load] (the server still checks every nickname). */
    @Volatile var words: Blocklist = Blocklist()
        private set

    /** Reads nickname-blocklist.json; an unreadable file leaves the list empty, as on iPhone. */
    fun load(bytes: ByteArray?) {
        words = bytes?.let { runCatching { CoreJson.json.decodeFromString(Blocklist.serializer(), it.decodeToString()) }.getOrNull() } ?: Blocklist()
    }

    private fun codePoints(text: String): IntArray = text.codePoints().toArray()
    private fun fromCodePoints(points: List<Int>): String = String(points.toIntArray(), 0, points.size)

    /**
     * U+3000, U+00A0 and U+2000–U+200A become a space; U+FF01–U+FF5E become their half-width ASCII; then spaces (U+0020
     * only) are trimmed at both ends and each run becomes one. Nothing else changes (no NFC).
     */
    fun fold(raw: String): String {
        val out = ArrayList<Int>()
        var pendingSpace = false
        for (cp in codePoints(raw)) {
            val mapped = normalized(cp)
            if (mapped == 0x20) {
                pendingSpace = out.isNotEmpty()
                continue
            }
            if (pendingSpace) { out += 0x20; pendingSpace = false }
            out += mapped
        }
        return fromCodePoints(out)
    }

    private fun normalized(cp: Int): Int {
        if (cp == 0x3000 || cp == 0x00A0 || cp in 0x2000..0x200A) return 0x20
        if (cp in 0xFF01..0xFF5E) return cp - 0xFEE0
        return cp
    }

    /** A–Z lowered (never by locale); the other printable ASCII that is not a letter or a digit, and U+00B7, removed. */
    fun key(text: String): String {
        val out = ArrayList<Int>()
        for (cp in codePoints(text)) {
            if (cp in 0x41..0x5A) { out += cp + 0x20; continue }
            if (dropped(cp)) continue
            out += cp
        }
        return fromCodePoints(out)
    }

    private fun dropped(cp: Int): Boolean =
        cp in 0x20..0x2F || cp in 0x3A..0x40 || cp in 0x5B..0x60 || cp in 0x7B..0x7E || cp == 0xB7

    /** Folds, then checks: a character that may not be used, the length (2–10 code points), the word list. Null when fine. */
    fun problem(raw: String): Problem? {
        val folded = fold(raw)
        val points = codePoints(folded)
        if (points.any { forbidden(it) }) return Problem.NICKNAME_CHARS
        if (points.size < minLength || points.size > maxLength) return Problem.NICKNAME_LENGTH
        if (blocked(key(folded))) return Problem.NICKNAME_BLOCKED
        return null
    }

    fun message(problem: Problem): String = when (problem) {
        Problem.NICKNAME_LENGTH -> "暱稱要 2–10 個字。"
        Problem.NICKNAME_CHARS -> "暱稱裡有不能用的符號。"
        Problem.NICKNAME_BLOCKED -> "這個暱稱不能用，換一個吧。"
    }

    /** Control and invisible characters. */
    fun forbidden(cp: Int): Boolean =
        cp in 0x0000..0x001F || cp in 0x007F..0x009F || cp == 0x00AD || cp in 0x200B..0x200F || cp in 0x2028..0x202F ||
            cp in 0x205F..0x206F || cp == 0xFEFF || cp in 0xFFF0..0xFFFF

    /** A `contains` word anywhere in the key, or an `exact` word that is the whole key, compared code point by code point. */
    fun blocked(key: String, list: Blocklist = words): Boolean {
        val hay = codePoints(key)
        if (list.exact.any { codePoints(it).contentEquals(hay) }) return true
        return list.contains.any { occurs(codePoints(it), hay) }
    }

    private fun occurs(needle: IntArray, hay: IntArray): Boolean {
        if (needle.isEmpty() || needle.size > hay.size) return false
        for (start in 0..(hay.size - needle.size)) {
            var same = true
            for (i in needle.indices) if (hay[start + i] != needle[i]) { same = false; break }
            if (same) return true
        }
        return false
    }

    /** A name as a first nickname (iPhone `NicknameSheet.suggestion`): folded and cut to 10 code points. */
    fun suggestion(name: String): String {
        val folded = fold(name)
        val points = codePoints(folded)
        if (points.size <= maxLength) return folded
        return fold(fromCodePoints(points.take(maxLength)))
    }
}
