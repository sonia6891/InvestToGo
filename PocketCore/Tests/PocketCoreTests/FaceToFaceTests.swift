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
}
