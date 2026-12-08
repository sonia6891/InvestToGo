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
}
