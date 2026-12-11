import Foundation

// The face-to-face (Bluetooth) battle's pure protocol math (design 5.4-5.5): the deck's canonical text, the sealed
// envelope (commitment), the shared seed and battle id. Android computes the same strings; the shared vectors in
// SharedFixtures/face-to-face/vectors.json come from Scripts/face_to_face_vectors.py. Nothing here touches Bluetooth,
// the clock or the device.
enum FaceToFace {
    static let protocolVersion = 1
    static let serviceUUID = "886F7732-DA90-4D80-91F7-67875D9CF5D6"
    static let toHostUUID = "6A4C0C44-37F6-4F2D-8770-A7436E189C12"
    static let toGuestUUID = "EF8D3505-EDAF-4C0B-9B13-2F897F1B120E"
    static let revealTimeout: TimeInterval = 30
    static let maxMessageBytes = 16_384

    private static let prefix = "etftogo-f2f-v1|"

    /// The deck as text: cards by `order`, each `code,order,seriesKey,level,atk,def,hp,spd,lv10` (`-` when there is no
    /// level-10 choice), joined with `;`.
    static func canonical(_ deck: [DeckCard]) -> String {
        deck.sorted { $0.order < $1.order }.map { card in
            let choice = card.lv10?.rawValue ?? "-"
            return "\(card.code),\(card.order),\(card.series.key),\(card.level),\(card.alloc.atk),\(card.alloc.def),\(card.alloc.hp),\(card.alloc.spd),\(choice)"
        }.joined(separator: ";")
    }

    /// The sealed envelope: SHA-256 of `etftogo-f2f-v1|commit|<nonce>|<canonical deck>`, 64 lowercase hexadecimal characters.
    static func commitment(deck: [DeckCard], nonce: String) -> String {
        sha256Hex(prefix + "commit|" + nonce + "|" + canonical(deck))
    }

    /// SHA-256 of `etftogo-f2f-v1|seed|<nonceA>|<nonceB>`, 64 lowercase hexadecimal characters.
    static func digest(nonceA: String, nonceB: String) -> String {
        sha256Hex(prefix + "seed|" + nonceA + "|" + nonceB)
    }

    /// The first 16 characters of the digest: the format `Battle.seed(hex:)` reads.
    static func seed(nonceA: String, nonceB: String) -> String {
        String(digest(nonceA: nonceA, nonceB: nonceB).prefix(16))
    }

    /// `f2f-` and characters 17-48 of the digest: both phones compute the same id.
    static func battleID(nonceA: String, nonceB: String) -> String {
        "f2f-" + String(digest(nonceA: nonceA, nonceB: nonceB).dropFirst(16).prefix(32))
    }

    /// Exactly 64 lowercase hexadecimal characters.
    static func isNonce(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        return bytes.count == 64 && bytes.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
    }

    static func hex(_ bytes: [UInt8]) -> String {
        let digits = Array("0123456789abcdef")
        var out = ""
        out.reserveCapacity(bytes.count * 2)
        for byte in bytes {
            out.append(digits[Int(byte >> 4)])
            out.append(digits[Int(byte & 0x0f)])
        }
        return out
    }

    /// Exactly 4 ASCII digits (full-width digits are more than one byte each, so they do not count).
    static func roomCode(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        return bytes.count == 4 && bytes.allSatisfy { (48...57).contains($0) }
    }

    private static func sha256Hex(_ text: String) -> String {
        hex(SHA256Digest.hash(Data(text.utf8)))
    }
}
