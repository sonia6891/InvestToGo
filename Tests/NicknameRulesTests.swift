import XCTest
@testable import ETFToGo

/// The nickname rules the sheet checks while the person types (contract 2026-12-06 §C.2): the same vectors the
/// server's SQL is checked against, and the bundled word list.
final class NicknameRulesTests: XCTestCase {
    func testContractVectors() {
        let passing: [(String, String)] = [
            ("小存", "小存"),
            ("\u{3000}ＡＢ\u{3000}", "AB"),
            ("A  B", "A B"),
            ("🐉存股", "🐉存股"),
            ("存股獸迷", "存股獸迷"),
            ("8787", "8787"),
        ]
        for (raw, folded) in passing {
            XCTAssertNil(NicknameRules.problem(raw), raw)
            XCTAssertEqual(NicknameRules.fold(raw), folded, raw)
        }
        let refused: [(String, NicknameRules.Problem)] = [
            ("a", .nickname_length),
            ("12345678901", .nickname_length),
            ("  ", .nickname_length),
            ("小\u{200B}存", .nickname_chars),
            ("\tAB", .nickname_chars),
            ("Ａｄｍｉｎ", .nickname_blocked),
            ("a d m i n", .nickname_blocked),
            ("幹你娘", .nickname_blocked),
            ("存股獸", .nickname_blocked),
            ("87", .nickname_blocked),
        ]
        for (raw, problem) in refused {
            XCTAssertEqual(NicknameRules.problem(raw), problem, raw)
        }
    }

    func testFoldingTurnsWideSpacesAndFullWidthASCIIIntoPlainOnes() {
        XCTAssertEqual(NicknameRules.fold("\u{00A0}小\u{2003}\u{2003}存\u{00A0}"), "小 存")
        XCTAssertEqual(NicknameRules.fold("ＡＢＣ１２３！"), "ABC123!")
        XCTAssertEqual(NicknameRules.fold("   "), "")
        // No Unicode normalisation: a decomposed character stays decomposed, as in the SQL.
        XCTAssertEqual(NicknameRules.fold("e\u{0301}").unicodeScalars.count, 2)
    }

    func testKeyLowersASCIILettersAndDropsPunctuation() {
        XCTAssertEqual(NicknameRules.key("A-d.M i·N"), "admin")
        XCTAssertEqual(NicknameRules.key("小存_2026!"), "小存2026")
        // Only A–Z are lowered, never by locale: a letter outside ASCII stays as it is.
        XCTAssertEqual(NicknameRules.key("\u{00C9}COLE"), "\u{00C9}cole")
    }

    func testLengthCountsCodePoints() {
        XCTAssertNil(NicknameRules.problem("1234567890"))
        XCTAssertEqual(NicknameRules.problem("12345678901"), .nickname_length)
        XCTAssertNil(NicknameRules.problem("小存"))
        XCTAssertEqual(NicknameRules.problem("小"), .nickname_length)
    }

    func testMessages() {
        XCTAssertEqual(NicknameRules.message(.nickname_length), "暱稱要 2–10 個字。")
        XCTAssertEqual(NicknameRules.message(.nickname_chars), "暱稱裡有不能用的符號。")
        XCTAssertEqual(NicknameRules.message(.nickname_blocked), "這個暱稱不能用，換一個吧。")
    }

    func testTheBundledListIsInKeyFormWithoutRepeats() {
        let words = NicknameRules.words
        XCTAssertEqual(words.contains.count, 81)
        XCTAssertEqual(words.exact.count, 7)
        let all = words.contains + words.exact
        for word in all {
            XCTAssertFalse(word.isEmpty)
            XCTAssertEqual(NicknameRules.key(word), word, word)
        }
        XCTAssertEqual(Set(words.contains).count, words.contains.count)
        XCTAssertEqual(Set(words.exact).count, words.exact.count)
        XCTAssertEqual(Set(all).count, all.count)
    }

    func testExactWordsBlockOnlyTheWholeName() {
        XCTAssertEqual(NicknameRules.problem("System"), .nickname_blocked)
        XCTAssertNil(NicknameRules.problem("systems"))
        XCTAssertNil(NicknameRules.problem("8787"))
    }

    func testAppleNameSuggestionFitsTheLength() {
        XCTAssertEqual(NicknameSheet.suggestion(fromAppleName: "王小明"), "王小明")
        XCTAssertEqual(NicknameSheet.suggestion(fromAppleName: "  王小明 "), "王小明")
        XCTAssertEqual(NicknameSheet.suggestion(fromAppleName: "John Appleseed"), "John Apple")
        // A cut that ends on a space loses it.
        XCTAssertEqual(NicknameSheet.suggestion(fromAppleName: "Anna Mari Lopez"), "Anna Mari")
        XCTAssertLessThanOrEqual(NicknameSheet.suggestion(fromAppleName: "Maximiliana Wolfeschlegelsteinhausen").unicodeScalars.count,
                                 NicknameRules.maxLength)
    }
}
