package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.Fixtures
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Port of FaceToFaceTests.swift: the face-to-face battle's pure protocol math (design 5.5). The shared vectors come
 * from `Scripts/face_to_face_vectors.py`, an independent Python implementation that iPhone checks too.
 */
class FaceToFaceTests {
    private data class VectorCase(
        val name: String,
        val deckA: List<DeckCard>,
        val deckB: List<DeckCard>,
        val nonceA: String,
        val nonceB: String,
        val canonicalA: String,
        val canonicalB: String,
        val commitA: String,
        val commitB: String,
        val digest: String,
        val seed: String,
        val battleID: String,
    )

    private data class Frame(val name: String, val message: String, val size: Int, val chunks: List<String>)

    private val file: JsonObject by lazy { CoreJson.json.parseToJsonElement(Fixtures.text("face-to-face/vectors.json")).jsonObject }

    private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.deck(key: String): List<DeckCard> = CoreJson.decode(ListSerializer(DeckCard.serializer()), getValue(key))

    private val cases: List<VectorCase> by lazy {
        file.getValue("cases").jsonArray.map { element ->
            val c = element.jsonObject
            VectorCase(c.str("name"), c.deck("deckA"), c.deck("deckB"), c.str("nonceA"), c.str("nonceB"), c.str("canonicalA"),
                c.str("canonicalB"), c.str("commitA"), c.str("commitB"), c.str("digest"), c.str("seed"), c.str("battleID"))
        }
    }

    private val frames: List<Frame> by lazy {
        file.getValue("frames").jsonArray.map { element ->
            val f = element.jsonObject
            Frame(f.str("name"), f.str("message"), f.getValue("size").jsonPrimitive.int, f.getValue("chunks").jsonArray.map { it.jsonPrimitive.content })
        }
    }

    @Test fun vectorsMatch() {
        assertEquals(1, file.getValue("version").jsonPrimitive.int)
        assertTrue(cases.size >= 3)
        for (c in cases) {
            assertEquals(c.canonicalA, FaceToFace.canonical(c.deckA), c.name)
            assertEquals(c.canonicalB, FaceToFace.canonical(c.deckB), c.name)
            assertEquals(c.commitA, FaceToFace.commitment(c.deckA, c.nonceA), c.name)
            assertEquals(c.commitB, FaceToFace.commitment(c.deckB, c.nonceB), c.name)
            assertEquals(c.digest, FaceToFace.digest(c.nonceA, c.nonceB), c.name)
            assertEquals(c.seed, FaceToFace.seed(c.nonceA, c.nonceB), c.name)
            assertEquals(c.battleID, FaceToFace.battleID(c.nonceA, c.nonceB), c.name)
        }
    }

    @Test fun canonicalSortsByOrder() {
        assertEquals(FaceToFace.canonical(Battle.demoDeckA), FaceToFace.canonical(Battle.demoDeckA.reversed()))
    }

    @Test fun canonicalWritesNoChoiceAsDash() {
        assertTrue(FaceToFace.canonical(Battle.demoDeckA).startsWith("0050,1,marketCap,1,0,0,0,0,-;"))
    }

    @Test fun canonicalJoinsWithSemicolonAndNoTrailingOne() {
        val text = FaceToFace.canonical(Battle.demoDeckA)
        assertEquals(5, text.split(";").size)
        assertFalse(text.endsWith(";"))
    }

    @Test fun canonicalWritesTrainingAndChoice() {
        val card = DeckCard(code = "0050", order = 1, series = DexSeries.MARKET_CAP, level = 10,
            alloc = StatAllocation(atk = 4, def = 2, hp = 2, spd = 1), lv10 = Lv10Choice.BOOST)
        assertEquals("0050,1,marketCap,10,4,2,2,1,boost", FaceToFace.canonical(listOf(card)))
    }

    @Test fun seedIsReadableByBattle() {
        val nonceA = "0".repeat(64)
        val nonceB = "f".repeat(64)
        assertNotNull(Battle.seed(FaceToFace.seed(nonceA, nonceB)))
    }

    @Test fun battleIDIsTheSameOnBothPhones() {
        val nonceA = "a".repeat(64)
        val nonceB = "b".repeat(64)
        val id = FaceToFace.battleID(nonceA, nonceB)
        assertEquals(FaceToFace.battleID(nonceA, nonceB), id)
        assertTrue(id.startsWith("f2f-"))
        assertEquals(36, id.length)
        assertNotEquals(FaceToFace.battleID(nonceB, nonceA), id)
    }

    @Test fun nonceShape() {
        assertTrue(FaceToFace.isNonce("a".repeat(64)))
        assertTrue(FaceToFace.isNonce("0".repeat(64)))
        assertFalse(FaceToFace.isNonce("a".repeat(63)))
        assertFalse(FaceToFace.isNonce("a".repeat(65)))
        assertFalse(FaceToFace.isNonce("A".repeat(64)))
        assertFalse(FaceToFace.isNonce("a".repeat(63) + "g"))
    }

    @Test fun roomCode() {
        assertTrue(FaceToFace.roomCode("4821"))
        assertFalse(FaceToFace.roomCode("482"))
        assertFalse(FaceToFace.roomCode("48210"))
        assertFalse(FaceToFace.roomCode("48a1"))
        assertFalse(FaceToFace.roomCode("４８２１"))
    }

    @Test fun hexIsLowercaseAndZeroPadded() {
        assertEquals("000fabff", FaceToFace.hex(byteArrayOf(0x00, 0x0f, 0xab.toByte(), 0xff.toByte())))
    }

    @Test fun fixedProtocolValues() {
        assertEquals(1, FaceToFace.protocolVersion)
        assertEquals("886F7732-DA90-4D80-91F7-67875D9CF5D6", FaceToFace.serviceUUID)
        assertEquals("6A4C0C44-37F6-4F2D-8770-A7436E189C12", FaceToFace.toHostUUID)
        assertEquals("EF8D3505-EDAF-4C0B-9B13-2F897F1B120E", FaceToFace.toGuestUUID)
        assertEquals(30.0, FaceToFace.revealTimeout)
        assertEquals(16_384, FaceToFace.maxMessageBytes)
    }

    // MARK: - Messages and framing (design 5.3, 5.4)

    private fun bytes(fromHex: String): ByteArray {
        val digits = fromHex.toByteArray(Charsets.UTF_8).map { if (it <= 57) it - 48 else it - 87 }
        val out = mutableListOf<Byte>()
        var i = 0
        while (i + 1 < digits.size) {
            out += (digits[i] * 16 + digits[i + 1]).toByte()
            i += 2
        }
        return out.toByteArray()
    }

    private fun utf8(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(data: ByteArray) = data.toString(Charsets.UTF_8)
    /** `[Data]` equality: byte lists compare by content. */
    private fun List<ByteArray>.contents(): List<List<Byte>> = map { it.toList() }

    private fun allMessages(): List<FaceToFaceMessage> {
        val nonce = "a".repeat(64)
        return listOf(
            FaceToFaceMessage.Hello(1, "小存"),
            FaceToFaceMessage.Start,
            FaceToFaceMessage.Commit("b".repeat(64)),
            FaceToFaceMessage.Reveal(Battle.demoDeckA, nonce),
            FaceToFaceMessage.Result(BattleSide.A, 3, 1),
            FaceToFaceMessage.Again, FaceToFaceMessage.Bye, FaceToFaceMessage.Busy,
        )
    }

    @Test fun everyMessageRoundTrips() {
        val messages = allMessages()
        assertEquals(8, messages.size)
        for (message in messages) {
            assertEquals(message, FaceToFaceMessage.decode(message.encoded()))
        }
    }

    @Test fun nicknameWithQuotesBackslashAndControlCharactersRoundTrips() {
        val message = FaceToFaceMessage.Hello(1, "a\"b\\c\n\t\u0001d")
        assertEquals(message, FaceToFaceMessage.decode(message.encoded()))
        assertEquals("""{"t":"hello","v":1,"nick":"a\"b\\c\n\t\u0001d"}""", text(message.encoded()))
    }

    @Test fun encodedKeysFollowTheDesignTable() {
        assertEquals("""{"t":"hello","v":1,"nick":"小存"}""", text(FaceToFaceMessage.Hello(1, "小存").encoded()))
        assertEquals("""{"t":"start"}""", text(FaceToFaceMessage.Start.encoded()))
        assertEquals("""{"t":"commit","h":"ab"}""", text(FaceToFaceMessage.Commit("ab").encoded()))
        assertEquals("""{"t":"result","w":"b","wa":1,"wb":3}""", text(FaceToFaceMessage.Result(BattleSide.B, 1, 3).encoded()))
        assertEquals("""{"t":"again"}""", text(FaceToFaceMessage.Again.encoded()))
        assertEquals("""{"t":"bye"}""", text(FaceToFaceMessage.Bye.encoded()))
        assertEquals("""{"t":"busy"}""", text(FaceToFaceMessage.Busy.encoded()))
        val reveal = text(FaceToFaceMessage.Reveal(Battle.demoDeckA, "n").encoded())
        assertTrue(reveal.startsWith("""{"t":"reveal","deck":[{"""), reveal)
        assertTrue(reveal.endsWith("""],"n":"n"}"""), reveal)
    }

    @Test fun helloWireFormat() {
        assertEquals(FaceToFaceMessage.Hello(1, "小存"), FaceToFaceMessage.decode(utf8("""{"t":"hello","v":1,"nick":"小存"}""")))
    }

    @Test fun decodeAcceptsAnyKeyOrder() {
        assertEquals(FaceToFaceMessage.Hello(2, "x"), FaceToFaceMessage.decode(utf8("""{"nick":"x","v":2,"t":"hello"}""")))
        assertEquals(FaceToFaceMessage.Result(BattleSide.B, 3, 1), FaceToFaceMessage.decode(utf8("""{"wb":1,"w":"b","t":"result","wa":3}""")))
    }

    @Test fun unknownMessageIsNull() {
        for (text in listOf("""{"t":"dance"}""", """{"t":"commit"}""", "not json", "", "[]", """{"v":1}""",
            """{"t":"hello","v":1}""", """{"t":"hello","nick":"x"}""",
            """{"t":"hello","v":"1","nick":"x"}""", """{"t":"hello","v":true,"nick":"x"}""",
            """{"t":"hello","v":1.5,"nick":"x"}""", """{"t":"hello","v":1,"nick":5}""",
            """{"t":"commit","h":7}""", """{"t":"reveal","n":"x"}""", """{"t":"reveal","deck":"x","n":"x"}""",
            """{"t":"reveal","deck":[{"code":"0050"}],"n":"x"}""",
            """{"t":"result","w":"c","wa":1,"wb":1}""", """{"t":"result","w":"a","wa":1}""",
            """{"t":"result","w":"a","wa":"1","wb":1}""", """{"t":"result","w":"a","wa":true,"wb":1}""",
            """{"t":5}""")) {
            assertNull(FaceToFaceMessage.decode(utf8(text)), text)
        }
    }

    @Test fun framesMatchVectors() {
        assertTrue(frames.size >= 2)
        for (frame in frames) {
            val reassembler = FaceToFaceReassembler()
            val messages = mutableListOf<ByteArray>()
            for (chunk in frame.chunks) messages += reassembler.append(bytes(chunk))
            assertEquals(listOf(utf8(frame.message)).contents(), messages.contents(), frame.name)
            assertEquals(FaceToFaceMessage.Hello(1, "小存"), messages.firstOrNull()?.let { FaceToFaceMessage.decode(it) }, frame.name)
            assertEquals(frame.chunks, FaceToFaceFraming.chunks(utf8(frame.message), frame.size).map { FaceToFace.hex(it) }, frame.name)
            assertEquals(utf8(frame.message).toList(), FaceToFaceMessage.Hello(1, "小存").encoded().toList(), frame.name)
        }
    }

    @Test fun chunksAtTwentyAndAtMTU() {
        val message = FaceToFaceMessage.Reveal(Battle.demoDeckA, "c".repeat(64)).encoded()
        assertTrue(message.size > 185)
        for (size in listOf(20, 185)) {
            val chunks = FaceToFaceFraming.chunks(message, size)
            assertEquals((message.size + 4 + size - 1) / size, chunks.size)
            assertTrue(chunks.all { it.size <= size && it.isNotEmpty() })
            val reassembler = FaceToFaceReassembler()
            val got = mutableListOf<ByteArray>()
            for (chunk in chunks) got += reassembler.append(chunk)
            assertEquals(listOf(message).contents(), got.contents(), "size $size")
        }
    }

    @Test fun tooSmallChunkSizeCountsAsTwenty() {
        val message = ByteArray(100) { 0x41 }
        val twenty = FaceToFaceFraming.chunks(message, 20).contents()
        assertEquals(twenty, FaceToFaceFraming.chunks(message, 4).contents())
        assertEquals(twenty, FaceToFaceFraming.chunks(message, 0).contents())
        assertEquals(twenty, FaceToFaceFraming.chunks(message, -3).contents())
        assertEquals(5, FaceToFaceFraming.chunks(message, 5).first().size)
    }

    @Test fun exactlyFullChunk() {
        // 4-byte prefix + 16 bytes = exactly one full 20-byte chunk.
        val message = ByteArray(16) { 0x42 }
        val chunks = FaceToFaceFraming.chunks(message, 20)
        assertEquals(1, chunks.size)
        assertEquals(20, chunks[0].size)
        val reassembler = FaceToFaceReassembler()
        assertEquals(listOf(message).contents(), reassembler.append(chunks[0]).contents())
        // 36 bytes in all: one full chunk and a second, shorter one.
        val longer = FaceToFaceFraming.chunks(ByteArray(36) { 0x42 }, 20)
        assertEquals(listOf(20, 20), longer.map { it.size })
    }

    @Test fun twoMessagesInOneChunk() {
        val first = FaceToFaceMessage.Start.encoded()
        val second = FaceToFaceMessage.Again.encoded()
        var glued = ByteArray(0)
        for (message in listOf(first, second)) {
            for (chunk in FaceToFaceFraming.chunks(message, 185)) glued += chunk
        }
        val reassembler = FaceToFaceReassembler()
        assertEquals(listOf(first, second).contents(), reassembler.append(glued).contents())
    }

    @Test fun byteAtATimeAndSplitPrefix() {
        val message = FaceToFaceMessage.Busy.encoded()
        val reassembler = FaceToFaceReassembler()
        val got = mutableListOf<ByteArray>()
        for (chunk in FaceToFaceFraming.chunks(message, 1)) got += reassembler.append(chunk)
        assertEquals(listOf(message).contents(), got.contents())
        // Size 1 is below 5, so it was cut at 20: feed it one byte at a time explicitly.
        val single = FaceToFaceReassembler()
        val singles = mutableListOf<ByteArray>()
        var whole = ByteArray(0)
        for (chunk in FaceToFaceFraming.chunks(message, 20)) whole += chunk
        for (byte in whole) singles += single.append(byteArrayOf(byte))
        assertEquals(listOf(message).contents(), singles.contents())
    }

    @Test fun oversizedLengthIsRefused() {
        val reassembler = FaceToFaceReassembler()
        assertFailsWith<FaceToFaceReassembler.TooLong> { reassembler.append(byteArrayOf(-1, -1, -1, -1)) }
        // The prefix arriving in pieces is refused as soon as it is complete.
        val split = FaceToFaceReassembler()
        split.append(byteArrayOf(-1, -1))
        assertFailsWith<FaceToFaceReassembler.TooLong> { split.append(byteArrayOf(-1, -1)) }
        // One byte past the limit is refused; exactly the limit is accepted.
        fun prefix(n: Long) = byteArrayOf((n shr 24 and 0xff).toByte(), (n shr 16 and 0xff).toByte(), (n shr 8 and 0xff).toByte(), (n and 0xff).toByte())
        val limit = FaceToFace.maxMessageBytes.toLong()
        val over = FaceToFaceReassembler()
        assertFailsWith<FaceToFaceReassembler.TooLong> { over.append(prefix(limit + 1)) }
        val atLimit = FaceToFaceReassembler()
        atLimit.append(prefix(limit))
    }

    // MARK: - The match state machine (design 5.4-5.6)

    private val now: Instant = Instant.ofEpochSecond(1_800_000_000)
    private val nonceZero = "0".repeat(64)
    private val nonceF = "f".repeat(64)
    private val nonceOne = "1".repeat(64)
    private val nonceTwo = "2".repeat(64)

    private fun match(side: BattleSide, nickname: String, kind: BattleKind = BattleKind.FACE_TO_FACE,
                      opponentName: (String) -> String = { it }): FaceToFaceMatch = FaceToFaceMatch(side, nickname, kind, opponentName)

    /**
     * Delivers each side's messages to the other, in order, until neither has anything left to send. Returns what each
     * side sent while answering (not the messages passed in).
     */
    private fun exchange(a: FaceToFaceMatch, b: FaceToFaceMatch, fromA: List<FaceToFaceMessage>, fromB: List<FaceToFaceMessage>):
        Pair<List<FaceToFaceMessage>, List<FaceToFaceMessage>> {
        var toB = fromA
        var toA = fromB
        val byA = mutableListOf<FaceToFaceMessage>()
        val byB = mutableListOf<FaceToFaceMessage>()
        var rounds = 0
        while (!(toA.isEmpty() && toB.isEmpty()) && rounds < 20) {
            rounds += 1
            val nextToA = mutableListOf<FaceToFaceMessage>()
            val nextToB = mutableListOf<FaceToFaceMessage>()
            for (message in toB) {
                val out = b.receive(message, now)
                nextToA += out
                byB += out
            }
            for (message in toA) {
                val out = a.receive(message, now)
                nextToB += out
                byA += out
            }
            toA = nextToA
            toB = nextToB
        }
        assertTrue(rounds < 20, "the exchange never settled")
        return byA to byB
    }

    /** Two phones (A 「阿明」, B 「小存」) that have said hello and both pressed 開打: both are picking. */
    private fun pickingPair(kind: BattleKind = BattleKind.FACE_TO_FACE,
                            opponentName: (String) -> String = { it }): Pair<FaceToFaceMatch, FaceToFaceMatch> {
        val a = match(BattleSide.A, "阿明", kind, opponentName)
        val b = match(BattleSide.B, "小存", kind, opponentName)
        val helloA = a.connected()
        val helloB = b.connected()
        exchange(a, b, helloA, helloB)
        val startA = a.tapStart()
        val startB = b.tapStart()
        exchange(a, b, startA, startB)
        assertEquals(FaceToFaceMatch.Phase.Picking, a.phase)
        assertEquals(FaceToFaceMatch.Phase.Picking, b.phase)
        return a to b
    }

    /** A picks the demo deck A, B the demo deck B; both press 準備好了 at the same time and every message arrives. */
    private fun play(a: FaceToFaceMatch, b: FaceToFaceMatch, nonceA: String, nonceB: String) {
        val readyA = a.ready(Battle.demoDeckA, nonceA, now)
        val readyB = b.ready(Battle.demoDeckB, nonceB, now)
        exchange(a, b, readyA, readyB)
    }

    private fun isReveal(message: FaceToFaceMessage) = message is FaceToFaceMessage.Reveal

    private val none = emptyList<FaceToFaceMessage>()

    private val picking = FaceToFaceMatch.Phase.Picking
    private val committed = FaceToFaceMatch.Phase.Committed
    private val finished = FaceToFaceMatch.Phase.Finished
    private val confirming = FaceToFaceMatch.Phase.Confirming
    private fun failed(failure: FaceToFaceFailure) = FaceToFaceMatch.Phase.Failed(failure)

    @Test fun happyPathBothRecordTheSameBattle() {
        val vector = cases[0]
        assertEquals(Battle.demoDeckA, vector.deckA)
        assertEquals(Battle.demoDeckB, vector.deckB)
        assertEquals(nonceZero, vector.nonceA)
        assertEquals(nonceF, vector.nonceB)
        val (a, b) = pickingPair()
        play(a, b, vector.nonceA, vector.nonceB)
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        val ra = assertNotNull(a.record)
        val rb = assertNotNull(b.record)
        assertEquals(vector.battleID, ra.id)
        assertEquals(vector.battleID, rb.id)
        assertEquals(vector.seed, ra.seed)
        assertEquals(vector.seed, rb.seed)
        assertEquals(BattleSide.A, ra.mySide)
        assertEquals(BattleSide.B, rb.mySide)
        assertEquals("小存", ra.opponent)
        assertEquals("阿明", rb.opponent)
        assertEquals(BattleKind.FACE_TO_FACE, ra.kind)
        assertEquals(BattleKind.FACE_TO_FACE, rb.kind)
        assertEquals(now, ra.playedAt)
        assertEquals(now, rb.playedAt)
        assertEquals(Battle.demoDeckA, ra.deckA)
        assertEquals(Battle.demoDeckB, ra.deckB)
        assertEquals(Battle.demoDeckA, rb.deckA)
        assertEquals(Battle.demoDeckB, rb.deckB)
        assertFalse(ra.seen)
        assertEquals(rb.winner, ra.winner)
        assertEquals(rb.winsA, ra.winsA)
        assertEquals(rb.winsB, ra.winsB)
        val seed = assertNotNull(Battle.seed(vector.seed))
        val expected = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, seed))
        assertEquals(expected.winner, ra.winner)
        assertEquals(expected.winsA, ra.winsA)
        assertEquals(expected.winsB, ra.winsB)
        assertFalse(a.resultMismatch)
        assertFalse(b.resultMismatch)
        assertEquals("小存", a.opponentNickname)
        assertEquals("阿明", b.opponentNickname)
    }

    @Test fun kindComesFromInit() {
        val (a, b) = pickingPair(kind = BattleKind.PRACTICE)
        play(a, b, nonceZero, nonceF)
        assertEquals(BattleKind.PRACTICE, assertNotNull(a.record).kind)
        assertEquals(BattleKind.PRACTICE, assertNotNull(b.record).kind)
    }

    @Test fun bothMustPressStart() {
        val a = match(BattleSide.A, "阿明")
        val b = match(BattleSide.B, "小存")
        val helloA = a.connected()
        assertEquals(listOf(FaceToFaceMessage.Hello(1, "阿明")), helloA)
        val helloB = b.connected()
        val helloTwice = a.connected()
        assertEquals(none, helloTwice)
        exchange(a, b, helloA, helloB)
        assertEquals(confirming, a.phase)
        assertEquals(confirming, b.phase)
        assertEquals("小存", a.opponentNickname)
        val startA = a.tapStart()
        assertEquals(listOf(FaceToFaceMessage.Start), startA)
        val secondTap = a.tapStart()
        assertEquals(none, secondTap)
        exchange(a, b, startA, emptyList())
        assertEquals(confirming, a.phase)
        assertEquals(confirming, b.phase)
        assertTrue(b.opponentStarted)
        assertFalse(a.opponentStarted)
        val startB = b.tapStart()
        assertEquals(listOf(FaceToFaceMessage.Start), startB)
        assertEquals(picking, b.phase)
        exchange(a, b, emptyList(), startB)
        assertEquals(picking, a.phase)
    }

    @Test fun opponentNameGoesThroughTheFilter() {
        val filter: (String) -> String = { if (it.isEmpty()) "對手" else it }
        val b = match(BattleSide.B, "小存", opponentName = filter)
        b.connected()
        val out = b.receive(FaceToFaceMessage.Hello(1, ""), now)
        assertEquals(none, out)
        assertEquals("對手", b.opponentNickname)
        val (c, d) = pickingPair(opponentName = { "對手" })
        play(c, d, nonceZero, nonceF)
        assertEquals("對手", assertNotNull(c.record).opponent)
        assertEquals("對手", assertNotNull(d.record).opponent)
    }

    @Test fun rematchGivesANewBattle() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        val first = assertNotNull(a.record)
        // Both press 再打一場 at once: each one's again crosses the other's while picking.
        val againA = a.tapAgain()
        val againB = b.tapAgain()
        assertEquals(listOf(FaceToFaceMessage.Again), againA)
        assertEquals(listOf(FaceToFaceMessage.Again), againB)
        assertEquals(picking, a.phase)
        assertNull(a.record)
        assertFalse(a.opponentReady)
        assertFalse(a.resultMismatch)
        val (byA, byB) = exchange(a, b, againA, againB)
        assertEquals(none, byA)
        assertEquals(none, byB)
        assertEquals(picking, a.phase)
        assertEquals(picking, b.phase)
        play(a, b, nonceOne, nonceTwo)
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        val ra = assertNotNull(a.record)
        val rb = assertNotNull(b.record)
        assertNotEquals(first.id, ra.id)
        assertEquals(FaceToFace.battleID(nonceOne, nonceTwo), ra.id)
        assertEquals(ra.id, rb.id)
        assertEquals(FaceToFace.seed(nonceOne, nonceTwo), ra.seed)
        assertEquals(ra.seed, rb.seed)
        assertEquals(BattleSide.A, ra.mySide)
        assertEquals(BattleSide.B, rb.mySide)
        assertEquals(rb.winner, ra.winner)
        assertEquals(rb.winsA, ra.winsA)
        assertEquals(rb.winsB, ra.winsB)
        val seed = assertNotNull(Battle.seed(ra.seed))
        val expected = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, seed))
        assertEquals(expected.winner, ra.winner)
        assertEquals(expected.winsA, ra.winsA)
        assertEquals(expected.winsB, ra.winsB)
    }

    @Test fun rematchWithAnEarlyCommitFromThePeer() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        val first = assertNotNull(b.record)
        // A presses 再打一場 and 準備好了 while B is still on the result screen.
        val againA = a.tapAgain()
        val readyA = a.ready(Battle.demoDeckA, nonceOne, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckA, nonceOne))), readyA)
        val onAgain = b.receive(againA[0], now)
        val onCommit = b.receive(readyA[0], now)
        assertEquals(none, onAgain)
        assertEquals(none, onCommit)
        assertEquals(finished, b.phase)
        assertEquals(first, b.record)
        // B follows: the envelope it already has counts for the new game.
        val againB = b.tapAgain()
        assertEquals(listOf(FaceToFaceMessage.Again), againB)
        assertEquals(picking, b.phase)
        assertTrue(b.opponentReady)
        assertNull(b.record)
        val onAgainB = a.receive(againB[0], now)
        assertEquals(none, onAgainB)
        assertEquals(committed, a.phase)
        val readyB = b.ready(Battle.demoDeckB, nonceTwo, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckB, nonceTwo))), readyB)
        exchange(a, b, emptyList(), readyB)
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        val ra = assertNotNull(a.record)
        val rb = assertNotNull(b.record)
        assertEquals(FaceToFace.battleID(nonceOne, nonceTwo), ra.id)
        assertEquals(ra.id, rb.id)
        assertNotEquals(first.id, rb.id)
        assertEquals(rb.winner, ra.winner)
    }

    @Test fun rematchWhenTheGuestIsReadyFirst() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        // B presses 再打一場 and 準備好了 while A is still on the result screen.
        val againB = b.tapAgain()
        val readyB = b.ready(Battle.demoDeckB, nonceTwo, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckB, nonceTwo))), readyB)
        val onAgain = a.receive(againB[0], now)
        val onCommit = a.receive(readyB[0], now)
        assertEquals(none, onAgain + onCommit)
        assertEquals(finished, a.phase)
        val againA = a.tapAgain()
        assertTrue(a.opponentReady)
        // A holds B's envelope, so it opens its deck together with its own envelope.
        val readyA = a.ready(Battle.demoDeckA, nonceOne, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckA, nonceOne)),
            FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceOne)), readyA)
        exchange(a, b, againA + readyA, emptyList())
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        val ra = assertNotNull(a.record)
        assertEquals(FaceToFace.battleID(nonceOne, nonceTwo), ra.id)
        assertEquals(ra.id, assertNotNull(b.record).id)
        assertFalse(a.resultMismatch)
        assertFalse(b.resultMismatch)
    }

    @Test fun lateResultAfterTapAgainIsIgnored() {
        val (a, b) = pickingPair()
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        b.receive(readyA[0], now)
        val revealA = a.receive(readyB[0], now)
        val fromB = b.receive(revealA[0], now)
        assertEquals(finished, b.phase)
        // B presses 再打一場 before A's result reaches it.
        val againB = b.tapAgain()
        assertEquals(listOf(FaceToFaceMessage.Again), againB)
        val resultA = mutableListOf<FaceToFaceMessage>()
        for (message in fromB + againB) resultA += a.receive(message, now)
        assertEquals(finished, a.phase)
        val first = assertNotNull(a.record)
        assertEquals(listOf<FaceToFaceMessage>(FaceToFaceMessage.Result(first.winner, first.winsA, first.winsB)), resultA)
        val late = b.receive(resultA[0], now)
        assertEquals(none, late)
        assertEquals(picking, b.phase)
        assertFalse(b.resultMismatch)
        assertNull(b.record)
        // The rematch completes normally on both sides.
        val againA = a.tapAgain()
        exchange(a, b, againA, emptyList())
        assertEquals(picking, a.phase)
        assertEquals(picking, b.phase)
        play(a, b, nonceOne, nonceTwo)
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        val ra = assertNotNull(a.record)
        assertEquals(FaceToFace.battleID(nonceOne, nonceTwo), ra.id)
        assertEquals(ra.id, assertNotNull(b.record).id)
        assertFalse(a.resultMismatch)
        assertFalse(b.resultMismatch)
        // Only one late result is ignored: a second one is a protocol error.
        val (c, d) = pickingPair()
        play(c, d, nonceZero, nonceF)
        val old = assertNotNull(c.record)
        d.tapAgain()
        val oldResult = FaceToFaceMessage.Result(old.winner, old.winsA, old.winsB)
        val ignored = d.receive(oldResult, now)
        assertEquals(none, ignored)
        assertEquals(picking, d.phase)
        val second = d.receive(oldResult, now)
        assertEquals(none, second)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), d.phase)
    }

    @Test fun hostNeverRevealsBeforeGuestCommits() {
        val (a, b) = pickingPair()
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckA, nonceZero))), readyA)
        assertEquals(committed, a.phase)
        assertFalse(a.opponentReady)
        val answer = b.receive(readyA[0], now)
        assertEquals(none, answer)
        assertTrue(b.opponentReady)
        assertEquals(picking, b.phase)
        assertFalse((readyA + answer).any(::isReveal))
        // Only B's envelope lets A open its deck, and B never opens first.
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckB, nonceF))), readyB)
        val afterB = a.receive(readyB[0], now)
        assertEquals(listOf(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero)), afterB)
    }

    @Test fun hostRevealsWithItsCommitWhenTheGuestCommittedFirst() {
        val (a, b) = pickingPair()
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        val early = a.receive(readyB[0], now)
        assertEquals(none, early)
        assertTrue(a.opponentReady)
        assertEquals(picking, a.phase)
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        assertEquals(listOf(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckA, nonceZero)),
            FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero)), readyA)
    }

    @Test fun guestRevealsOnlyAfterCheckingHost() {
        val (a, b) = pickingPair()
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        assertEquals(1, readyA.size)
        val fromB = b.receive(readyA[0], now)
        val revealA = a.receive(readyB[0], now)
        assertEquals(listOf(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero)), revealA)
        val tampered = Battle.demoDeckA.toMutableList()
        tampered[0] = DeckCard(code = "0056", order = 1, series = DexSeries.HIGH_DIVIDEND)
        assertTrue(Battle.isValid(tampered))
        val out = b.receive(FaceToFaceMessage.Reveal(tampered, nonceZero), now)
        assertEquals(none, out)
        assertFalse((fromB + out).any(::isReveal))
        assertEquals(failed(FaceToFaceFailure.DECK_MISMATCH), b.phase)
        assertNull(b.record)
        // The right deck with another nonce does not open the envelope either.
        val (c, d) = pickingPair()
        val readyD = d.ready(Battle.demoDeckB, nonceF, now)
        val readyC = c.ready(Battle.demoDeckA, nonceZero, now)
        d.receive(readyC[0], now)
        c.receive(readyD[0], now)
        val wrongNonce = d.receive(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceOne), now)
        assertEquals(none, wrongNonce)
        assertEquals(failed(FaceToFaceFailure.DECK_MISMATCH), d.phase)
        assertNull(d.record)
    }

    @Test fun earlyRevealIsAProtocolError() {
        val (_, b) = pickingPair()
        val out = b.receive(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero), now)
        assertEquals(none, out)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), b.phase)
        // Committed, but the opponent's envelope has not come yet.
        val (_, guest) = pickingPair()
        guest.ready(Battle.demoDeckB, nonceF, now)
        assertEquals(committed, guest.phase)
        val early = guest.receive(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero), now)
        assertEquals(none, early)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), guest.phase)
        assertNull(guest.record)
    }

    @Test fun duplicateCommitIsAProtocolError() {
        val hashA = FaceToFace.commitment(Battle.demoDeckA, nonceZero)
        val hashB = FaceToFace.commitment(Battle.demoDeckB, nonceF)
        // Picking.
        val (_, b) = pickingPair()
        b.receive(FaceToFaceMessage.Commit(hashA), now)
        assertEquals(picking, b.phase)
        val second = b.receive(FaceToFaceMessage.Commit(hashA), now)
        assertEquals(none, second)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), b.phase)
        // Committed (the guest is still waiting for the host's reveal).
        val (_, guest) = pickingPair()
        guest.ready(Battle.demoDeckB, nonceF, now)
        guest.receive(FaceToFaceMessage.Commit(hashA), now)
        assertEquals(committed, guest.phase)
        val guestSecond = guest.receive(FaceToFaceMessage.Commit(hashA), now)
        assertEquals(none, guestSecond)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), guest.phase)
        // The host has already opened its deck: a second envelope does not make it open again.
        val (host, _) = pickingPair()
        host.ready(Battle.demoDeckA, nonceZero, now)
        val opened = host.receive(FaceToFaceMessage.Commit(hashB), now)
        assertEquals(listOf(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero)), opened)
        val hostSecond = host.receive(FaceToFaceMessage.Commit(hashB), now)
        assertEquals(none, hostSecond)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), host.phase)
    }

    @Test fun malformedCommitIsAProtocolError() {
        for (hash in listOf("abc", "A".repeat(64), "a".repeat(65), "")) {
            val (_, b) = pickingPair()
            val out = b.receive(FaceToFaceMessage.Commit(hash), now)
            assertEquals(none, out, hash)
            assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), b.phase, hash)
            assertFalse(b.opponentReady, hash)
        }
    }

    @Test fun duplicateRevealAfterFinishKeepsTheRecord() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        val recordA = assertNotNull(a.record)
        val recordB = assertNotNull(b.record)
        val later = now.plusSeconds(60)
        val outB = b.receive(FaceToFaceMessage.Reveal(Battle.demoDeckA, nonceZero), later)
        val outA = a.receive(FaceToFaceMessage.Reveal(Battle.demoDeckB, nonceF), later)
        assertEquals(none, outA)
        assertEquals(none, outB)
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        assertEquals(recordA, a.record)
        assertEquals(recordB, b.record)
    }

    @Test fun invalidDeckIsRefused() {
        val six = Battle.demoDeckA + DeckCard(code = "0056", order = 6, series = DexSeries.HIGH_DIVIDEND)
        val repeated = Battle.demoDeckA.toMutableList().also { it[1] = DeckCard(code = "0050", order = 2, series = DexSeries.MARKET_CAP) }
        val overTrained = Battle.demoDeckA.toMutableList().also {
            it[0] = DeckCard(code = "0050", order = 1, series = DexSeries.MARKET_CAP, level = 2, alloc = StatAllocation(atk = 3))
        }
        for ((name, bad) in listOf("six cards" to six, "repeated card" to repeated, "level 2 with 3 points" to overTrained)) {
            assertFalse(Battle.isValid(bad), name)
            val (host, guest) = pickingPair()
            // This phone never sends a deck that is not valid.
            val refused = host.ready(bad, nonceZero, now)
            assertEquals(none, refused, name)
            assertEquals(picking, host.phase, name)
            // The envelope matches, so only the deck check can refuse it.
            guest.ready(Battle.demoDeckB, nonceF, now)
            guest.receive(FaceToFaceMessage.Commit(FaceToFace.commitment(bad, nonceZero)), now)
            val out = guest.receive(FaceToFaceMessage.Reveal(bad, nonceZero), now)
            assertEquals(none, out, name)
            assertEquals(failed(FaceToFaceFailure.DECK_MISMATCH), guest.phase, name)
            assertNull(guest.record, name)
        }
        // A nonce that is not 64 lowercase hexadecimal characters is refused the same way.
        val (_, guest) = pickingPair()
        guest.ready(Battle.demoDeckB, nonceF, now)
        guest.receive(FaceToFaceMessage.Commit(FaceToFace.commitment(Battle.demoDeckA, "abc")), now)
        val out = guest.receive(FaceToFaceMessage.Reveal(Battle.demoDeckA, "abc"), now)
        assertEquals(none, out)
        assertEquals(failed(FaceToFaceFailure.DECK_MISMATCH), guest.phase)
        // This phone's own nonce must have that shape too.
        val (host, _) = pickingPair()
        val refused = host.ready(Battle.demoDeckA, "abc", now)
        assertEquals(none, refused)
        assertEquals(picking, host.phase)
    }

    @Test fun versionMismatch() {
        val a = match(BattleSide.A, "阿明")
        a.connected()
        val out = a.receive(FaceToFaceMessage.Hello(2, "小存"), now)
        assertEquals(none, out)
        assertEquals(failed(FaceToFaceFailure.VERSION_MISMATCH), a.phase)
        assertNull(a.opponentNickname)
        // A failed match ignores everything after.
        val later = a.receive(FaceToFaceMessage.Start, now)
        assertEquals(none, later)
        val tap = a.tapStart()
        assertEquals(none, tap)
        a.disconnected()
        assertEquals(failed(FaceToFaceFailure.VERSION_MISMATCH), a.phase)
    }

    @Test fun disconnectBeforeRevealRecordsNothing() {
        val (a, b) = pickingPair()
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        b.receive(readyA[0], now)
        val revealA = a.receive(readyB[0], now)
        assertEquals(1, revealA.size)
        // A's reveal never arrives.
        a.disconnected()
        b.disconnected()
        assertEquals(failed(FaceToFaceFailure.DISCONNECTED), a.phase)
        assertEquals(failed(FaceToFaceFailure.DISCONNECTED), b.phase)
        assertNull(a.record)
        assertNull(b.record)
    }

    @Test fun disconnectAfterFinishKeepsTheRecord() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        val recordA = assertNotNull(a.record)
        val recordB = assertNotNull(b.record)
        a.disconnected()
        b.disconnected()
        assertEquals(finished, a.phase)
        assertEquals(finished, b.phase)
        assertEquals(recordA, a.record)
        assertEquals(recordB, b.record)
    }

    @Test fun guestRecordsEvenIfItsRevealIsLost() {
        val (a, b) = pickingPair()
        val readyA = a.ready(Battle.demoDeckA, nonceZero, now)
        val readyB = b.ready(Battle.demoDeckB, nonceF, now)
        b.receive(readyA[0], now)
        val revealA = a.receive(readyB[0], now)
        val fromB = b.receive(revealA[0], now)
        assertEquals(finished, b.phase)
        val record = assertNotNull(b.record)
        assertEquals(listOf(FaceToFaceMessage.Reveal(Battle.demoDeckB, nonceF),
            FaceToFaceMessage.Result(record.winner, record.winsA, record.winsB)), fromB)
        // B's reveal is lost with the connection.
        a.disconnected()
        assertEquals(failed(FaceToFaceFailure.DISCONNECTED), a.phase)
        assertNull(a.record)
    }

    @Test fun resultMismatchIsFlagged() {
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        val record = assertNotNull(a.record)
        // The same result again is fine.
        val same = a.receive(FaceToFaceMessage.Result(record.winner, record.winsA, record.winsB), now)
        assertEquals(none, same)
        assertFalse(a.resultMismatch)
        val other = a.receive(FaceToFaceMessage.Result(record.winner.other, record.winsB, record.winsA), now)
        assertEquals(none, other)
        assertTrue(a.resultMismatch)
        assertEquals(finished, a.phase)
        assertEquals(record, a.record)
        assertFalse(b.resultMismatch)
    }

    @Test fun busyAndBye() {
        val guest = match(BattleSide.B, "小存")
        guest.connected()
        val busy = guest.receive(FaceToFaceMessage.Busy, now)
        assertEquals(none, busy)
        assertEquals(failed(FaceToFaceFailure.BUSY), guest.phase)
        // Bye while picking.
        val (a, b) = pickingPair()
        val bye = a.receive(FaceToFaceMessage.Bye, now)
        assertEquals(none, bye)
        assertEquals(failed(FaceToFaceFailure.OPPONENT_LEFT), a.phase)
        val leaving = b.leave()
        assertEquals(listOf(FaceToFaceMessage.Bye), leaving)
        val leavingTwice = b.leave()
        assertEquals(none, leavingTwice)
        // Bye after the battle keeps the record.
        val (c, d) = pickingPair()
        play(c, d, nonceZero, nonceF)
        val kept = assertNotNull(c.record)
        val byeAfter = c.receive(FaceToFaceMessage.Bye, now)
        assertEquals(none, byeAfter)
        assertEquals(failed(FaceToFaceFailure.OPPONENT_LEFT), c.phase)
        assertEquals(kept, c.record)
        c.disconnected()
        assertEquals(failed(FaceToFaceFailure.OPPONENT_LEFT), c.phase)
        assertEquals(kept, c.record)
    }

    @Test fun messagesOutOfOrderAreProtocolErrors() {
        // Start before hello.
        val greeting = match(BattleSide.A, "阿明")
        greeting.connected()
        val start = greeting.receive(FaceToFaceMessage.Start, now)
        assertEquals(none, start)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), greeting.phase)
        // A second hello, or a commit before both pressed 開打.
        val a = match(BattleSide.A, "阿明")
        a.connected()
        a.receive(FaceToFaceMessage.Hello(1, "小存"), now)
        assertEquals(confirming, a.phase)
        a.receive(FaceToFaceMessage.Hello(1, "小存"), now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), a.phase)
        val b = match(BattleSide.B, "小存")
        b.connected()
        b.receive(FaceToFaceMessage.Hello(1, "阿明"), now)
        b.receive(FaceToFaceMessage.Commit(nonceZero), now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), b.phase)
        // A second start.
        val c = match(BattleSide.B, "小存")
        c.connected()
        c.receive(FaceToFaceMessage.Hello(1, "阿明"), now)
        c.receive(FaceToFaceMessage.Start, now)
        assertEquals(confirming, c.phase)
        c.receive(FaceToFaceMessage.Start, now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), c.phase)
        // A result before this phone finished.
        val (_, pickingGuest) = pickingPair()
        pickingGuest.receive(FaceToFaceMessage.Result(BattleSide.A, 3, 0), now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), pickingGuest.phase)
        // Again while picking the first game: nobody pressed 再打一場.
        val (_, first) = pickingPair()
        first.receive(FaceToFaceMessage.Again, now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), first.phase)
    }

    @Test fun outOfOrderAfterFinishIsAProtocolError() {
        val hash = FaceToFace.commitment(Battle.demoDeckA, nonceOne)
        // A commit with no again before it.
        val (a, b) = pickingPair()
        play(a, b, nonceZero, nonceF)
        b.receive(FaceToFaceMessage.Commit(hash), now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), b.phase)
        assertNotNull(b.record)
        // Again twice.
        val (c, d) = pickingPair()
        play(c, d, nonceZero, nonceF)
        d.receive(FaceToFaceMessage.Again, now)
        assertEquals(finished, d.phase)
        d.receive(FaceToFaceMessage.Again, now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), d.phase)
        // Two envelopes for the next game.
        val (e, f) = pickingPair()
        play(e, f, nonceZero, nonceF)
        f.receive(FaceToFaceMessage.Again, now)
        f.receive(FaceToFaceMessage.Commit(hash), now)
        assertEquals(finished, f.phase)
        f.receive(FaceToFaceMessage.Commit(hash), now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), f.phase)
        // A start after the battle.
        val (g, h) = pickingPair()
        play(g, h, nonceZero, nonceF)
        h.receive(FaceToFaceMessage.Start, now)
        assertEquals(failed(FaceToFaceFailure.PROTOCOL_ERROR), h.phase)
    }

    @Test fun localActionsInTheWrongPhaseDoNothing() {
        val a = match(BattleSide.A, "阿明")
        val early = a.tapStart() + a.ready(Battle.demoDeckA, nonceZero, now) + a.tapAgain()
        assertEquals(none, early)
        assertEquals(FaceToFaceMatch.Phase.Greeting, a.phase)
        val (host, _) = pickingPair()
        val notFinished = host.tapAgain()
        assertEquals(none, notFinished)
        assertEquals(picking, host.phase)
        host.ready(Battle.demoDeckA, nonceZero, now)
        val readyTwice = host.ready(Battle.demoDeckA, nonceOne, now)
        assertEquals(none, readyTwice)
        assertEquals(committed, host.phase)
    }
}
