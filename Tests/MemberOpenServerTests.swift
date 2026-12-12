import XCTest
@testable import ETFToGo

/// 前 3 天全開's start from the server (`MemberOpenServer`, etftogo-member "open"): what is sent, how the answer is
/// read, when it is asked, and that an earlier start puts a non-member behind the paywall.
@MainActor final class MemberOpenServerTests: XCTestCase {
    private let start = Date(timeIntervalSince1970: 1_795_329_000)
    private let day: TimeInterval = 86_400

    func testTheBodyNamesTheKindThePlatformAndThePhonesStart() throws {
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: MemberOpenServer.body(since: start)) as? [String: String])
        XCTAssertEqual(object["kind"], "open")
        XCTAssertEqual(object["platform"], "ios")
        XCTAssertEqual(object["since"].flatMap(MemberOpenServer.date), start)
        let bare = try XCTUnwrap(JSONSerialization.jsonObject(with: MemberOpenServer.body(since: nil)) as? [String: String])
        XCTAssertNil(bare["since"], "no record on the phone: nothing to send")
        XCTAssertNil(bare["device"], "the iPhone sends no device key")
    }

    func testTheAnswerIsReadWithOrWithoutAFractionOfASecond() throws {
        let answer = try MemberOpenServer.answer(Data(#"{"kind":"open","startedAt":"2026-12-10T11:08:06.382Z","serverNow":"2026-12-12T11:08:06Z"}"#.utf8))
        XCTAssertEqual(answer.startedAt.timeIntervalSince1970, 1_796_900_886.382, accuracy: 0.001)
        XCTAssertEqual(answer.serverNow.timeIntervalSince1970, 1_797_073_686, accuracy: 0.001)
        XCTAssertThrowsError(try MemberOpenServer.answer(Data(#"{"error":"not_signed_in","message":"請先登入"}"#.utf8)))
        XCTAssertThrowsError(try MemberOpenServer.answer(Data(#"{"kind":"open","startedAt":"yesterday","serverNow":"now"}"#.utf8)))
    }

    func testAskedForEachNewAccountAndThenEverySixHours() {
        let now = start
        XCTAssertTrue(MemberOpenServer.due(user: "a", lastUser: nil, lastAsked: nil, now: now))
        XCTAssertTrue(MemberOpenServer.due(user: "b", lastUser: "a", lastAsked: now, now: now), "another account: at once")
        XCTAssertFalse(MemberOpenServer.due(user: "a", lastUser: "a", lastAsked: now, now: now.addingTimeInterval(3_600)))
        XCTAssertTrue(MemberOpenServer.due(user: "a", lastUser: "a", lastAsked: now, now: now.addingTimeInterval(6 * 3_600)))
        XCTAssertTrue(MemberOpenServer.due(user: "a", lastUser: "a", lastAsked: now, now: now.addingTimeInterval(-60)),
                      "a clock put back asks again")
        XCTAssertTrue(MemberOpenServer.due(user: "a", lastUser: "a", lastAsked: nil, now: now), "the last ask failed")
    }

    func testAnEarlierServerStartPutsANonMemberBehindThePaywall() {
        final class Clock { var now: Date; init(_ now: Date) { self.now = now } }
        let clock = Clock(start.addingTimeInterval(60))
        let vault = MemoryMemberOpenVault(MemberOpenRecord(start: start))
        let store = MembershipStore(memberOpen: MemberOpenDays(vault: vault, now: { clock.now }))
        store.demoMember = false
        store.paywallSkipsAnswer = true
        XCTAssertFalse(store.paywalled, "day 1 on this phone")
        clock.now = clock.now.addingTimeInterval(1)
        XCTAssertTrue(store.memberOpen.adopt(serverStart: start.addingTimeInterval(-4 * day), serverNow: clock.now))
        store.refreshOpen()
        XCTAssertTrue(store.paywalled, "the account had its 3 days on another iPhone")
    }
}
