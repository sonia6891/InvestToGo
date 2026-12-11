import Foundation

// 暱稱規則 (contract 2026-12-06 §C.2): the same folding, characters, length and word list as the server
// (etftogo.nickname_fold / nickname_key / nickname_problem in Backend/supabase/20261207_etftogo_battles.sql), so the
// sheet can say what is wrong while the person types. The server checks again and has the final say.
// The words live in nickname-blocklist.json next to this file, never in Swift source: the font subsetter reads the
// Swift sources for the characters the skin fonts must keep, and these words are never drawn.

enum NicknameRules {
    enum Problem: String, Equatable { case nickname_chars, nickname_length, nickname_blocked }

    static let minLength = 2
    static let maxLength = 10

    /// Code point by code point: U+3000, U+00A0 and U+2000–U+200A become a space; U+FF01–U+FF5E become their
    /// half-width ASCII; then spaces (U+0020 only) are trimmed at both ends and each run becomes one. Nothing else
    /// changes (no NFC), exactly as the SQL does it.
    static func fold(_ raw: String) -> String {
        let space: Unicode.Scalar = " "
        var result = ""
        var pendingSpace = false
        for scalar in raw.unicodeScalars {
            let mapped = normalized(scalar)
            if mapped == space {
                // A space waits until something follows it: leading and trailing ones vanish, a run becomes one.
                pendingSpace = !result.unicodeScalars.isEmpty
                continue
            }
            if pendingSpace { result.unicodeScalars.append(space); pendingSpace = false }
            result.unicodeScalars.append(mapped)
        }
        return result
    }

    private static func normalized(_ scalar: Unicode.Scalar) -> Unicode.Scalar {
        let value = scalar.value
        if value == 0x3000 || value == 0x00A0 || (0x2000...0x200A).contains(value) { return " " }
        if (0xFF01...0xFF5E).contains(value), let half = Unicode.Scalar(value - 0xFEE0) { return half }
        return scalar
    }

    /// The key the word list is matched against: A–Z lowered (never by locale), the other printable ASCII that is not
    /// a letter or a digit and U+00B7 removed.
    static func key(_ text: String) -> String {
        var result = ""
        for scalar in text.unicodeScalars {
            let value = scalar.value
            if (0x41...0x5A).contains(value), let lower = Unicode.Scalar(value + 0x20) {
                result.unicodeScalars.append(lower)
                continue
            }
            if dropped(value) { continue }
            result.unicodeScalars.append(scalar)
        }
        return result
    }

    /// The printable ASCII that is not a letter or a digit, and U+00B7: left out of `key`.
    private static func dropped(_ value: UInt32) -> Bool {
        switch value {
        case 0x20...0x2F, 0x3A...0x40, 0x5B...0x60, 0x7B...0x7E, 0xB7:
            return true
        default:
            return false
        }
    }

    /// Folds first, then checks in this order: a character that may not be used, the length (2–10 code points, as
    /// Postgres' char_length counts), the word list. Nil when the nickname is fine.
    static func problem(_ raw: String) -> Problem? {
        let folded = fold(raw)
        if folded.unicodeScalars.contains(where: { forbidden($0.value) }) { return .nickname_chars }
        let length = folded.unicodeScalars.count
        if length < minLength || length > maxLength { return .nickname_length }
        if blocked(key(folded)) { return .nickname_blocked }
        return nil
    }

    static func message(_ problem: Problem) -> String {
        switch problem {
        case .nickname_length: return "暱稱要 2–10 個字。"
        case .nickname_chars: return "暱稱裡有不能用的符號。"
        case .nickname_blocked: return "這個暱稱不能用，換一個吧。"
        }
    }

    /// Control and invisible characters: U+0000–001F, U+007F–009F, U+00AD, U+200B–200F, U+2028–202F, U+205F–206F,
    /// U+FEFF, U+FFF0–FFFF.
    static func forbidden(_ value: UInt32) -> Bool {
        switch value {
        case 0x0000...0x001F, 0x007F...0x009F, 0x00AD, 0x200B...0x200F, 0x2028...0x202F, 0x205F...0x206F, 0xFEFF,
             0xFFF0...0xFFFF:
            return true
        default:
            return false
        }
    }

    /// A `contains` word anywhere in the key, or an `exact` word that is the whole key. Compared code point by code
    /// point, as the SQL's strpos and = do (Swift's String comparison would join characters into graphemes first).
    static func blocked(_ key: String) -> Bool {
        let scalars = Array(key.unicodeScalars)
        if words.exact.contains(where: { Array($0.unicodeScalars) == scalars }) { return true }
        return words.contains.contains(where: { occurs(Array($0.unicodeScalars), in: scalars) })
    }

    private static func occurs(_ needle: [Unicode.Scalar], in haystack: [Unicode.Scalar]) -> Bool {
        guard !needle.isEmpty, needle.count <= haystack.count else { return false }
        for start in 0...(haystack.count - needle.count) where Array(haystack[start..<(start + needle.count)]) == needle {
            return true
        }
        return false
    }

    /// The bundled list (nickname-blocklist.json, already in key form). Empty when the file can not be read: the
    /// server still checks every nickname.
    static let words: (contains: [String], exact: [String]) = {
        guard let url = Bundle.main.url(forResource: "nickname-blocklist", withExtension: "json"),
              let bytes = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode(Blocklist.self, from: bytes) else { return ([], []) }
        return (list.contains, list.exact)
    }()

    private struct Blocklist: Decodable {
        let version: Int
        let contains: [String]
        let exact: [String]
    }
}
