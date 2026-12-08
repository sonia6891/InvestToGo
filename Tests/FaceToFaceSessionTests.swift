import XCTest
import UIKit
@testable import ETFToGo

/// 面對面對戰's app side (design 2026-12-08 §5.3-5.9): two `FaceToFaceSession`s on the two ends of a
/// `MemoryNearbyLink`, each with its own records and `BattleService` (in-memory server), and 小存 for practice.
/// Nothing here touches Bluetooth or the network. The link delivers on later main-actor hops, so every step waits
/// for the state it expects (`waitUntil`) instead of sleeping a fixed time.
final class FaceToFaceSessionTests: XCTestCase {
    private let nonceA = String(repeating: "1", count: 64)
    private let nonceB = String(repeating: "2", count: 64)
    private let playedAt = Date(timeIntervalSince1970: 1_796_000_000)

    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()

    private func suite() -> UserDefaults {
        let name = "FaceToFaceSessionTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }

    @MainActor private func service(nickname: String? = nil) -> BattleService {
        let account = AccountStore(vault: MemorySessionVault(AccountStore.testSession), defaults: suite(), simulated: true)
        return BattleService(backend: MemoryBattleBackend(nickname: nickname), account: account, sync: {})
    }

    @MainActor private func store(_ name: String) -> PortfolioStore {
        PortfolioStore(url: directory.appendingPathComponent(name))
    }

    @MainActor private func game(_ store: PortfolioStore) -> GameState { store.data.game ?? GameState() }

    private func replayed(_ screen: FaceToFaceSession.Screen) -> BattleRecord? {
        if case .replay(let record) = screen { return record }
        return nil
    }

    private func failed(_ screen: FaceToFaceSession.Screen) -> Bool {
        if case .failed = screen { return true }
        return false
    }

    /// Lets the main actor run (the link's hops, timers) until `condition` holds, for at most five seconds.
    @MainActor private func waitUntil(_ what: String, file: StaticString = #filePath, line: UInt = #line,
                                      _ condition: () -> Bool) async {
        let deadline = Date().addingTimeInterval(5)
        while !condition(), Date() < deadline {
            try? await Task.sleep(nanoseconds: 1_000_000)
        }
        XCTAssertTrue(condition(), "Timed out waiting for: \(what)", file: file, line: line)
    }

    /// A few hops for messages still on their way (the results both phones send after recording).
    @MainActor private func settle() async {
        for _ in 0..<20 { await Task.yield() }
    }

    // MARK: Two phones

    private struct Phones {
        let a: FaceToFaceSession
        let b: FaceToFaceSession
        let linkA: MemoryNearbyLink
        let linkB: MemoryNearbyLink
        let storeA: PortfolioStore
        let storeB: PortfolioStore
        let serviceA: BattleService
        let serviceB: BattleService
    }

    /// A hosts room 1234 as 「阿明」, B joins as 「小華」.
    @MainActor private func phones(nameA: String = "阿明", nameB: String = "小華",
                                   revealTimeout: TimeInterval = FaceToFace.revealTimeout) -> Phones {
        let ends = MemoryNearbyLink.pair()
        let storeA = store("a.json"), storeB = store("b.json")
        let serviceA = service(), serviceB = service()
        let when = playedAt
        let fixedA = nonceA, fixedB = nonceB
        let a = FaceToFaceSession(mode: .host, link: ends.host, nickname: nameA, store: storeA, service: serviceA,
                                  now: { when }, nonce: { fixedA }, revealTimeout: revealTimeout, roomCode: { "1234" })
        let b = FaceToFaceSession(mode: .guest, link: ends.guest, nickname: nameB, store: storeB, service: serviceB,
                                  now: { when }, nonce: { fixedB }, revealTimeout: revealTimeout, roomCode: { "9999" })
        return Phones(a: a, b: b, linkA: ends.host, linkB: ends.guest, storeA: storeA, storeB: storeB,
                      serviceA: serviceA, serviceB: serviceB)
    }

    /// Room open, joined, both pressed 開打: both are picking.
    @MainActor private func toPicking(_ p: Phones) async {
        p.a.begin()
        p.b.begin()
        XCTAssertEqual(p.a.screen, .hosting(code: "1234"))
        XCTAssertEqual(p.b.screen, .browsing)
        await waitUntil("B sees room 1234") { p.b.rooms.map(\.code) == ["1234"] }
        p.b.join(p.b.rooms[0])
        await waitUntil("both are asked 開打?") { p.a.screen == .confirming && p.b.screen == .confirming }
        p.a.start()
        p.b.start()
        await waitUntil("both pick") { p.a.screen == .picking && p.b.screen == .picking }
    }

    @MainActor private func toReplay(_ p: Phones) async {
        await toPicking(p)
        p.a.ready(deck: Battle.demoDeckA)
        p.b.ready(deck: Battle.demoDeckB)
        await waitUntil("both replay") { self.replayed(p.a.screen) != nil && self.replayed(p.b.screen) != nil }
        await settle()
    }

    @MainActor func testBothPhonesRecordTheSameFaceToFaceBattle() async throws {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        await toReplay(p)

        let recordA = try XCTUnwrap(game(p.storeA).battleHistory.first)
        let recordB = try XCTUnwrap(game(p.storeB).battleHistory.first)
        XCTAssertEqual(recordA.id, FaceToFace.battleID(nonceA: nonceA, nonceB: nonceB))
        XCTAssertEqual(recordA.id, recordB.id)
        XCTAssertEqual(recordA.kind, .faceToFace)
        XCTAssertEqual(recordB.kind, .faceToFace)
        XCTAssertEqual(recordA.mySide, .a)
        XCTAssertEqual(recordB.mySide, .b)
        XCTAssertEqual(recordA.winner, recordB.winner)
        XCTAssertEqual(recordA.seed, recordB.seed)
        XCTAssertEqual(recordA.deckA, Battle.demoDeckA)
        XCTAssertEqual(recordA.deckB, Battle.demoDeckB)
        XCTAssertEqual(recordA.playedAt, playedAt)
        XCTAssertEqual(recordA.opponent, "小華")
        XCTAssertEqual(recordB.opponent, "阿明")
        XCTAssertEqual(p.a.opponent, "小華")
        XCTAssertEqual(p.b.opponent, "阿明")
        XCTAssertEqual(replayed(p.a.screen)?.id, recordA.id)
        XCTAssertEqual(replayed(p.b.screen)?.id, recordB.id)
        XCTAssertEqual(game(p.storeA).unseenBattles, 0, "Watched on the phone: no red dot in the lobby")
        XCTAssertEqual(game(p.storeB).unseenBattles, 0)
        XCTAssertFalse(p.a.resultMismatch)
        XCTAssertFalse(p.b.resultMismatch)
    }

    @MainActor func testRewardIsPaidOnceEvenIfReceivedTwice() async throws {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        await toReplay(p)
        let record = try XCTUnwrap(game(p.storeA).battleHistory.first)
        let winner = record.winner == .a ? p.serviceA : p.serviceB
        XCTAssertEqual(winner.rewards[record.id]?.coins, Battle.winCoins, "The win was paid")
        let coinsA = game(p.storeA).coins
        let coinsB = game(p.storeB).coins

        // B's reveal arrives a second time: nothing happens.
        p.linkB.inject(FaceToFaceMessage.reveal(deck: Battle.demoDeckB, nonce: nonceB).encoded())
        await settle()
        XCTAssertEqual(replayed(p.a.screen)?.id, record.id)
        // The same record kept again: nothing is paid.
        XCTAssertEqual(p.serviceA.keep(record, store: p.storeA).new, false)
        XCTAssertEqual(p.serviceB.keep(record, store: p.storeB).new, false)
        XCTAssertEqual(game(p.storeA).coins, coinsA)
        XCTAssertEqual(game(p.storeB).coins, coinsB)
        XCTAssertEqual(game(p.storeA).battleHistory.count, 1)
        XCTAssertEqual(game(p.storeB).battleHistory.count, 1)
        // The replay stays on screen even after a protocol error (end() keeps it), so only 再打一場 tells them apart:
        // had the duplicate reveal broken the session, A would now show .failed instead of picking the next game.
        p.a.again()
        await waitUntil("A picks the next game") { p.a.screen == .picking }
    }

    @MainActor func testPracticeRecordsNothing() async throws {
        let ends = MemoryNearbyLink.pair()
        let fixedA = nonceA, fixedB = nonceB, when = playedAt
        let opponent = PracticeOpponent(link: ends.guest, side: .b, nonce: { fixedB })
        let records = store("p.json")
        let battles = service()
        let session = FaceToFaceSession(mode: .practice, link: ends.host, nickname: "阿明", store: records,
                                        service: battles, now: { when }, nonce: { fixedA }, roomCode: { "1234" })
        defer { session.leave() }
        session.begin()
        await waitUntil("小存 joins") { session.screen == .confirming }
        XCTAssertEqual(session.opponent, PracticeOpponent.nickname)
        session.start()
        await waitUntil("picking") { session.screen == .picking }
        session.ready(deck: Battle.demoDeckA)
        await waitUntil("replay") { self.replayed(session.screen) != nil }
        let record = try XCTUnwrap(replayed(session.screen))
        XCTAssertEqual(record.kind, .practice)
        XCTAssertEqual(record.mySide, .a)
        XCTAssertEqual(record.deckB, Battle.demoDeckB, "小存 plays the demo deck")
        XCTAssertTrue(game(records).battleHistory.isEmpty)
        XCTAssertEqual(game(records).coins, 0)
        XCTAssertTrue(battles.rewards.isEmpty)

        // 再練一場 plays again, and still records nothing.
        session.again()
        await waitUntil("picking again") { session.screen == .picking }
        session.ready(deck: Battle.demoDeckA)
        await waitUntil("second replay") { self.replayed(session.screen) != nil }
        XCTAssertTrue(game(records).battleHistory.isEmpty)
        XCTAssertEqual(game(records).coins, 0)
        withExtendedLifetime(opponent) {}
    }

    func testOpponentNameFilter() {
        XCTAssertEqual(FaceToFaceSession.opponentName(""), "對手")
        XCTAssertEqual(FaceToFaceSession.opponentName(String(repeating: "存", count: 11)), "對手")
        XCTAssertEqual(FaceToFaceSession.opponentName("Admin"), "對手", "A word on the list")
        XCTAssertEqual(FaceToFaceSession.opponentName("小存"), "小存")
        XCTAssertEqual(FaceToFaceSession.opponentName("\u{3000}小存 "), "小存", "Folded like our own nickname")
    }

    @MainActor func testOpponentRecordUsesFilteredName() async throws {
        let p = phones(nameA: "阿明", nameB: "Admin")
        defer { p.a.leave(); p.b.leave() }
        await toReplay(p)
        XCTAssertEqual(p.a.opponent, "對手")
        XCTAssertEqual(try XCTUnwrap(game(p.storeA).battleHistory.first).opponent, "對手")
        XCTAssertEqual(try XCTUnwrap(game(p.storeB).battleHistory.first).opponent, "阿明")
    }

    @MainActor func testDisconnectWhileWaitingShowsTheMessage() async {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        await toPicking(p)
        p.a.ready(deck: Battle.demoDeckA)
        XCTAssertEqual(p.a.screen, .waiting)
        p.linkA.cut()
        await waitUntil("both see the drop") { self.failed(p.a.screen) && self.failed(p.b.screen) }
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fDisconnected))
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fDisconnected))
        XCTAssertTrue(game(p.storeA).battleHistory.isEmpty)
        XCTAssertTrue(game(p.storeB).battleHistory.isEmpty)
        // Taps after the end do nothing.
        p.a.again()
        p.b.ready(deck: Battle.demoDeckB)
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fDisconnected))
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fDisconnected))
    }

    @MainActor func testRevealTimeout() async {
        let p = phones(revealTimeout: 0.1)
        defer { p.a.leave(); p.b.leave() }
        await toPicking(p)
        p.b.ready(deck: Battle.demoDeckB)
        await waitUntil("B's envelope reaches A") { p.a.opponentReady }
        // A's envelope and deck never reach B.
        p.linkA.dropOutgoing = true
        p.a.ready(deck: Battle.demoDeckA)
        XCTAssertEqual(p.a.screen, .waiting)
        await waitUntil("A gives up") { self.failed(p.a.screen) }
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fDisconnected))
        XCTAssertTrue(game(p.storeA).battleHistory.isEmpty)
        // A closed the link, so B hears the drop too.
        await waitUntil("B sees the drop") { self.failed(p.b.screen) }
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fDisconnected))
    }

    @MainActor func testGuestRecordsWhenItsLastMessageIsLost() async throws {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        await toPicking(p)
        p.a.ready(deck: Battle.demoDeckA)
        await waitUntil("A's envelope reaches B") { p.b.opponentReady }
        p.b.ready(deck: Battle.demoDeckB)
        // B's envelope is already on its way; its reveal and result are lost.
        p.linkB.dropOutgoing = true
        await waitUntil("B opened A's deck") { self.replayed(p.b.screen) != nil }
        XCTAssertEqual(p.a.screen, .waiting)
        p.linkA.cut()
        await waitUntil("A sees the drop") { self.failed(p.a.screen) }
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fDisconnected))
        XCTAssertTrue(game(p.storeA).battleHistory.isEmpty)
        let record = try XCTUnwrap(game(p.storeB).battleHistory.first)
        XCTAssertEqual(record.mySide, .b)
        XCTAssertEqual(record.kind, .faceToFace)
        // After the record, a drop keeps the replay on screen (§5.8 開牌後斷線) ...
        await settle()
        XCTAssertEqual(replayed(p.b.screen)?.id, record.id)
        // ... and 再打一場 then says why there is no next game.
        p.b.again()
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fDisconnected))
    }

    @MainActor func testNicknamePrefersCloud() async throws {
        let battles = service(nickname: "阿明")
        try await battles.loadNickname()
        let records = store("n.json")
        try records.updateGame { $0.faceToFaceNickname = "小存" }
        XCTAssertEqual(FaceToFaceSession.myNickname(service: battles, game: game(records)), "阿明")
        XCTAssertNil(FaceToFaceSession.myNickname(service: service(), game: GameState()))

        let session = FaceToFaceSession(mode: .host, link: MemoryNearbyLink(), nickname: "阿明", store: records,
                                        service: battles, roomCode: { "1234" })
        session.begin()
        XCTAssertEqual(game(records).faceToFaceNickname, "阿明", "The cloud nickname is kept for offline use")
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled, "The screen stays on while battling")
        session.leave()
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
        XCTAssertEqual(FaceToFaceSession.myNickname(service: service(), game: game(records)), "阿明",
                       "Signed out or offline, the kept one is used")
    }

    @MainActor func testGarbageBytesEndTheMatch() async {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        p.a.begin()
        p.b.begin()
        await waitUntil("B sees the room") { !p.b.rooms.isEmpty }
        p.b.join(p.b.rooms[0])
        await waitUntil("both connected") { p.a.screen == .confirming && p.b.screen == .confirming }
        p.linkB.inject(Data([0xFF]))
        await waitUntil("A ends the match") { self.failed(p.a.screen) }
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fBroken))
        await waitUntil("B hears the drop") { self.failed(p.b.screen) }
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fDisconnected))
    }

    @MainActor func testAFullRoomTurnsTheGuestAway() async {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        p.a.begin()
        p.b.begin()
        await waitUntil("B sees the room") { !p.b.rooms.isEmpty }
        p.b.join(p.b.rooms[0])
        await waitUntil("B connected") { p.b.screen == .confirming }
        p.linkA.inject(FaceToFaceMessage.busy.encoded())
        await waitUntil("B is turned away") { self.failed(p.b.screen) }
        XCTAssertEqual(p.b.screen, .failed(BattleText.f2fBusy))
    }

    @MainActor func testOpponentLeavingBeforeTheBattleEndsIt() async {
        let p = phones()
        defer { p.a.leave(); p.b.leave() }
        await toPicking(p)
        p.b.leave()
        await waitUntil("A sees B go") { self.failed(p.a.screen) }
        XCTAssertEqual(p.a.screen, .failed(BattleText.f2fOpponentLeft), "bye arrives before the link drops")
    }

    @MainActor func testPracticeLinkPlaysWithFixedNoncesInASimulatedLaunch() async throws {
        let records = store("demo.json")
        let session = FaceToFaceSession(mode: .practice, link: FaceToFaceSession.link(for: .practice, arguments: []),
                                        nickname: "阿明", store: records, service: service(),
                                        nonce: FaceToFaceSession.nonceSource(for: .practice, arguments: []))
        defer { session.leave() }
        session.begin()
        await waitUntil("小存 joins") { session.screen == .confirming }
        session.start()
        await waitUntil("picking") { session.screen == .picking }
        session.ready(deck: Battle.demoDeckA)
        await waitUntil("replay") { self.replayed(session.screen) != nil }
        let record = try XCTUnwrap(replayed(session.screen))
        XCTAssertEqual(record.seed, FaceToFace.seed(nonceA: FaceToFaceSession.simulatedNonceA,
                                                    nonceB: FaceToFaceSession.simulatedNonceB))
        XCTAssertTrue(game(records).battleHistory.isEmpty)
    }

    @MainActor func testDemoNearbyRoomIsHostedByThePracticeOpponent() async throws {
        let arguments = ["--ui-testing", "--demo-nearby"]
        let records = store("guest.json")
        let session = FaceToFaceSession(mode: .guest, link: FaceToFaceSession.link(for: .guest, arguments: arguments),
                                        nickname: "阿明", store: records, service: service(),
                                        nonce: FaceToFaceSession.nonceSource(for: .guest, arguments: arguments))
        defer { session.leave() }
        session.begin()
        await waitUntil("room 4821 is listed") { session.rooms.map(\.code) == [PracticeOpponent.roomCode] }
        session.join(session.rooms[0])
        await waitUntil("connected") { session.screen == .confirming }
        XCTAssertEqual(session.opponent, "小存")
        session.start()
        await waitUntil("picking") { session.screen == .picking }
        session.ready(deck: Battle.demoDeckA)
        await waitUntil("replay") { self.replayed(session.screen) != nil }
        let record = try XCTUnwrap(game(records).battleHistory.first)
        XCTAssertEqual(record.mySide, .b)
        XCTAssertEqual(record.kind, .faceToFace)
        XCTAssertEqual(record.deckA, Battle.demoDeckB, "小存 (side A) plays the demo deck")
        XCTAssertEqual(record.id, FaceToFace.battleID(nonceA: FaceToFaceSession.simulatedNonceA,
                                                      nonceB: FaceToFaceSession.simulatedNonceB))
    }

    /// A simulated launch opens its room under 4821, so the UI tests' pictures of the room never change.
    @MainActor func testSimulatedLaunchHostsRoom4821() {
        XCTAssertEqual(FaceToFaceSession.roomCodeSource(arguments: ["--ui-testing"])(), PracticeOpponent.roomCode)
        XCTAssertEqual(PracticeOpponent.roomCode, "4821")
    }

    func testFailureTexts() {
        XCTAssertEqual(FaceToFaceSession.text(for: .versionMismatch), "版本不同，請兩支手機都更新到最新版。")
        XCTAssertEqual(FaceToFaceSession.text(for: .protocolError), "連線出了問題，這場不算。")
        XCTAssertEqual(FaceToFaceSession.text(for: .deckMismatch), "對方的牌組對不上，這場不算。")
        XCTAssertEqual(FaceToFaceSession.text(for: .disconnected), "連線中斷了，這場不算。")
        XCTAssertEqual(FaceToFaceSession.text(for: .opponentLeft), "對方離開了。")
        XCTAssertEqual(FaceToFaceSession.text(for: .busy), "這個房間已經有人了。")
        let code = FaceToFaceSession.randomRoomCode()
        XCTAssertTrue(FaceToFace.roomCode(code), code)
        let nonce = FaceToFaceSession.randomNonce()
        XCTAssertTrue(FaceToFace.isNonce(nonce))
        XCTAssertNotEqual(nonce, FaceToFaceSession.randomNonce())
    }
}
