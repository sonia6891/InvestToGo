import XCTest
@testable import ETFToGo

/// 2026-12-13 redesign: a newcomer's 配息 always shows its four sections, each with what will appear there and one next
/// step, and never a figure.
final class DividendStarterTests: XCTestCase {
    func testFourSectionsInTheDraftOrder() {
        for watching in [false, true] {
            let sections = DividendStarter.sections(watching: watching)
            XCTAssertEqual(sections.map(\.kind), [.calendar, .recent, .month, .year])
            XCTAssertEqual(sections.map(\.title), ["配息行事曆", "近期配息", "本月股息", "年度配息統計"])
            XCTAssertEqual(Set(sections.map(\.id)).count, 4, "Each section has its own id")
        }
    }

    func testCalendarOpensWhenSomethingIsWatched() {
        let watching = DividendStarter.sections(watching: true)[0]
        XCTAssertEqual(watching.step, .openCalendar, "自選 codes already have their days on the calendar")
        XCTAssertEqual(watching.stepTitle, "打開行事曆")
        let empty = DividendStarter.sections(watching: false)[0]
        XCTAssertEqual(empty.step, .findETF, "Nothing watched: the calendar would be empty, so the step is 找 ETF")
        XCTAssertEqual(empty.stepTitle, "去找 ETF")
    }

    func testOtherSectionsNextSteps() {
        let sections = DividendStarter.sections(watching: false)
        XCTAssertEqual(sections[1].step, .addHolding)
        XCTAssertEqual(sections[1].stepTitle, "＋ 加一檔")
        XCTAssertEqual(sections[2].step, .logDividend)
        XCTAssertEqual(sections[3].step, .logDividend)
        // Only the page's main button is called 「記一筆配息」 (UI tests find it by that name).
        XCTAssertFalse(sections.contains { $0.stepTitle == "記一筆配息" })
        XCTAssertEqual(Set(sections.map(\.stepTitle)).count, 4, "Each step reads differently")
    }

    func testNoFiguresAndNoBannedWords() {
        for watching in [false, true] {
            for item in DividendStarter.sections(watching: watching) {
                let text = item.title + item.detail + item.stepTitle
                XCTAssertNil(text.rangeOfCharacter(from: .decimalDigits), "No numbers before there is anything to count: \(text)")
                XCTAssertFalse(text.contains("NT$"), text)
                for word in ["皮膚", "免費"] { XCTAssertFalse(text.contains(word), text) }
            }
        }
    }
}
