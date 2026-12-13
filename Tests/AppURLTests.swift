import XCTest
@testable import ETFToGo

final class AppURLTests: XCTestCase {
    func testOnlyTheLobbyURLOpensTheLobby() {
        XCTAssertTrue(AppURL.opensLobby(URL(string: "etftogo://lobby")!))
        XCTAssertTrue(AppURL.opensLobby(AppURL.lobby))
        XCTAssertFalse(AppURL.opensLobby(URL(string: "etftogo://dividends")!))
        XCTAssertFalse(AppURL.opensLobby(URL(string: "https://lobby")!))
        XCTAssertFalse(AppURL.opensLobby(URL(string: "etftogo:///lobby")!))
    }

    // Contract 2026-12-06 §D.5: a challenge link carries exactly six ASCII digits.
    func testBattleLinksCarryASixDigitCode() {
        func code(_ text: String) -> String? { URL(string: text).flatMap { AppURL.battleCode(from: $0) } }
        XCTAssertEqual(code("etftogo://battle?code=123456"), "123456")
        XCTAssertEqual(code("ETFTOGO://Battle?code=123456"), "123456")
        XCTAssertNil(code("etftogo://battle?code=12345"))
        XCTAssertNil(code("etftogo://battle?code=1234567"))
        XCTAssertNil(code("etftogo://battle?code=12345a"))
        XCTAssertNil(code("etftogo://battle?code=１２３４５６"))
        XCTAssertNil(code("etftogo://battle"))
        XCTAssertNil(code("etftogo://lobby"))
        XCTAssertNil(code("etftogo://auth-callback?code=123456"))
        XCTAssertNil(code("https://battle?code=123456"))
    }

    func testABattleLinkReadsBackItsCode() {
        let url = AppURL.battle(code: "123456")
        XCTAssertEqual(url.absoluteString, "etftogo://battle?code=123456")
        XCTAssertEqual(AppURL.battleCode(from: url), "123456")
        XCTAssertFalse(AppURL.opensLobby(url))
    }
}
