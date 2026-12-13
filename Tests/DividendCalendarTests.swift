import XCTest
@testable import ETFToGo

/// DIV-CALENDAR: 配息行事曆's month grid and the marks on each day.
final class DividendCalendarTests: XCTestCase {
    private func taipei(_ year: Int, _ month: Int, _ day: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: year, month: month, day: day, hour: 9))!
    }
    private let november = YearMonth(year: 2026, month: 11)

    func testGridStartsOnSunday() {
        // 1 November 2026 is a Sunday; 1 December 2026 a Tuesday; February 2028 has 29 days.
        XCTAssertEqual(DividendCalendar.grid(november).leading, 0)
        XCTAssertEqual(DividendCalendar.grid(november).days, 30)
        XCTAssertEqual(DividendCalendar.grid(YearMonth(year: 2026, month: 12)).leading, 2)
        XCTAssertEqual(DividendCalendar.grid(YearMonth(year: 2026, month: 12)).days, 31)
        XCTAssertEqual(DividendCalendar.grid(YearMonth(year: 2028, month: 2)).leading, 2)
        XCTAssertEqual(DividendCalendar.grid(YearMonth(year: 2028, month: 2)).days, 29)
        XCTAssertEqual(DividendCalendar.key(november, day: 8), "2026-11-08")
    }

    func testMarksRecordsAndAnnouncementsOfHeldAndWatchedCodes() {
        let paid = Dividend(symbol: "0050", date: taipei(2026, 11, 20), amount: 1200, status: .paid)
        let december = Dividend(symbol: "0050", date: taipei(2026, 12, 3), amount: 800, status: .estimated)
        let official: [String: [OfficialDistribution]] = [
            // Already logged by the record paid on its payment day: only the record shows.
            "0050": [OfficialDistribution(ex: "2026-10-21", pay: "2026-11-20", amount: 1.2)],
            "0056": [OfficialDistribution(ex: "2026-11-18", pay: "2026-12-12", amount: 1.0)],
            "00878": [OfficialDistribution(ex: "2026-11-18", pay: "", amount: nil)],
            // Neither held nor watched.
            "006208": [OfficialDistribution(ex: "2026-11-18", pay: "2026-11-25", amount: 2.0)],
        ]
        let marks = DividendCalendar.items(in: november, records: [paid, december], official: official,
                                           held: ["0050", "0056"], watched: ["00878"])
        XCTAssertEqual(marks.keys.sorted(), ["2026-11-18", "2026-11-20"])

        let exDay = marks["2026-11-18"] ?? []
        XCTAssertEqual(exDay.map(\.symbol), ["0056", "00878"])
        XCTAssertEqual(exDay.map(\.kind), [.exDay, .exDay])
        XCTAssertEqual(exDay.map(\.held), [true, false], "A watched code is shown, not logged")
        XCTAssertEqual(exDay.first?.amount, 1.0)
        XCTAssertNil(exDay.last?.amount, "Not published yet")

        let payDay = marks["2026-11-20"] ?? []
        XCTAssertEqual(payDay.count, 1)
        XCTAssertEqual(payDay.first?.kind, .record(id: paid.id, status: .paid))
        XCTAssertEqual(payDay.first?.amount, 1200)
        XCTAssertTrue(payDay.first?.isRecord ?? false)

        let next = DividendCalendar.items(in: YearMonth(year: 2026, month: 12), records: [paid, december], official: official,
                                          held: ["0050", "0056"], watched: ["00878"])
        XCTAssertEqual(next.keys.sorted(), ["2026-12-03", "2026-12-12"])
        XCTAssertEqual(next["2026-12-12"]?.first?.kind, .payDay)
        XCTAssertEqual(next["2026-12-12"]?.first?.ex, "2026-11-18", "A payment day knows its ex-date, for 記一筆")
    }

    func testRecordsComeBeforeAnnouncementsOnTheSameDay() {
        var logged = Dividend(symbol: "0056", date: taipei(2026, 11, 18), amount: 900, status: .announced)
        logged.exDate = taipei(2026, 10, 20)
        let official: [String: [OfficialDistribution]] = [
            "0050": [OfficialDistribution(ex: "2026-11-18", pay: "2026-12-10", amount: 1.5)],
            "00878": [OfficialDistribution(ex: "2026-10-01", pay: "2026-11-18", amount: 0.5)],
        ]
        let day = DividendCalendar.items(in: november, records: [logged], official: official, held: ["0050", "0056", "00878"], watched: [])["2026-11-18"] ?? []
        XCTAssertEqual(day.map(\.symbol), ["0056", "0050", "00878"])
        XCTAssertEqual(day.map(\.kind), [.record(id: logged.id, status: .announced), .exDay, .payDay])
        XCTAssertEqual(Set(day.map(\.id)).count, 3, "Each mark has its own id")
    }

    func testAnAnnouncementLoggedByItsExDateLeavesOnlyTheRecord() {
        var record = Dividend(symbol: "0056", date: taipei(2026, 12, 12), amount: 900, status: .announced)
        record.exDate = taipei(2026, 11, 18)
        let official = ["0056": [OfficialDistribution(ex: "2026-11-18", pay: "2026-12-12", amount: 1.0)]]
        XCTAssertTrue(DividendCalendar.items(in: november, records: [record], official: official, held: ["0056"], watched: []).isEmpty)
        let december = DividendCalendar.items(in: YearMonth(year: 2026, month: 12), records: [record], official: official, held: ["0056"], watched: [])
        XCTAssertEqual(december["2026-12-12"]?.count, 1)
        XCTAssertTrue(december["2026-12-12"]?.first?.isRecord ?? false)
    }
}
