package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/** The face-to-face battle's wire messages (design 5.4). Each message is a UTF-8 JSON object with a `t` key. */
sealed class FaceToFaceMessage {
    data class Hello(val version: Int, val nickname: String) : FaceToFaceMessage()
    data object Start : FaceToFaceMessage()
    data class Commit(val hash: String) : FaceToFaceMessage()
    data class Reveal(val deck: List<DeckCard>, val nonce: String) : FaceToFaceMessage()
    data class Result(val winner: BattleSide, val winsA: Int, val winsB: Int) : FaceToFaceMessage()
    data object Again : FaceToFaceMessage()
    data object Bye : FaceToFaceMessage()
    data object Busy : FaceToFaceMessage()

    /**
     * The JSON text, keys in the design's order (`t` first), no spaces, non-ASCII written as raw UTF-8. Assembled by hand
     * so the bytes are exactly iPhone's (and Scripts/face_to_face_vectors.py's).
     */
    fun encoded(): ByteArray {
        val text = when (this) {
            is Hello -> "{\"t\":\"hello\",\"v\":$version,\"nick\":${quoted(nickname)}}"
            Start -> "{\"t\":\"start\"}"
            is Commit -> "{\"t\":\"commit\",\"h\":${quoted(hash)}}"
            is Reveal -> "{\"t\":\"reveal\",\"deck\":${deckJSON(deck)},\"n\":${quoted(nonce)}}"
            is Result -> "{\"t\":\"result\",\"w\":${quoted(winner.rawValue)},\"wa\":$winsA,\"wb\":$winsB}"
            Again -> "{\"t\":\"again\"}"
            Bye -> "{\"t\":\"bye\"}"
            Busy -> "{\"t\":\"busy\"}"
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    companion object {
        /** Any key order is accepted; a missing or mistyped field, an unknown `t`, or text that is not a JSON object gives null. */
        fun decode(data: ByteArray): FaceToFaceMessage? = try {
            val obj = CoreJson.json.parseToJsonElement(CoreJson.utf8(data)) as? JsonObject
            obj?.let(::read)
        } catch (_: Exception) {
            null
        }

        /** Every field is optional so one shape reads every message, but a value of the wrong type fails the whole message. */
        private fun read(obj: JsonObject): FaceToFaceMessage? {
            fun <T> field(key: String, serializer: KSerializer<T>): T? {
                val element = obj[key] ?: return null
                if (element is JsonNull) return null
                return CoreJson.decode(serializer, element)
            }
            val t = field("t", String.serializer()) ?: return null
            val v = field("v", Int.serializer())
            val nick = field("nick", String.serializer())
            val h = field("h", String.serializer())
            val deck = field("deck", ListSerializer(DeckCard.serializer()))
            val n = field("n", String.serializer())
            val w = field("w", BattleSide.serializer())
            val wa = field("wa", Int.serializer())
            val wb = field("wb", Int.serializer())
            return when (t) {
                "hello" -> if (v != null && nick != null) Hello(v, nick) else null
                "start" -> Start
                "commit" -> h?.let(::Commit)
                "reveal" -> if (deck != null && n != null) Reveal(deck, n) else null
                "result" -> if (w != null && wa != null && wb != null) Result(w, wa, wb) else null
                "again" -> Again
                "bye" -> Bye
                "busy" -> Busy
                else -> null
            }
        }

        /** The deck as iPhone's `JSONEncoder` with sorted keys writes it. */
        private fun deckJSON(deck: List<DeckCard>): String = deck.joinToString(",", "[", "]") { card ->
            val a = card.alloc
            val parts = mutableListOf(
                "\"alloc\":{\"atk\":${a.atk},\"def\":${a.def},\"hp\":${a.hp},\"spd\":${a.spd}}",
                "\"code\":${swiftQuoted(card.code)}",
                "\"level\":${card.level}",
            )
            card.lv10?.let { parts += "\"lv10\":\"${it.rawValue}\"" }
            parts += "\"order\":${card.order}"
            parts += "\"series\":\"${card.series.key}\""
            parts.joinToString(",", "{", "}")
        }

        /** A string as iPhone's `JSONEncoder` writes it: `"`, `\` and `/` escaped, control characters as `\uXXXX` or by name. */
        private fun swiftQuoted(text: String): String {
            val out = StringBuilder("\"")
            for (c in text) {
                when {
                    c == '"' -> out.append("\\\"")
                    c == '\\' -> out.append("\\\\")
                    c == '/' -> out.append("\\/")
                    c == '\n' -> out.append("\\n")
                    c == '\r' -> out.append("\\r")
                    c == '\t' -> out.append("\\t")
                    c == '\b' -> out.append("\\b")
                    c == '\u000c' -> out.append("\\f")
                    c < ' ' -> out.append("\\u%04x".format(c.code))
                    else -> out.append(c)
                }
            }
            return out.append('"').toString()
        }

        /**
         * A JSON string literal the way Python's `json.dumps(ensure_ascii=False)` writes it: `"` and `\` escaped,
         * `\n \r \t \b \f` by name, other characters below U+0020 as lowercase `\u00xx`, everything else as is.
         */
        private fun quoted(text: String): String {
            val hexDigits = "0123456789abcdef"
            val out = StringBuilder("\"")
            for (c in text) {
                val v = c.code
                when {
                    v == 0x22 -> out.append("\\\"")
                    v == 0x5c -> out.append("\\\\")
                    v == 0x0a -> out.append("\\n")
                    v == 0x0d -> out.append("\\r")
                    v == 0x09 -> out.append("\\t")
                    v == 0x08 -> out.append("\\b")
                    v == 0x0c -> out.append("\\f")
                    v < 0x20 -> out.append("\\u00").append(hexDigits[v shr 4]).append(hexDigits[v and 0x0f])
                    else -> out.append(c)
                }
            }
            return out.append('"').toString()
        }
    }
}

/** The 4-byte big-endian length in front of every message, and the cutting into Bluetooth-sized pieces (design 5.3). */
object FaceToFaceFraming {
    /** The length prefix plus the message, in pieces of at most `size` bytes (a `size` under 5 counts as 20). */
    fun chunks(message: ByteArray, size: Int): List<ByteArray> {
        val piece = if (size < 5) 20 else size
        val length = message.size
        val framed = ByteArray(message.size + 4)
        framed[0] = (length ushr 24).toByte()
        framed[1] = (length ushr 16).toByte()
        framed[2] = (length ushr 8).toByte()
        framed[3] = length.toByte()
        message.copyInto(framed, 4)
        val out = mutableListOf<ByteArray>()
        var start = 0
        while (start < framed.size) {
            val end = minOf(start + piece, framed.size)
            out += framed.copyOfRange(start, end)
            start = end
        }
        return out
    }
}

/**
 * Puts the pieces back together. A declared length over `FaceToFace.maxMessageBytes` is refused the moment the 4-byte
 * prefix is complete, before anything more is buffered.
 */
class FaceToFaceReassembler {
    class TooLong : Exception("face-to-face message too long")

    private var buffer = ByteArray(0)

    /** The messages completed by this piece: none, one or several. Throws [TooLong] for an oversized declared length. */
    fun append(chunk: ByteArray): List<ByteArray> {
        buffer += chunk
        val messages = mutableListOf<ByteArray>()
        var offset = 0
        while (buffer.size - offset >= 4) {
            val length = ((buffer[offset].toLong() and 0xff) shl 24) or ((buffer[offset + 1].toLong() and 0xff) shl 16) or
                ((buffer[offset + 2].toLong() and 0xff) shl 8) or (buffer[offset + 3].toLong() and 0xff)
            if (length > FaceToFace.maxMessageBytes) {
                buffer = ByteArray(0)
                throw TooLong()
            }
            val total = 4 + length.toInt()
            if (buffer.size - offset < total) break
            messages += buffer.copyOfRange(offset + 4, offset + total)
            offset += total
        }
        if (offset > 0) buffer = buffer.copyOfRange(offset, buffer.size)
        return messages
    }
}
