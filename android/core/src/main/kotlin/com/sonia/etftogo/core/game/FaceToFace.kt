package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.SHA256Digest

/**
 * The face-to-face (Bluetooth) battle's pure protocol math (design 5.4-5.5): the deck's canonical text, the sealed
 * envelope (commitment), the shared seed and battle id. iPhone computes the same strings; the shared vectors in
 * SharedFixtures/face-to-face/vectors.json prove it. Nothing here touches Bluetooth, the clock or the device.
 */
object FaceToFace {
    const val protocolVersion = 1
    const val serviceUUID = "886F7732-DA90-4D80-91F7-67875D9CF5D6"
    const val toHostUUID = "6A4C0C44-37F6-4F2D-8770-A7436E189C12"
    const val toGuestUUID = "EF8D3505-EDAF-4C0B-9B13-2F897F1B120E"
    /** Seconds. */
    const val revealTimeout = 30.0
    const val maxMessageBytes = 16_384

    private const val prefix = "etftogo-f2f-v1|"

    /**
     * The deck as text: cards by `order`, each `code,order,seriesKey,level,atk,def,hp,spd,lv10` (`-` when there is no
     * level-10 choice), joined with `;`.
     */
    fun canonical(deck: List<DeckCard>): String = deck.sortedBy { it.order }.joinToString(";") { card ->
        val choice = card.lv10?.rawValue ?: "-"
        "${card.code},${card.order},${card.series.key},${card.level},${card.alloc.atk},${card.alloc.def},${card.alloc.hp},${card.alloc.spd},$choice"
    }

    /** The sealed envelope: SHA-256 of `etftogo-f2f-v1|commit|<nonce>|<canonical deck>`, 64 lowercase hexadecimal characters. */
    fun commitment(deck: List<DeckCard>, nonce: String): String = sha256Hex(prefix + "commit|" + nonce + "|" + canonical(deck))

    /** SHA-256 of `etftogo-f2f-v1|seed|<nonceA>|<nonceB>`, 64 lowercase hexadecimal characters. */
    fun digest(nonceA: String, nonceB: String): String = sha256Hex(prefix + "seed|" + nonceA + "|" + nonceB)

    /** The first 16 characters of the digest: the format `Battle.seed` reads. */
    fun seed(nonceA: String, nonceB: String): String = digest(nonceA, nonceB).take(16)

    /** `f2f-` and characters 17-48 of the digest: both phones compute the same id. */
    fun battleID(nonceA: String, nonceB: String): String = "f2f-" + digest(nonceA, nonceB).drop(16).take(32)

    /** Exactly 64 lowercase hexadecimal characters. */
    fun isNonce(text: String): Boolean {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return bytes.size == 64 && bytes.all { it in 48..57 || it in 97..102 }
    }

    fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val v = byte.toInt() and 0xff
            out.append(digits[v shr 4]).append(digits[v and 0x0f])
        }
        return out.toString()
    }

    /** Exactly 4 ASCII digits (full-width digits are more than one byte each, so they do not count). */
    fun roomCode(text: String): Boolean {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return bytes.size == 4 && bytes.all { it in 48..57 }
    }

    private fun sha256Hex(text: String): String = hex(SHA256Digest.hash(text.toByteArray(Charsets.UTF_8)))
}
