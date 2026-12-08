import XCTest
@testable import PocketCore

/// The face-to-face battle's pure protocol math (design 5.5). The shared vectors come from
/// `Scripts/face_to_face_vectors.py`, an independent Python implementation that Android reuses.
final class FaceToFaceTests: XCTestCase {
    private struct VectorFile: Decodable {
        let version: Int
        let cases: [VectorCase]
    }

    private struct VectorCase: Decodable {
        let name: String
        let deckA: [DeckCard]
        let deckB: [DeckCard]
        let nonceA: String
        let nonceB: String
        let canonicalA: String
        let canonicalB: String
        let commitA: String
        let commitB: String
        let digest: String
        let seed: String
        let battleID: String
    }

    func testVectorsMatch() throws {
        let file = try JSONDecoder().decode(VectorFile.self, from: Fixtures.data("face-to-face/vectors.json"))
        XCTAssertEqual(file.version, 1)
        XCTAssertGreaterThanOrEqual(file.cases.count, 3)
        for c in file.cases {
            XCTAssertEqual(FaceToFace.canonical(c.deckA), c.canonicalA, c.name)
            XCTAssertEqual(FaceToFace.canonical(c.deckB), c.canonicalB, c.name)
            XCTAssertEqual(FaceToFace.commitment(deck: c.deckA, nonce: c.nonceA), c.commitA, c.name)
            XCTAssertEqual(FaceToFace.commitment(deck: c.deckB, nonce: c.nonceB), c.commitB, c.name)
            XCTAssertEqual(FaceToFace.digest(nonceA: c.nonceA, nonceB: c.nonceB), c.digest, c.name)
            XCTAssertEqual(FaceToFace.seed(nonceA: c.nonceA, nonceB: c.nonceB), c.seed, c.name)
            XCTAssertEqual(FaceToFace.battleID(nonceA: c.nonceA, nonceB: c.nonceB), c.battleID, c.name)
        }
    }

    func testCanonicalSortsByOrder() {
        XCTAssertEqual(FaceToFace.canonical(Battle.demoDeckA.reversed()), FaceToFace.canonical(Battle.demoDeckA))
    }

    func testCanonicalWritesNoChoiceAsDash() {
        XCTAssertTrue(FaceToFace.canonical(Battle.demoDeckA).hasPrefix("0050,1,marketCap,1,0,0,0,0,-;"))
    }

    func testCanonicalJoinsWithSemicolonAndNoTrailingOne() {
        let text = FaceToFace.canonical(Battle.demoDeckA)
        XCTAssertEqual(text.split(separator: ";", omittingEmptySubsequences: false).count, 5)
        XCTAssertFalse(text.hasSuffix(";"))
    }

    func testCanonicalWritesTrainingAndChoice() {
        let card = DeckCard(code: "0050", order: 1, series: .marketCap, level: 10,
                            alloc: StatAllocation(atk: 4, def: 2, hp: 2, spd: 1), lv10: .boost)
        XCTAssertEqual(FaceToFace.canonical([card]), "0050,1,marketCap,10,4,2,2,1,boost")
    }

    func testSeedIsReadableByBattle() {
        let nonceA = String(repeating: "0", count: 64), nonceB = String(repeating: "f", count: 64)
        XCTAssertNotNil(Battle.seed(hex: FaceToFace.seed(nonceA: nonceA, nonceB: nonceB)))
    }

    func testBattleIDIsTheSameOnBothPhones() {
        let nonceA = String(repeating: "a", count: 64), nonceB = String(repeating: "b", count: 64)
        let id = FaceToFace.battleID(nonceA: nonceA, nonceB: nonceB)
        XCTAssertEqual(id, FaceToFace.battleID(nonceA: nonceA, nonceB: nonceB))
        XCTAssertTrue(id.hasPrefix("f2f-"))
        XCTAssertEqual(id.count, 36)
        XCTAssertNotEqual(id, FaceToFace.battleID(nonceA: nonceB, nonceB: nonceA))
    }

    func testNonceShape() {
        XCTAssertTrue(FaceToFace.isNonce(String(repeating: "a", count: 64)))
        XCTAssertTrue(FaceToFace.isNonce(String(repeating: "0", count: 64)))
        XCTAssertFalse(FaceToFace.isNonce(String(repeating: "a", count: 63)))
        XCTAssertFalse(FaceToFace.isNonce(String(repeating: "a", count: 65)))
        XCTAssertFalse(FaceToFace.isNonce(String(repeating: "A", count: 64)))
        XCTAssertFalse(FaceToFace.isNonce(String(repeating: "a", count: 63) + "g"))
    }

    func testRoomCode() {
        XCTAssertTrue(FaceToFace.roomCode("4821"))
        XCTAssertFalse(FaceToFace.roomCode("482"))
        XCTAssertFalse(FaceToFace.roomCode("48210"))
        XCTAssertFalse(FaceToFace.roomCode("48a1"))
        XCTAssertFalse(FaceToFace.roomCode("４８２１"))
    }

    func testHexIsLowercaseAndZeroPadded() {
        XCTAssertEqual(FaceToFace.hex([0x00, 0x0f, 0xab, 0xff]), "000fabff")
    }

    func testFixedProtocolValues() {
        XCTAssertEqual(FaceToFace.protocolVersion, 1)
        XCTAssertEqual(FaceToFace.serviceUUID, "886F7732-DA90-4D80-91F7-67875D9CF5D6")
        XCTAssertEqual(FaceToFace.toHostUUID, "6A4C0C44-37F6-4F2D-8770-A7436E189C12")
        XCTAssertEqual(FaceToFace.toGuestUUID, "EF8D3505-EDAF-4C0B-9B13-2F897F1B120E")
        XCTAssertEqual(FaceToFace.revealTimeout, 30)
        XCTAssertEqual(FaceToFace.maxMessageBytes, 16_384)
    }

    // MARK: - Messages and framing (design 5.3, 5.4)

    private struct FrameFile: Decodable {
        let frames: [Frame]
    }

    private struct Frame: Decodable {
        let name: String
        let message: String
        let size: Int
        let chunks: [String]
    }

    private func bytes(fromHex text: String) -> Data {
        let digits = Array(text.utf8).map { $0 <= 57 ? Int($0) - 48 : Int($0) - 87 }
        var out = [UInt8]()
        var i = 0
        while i + 1 < digits.count {
            out.append(UInt8(digits[i] * 16 + digits[i + 1]))
            i += 2
        }
        return Data(out)
    }

    private func hexString(_ data: Data) -> String {
        FaceToFace.hex(Array(data))
    }

    private func allMessages() -> [FaceToFaceMessage] {
        let nonce = String(repeating: "a", count: 64)
        return [
            .hello(version: 1, nickname: "小存"),
            .start,
            .commit(hash: String(repeating: "b", count: 64)),
            .reveal(deck: Battle.demoDeckA, nonce: nonce),
            .result(winner: .a, winsA: 3, winsB: 1),
            .again, .bye, .busy
        ]
    }

    func testEveryMessageRoundTrips() {
        let messages = allMessages()
        XCTAssertEqual(messages.count, 8)
        for message in messages {
            XCTAssertEqual(FaceToFaceMessage.decode(message.encoded()), message)
        }
    }

    func testNicknameWithQuotesBackslashAndControlCharactersRoundTrips() {
        let message = FaceToFaceMessage.hello(version: 1, nickname: "a\"b\\c\n\t\u{01}d")
        XCTAssertEqual(FaceToFaceMessage.decode(message.encoded()), message)
        XCTAssertEqual(String(data: message.encoded(), encoding: .utf8),
                       #"{"t":"hello","v":1,"nick":"a\"b\\c\n\t\u0001d"}"#)
    }

    func testEncodedKeysFollowTheDesignTable() {
        XCTAssertEqual(String(data: FaceToFaceMessage.hello(version: 1, nickname: "小存").encoded(), encoding: .utf8),
                       #"{"t":"hello","v":1,"nick":"小存"}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.start.encoded(), encoding: .utf8), #"{"t":"start"}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.commit(hash: "ab").encoded(), encoding: .utf8), #"{"t":"commit","h":"ab"}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.result(winner: .b, winsA: 1, winsB: 3).encoded(), encoding: .utf8),
                       #"{"t":"result","w":"b","wa":1,"wb":3}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.again.encoded(), encoding: .utf8), #"{"t":"again"}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.bye.encoded(), encoding: .utf8), #"{"t":"bye"}"#)
        XCTAssertEqual(String(data: FaceToFaceMessage.busy.encoded(), encoding: .utf8), #"{"t":"busy"}"#)
        let reveal = String(data: FaceToFaceMessage.reveal(deck: Battle.demoDeckA, nonce: "n").encoded(), encoding: .utf8) ?? ""
        XCTAssertTrue(reveal.hasPrefix(#"{"t":"reveal","deck":[{"#), reveal)
        XCTAssertTrue(reveal.hasSuffix(#"],"n":"n"}"#), reveal)
    }

    func testHelloWireFormat() {
        XCTAssertEqual(FaceToFaceMessage.decode(Data(#"{"t":"hello","v":1,"nick":"小存"}"#.utf8)),
                       .hello(version: 1, nickname: "小存"))
    }

    func testDecodeAcceptsAnyKeyOrder() {
        XCTAssertEqual(FaceToFaceMessage.decode(Data(#"{"nick":"x","v":2,"t":"hello"}"#.utf8)),
                       .hello(version: 2, nickname: "x"))
        XCTAssertEqual(FaceToFaceMessage.decode(Data(#"{"wb":1,"w":"b","t":"result","wa":3}"#.utf8)),
                       .result(winner: .b, winsA: 3, winsB: 1))
    }

    func testUnknownMessageIsNil() {
        for text in [#"{"t":"dance"}"#, #"{"t":"commit"}"#, "not json", "", "[]", #"{"v":1}"#,
                     #"{"t":"hello","v":1}"#, #"{"t":"hello","nick":"x"}"#,
                     #"{"t":"hello","v":"1","nick":"x"}"#, #"{"t":"hello","v":true,"nick":"x"}"#,
                     #"{"t":"hello","v":1.5,"nick":"x"}"#, #"{"t":"hello","v":1,"nick":5}"#,
                     #"{"t":"commit","h":7}"#, #"{"t":"reveal","n":"x"}"#, #"{"t":"reveal","deck":"x","n":"x"}"#,
                     #"{"t":"reveal","deck":[{"code":"0050"}],"n":"x"}"#,
                     #"{"t":"result","w":"c","wa":1,"wb":1}"#, #"{"t":"result","w":"a","wa":1}"#,
                     #"{"t":"result","w":"a","wa":"1","wb":1}"#, #"{"t":"result","w":"a","wa":true,"wb":1}"#,
                     #"{"t":5}"#] {
            XCTAssertNil(FaceToFaceMessage.decode(Data(text.utf8)), text)
        }
    }

    func testFramesMatchVectors() throws {
        let file = try JSONDecoder().decode(FrameFile.self, from: Fixtures.data("face-to-face/vectors.json"))
        XCTAssertGreaterThanOrEqual(file.frames.count, 2)
        for frame in file.frames {
            var reassembler = FaceToFaceReassembler()
            var messages = [Data]()
            for chunk in frame.chunks {
                messages += try reassembler.append(bytes(fromHex: chunk))
            }
            XCTAssertEqual(messages, [Data(frame.message.utf8)], frame.name)
            XCTAssertEqual(messages.first.flatMap { FaceToFaceMessage.decode($0) }, .hello(version: 1, nickname: "小存"), frame.name)
            XCTAssertEqual(FaceToFaceFraming.chunks(Data(frame.message.utf8), size: frame.size).map { hexString($0) },
                           frame.chunks, frame.name)
            XCTAssertEqual(FaceToFaceMessage.hello(version: 1, nickname: "小存").encoded(), Data(frame.message.utf8), frame.name)
        }
    }

    func testChunksAtTwentyAndAtMTU() throws {
        let message = FaceToFaceMessage.reveal(deck: Battle.demoDeckA, nonce: String(repeating: "c", count: 64)).encoded()
        XCTAssertGreaterThan(message.count, 185)
        for size in [20, 185] {
            let chunks = FaceToFaceFraming.chunks(message, size: size)
            XCTAssertEqual(chunks.count, (message.count + 4 + size - 1) / size)
            XCTAssertTrue(chunks.allSatisfy { $0.count <= size && !$0.isEmpty })
            var reassembler = FaceToFaceReassembler()
            var got = [Data]()
            for chunk in chunks { got += try reassembler.append(chunk) }
            XCTAssertEqual(got, [message], "size \(size)")
        }
    }

    func testTooSmallChunkSizeCountsAsTwenty() {
        let message = Data(repeating: 0x41, count: 100)
        XCTAssertEqual(FaceToFaceFraming.chunks(message, size: 4), FaceToFaceFraming.chunks(message, size: 20))
        XCTAssertEqual(FaceToFaceFraming.chunks(message, size: 0), FaceToFaceFraming.chunks(message, size: 20))
        XCTAssertEqual(FaceToFaceFraming.chunks(message, size: -3), FaceToFaceFraming.chunks(message, size: 20))
        XCTAssertEqual(FaceToFaceFraming.chunks(message, size: 5).first?.count, 5)
    }

    func testExactlyFullChunk() throws {
        // 4-byte prefix + 16 bytes = exactly one full 20-byte chunk.
        let message = Data(repeating: 0x42, count: 16)
        let chunks = FaceToFaceFraming.chunks(message, size: 20)
        XCTAssertEqual(chunks.count, 1)
        XCTAssertEqual(chunks[0].count, 20)
        var reassembler = FaceToFaceReassembler()
        XCTAssertEqual(try reassembler.append(chunks[0]), [message])
        // 36 bytes in all: one full chunk and a second, shorter one.
        let longer = FaceToFaceFraming.chunks(Data(repeating: 0x42, count: 36), size: 20)
        XCTAssertEqual(longer.map { $0.count }, [20, 20])
    }

    func testTwoMessagesInOneChunk() throws {
        let first = FaceToFaceMessage.start.encoded(), second = FaceToFaceMessage.again.encoded()
        var glued = Data()
        for message in [first, second] {
            for chunk in FaceToFaceFraming.chunks(message, size: 185) { glued.append(chunk) }
        }
        var reassembler = FaceToFaceReassembler()
        XCTAssertEqual(try reassembler.append(glued), [first, second])
    }

    func testByteAtATimeAndSplitPrefix() throws {
        let message = FaceToFaceMessage.busy.encoded()
        var reassembler = FaceToFaceReassembler()
        var got = [Data]()
        for chunk in FaceToFaceFraming.chunks(message, size: 1) { got += try reassembler.append(chunk) }
        XCTAssertEqual(got, [message])
        // Size 1 is below 5, so it was cut at 20: feed it one byte at a time explicitly.
        var single = FaceToFaceReassembler()
        var singles = [Data]()
        var whole = Data()
        for chunk in FaceToFaceFraming.chunks(message, size: 20) { whole.append(chunk) }
        for byte in whole { singles += try single.append(Data([byte])) }
        XCTAssertEqual(singles, [message])
    }

    func testOversizedLengthIsRefused() {
        var reassembler = FaceToFaceReassembler()
        XCTAssertThrowsError(try reassembler.append(Data([0xff, 0xff, 0xff, 0xff]))) { error in
            XCTAssertEqual(error as? FaceToFaceReassembler.Failure, .tooLong)
        }
        // The prefix arriving in pieces is refused as soon as it is complete.
        var split = FaceToFaceReassembler()
        XCTAssertNoThrow(try split.append(Data([0xff, 0xff])))
        XCTAssertThrowsError(try split.append(Data([0xff, 0xff])))
        // One byte past the limit is refused; exactly the limit is accepted.
        var over = FaceToFaceReassembler()
        let limit = UInt32(FaceToFace.maxMessageBytes)
        let overPrefix = [UInt8((limit + 1) >> 24 & 0xff), UInt8((limit + 1) >> 16 & 0xff), UInt8((limit + 1) >> 8 & 0xff), UInt8((limit + 1) & 0xff)]
        XCTAssertThrowsError(try over.append(Data(overPrefix)))
        var atLimit = FaceToFaceReassembler()
        let okPrefix = [UInt8(limit >> 24 & 0xff), UInt8(limit >> 16 & 0xff), UInt8(limit >> 8 & 0xff), UInt8(limit & 0xff)]
        XCTAssertNoThrow(try atLimit.append(Data(okPrefix)))
    }

    // MARK: - The match state machine (design 5.4-5.6)

    private let now = Date(timeIntervalSince1970: 1_800_000_000)
    private let nonceZero = String(repeating: "0", count: 64)
    private let nonceF = String(repeating: "f", count: 64)
    private let nonceOne = String(repeating: "1", count: 64)
    private let nonceTwo = String(repeating: "2", count: 64)

    private func match(_ side: BattleSide, nickname: String, kind: BattleKind = .faceToFace,
                       opponentName: @escaping (String) -> String = { $0 }) -> FaceToFaceMatch {
        FaceToFaceMatch(side: side, nickname: nickname, kind: kind, opponentName: opponentName)
    }

    /// Delivers each side's messages to the other, in order, until neither has anything left to send. Returns what
    /// each side sent while answering (not the messages passed in).
    @discardableResult
    private func exchange(_ a: inout FaceToFaceMatch, _ b: inout FaceToFaceMatch,
                          fromA: [FaceToFaceMessage], fromB: [FaceToFaceMessage]) -> (byA: [FaceToFaceMessage], byB: [FaceToFaceMessage]) {
        var toB = fromA, toA = fromB
        var byA = [FaceToFaceMessage](), byB = [FaceToFaceMessage]()
        var rounds = 0
        while !(toA.isEmpty && toB.isEmpty) && rounds < 20 {
            rounds += 1
            var nextToA = [FaceToFaceMessage](), nextToB = [FaceToFaceMessage]()
            for message in toB {
                let out = b.receive(message, now: now)
                nextToA += out
                byB += out
            }
            for message in toA {
                let out = a.receive(message, now: now)
                nextToB += out
                byA += out
            }
            toA = nextToA
            toB = nextToB
        }
        XCTAssertLessThan(rounds, 20, "the exchange never settled")
        return (byA, byB)
    }

    /// Two phones (A 「阿明」, B 「小存」) that have said hello and both pressed 開打: both are picking.
    private func pickingPair(kind: BattleKind = .faceToFace,
                             opponentName: @escaping (String) -> String = { $0 }) -> (FaceToFaceMatch, FaceToFaceMatch) {
        var a = match(.a, nickname: "阿明", kind: kind, opponentName: opponentName)
        var b = match(.b, nickname: "小存", kind: kind, opponentName: opponentName)
        let helloA = a.connected()
        let helloB = b.connected()
        exchange(&a, &b, fromA: helloA, fromB: helloB)
        let startA = a.tapStart()
        let startB = b.tapStart()
        exchange(&a, &b, fromA: startA, fromB: startB)
        XCTAssertEqual(a.phase, .picking)
        XCTAssertEqual(b.phase, .picking)
        return (a, b)
    }

    /// A picks the demo deck A, B the demo deck B; both press 準備好了 at the same time and every message arrives.
    private func play(_ a: inout FaceToFaceMatch, _ b: inout FaceToFaceMatch, nonceA: String, nonceB: String) {
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceA, now: now)
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceB, now: now)
        exchange(&a, &b, fromA: readyA, fromB: readyB)
    }

    private func isReveal(_ message: FaceToFaceMessage) -> Bool {
        if case .reveal = message { return true }
        return false
    }

    func testHappyPathBothRecordTheSameBattle() throws {
        let file = try JSONDecoder().decode(VectorFile.self, from: Fixtures.data("face-to-face/vectors.json"))
        let vector = file.cases[0]
        XCTAssertEqual(vector.deckA, Battle.demoDeckA)
        XCTAssertEqual(vector.deckB, Battle.demoDeckB)
        XCTAssertEqual(vector.nonceA, nonceZero)
        XCTAssertEqual(vector.nonceB, nonceF)
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: vector.nonceA, nonceB: vector.nonceB)
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        let ra = try XCTUnwrap(a.record)
        let rb = try XCTUnwrap(b.record)
        XCTAssertEqual(ra.id, vector.battleID)
        XCTAssertEqual(rb.id, vector.battleID)
        XCTAssertEqual(ra.seed, vector.seed)
        XCTAssertEqual(rb.seed, vector.seed)
        XCTAssertEqual(ra.mySide, .a)
        XCTAssertEqual(rb.mySide, .b)
        XCTAssertEqual(ra.opponent, "小存")
        XCTAssertEqual(rb.opponent, "阿明")
        XCTAssertEqual(ra.kind, .faceToFace)
        XCTAssertEqual(rb.kind, .faceToFace)
        XCTAssertEqual(ra.playedAt, now)
        XCTAssertEqual(rb.playedAt, now)
        XCTAssertEqual(ra.deckA, Battle.demoDeckA)
        XCTAssertEqual(ra.deckB, Battle.demoDeckB)
        XCTAssertEqual(rb.deckA, Battle.demoDeckA)
        XCTAssertEqual(rb.deckB, Battle.demoDeckB)
        XCTAssertFalse(ra.seen)
        XCTAssertEqual(ra.winner, rb.winner)
        XCTAssertEqual(ra.winsA, rb.winsA)
        XCTAssertEqual(ra.winsB, rb.winsB)
        let seed = try XCTUnwrap(Battle.seed(hex: vector.seed))
        let expected = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed))
        XCTAssertEqual(ra.winner, expected.winner)
        XCTAssertEqual(ra.winsA, expected.winsA)
        XCTAssertEqual(ra.winsB, expected.winsB)
        XCTAssertFalse(a.resultMismatch)
        XCTAssertFalse(b.resultMismatch)
        XCTAssertEqual(a.opponentNickname, "小存")
        XCTAssertEqual(b.opponentNickname, "阿明")
    }

    func testKindComesFromInit() throws {
        var (a, b) = pickingPair(kind: .practice)
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        XCTAssertEqual(try XCTUnwrap(a.record).kind, .practice)
        XCTAssertEqual(try XCTUnwrap(b.record).kind, .practice)
    }

    func testBothMustPressStart() {
        var a = match(.a, nickname: "阿明")
        var b = match(.b, nickname: "小存")
        let helloA = a.connected()
        XCTAssertEqual(helloA, [.hello(version: 1, nickname: "阿明")])
        let helloB = b.connected()
        let helloTwice = a.connected()
        XCTAssertEqual(helloTwice, [])
        exchange(&a, &b, fromA: helloA, fromB: helloB)
        XCTAssertEqual(a.phase, .confirming)
        XCTAssertEqual(b.phase, .confirming)
        XCTAssertEqual(a.opponentNickname, "小存")
        let startA = a.tapStart()
        XCTAssertEqual(startA, [.start])
        let secondTap = a.tapStart()
        XCTAssertEqual(secondTap, [])
        exchange(&a, &b, fromA: startA, fromB: [])
        XCTAssertEqual(a.phase, .confirming)
        XCTAssertEqual(b.phase, .confirming)
        XCTAssertTrue(b.opponentStarted)
        XCTAssertFalse(a.opponentStarted)
        let startB = b.tapStart()
        XCTAssertEqual(startB, [.start])
        XCTAssertEqual(b.phase, .picking)
        exchange(&a, &b, fromA: [], fromB: startB)
        XCTAssertEqual(a.phase, .picking)
    }

    func testOpponentNameGoesThroughTheFilter() throws {
        let filter: (String) -> String = { $0.isEmpty ? "對手" : $0 }
        var b = match(.b, nickname: "小存", opponentName: filter)
        _ = b.connected()
        let out = b.receive(.hello(version: 1, nickname: ""), now: now)
        XCTAssertEqual(out, [])
        XCTAssertEqual(b.opponentNickname, "對手")
        var (c, d) = pickingPair(opponentName: { _ in "對手" })
        play(&c, &d, nonceA: nonceZero, nonceB: nonceF)
        XCTAssertEqual(try XCTUnwrap(c.record).opponent, "對手")
        XCTAssertEqual(try XCTUnwrap(d.record).opponent, "對手")
    }

    func testRematchGivesANewBattle() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        let first = try XCTUnwrap(a.record)
        // Both press 再打一場 at once: each one's again crosses the other's while picking.
        let againA = a.tapAgain()
        let againB = b.tapAgain()
        XCTAssertEqual(againA, [.again])
        XCTAssertEqual(againB, [.again])
        XCTAssertEqual(a.phase, .picking)
        XCTAssertNil(a.record)
        XCTAssertFalse(a.opponentReady)
        XCTAssertFalse(a.resultMismatch)
        let replies = exchange(&a, &b, fromA: againA, fromB: againB)
        XCTAssertEqual(replies.byA, [])
        XCTAssertEqual(replies.byB, [])
        XCTAssertEqual(a.phase, .picking)
        XCTAssertEqual(b.phase, .picking)
        play(&a, &b, nonceA: nonceOne, nonceB: nonceTwo)
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        let ra = try XCTUnwrap(a.record)
        let rb = try XCTUnwrap(b.record)
        XCTAssertNotEqual(ra.id, first.id)
        XCTAssertEqual(ra.id, FaceToFace.battleID(nonceA: nonceOne, nonceB: nonceTwo))
        XCTAssertEqual(rb.id, ra.id)
        XCTAssertEqual(ra.seed, FaceToFace.seed(nonceA: nonceOne, nonceB: nonceTwo))
        XCTAssertEqual(rb.seed, ra.seed)
        XCTAssertEqual(ra.mySide, .a)
        XCTAssertEqual(rb.mySide, .b)
        XCTAssertEqual(ra.winner, rb.winner)
        XCTAssertEqual(ra.winsA, rb.winsA)
        XCTAssertEqual(ra.winsB, rb.winsB)
        let seed = try XCTUnwrap(Battle.seed(hex: ra.seed))
        let expected = try XCTUnwrap(Battle.simulate(deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: seed))
        XCTAssertEqual(ra.winner, expected.winner)
        XCTAssertEqual(ra.winsA, expected.winsA)
        XCTAssertEqual(ra.winsB, expected.winsB)
    }

    func testRematchWithAnEarlyCommitFromThePeer() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        let first = try XCTUnwrap(b.record)
        // A presses 再打一場 and 準備好了 while B is still on the result screen.
        let againA = a.tapAgain()
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceOne, now: now)
        XCTAssertEqual(readyA, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceOne))])
        let onAgain = b.receive(againA[0], now: now)
        let onCommit = b.receive(readyA[0], now: now)
        XCTAssertEqual(onAgain, [])
        XCTAssertEqual(onCommit, [])
        XCTAssertEqual(b.phase, .finished)
        XCTAssertEqual(b.record, first)
        // B follows: the envelope it already has counts for the new game.
        let againB = b.tapAgain()
        XCTAssertEqual(againB, [.again])
        XCTAssertEqual(b.phase, .picking)
        XCTAssertTrue(b.opponentReady)
        XCTAssertNil(b.record)
        let onAgainB = a.receive(againB[0], now: now)
        XCTAssertEqual(onAgainB, [])
        XCTAssertEqual(a.phase, .committed)
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceTwo, now: now)
        XCTAssertEqual(readyB, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckB, nonce: nonceTwo))])
        exchange(&a, &b, fromA: [], fromB: readyB)
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        let ra = try XCTUnwrap(a.record)
        let rb = try XCTUnwrap(b.record)
        XCTAssertEqual(ra.id, FaceToFace.battleID(nonceA: nonceOne, nonceB: nonceTwo))
        XCTAssertEqual(rb.id, ra.id)
        XCTAssertNotEqual(rb.id, first.id)
        XCTAssertEqual(ra.winner, rb.winner)
    }

    func testRematchWhenTheGuestIsReadyFirst() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        // B presses 再打一場 and 準備好了 while A is still on the result screen.
        let againB = b.tapAgain()
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceTwo, now: now)
        XCTAssertEqual(readyB, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckB, nonce: nonceTwo))])
        let onAgain = a.receive(againB[0], now: now)
        let onCommit = a.receive(readyB[0], now: now)
        XCTAssertEqual(onAgain + onCommit, [])
        XCTAssertEqual(a.phase, .finished)
        let againA = a.tapAgain()
        XCTAssertTrue(a.opponentReady)
        // A holds B's envelope, so it opens its deck together with its own envelope.
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceOne, now: now)
        XCTAssertEqual(readyA, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceOne)),
                                .reveal(deck: Battle.demoDeckA, nonce: nonceOne)])
        exchange(&a, &b, fromA: againA + readyA, fromB: [])
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        let ra = try XCTUnwrap(a.record)
        XCTAssertEqual(ra.id, FaceToFace.battleID(nonceA: nonceOne, nonceB: nonceTwo))
        XCTAssertEqual(try XCTUnwrap(b.record).id, ra.id)
        XCTAssertFalse(a.resultMismatch)
        XCTAssertFalse(b.resultMismatch)
    }

    func testLateResultAfterTapAgainIsIgnored() throws {
        var (a, b) = pickingPair()
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        _ = b.receive(readyA[0], now: now)
        let revealA = a.receive(readyB[0], now: now)
        let fromB = b.receive(revealA[0], now: now)
        XCTAssertEqual(b.phase, .finished)
        // B presses 再打一場 before A's result reaches it.
        let againB = b.tapAgain()
        XCTAssertEqual(againB, [.again])
        var resultA = [FaceToFaceMessage]()
        for message in fromB + againB {
            resultA += a.receive(message, now: now)
        }
        XCTAssertEqual(a.phase, .finished)
        let first = try XCTUnwrap(a.record)
        XCTAssertEqual(resultA, [.result(winner: first.winner, winsA: first.winsA, winsB: first.winsB)])
        let late = b.receive(resultA[0], now: now)
        XCTAssertEqual(late, [])
        XCTAssertEqual(b.phase, .picking)
        XCTAssertFalse(b.resultMismatch)
        XCTAssertNil(b.record)
        // The rematch completes normally on both sides.
        let againA = a.tapAgain()
        exchange(&a, &b, fromA: againA, fromB: [])
        XCTAssertEqual(a.phase, .picking)
        XCTAssertEqual(b.phase, .picking)
        play(&a, &b, nonceA: nonceOne, nonceB: nonceTwo)
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        let ra = try XCTUnwrap(a.record)
        XCTAssertEqual(ra.id, FaceToFace.battleID(nonceA: nonceOne, nonceB: nonceTwo))
        XCTAssertEqual(try XCTUnwrap(b.record).id, ra.id)
        XCTAssertFalse(a.resultMismatch)
        XCTAssertFalse(b.resultMismatch)
        // Only one late result is ignored: a second one is a protocol error.
        var (c, d) = pickingPair()
        play(&c, &d, nonceA: nonceZero, nonceB: nonceF)
        let old = try XCTUnwrap(c.record)
        _ = d.tapAgain()
        let oldResult = FaceToFaceMessage.result(winner: old.winner, winsA: old.winsA, winsB: old.winsB)
        let ignored = d.receive(oldResult, now: now)
        XCTAssertEqual(ignored, [])
        XCTAssertEqual(d.phase, .picking)
        let second = d.receive(oldResult, now: now)
        XCTAssertEqual(second, [])
        XCTAssertEqual(d.phase, .failed(.protocolError))
    }

    func testHostNeverRevealsBeforeGuestCommits() {
        var (a, b) = pickingPair()
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        XCTAssertEqual(readyA, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceZero))])
        XCTAssertEqual(a.phase, .committed)
        XCTAssertFalse(a.opponentReady)
        let answer = b.receive(readyA[0], now: now)
        XCTAssertEqual(answer, [])
        XCTAssertTrue(b.opponentReady)
        XCTAssertEqual(b.phase, .picking)
        XCTAssertFalse((readyA + answer).contains(where: isReveal))
        // Only B's envelope lets A open its deck, and B never opens first.
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        XCTAssertEqual(readyB, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckB, nonce: nonceF))])
        let afterB = a.receive(readyB[0], now: now)
        XCTAssertEqual(afterB, [.reveal(deck: Battle.demoDeckA, nonce: nonceZero)])
    }

    func testHostRevealsWithItsCommitWhenTheGuestCommittedFirst() {
        var (a, b) = pickingPair()
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        let early = a.receive(readyB[0], now: now)
        XCTAssertEqual(early, [])
        XCTAssertTrue(a.opponentReady)
        XCTAssertEqual(a.phase, .picking)
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        XCTAssertEqual(readyA, [.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceZero)),
                                .reveal(deck: Battle.demoDeckA, nonce: nonceZero)])
    }

    func testGuestRevealsOnlyAfterCheckingHost() {
        var (a, b) = pickingPair()
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        XCTAssertEqual(readyA.count, 1)
        let fromB = b.receive(readyA[0], now: now)
        let revealA = a.receive(readyB[0], now: now)
        XCTAssertEqual(revealA, [.reveal(deck: Battle.demoDeckA, nonce: nonceZero)])
        var tampered = Battle.demoDeckA
        tampered[0] = DeckCard(code: "0056", order: 1, series: .highDividend)
        XCTAssertTrue(Battle.isValid(tampered))
        let out = b.receive(.reveal(deck: tampered, nonce: nonceZero), now: now)
        XCTAssertEqual(out, [])
        XCTAssertFalse((fromB + out).contains(where: isReveal))
        XCTAssertEqual(b.phase, .failed(.deckMismatch))
        XCTAssertNil(b.record)
        // The right deck with another nonce does not open the envelope either.
        var (c, d) = pickingPair()
        let readyD = d.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        let readyC = c.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        _ = d.receive(readyC[0], now: now)
        _ = c.receive(readyD[0], now: now)
        let wrongNonce = d.receive(.reveal(deck: Battle.demoDeckA, nonce: nonceOne), now: now)
        XCTAssertEqual(wrongNonce, [])
        XCTAssertEqual(d.phase, .failed(.deckMismatch))
        XCTAssertNil(d.record)
    }

    func testEarlyRevealIsAProtocolError() {
        var (_, b) = pickingPair()
        let out = b.receive(.reveal(deck: Battle.demoDeckA, nonce: nonceZero), now: now)
        XCTAssertEqual(out, [])
        XCTAssertEqual(b.phase, .failed(.protocolError))
        // Committed, but the opponent's envelope has not come yet.
        var (_, guest) = pickingPair()
        _ = guest.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        XCTAssertEqual(guest.phase, .committed)
        let early = guest.receive(.reveal(deck: Battle.demoDeckA, nonce: nonceZero), now: now)
        XCTAssertEqual(early, [])
        XCTAssertEqual(guest.phase, .failed(.protocolError))
        XCTAssertNil(guest.record)
    }

    func testDuplicateCommitIsAProtocolError() {
        let hashA = FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceZero)
        let hashB = FaceToFace.commitment(deck: Battle.demoDeckB, nonce: nonceF)
        // Picking.
        var (_, b) = pickingPair()
        _ = b.receive(.commit(hash: hashA), now: now)
        XCTAssertEqual(b.phase, .picking)
        let second = b.receive(.commit(hash: hashA), now: now)
        XCTAssertEqual(second, [])
        XCTAssertEqual(b.phase, .failed(.protocolError))
        // Committed (the guest is still waiting for the host's reveal).
        var (_, guest) = pickingPair()
        _ = guest.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        _ = guest.receive(.commit(hash: hashA), now: now)
        XCTAssertEqual(guest.phase, .committed)
        let guestSecond = guest.receive(.commit(hash: hashA), now: now)
        XCTAssertEqual(guestSecond, [])
        XCTAssertEqual(guest.phase, .failed(.protocolError))
        // The host has already opened its deck: a second envelope does not make it open again.
        var (host, _) = pickingPair()
        _ = host.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        let opened = host.receive(.commit(hash: hashB), now: now)
        XCTAssertEqual(opened, [.reveal(deck: Battle.demoDeckA, nonce: nonceZero)])
        let hostSecond = host.receive(.commit(hash: hashB), now: now)
        XCTAssertEqual(hostSecond, [])
        XCTAssertEqual(host.phase, .failed(.protocolError))
    }

    func testMalformedCommitIsAProtocolError() {
        for hash in ["abc", String(repeating: "A", count: 64), String(repeating: "a", count: 65), ""] {
            var (_, b) = pickingPair()
            let out = b.receive(.commit(hash: hash), now: now)
            XCTAssertEqual(out, [], hash)
            XCTAssertEqual(b.phase, .failed(.protocolError), hash)
            XCTAssertFalse(b.opponentReady, hash)
        }
    }

    func testDuplicateRevealAfterFinishKeepsTheRecord() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        let recordA = try XCTUnwrap(a.record)
        let recordB = try XCTUnwrap(b.record)
        let later = now.addingTimeInterval(60)
        let outB = b.receive(.reveal(deck: Battle.demoDeckA, nonce: nonceZero), now: later)
        let outA = a.receive(.reveal(deck: Battle.demoDeckB, nonce: nonceF), now: later)
        XCTAssertEqual(outA, [])
        XCTAssertEqual(outB, [])
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        XCTAssertEqual(a.record, recordA)
        XCTAssertEqual(b.record, recordB)
    }

    func testInvalidDeckIsRefused() {
        var six = Battle.demoDeckA
        six.append(DeckCard(code: "0056", order: 6, series: .highDividend))
        var repeated = Battle.demoDeckA
        repeated[1] = DeckCard(code: "0050", order: 2, series: .marketCap)
        var overTrained = Battle.demoDeckA
        overTrained[0] = DeckCard(code: "0050", order: 1, series: .marketCap, level: 2, alloc: StatAllocation(atk: 3))
        for (name, bad) in [("six cards", six), ("repeated card", repeated), ("level 2 with 3 points", overTrained)] {
            XCTAssertFalse(Battle.isValid(bad), name)
            var (host, guest) = pickingPair()
            // This phone never sends a deck that is not valid.
            let refused = host.ready(deck: bad, nonce: nonceZero, now: now)
            XCTAssertEqual(refused, [], name)
            XCTAssertEqual(host.phase, .picking, name)
            // The envelope matches, so only the deck check can refuse it.
            _ = guest.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
            _ = guest.receive(.commit(hash: FaceToFace.commitment(deck: bad, nonce: nonceZero)), now: now)
            let out = guest.receive(.reveal(deck: bad, nonce: nonceZero), now: now)
            XCTAssertEqual(out, [], name)
            XCTAssertEqual(guest.phase, .failed(.deckMismatch), name)
            XCTAssertNil(guest.record, name)
        }
        // A nonce that is not 64 lowercase hexadecimal characters is refused the same way.
        var (_, guest) = pickingPair()
        _ = guest.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        _ = guest.receive(.commit(hash: FaceToFace.commitment(deck: Battle.demoDeckA, nonce: "abc")), now: now)
        let out = guest.receive(.reveal(deck: Battle.demoDeckA, nonce: "abc"), now: now)
        XCTAssertEqual(out, [])
        XCTAssertEqual(guest.phase, .failed(.deckMismatch))
        // This phone's own nonce must have that shape too.
        var (host, _) = pickingPair()
        let refused = host.ready(deck: Battle.demoDeckA, nonce: "abc", now: now)
        XCTAssertEqual(refused, [])
        XCTAssertEqual(host.phase, .picking)
    }

    func testVersionMismatch() {
        var a = match(.a, nickname: "阿明")
        _ = a.connected()
        let out = a.receive(.hello(version: 2, nickname: "小存"), now: now)
        XCTAssertEqual(out, [])
        XCTAssertEqual(a.phase, .failed(.versionMismatch))
        XCTAssertNil(a.opponentNickname)
        // A failed match ignores everything after.
        let later = a.receive(.start, now: now)
        XCTAssertEqual(later, [])
        let tap = a.tapStart()
        XCTAssertEqual(tap, [])
        a.disconnected()
        XCTAssertEqual(a.phase, .failed(.versionMismatch))
    }

    func testDisconnectBeforeRevealRecordsNothing() {
        var (a, b) = pickingPair()
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        _ = b.receive(readyA[0], now: now)
        let revealA = a.receive(readyB[0], now: now)
        XCTAssertEqual(revealA.count, 1)
        // A's reveal never arrives.
        a.disconnected()
        b.disconnected()
        XCTAssertEqual(a.phase, .failed(.disconnected))
        XCTAssertEqual(b.phase, .failed(.disconnected))
        XCTAssertNil(a.record)
        XCTAssertNil(b.record)
    }

    func testDisconnectAfterFinishKeepsTheRecord() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        let recordA = try XCTUnwrap(a.record)
        let recordB = try XCTUnwrap(b.record)
        a.disconnected()
        b.disconnected()
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(b.phase, .finished)
        XCTAssertEqual(a.record, recordA)
        XCTAssertEqual(b.record, recordB)
    }

    func testGuestRecordsEvenIfItsRevealIsLost() throws {
        var (a, b) = pickingPair()
        let readyA = a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        let readyB = b.ready(deck: Battle.demoDeckB, nonce: nonceF, now: now)
        _ = b.receive(readyA[0], now: now)
        let revealA = a.receive(readyB[0], now: now)
        let fromB = b.receive(revealA[0], now: now)
        XCTAssertEqual(b.phase, .finished)
        let record = try XCTUnwrap(b.record)
        XCTAssertEqual(fromB, [.reveal(deck: Battle.demoDeckB, nonce: nonceF),
                               .result(winner: record.winner, winsA: record.winsA, winsB: record.winsB)])
        // B's reveal is lost with the connection.
        a.disconnected()
        XCTAssertEqual(a.phase, .failed(.disconnected))
        XCTAssertNil(a.record)
    }

    func testResultMismatchIsFlagged() throws {
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        let record = try XCTUnwrap(a.record)
        // The same result again is fine.
        let same = a.receive(.result(winner: record.winner, winsA: record.winsA, winsB: record.winsB), now: now)
        XCTAssertEqual(same, [])
        XCTAssertFalse(a.resultMismatch)
        let other = a.receive(.result(winner: record.winner.other, winsA: record.winsB, winsB: record.winsA), now: now)
        XCTAssertEqual(other, [])
        XCTAssertTrue(a.resultMismatch)
        XCTAssertEqual(a.phase, .finished)
        XCTAssertEqual(a.record, record)
        XCTAssertFalse(b.resultMismatch)
    }

    func testBusyAndBye() throws {
        var guest = match(.b, nickname: "小存")
        _ = guest.connected()
        let busy = guest.receive(.busy, now: now)
        XCTAssertEqual(busy, [])
        XCTAssertEqual(guest.phase, .failed(.busy))
        // Bye while picking.
        var (a, b) = pickingPair()
        let bye = a.receive(.bye, now: now)
        XCTAssertEqual(bye, [])
        XCTAssertEqual(a.phase, .failed(.opponentLeft))
        let leaving = b.leave()
        XCTAssertEqual(leaving, [.bye])
        let leavingTwice = b.leave()
        XCTAssertEqual(leavingTwice, [])
        // Bye after the battle keeps the record.
        var (c, d) = pickingPair()
        play(&c, &d, nonceA: nonceZero, nonceB: nonceF)
        let kept = try XCTUnwrap(c.record)
        let byeAfter = c.receive(.bye, now: now)
        XCTAssertEqual(byeAfter, [])
        XCTAssertEqual(c.phase, .failed(.opponentLeft))
        XCTAssertEqual(c.record, kept)
        c.disconnected()
        XCTAssertEqual(c.phase, .failed(.opponentLeft))
        XCTAssertEqual(c.record, kept)
    }

    func testMessagesOutOfOrderAreProtocolErrors() {
        // Start before hello.
        var greeting = match(.a, nickname: "阿明")
        _ = greeting.connected()
        let start = greeting.receive(.start, now: now)
        XCTAssertEqual(start, [])
        XCTAssertEqual(greeting.phase, .failed(.protocolError))
        // A second hello, or a commit before both pressed 開打.
        var a = match(.a, nickname: "阿明")
        _ = a.connected()
        _ = a.receive(.hello(version: 1, nickname: "小存"), now: now)
        XCTAssertEqual(a.phase, .confirming)
        _ = a.receive(.hello(version: 1, nickname: "小存"), now: now)
        XCTAssertEqual(a.phase, .failed(.protocolError))
        var b = match(.b, nickname: "小存")
        _ = b.connected()
        _ = b.receive(.hello(version: 1, nickname: "阿明"), now: now)
        _ = b.receive(.commit(hash: nonceZero), now: now)
        XCTAssertEqual(b.phase, .failed(.protocolError))
        // A second start.
        var c = match(.b, nickname: "小存")
        _ = c.connected()
        _ = c.receive(.hello(version: 1, nickname: "阿明"), now: now)
        _ = c.receive(.start, now: now)
        XCTAssertEqual(c.phase, .confirming)
        _ = c.receive(.start, now: now)
        XCTAssertEqual(c.phase, .failed(.protocolError))
        // A result before this phone finished.
        var (_, picking) = pickingPair()
        _ = picking.receive(.result(winner: .a, winsA: 3, winsB: 0), now: now)
        XCTAssertEqual(picking.phase, .failed(.protocolError))
        // Again while picking the first game: nobody pressed 再打一場.
        var (_, first) = pickingPair()
        _ = first.receive(.again, now: now)
        XCTAssertEqual(first.phase, .failed(.protocolError))
    }

    func testOutOfOrderAfterFinishIsAProtocolError() {
        let hash = FaceToFace.commitment(deck: Battle.demoDeckA, nonce: nonceOne)
        // A commit with no again before it.
        var (a, b) = pickingPair()
        play(&a, &b, nonceA: nonceZero, nonceB: nonceF)
        _ = b.receive(.commit(hash: hash), now: now)
        XCTAssertEqual(b.phase, .failed(.protocolError))
        XCTAssertNotNil(b.record)
        // Again twice.
        var (c, d) = pickingPair()
        play(&c, &d, nonceA: nonceZero, nonceB: nonceF)
        _ = d.receive(.again, now: now)
        XCTAssertEqual(d.phase, .finished)
        _ = d.receive(.again, now: now)
        XCTAssertEqual(d.phase, .failed(.protocolError))
        // Two envelopes for the next game.
        var (e, f) = pickingPair()
        play(&e, &f, nonceA: nonceZero, nonceB: nonceF)
        _ = f.receive(.again, now: now)
        _ = f.receive(.commit(hash: hash), now: now)
        XCTAssertEqual(f.phase, .finished)
        _ = f.receive(.commit(hash: hash), now: now)
        XCTAssertEqual(f.phase, .failed(.protocolError))
        // A start after the battle.
        var (g, h) = pickingPair()
        play(&g, &h, nonceA: nonceZero, nonceB: nonceF)
        _ = h.receive(.start, now: now)
        XCTAssertEqual(h.phase, .failed(.protocolError))
    }

    func testLocalActionsInTheWrongPhaseDoNothing() {
        var a = match(.a, nickname: "阿明")
        let early = a.tapStart() + a.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now) + a.tapAgain()
        XCTAssertEqual(early, [])
        XCTAssertEqual(a.phase, .greeting)
        var (host, _) = pickingPair()
        let notFinished = host.tapAgain()
        XCTAssertEqual(notFinished, [])
        XCTAssertEqual(host.phase, .picking)
        _ = host.ready(deck: Battle.demoDeckA, nonce: nonceZero, now: now)
        let readyTwice = host.ready(deck: Battle.demoDeckA, nonce: nonceOne, now: now)
        XCTAssertEqual(readyTwice, [])
        XCTAssertEqual(host.phase, .committed)
    }
}
