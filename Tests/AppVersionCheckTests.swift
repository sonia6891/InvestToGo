import XCTest
@testable import ETFToGo

/// 新版本提醒: the version rules, the server's answer, and what a refresh shows (`AppVersionCheck`).
@MainActor final class AppVersionCheckTests: XCTestCase {
    private var suite = ""
    private var defaults: UserDefaults!
    private var clock = Date(timeIntervalSince1970: 1_797_400_000)

    override func setUp() async throws {
        suite = "ETFToGo.tests.version.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() async throws {
        defaults.removePersistentDomain(forName: suite)
    }

    private func check(running: String = "2.0", allowed: Bool = true,
                       fetch: @escaping () async throws -> AppVersionAnswer?) -> AppVersionCheck {
        AppVersionCheck(defaults: defaults, allowed: allowed, running: running, now: { [unowned self] in self.clock }, fetch: fetch)
    }

    // MARK: Rules

    func testVersionsCompareByNumber() {
        XCTAssertEqual(AppVersionRules.parts("2.0.1"), [2, 0, 1])
        XCTAssertNil(AppVersionRules.parts("2.0-beta"))
        XCTAssertNil(AppVersionRules.parts(""))
        XCTAssertNil(AppVersionRules.parts("1.2.3.4.5"))
        XCTAssertEqual(AppVersionRules.older("2.0", than: "2.0.1"), true)
        XCTAssertEqual(AppVersionRules.older("2.0", than: "2.0.0"), false, "Missing parts are 0")
        XCTAssertEqual(AppVersionRules.older("2.10", than: "2.9"), false, "By number, not by text")
        XCTAssertEqual(AppVersionRules.older("1.9.9", than: "2"), true)
        XCTAssertNil(AppVersionRules.older("abc", than: "2.0"))
    }

    func testDecide() {
        let answer = AppVersionAnswer(latest: "2.1", minimum: "0", note: nil)
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: nil, dismissed: nil), .none, "No answer: nothing")
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: answer, dismissed: nil), .optional(latest: "2.1", note: nil))
        XCTAssertEqual(AppVersionRules.decide(running: "2.1", answer: answer, dismissed: nil), .none, "Up to date")
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: answer, dismissed: "2.1"), .none, "稍後 for that version")
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: AppVersionAnswer(latest: "2.2", minimum: "0", note: " "), dismissed: "2.1"),
                       .optional(latest: "2.2", note: nil), "A newer one than the closed one asks again; a blank note is no note")
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: AppVersionAnswer(latest: "2.2", minimum: "2.1", note: "舊版無法同步"), dismissed: "2.2"),
                       .required(note: "舊版無法同步"), "Below the minimum: required, whatever was closed")
        XCTAssertEqual(AppVersionRules.decide(running: "2.0", answer: AppVersionAnswer(latest: "x", minimum: "y", note: nil), dismissed: nil),
                       .none, "Unreadable versions: nothing")
    }

    func testDue() {
        let now = Date(timeIntervalSince1970: 1_000_000)
        XCTAssertTrue(AppVersionRules.due(checkedAt: nil, now: now))
        XCTAssertFalse(AppVersionRules.due(checkedAt: now.addingTimeInterval(-60), now: now))
        XCTAssertTrue(AppVersionRules.due(checkedAt: now.addingTimeInterval(-6 * 3600), now: now))
        XCTAssertTrue(AppVersionRules.due(checkedAt: now.addingTimeInterval(3600), now: now), "The clock went back")
    }

    func testTheServerAnswer() throws {
        XCTAssertNil(try AppVersionCheck.answer(Data("null".utf8)))
        XCTAssertEqual(try AppVersionCheck.answer(Data(#"{"latest":"2.0.1","minimum":"0","note":null}"#.utf8)),
                       AppVersionAnswer(latest: "2.0.1", minimum: "0", note: nil))
        XCTAssertThrowsError(try AppVersionCheck.answer(Data("<html>".utf8)))
    }

    // MARK: Refresh

    func testRefreshShowsTheNoteAndLaterClosesItForGood() async {
        var calls = 0
        let versions = check { calls += 1; return AppVersionAnswer(latest: "2.1", minimum: "0", note: nil) }
        await versions.refresh()
        XCTAssertEqual(versions.decision, .optional(latest: "2.1", note: nil))
        versions.later()
        XCTAssertEqual(versions.decision, .none)
        await versions.refresh()
        XCTAssertEqual(versions.decision, .none, "Not asked again for 2.1")
        XCTAssertEqual(calls, 1, "The server is asked at most once in 6 hours")
        clock = clock.addingTimeInterval(6 * 3600)
        await versions.refresh()
        XCTAssertEqual(calls, 2)
    }

    func testAFailureKeepsAnEarlierMinimum() async {
        let first = check { AppVersionAnswer(latest: "2.2", minimum: "2.1", note: nil) }
        await first.refresh()
        XCTAssertEqual(first.decision, .required(note: nil))
        clock = clock.addingTimeInterval(7 * 3600)
        let offline = check { throw URLError(.notConnectedToInternet) }
        XCTAssertEqual(offline.decision, .required(note: nil), "The kept answer, at once")
        await offline.refresh()
        XCTAssertEqual(offline.decision, .required(note: nil), "Offline: still covered")
    }

    func testACoveredAppAsksOnEveryOpenSoLoweringTheMinimumFreesIt() async {
        var minimum = "2.1", calls = 0
        let versions = check { calls += 1; return AppVersionAnswer(latest: "2.1", minimum: minimum, note: nil) }
        await versions.refresh()
        XCTAssertEqual(versions.decision, .required(note: nil))
        minimum = "0"
        await versions.refresh()
        XCTAssertEqual(calls, 2, "Within 6 hours, but covered: asked again")
        XCTAssertEqual(versions.decision, .optional(latest: "2.1", note: nil), "Freed at once")
    }

    /// The row removed on the server (a null answer): a kept minimum no longer covers the app.
    func testNoRowClearsAKeptMinimum() async {
        let first = check { AppVersionAnswer(latest: "2.2", minimum: "2.1", note: nil) }
        await first.refresh()
        XCTAssertEqual(first.decision, .required(note: nil))
        let cleared = check { nil }
        await cleared.refresh()
        XCTAssertEqual(cleared.decision, .none)
        XCTAssertNil(cleared.kept)
    }

    func testNoAnswerShowsNothing() async {
        let versions = check { throw URLError(.timedOut) }
        await versions.refresh()
        XCTAssertEqual(versions.decision, .none)
        let none = check { nil }
        await none.refresh()
        XCTAssertEqual(none.decision, .none)
    }

    func testNeverWhenNotAllowed() async {
        var calls = 0
        let versions = check(allowed: false) { calls += 1; return AppVersionAnswer(latest: "9", minimum: "9", note: nil) }
        await versions.refresh()
        XCTAssertEqual(versions.decision, .none)
        XCTAssertEqual(calls, 0, "UI tests, previews and Debug builds never ask")
    }
}
