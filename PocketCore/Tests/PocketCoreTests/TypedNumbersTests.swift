import XCTest
@testable import PocketCore

/// Numbers typed with the phone region's decimal separator, and numbers written into fields (Android TypedNumbersTests.kt).
final class TypedNumbersTests: XCTestCase {
    func testGermanReadsTheCommaAsTheDecimalPoint() {
        XCTAssertEqual(typedNumber("150,5", decimalSeparator: ","), 150.5)
        XCTAssertEqual(typedNumber("1.500", decimalSeparator: ","), 1500)
        XCTAssertEqual(typedNumber("1.500,25", decimalSeparator: ","), 1500.25)
        XCTAssertEqual(typedNumber("1.234.567,5", decimalSeparator: ","), 1234567.5)
        XCTAssertEqual(typedNumber("1,5", decimalSeparator: ","), 1.5)
    }

    func testFrenchGroupsWithSpaces() {
        XCTAssertEqual(typedNumber("1\u{202F}500,5", decimalSeparator: ","), 1500.5)
        XCTAssertEqual(typedNumber("1\u{00A0}500,5", decimalSeparator: ","), 1500.5)
        XCTAssertEqual(typedNumber(" 1 500,5 ", decimalSeparator: ","), 1500.5)
    }

    func testTaiwanReadsTheCommaAsGrouping() {
        XCTAssertEqual(typedNumber("1,500", decimalSeparator: "."), 1500)
        XCTAssertEqual(typedNumber("4.5", decimalSeparator: "."), 4.5)
        XCTAssertEqual(typedNumber("150.5", decimalSeparator: "."), 150.5)
        XCTAssertEqual(typedNumber("1,234,567.89", decimalSeparator: "."), 1234567.89)
        XCTAssertEqual(typedNumber("-20", decimalSeparator: "."), -20)
        XCTAssertEqual(typedNumber(".5", decimalSeparator: "."), 0.5)
        XCTAssertEqual(typedNumber("３，０００", decimalSeparator: "."), 3000, "A Chinese keyboard's fullwidth digits and comma")
    }

    func testASeparatorThatCannotBeGroupingIsTheDecimalPoint() {
        XCTAssertEqual(typedNumber("150,5", decimalSeparator: "."), 150.5, "Not 1505")
        XCTAssertEqual(typedNumber("150.5", decimalSeparator: ","), 150.5, "Not 1505")
        XCTAssertEqual(typedNumber("0,466", decimalSeparator: ","), 0.466)
        XCTAssertEqual(typedNumber("0.466", decimalSeparator: ","), 466, "Three digits after a lone \".\" are grouping where \",\" is the decimal point")
    }

    func testAnythingButOneNumberIsNil() {
        for text in ["", "  ", "abc", "1e5", "12a", "1.2.3", "1,2,3", "1.500,25", "--1", "-", ".", ",", "inf", "nan", "0x10", "1,,500"] {
            XCTAssertNil(typedNumber(text, decimalSeparator: "."), text)
        }
        for text in ["1,500.25", "1,2,3", "1.2.3", "abc", "1..500"] { XCTAssertNil(typedNumber(text, decimalSeparator: ","), text) }
        XCTAssertNil(typedNumber(String(repeating: "9", count: 400), decimalSeparator: "."), "Not finite")
    }

    func testWholeNumbersStillRefuseFractions() {
        XCTAssertEqual(typedWhole("1,500", decimalSeparator: "."), 1500)
        XCTAssertEqual(typedWhole("1.500", decimalSeparator: ","), 1500)
        XCTAssertEqual(typedWhole(" 3000 ", decimalSeparator: "."), 3000)
        XCTAssertEqual(typedWhole("-5", decimalSeparator: "."), -5)
        XCTAssertNil(typedWhole("10.5", decimalSeparator: "."))
        XCTAssertNil(typedWhole("10,5", decimalSeparator: ","))
        XCTAssertNil(typedWhole("10,5", decimalSeparator: "."), "Not 105")
        XCTAssertNil(typedWhole("10.", decimalSeparator: "."))
        XCTAssertNil(typedWhole("", decimalSeparator: "."))
        XCTAssertNil(typedWhole("99999999999999999999", decimalSeparator: "."))
    }

    func testFieldsGetPlainNumbersInTheRegionsDecimalMark() {
        XCTAssertEqual(plainNumber(1500, decimalSeparator: "."), "1500")
        XCTAssertEqual(plainNumber(150.5, decimalSeparator: "."), "150.5")
        XCTAssertEqual(plainNumber(4.5, decimalSeparator: "."), "4.5")
        XCTAssertEqual(plainNumber(4.5, decimalSeparator: ","), "4,5")
        XCTAssertEqual(plainNumber(1500, decimalSeparator: ","), "1500")
        XCTAssertEqual(plainNumber(0.1 + 0.2, decimalSeparator: "."), "0.3")
        XCTAssertEqual(plainNumber(1234567.89, decimalSeparator: "."), "1234567.89")
        XCTAssertEqual(plainNumber(4.5678, maxFractionDigits: 2, decimalSeparator: "."), "4.57")
        XCTAssertEqual(plainNumber(-0.0000001, decimalSeparator: "."), "0")
        XCTAssertEqual(plainNumber(-2.5, decimalSeparator: "."), "-2.5")
        XCTAssertEqual(plainNumber(.nan, decimalSeparator: "."), "")
        // What a field is given reads back as the same number in either kind of region.
        for separator in [".", ","] {
            for value in [1500, 1500.25, 0.466, 1.125, 1234567.5, -3.75] {
                XCTAssertEqual(typedNumber(plainNumber(value, decimalSeparator: separator), decimalSeparator: separator), value, "\(value) with \(separator)")
            }
        }
    }

    func testImportDraftsShowTheRegionsNumbersAndHandTheImportPlainOnes() {
        var read = ScreenshotImport.Draft()
        read.symbol = "0050"; read.shares = "1500"; read.cost = "17.125"; read.perShare = true
        let german = read.regional(decimalSeparator: ",")
        XCTAssertEqual(german.shares, "1500")
        XCTAssertEqual(german.cost, "17,125", "Not 17.125, which is 17,125 there")
        XCTAssertEqual(german.canonical(decimalSeparator: ","), read)
        XCTAssertEqual(read.regional(decimalSeparator: "."), read)
        // What was typed, read the region's way and handed on with "." for the point.
        var typed = ScreenshotImport.Draft()
        typed.shares = "1.000"; typed.cost = "150,5"
        XCTAssertEqual(typed.canonical(decimalSeparator: ",").shares, "1000")
        XCTAssertEqual(typed.canonical(decimalSeparator: ",").cost, "150.5")
        XCTAssertEqual(typed.canonical(decimalSeparator: ",").shareCount, 1000)
        var grouped = ScreenshotImport.Draft()
        grouped.shares = "1,000"
        XCTAssertEqual(grouped.canonical(decimalSeparator: ".").shares, "1000")
        // Text that is not one plain number is left for the import to read or refuse.
        for text in ["2張", "500股", "nan", "", "abc"] {
            var draft = ScreenshotImport.Draft()
            draft.shares = text; draft.cost = text
            XCTAssertEqual(draft.canonical(decimalSeparator: ",").shares, text)
            XCTAssertEqual(draft.regional(decimalSeparator: ",").cost, text)
        }
        var lots = ScreenshotImport.Draft()
        lots.shares = "2張"
        XCTAssertEqual(lots.canonical(decimalSeparator: ",").shareCount, 2000)
    }
}
