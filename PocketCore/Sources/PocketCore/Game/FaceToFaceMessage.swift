import Foundation

/// The face-to-face battle's wire messages (design 5.4). Each message is a UTF-8 JSON object with a `t` key.
enum FaceToFaceMessage: Equatable {
    case hello(version: Int, nickname: String)
    case start
    case commit(hash: String)
    case reveal(deck: [DeckCard], nonce: String)
    case result(winner: BattleSide, winsA: Int, winsB: Int)
    case again, bye, busy

    /// The JSON text, keys in the design's order (`t` first), no spaces, non-ASCII written as raw UTF-8. The text is
    /// assembled by hand because JSONEncoder does not promise a key order; Scripts/face_to_face_vectors.py writes
    /// the same bytes for the shared vectors.
    func encoded() -> Data {
        let text: String
        switch self {
        case let .hello(version, nickname):
            text = "{\"t\":\"hello\",\"v\":\(version),\"nick\":\(Self.quoted(nickname))}"
        case .start:
            text = "{\"t\":\"start\"}"
        case let .commit(hash):
            text = "{\"t\":\"commit\",\"h\":\(Self.quoted(hash))}"
        case let .reveal(deck, nonce):
            text = "{\"t\":\"reveal\",\"deck\":\(Self.deckJSON(deck)),\"n\":\(Self.quoted(nonce))}"
        case let .result(winner, winsA, winsB):
            text = "{\"t\":\"result\",\"w\":\(Self.quoted(winner.rawValue)),\"wa\":\(winsA),\"wb\":\(winsB)}"
        case .again:
            text = "{\"t\":\"again\"}"
        case .bye:
            text = "{\"t\":\"bye\"}"
        case .busy:
            text = "{\"t\":\"busy\"}"
        }
        return Data(text.utf8)
    }

    /// Any key order is accepted; a missing or mistyped field, an unknown `t`, or text that is not a JSON object gives nil.
    static func decode(_ data: Data) -> FaceToFaceMessage? {
        guard let wire = try? JSONDecoder().decode(Wire.self, from: data) else { return nil }
        switch wire.t {
        case "hello":
            guard let v = wire.v, let nick = wire.nick else { return nil }
            return .hello(version: v, nickname: nick)
        case "start": return .start
        case "commit":
            guard let h = wire.h else { return nil }
            return .commit(hash: h)
        case "reveal":
            guard let deck = wire.deck, let n = wire.n else { return nil }
            return .reveal(deck: deck, nonce: n)
        case "result":
            guard let w = wire.w, let wa = wire.wa, let wb = wire.wb else { return nil }
            return .result(winner: w, winsA: wa, winsB: wb)
        case "again": return .again
        case "bye": return .bye
        case "busy": return .busy
        default: return nil
        }
    }

    /// Every field is optional so one shape reads every message; JSONDecoder refuses a value of the wrong type
    /// (a string or `true` for an Int, an unknown `w`, a bad DeckCard) instead of converting it.
    private struct Wire: Decodable {
        let t: String
        let v: Int?
        let nick: String?
        let h: String?
        let deck: [DeckCard]?
        let n: String?
        let w: BattleSide?
        let wa: Int?
        let wb: Int?
    }

    private static func deckJSON(_ deck: [DeckCard]) -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(deck), let text = String(data: data, encoding: .utf8) else { return "[]" }
        return text
    }

    /// A JSON string literal the way Python's `json.dumps(ensure_ascii=False)` writes it: `"` and `\` escaped,
    /// `\n \r \t \b \f` by name, other characters below U+0020 as lowercase `\u00xx`, everything else as is.
    private static func quoted(_ text: String) -> String {
        let hexDigits = Array("0123456789abcdef")
        var out = "\""
        for scalar in text.unicodeScalars {
            switch scalar.value {
            case 0x22: out += "\\\""
            case 0x5c: out += "\\\\"
            case 0x0a: out += "\\n"
            case 0x0d: out += "\\r"
            case 0x09: out += "\\t"
            case 0x08: out += "\\b"
            case 0x0c: out += "\\f"
            case 0..<0x20:
                out += "\\u00"
                out.append(hexDigits[Int(scalar.value >> 4)])
                out.append(hexDigits[Int(scalar.value & 0x0f)])
            default:
                out.unicodeScalars.append(scalar)
            }
        }
        out += "\""
        return out
    }
}

/// The 4-byte big-endian length in front of every message, and the cutting into Bluetooth-sized pieces (design 5.3).
enum FaceToFaceFraming {
    /// The length prefix plus the message, in pieces of at most `size` bytes (a `size` under 5 counts as 20).
    static func chunks(_ message: Data, size: Int) -> [Data] {
        let piece = size < 5 ? 20 : size
        let length = UInt32(truncatingIfNeeded: message.count)
        var framed = [UInt8]()
        framed.reserveCapacity(message.count + 4)
        framed.append(UInt8(truncatingIfNeeded: length >> 24))
        framed.append(UInt8(truncatingIfNeeded: length >> 16))
        framed.append(UInt8(truncatingIfNeeded: length >> 8))
        framed.append(UInt8(truncatingIfNeeded: length))
        framed.append(contentsOf: message)
        var out = [Data]()
        var start = 0
        while start < framed.count {
            let end = min(start + piece, framed.count)
            out.append(Data(framed[start..<end]))
            start = end
        }
        return out
    }
}

/// Puts the pieces back together. A declared length over `FaceToFace.maxMessageBytes` is refused the moment the
/// 4-byte prefix is complete, before anything more is buffered or allocated.
struct FaceToFaceReassembler {
    enum Failure: Error, Equatable { case tooLong }

    private var buffer = [UInt8]()

    /// The messages completed by this piece: none, one or several.
    @discardableResult
    mutating func append(_ chunk: Data) throws -> [Data] {
        buffer.append(contentsOf: chunk)
        var messages = [Data]()
        var offset = 0
        while buffer.count - offset >= 4 {
            let length = (UInt64(buffer[offset]) << 24) | (UInt64(buffer[offset + 1]) << 16)
                | (UInt64(buffer[offset + 2]) << 8) | UInt64(buffer[offset + 3])
            if length > UInt64(FaceToFace.maxMessageBytes) {
                buffer.removeAll()
                throw Failure.tooLong
            }
            let total = 4 + Int(length)
            if buffer.count - offset < total { break }
            messages.append(Data(buffer[(offset + 4)..<(offset + total)]))
            offset += total
        }
        if offset > 0 { buffer.removeFirst(offset) }
        return messages
    }
}
