import XCTest
@testable import ETFToGo

/// The battle client (contract 2026-12-06 §C.3, §C.4, §C.6): the server's battle objects, how a failed reply reads,
/// the in-memory server the UI tests play against, and `BattleService` on top of it. Nothing here reaches Supabase.
final class BattleBackendTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()

    private func suite() -> UserDefaults {
        let name = "BattleBackendTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }

    private func date(_ text: String) -> Date { ISO8601DateFormatter().date(from: text)! }

    private func deckJSON(_ deck: [DeckCard]) throws -> String {
        String(decoding: try JSONEncoder().encode(deck), as: UTF8.self)
    }

    /// A battle object as the Edge Function sends it (§B.6), reference battle 1's decks and seed when done.
    private func battleJSON(done: Bool, side: String = "a") throws -> Data {
        let deckA = try deckJSON(Battle.demoDeckA)
        let deckB = try (done ? deckJSON(Battle.demoDeckB) : "null")
        let status = done ? "done" : "waiting"
        let opponent = done ? #""阿股""# : "null"
        let seed = done ? #""0123456789abcdef""# : "null"
        let accepted = done ? #""2026-12-07T09:30:00.123456Z""# : "null"
        let text = """
        {"id":"4F0C2B9A-1111-4000-8000-00000000AB12","code":"654321","status":"\(status)",
         "side":"\(side)","challenger":"小明","opponent":\(opponent),
         "deck_a":\(deckA),"deck_b":\(deckB),"seed":\(seed),
         "created_at":"2026-12-06T04:00:00Z","expires_at":"2026-12-13T04:00:00Z",
         "accepted_at":\(accepted)}
        """
        return Data(text.utf8)
    }

    // MARK: Server objects

    func testAWaitingBattleDecodesWithItsBlanks() throws {
        let battle = try BattleDates.decoder().decode(ServerBattle.self, from: battleJSON(done: false))
        XCTAssertEqual(battle.status, .waiting)
        XCTAssertEqual(battle.side, .a)
        XCTAssertEqual(battle.code, "654321")
        XCTAssertEqual(battle.challenger, "小明")
        XCTAssertNil(battle.opponent)
        XCTAssertNil(battle.deckB)
        XCTAssertNil(battle.seed)
        XCTAssertNil(battle.acceptedAt)
        XCTAssertEqual(battle.deckA, Battle.demoDeckA)
        XCTAssertEqual(battle.createdAt, date("2026-12-06T04:00:00Z"))
        XCTAssertEqual(battle.expiresAt, date("2026-12-13T04:00:00Z"))
        XCTAssertNil(battle.record(), "Only a finished battle is kept")
    }

    func testADoneBattleBecomesReferenceBattleOne() throws {
        let battle = try BattleDates.decoder().decode(ServerBattle.self, from: battleJSON(done: true))
        XCTAssertEqual(battle.status, .done)
        let accepted = try XCTUnwrap(battle.acceptedAt)
        XCTAssertEqual(accepted.timeIntervalSince1970, date("2026-12-07T09:30:00Z").timeIntervalSince1970, accuracy: 1,
                       "Microseconds from Postgres still read")
        let record = try XCTUnwrap(battle.record())
        XCTAssertEqual(record.id, "4f0c2b9a-1111-4000-8000-00000000ab12", "Ids are kept in lowercase")
        XCTAssertEqual(record.mySide, .a)
        XCTAssertEqual(record.opponent, "阿股")
        XCTAssertEqual(record.winner, .a)
        XCTAssertEqual(record.winsA, 3)
        XCTAssertEqual(record.winsB, 2)
        XCTAssertEqual(record.playedAt, accepted)
        XCTAssertEqual(record.seed, Battle.demoSeed)
        XCTAssertFalse(record.seen)
        XCTAssertTrue(record.won)
    }

    func testTheAcceptingSideSeesTheChallengerAsItsOpponent() throws {
        let battle = try BattleDates.decoder().decode(ServerBattle.self, from: battleJSON(done: true, side: "b"))
        let record = try XCTUnwrap(battle.record())
        XCTAssertEqual(record.mySide, .b)
        XCTAssertEqual(record.opponent, "小明")
        XCTAssertFalse(record.won)
    }

    func testABadSeedKeepsNothing() {
        let battle = ServerBattle(id: "x", code: "123456", status: .done, side: .a, challenger: "小明", opponent: "阿股",
                                  deckA: Battle.demoDeckA, deckB: Battle.demoDeckB, seed: "not-a-seed",
                                  createdAt: Date(), expiresAt: Date(), acceptedAt: Date())
        XCTAssertNil(battle.record())
    }

    func testRepliesDecode() throws {
        let deck = try deckJSON(Battle.demoDeckA)
        let one = """
        {"ok":true,"battle":{"id":"b1","code":"123456","status":"waiting","side":"a","challenger":"小明","opponent":null,
         "deck_a":\(deck),"deck_b":null,"seed":null,"created_at":"2026-12-06T04:00:00Z",
         "expires_at":"2026-12-13T04:00:00Z","accepted_at":null}}
        """
        XCTAssertEqual(try SupabaseBattleBackend.decode(BattleOneReply.self, Data(one.utf8)).battle.id, "b1")

        let preview = """
        {"ok":true,"challenge":{"code":"123456","challenger":"小存","expires_at":"2026-12-13T04:00:00Z",
         "cards":[{"code":"0056","series":"highDividend"},{"code":"00881","series":"theme"},{"code":"00999","series":"dragon"}]}}
        """
        let challenge = try SupabaseBattleBackend.decode(BattleChallengeReply.self, Data(preview.utf8)).challenge
        XCTAssertEqual(challenge.challenger, "小存")
        XCTAssertEqual(challenge.cards.map(\.dexSeries), [.highDividend, .theme, nil], "An unknown series is shown, not refused")

        XCTAssertNil(try SupabaseBattleBackend.decode(BattleNicknameReply.self, Data(#"{"ok":true,"nickname":null}"#.utf8)).nickname)
        XCTAssertEqual(try SupabaseBattleBackend.decode(BattleNicknameReply.self, Data(#"{"ok":true,"nickname":"小明"}"#.utf8)).nickname, "小明")

        XCTAssertThrowsError(try SupabaseBattleBackend.decode(BattleOneReply.self, Data("{}".utf8))) { error in
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.unreadable))
        }
    }

    func testTheListKeepsEveryBattleItCanRead() throws {
        let deck = try deckJSON(Battle.demoDeckA)
        func item(_ id: String, series: String = "marketCap") -> String {
            // A series a later build added: this build can not read the cards.
            let cards = deck.replacingOccurrences(of: #""marketCap""#, with: "\"" + series + "\"")
            return """
            {"id":"\(id)","code":"123456","status":"waiting","side":"a","challenger":"小明","opponent":null,
             "deck_a":\(cards),"deck_b":null,"seed":null,
             "created_at":"2026-12-06T04:00:00Z","expires_at":"2026-12-13T04:00:00Z","accepted_at":null}
            """
        }
        let items: [String] = [item("one"), item("later", series: "dragon"), item("two")]
        let text: String = #"{"ok":true,"battles":["# + items.joined(separator: ",") + "]}"
        let list = try SupabaseBattleBackend.decode(BattleListReply.self, Data(text.utf8))
        XCTAssertEqual(list.battles.map(\.id), ["one", "two"], "A battle this build can not read is left out, not the list")
    }

    func testFailedRepliesSayWhatHappened() {
        let none = Data()
        XCTAssertNil(SupabaseBattleBackend.problem(status: 200, body: none))
        XCTAssertEqual(SupabaseBattleBackend.problem(status: 401, body: Data(#"{"error":"登入已過期，請重新登入。"}"#.utf8)), .unauthorized)
        XCTAssertEqual(SupabaseBattleBackend.problem(status: 404, body: Data(#"{"error":"找不到這個挑戰碼，可能打錯或已經失效。"}"#.utf8)),
                       .server("找不到這個挑戰碼，可能打錯或已經失效。"))
        XCTAssertEqual(SupabaseBattleBackend.problem(status: 404, body: Data(#"{"message":"Requested function was not found"}"#.utf8)),
                       .server(BattleText.notOpen), "The function is not deployed yet")
        XCTAssertEqual(SupabaseBattleBackend.problem(status: 409, body: Data(#"{"error":"這個挑戰已經有人應戰了。"}"#.utf8)),
                       .server("這個挑戰已經有人應戰了。"))
        XCTAssertEqual(SupabaseBattleBackend.problem(status: 502, body: none), .server(BattleText.serverDown(502)))
        XCTAssertEqual(BattleText.serverDown(502), "對戰伺服器暫時無法使用（502），請稍後再試。")
    }

    func testTheDeckGoesOutInItsWireFormat() throws {
        let object = try XCTUnwrap(try SupabaseBattleBackend.deckObject(Battle.demoDeckA) as? [[String: Any]])
        XCTAssertEqual(object.count, 5)
        XCTAssertEqual(object.first?["code"] as? String, "0050")
        XCTAssertEqual(object.first?["series"] as? String, "marketCap")
        XCTAssertEqual(object.first?["order"] as? Int, 1)
        XCTAssertEqual(object.first?["level"] as? Int, 1)
        XCTAssertNotNil(object.first?["alloc"] as? [String: Any])
        XCTAssertNil(object.first?["lv10"], "No level-10 choice is sent as nothing")
    }

    // MARK: The in-memory server

    func testMemoryServerNeedsANickname() async throws {
        let server = MemoryBattleBackend()
        do {
            _ = try await server.issue(deck: Battle.demoDeckA, token: "test")
            XCTFail("A battle needs a nickname")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.nicknameRequired))
        }
        do {
            _ = try await server.setNickname("Ａｄｍｉｎ", token: "test")
            XCTFail("The word list applies")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(NicknameRules.message(.nickname_blocked)))
        }
        let saved = try await server.setNickname("\u{3000}小明\u{3000}", token: "test")
        XCTAssertEqual(saved, "小明")
        let read = try await server.nickname(token: "test")
        XCTAssertEqual(read, "小明")
        XCTAssertEqual(MemoryBattleBackend(arguments: ["--ui-testing", "--demo-nickname"]).storedNickname, "測試玩家")
        XCTAssertNil(MemoryBattleBackend(arguments: ["--ui-testing"]).storedNickname)
    }

    func testMemoryServerAcceptsAnIssuedChallengeOnTheNextList() async throws {
        let server = MemoryBattleBackend(nickname: "小明")
        let issued = try await server.issue(deck: Battle.demoDeckA, token: "test")
        XCTAssertEqual(issued.code, MemoryBattleBackend.issuedCode)
        XCTAssertEqual(issued.id, "memory-1")
        XCTAssertEqual(issued.status, .waiting)
        XCTAssertEqual(issued.side, .a)
        XCTAssertNil(issued.record())
        do {
            _ = try await server.peek(code: issued.code, token: "test")
            XCTFail("Your own challenge is not yours to accept")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.ownChallenge))
        }
        let listed = try await server.list(token: "test")
        XCTAssertEqual(listed.count, 1)
        XCTAssertEqual(listed.first?.status, .done)
        XCTAssertEqual(listed.first?.opponent, MemoryBattleBackend.demoChallenger)
        let record = try XCTUnwrap(listed.first?.record())
        XCTAssertEqual(record.winner, .a, "Reference battle 1, played from our side")
        XCTAssertEqual(record.winsA, 3)
        XCTAssertEqual(record.winsB, 2)
        let fetched = try await server.get(id: "memory-1", token: "test")
        XCTAssertEqual(fetched.status, .done)
    }

    func testMemoryServerDemoChallenge() async throws {
        let server = MemoryBattleBackend(nickname: "小明")
        let preview = try await server.peek(code: MemoryBattleBackend.demoCode, token: "test")
        XCTAssertEqual(preview.challenger, "小存")
        XCTAssertEqual(preview.cards.map(\.code), Battle.demoDeckB.map(\.code).sorted())
        XCTAssertEqual(preview.cards.compactMap(\.dexSeries).count, 5)

        let battle = try await server.accept(code: "123456", deck: Battle.demoDeckA, token: "test")
        XCTAssertEqual(battle.side, .b)
        XCTAssertEqual(battle.status, .done)
        XCTAssertEqual(battle.deckA, Battle.demoDeckB)
        XCTAssertEqual(battle.seed, Battle.demoSeed)
        let record = try XCTUnwrap(battle.record())
        XCTAssertEqual(record.opponent, "小存")
        XCTAssertEqual(record.mySide, .b)

        do {
            _ = try await server.accept(code: "123456", deck: Battle.demoDeckA, token: "test")
            XCTFail("A challenge is accepted once")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.codeUsed))
        }
        do {
            _ = try await server.peek(code: MemoryBattleBackend.missingCode, token: "test")
            XCTFail("000000 is no challenge")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.codeNotFound))
        }
        do {
            _ = try await server.get(id: "nope", token: "test")
            XCTFail("No such battle")
        } catch {
            XCTAssertEqual(error as? BattleTransportError, .server(BattleText.battleNotFound))
        }
    }

    // MARK: BattleService

    @MainActor private func service(_ backend: BattleBackend, signedIn: Bool = true) -> BattleService {
        let account = AccountStore(vault: MemorySessionVault(signedIn ? AccountStore.testSession : nil), defaults: suite(),
                                   simulated: true)
        return BattleService(backend: backend, account: account, sync: {})
    }

    @MainActor private func store(_ name: String = "p.json") -> PortfolioStore {
        PortfolioStore(url: directory.appendingPathComponent(name))
    }

    @MainActor func testAnIssuedChallengeComesBackAsAPaidWin() async throws {
        let battles = service(MemoryBattleBackend(nickname: "小明"))
        let records = store()
        let issued = try await battles.issue(deck: Battle.demoDeckA)
        XCTAssertEqual(issued.code, "654321")
        XCTAssertEqual(battles.waiting.map(\.id), [issued.id])

        try await battles.refresh(store: records)
        XCTAssertTrue(battles.waiting.isEmpty, "Accepted, so no longer waiting")
        let game = records.data.game ?? GameState()
        XCTAssertEqual(game.battleHistory.map(\.id), [issued.id])
        XCTAssertEqual(game.battleHistory.first?.won, true)
        XCTAssertEqual(game.unseenBattles, 1)
        XCTAssertEqual(battles.rewards[issued.id], BattleReward(new: true, coins: Battle.winCoins, training: 1))

        try await battles.refresh(store: records)
        XCTAssertEqual((records.data.game ?? GameState()).battleHistory.count, 1, "A battle is kept and paid once")
    }

    @MainActor func testAcceptingKeepsTheBattleForItsReplay() async throws {
        let battles = service(MemoryBattleBackend(nickname: "小明"))
        let records = store()
        let preview = try await battles.peek(code: "123456")
        XCTAssertEqual(preview.challenger, "小存")
        let id = try await battles.accept(code: "123456", deck: Battle.demoDeckA, store: records)
        XCTAssertEqual(id, "memory-1")
        let record = try XCTUnwrap((records.data.game ?? GameState()).battleHistory.first)
        XCTAssertEqual(record.id, id)
        XCTAssertEqual(record.mySide, .b)
        XCTAssertEqual(record.opponent, "小存")
        XCTAssertEqual(battles.rewards[id]?.new, true)
        XCTAssertEqual(battles.rewards[id]?.training, 1)
        XCTAssertNotNil(BattleReplayScript(record: record), "The replay plays from what was kept")
    }

    @MainActor func testNicknameIsCheckedBeforeItIsSent() async throws {
        let server = MemoryBattleBackend()
        let battles = service(server)
        do {
            try await battles.setNickname("a")
            XCTFail("Too short")
        } catch {
            XCTAssertEqual(BattleService.message(error), NicknameRules.message(.nickname_length))
        }
        XCTAssertNil(server.storedNickname)
        try await battles.loadNickname()
        XCTAssertTrue(battles.nicknameLoaded)
        XCTAssertNil(battles.nickname)
        try await battles.setNickname("\u{3000}小明 ")
        XCTAssertEqual(battles.nickname, "小明")
        XCTAssertEqual(server.storedNickname, "小明")
    }

    @MainActor func testSignedOutCallsNothing() async {
        let server = MemoryBattleBackend(nickname: "小明")
        let battles = service(server, signedIn: false)
        let records = store()
        XCTAssertFalse(battles.signedIn)
        do {
            _ = try await battles.issue(deck: Battle.demoDeckA)
            XCTFail("Signed out")
        } catch {
            XCTAssertEqual(error as? BattleServiceError, .signedOut)
            XCTAssertEqual(BattleService.message(error), BattleText.signedOut)
        }
        do {
            _ = try await battles.peek(code: "123456")
            XCTFail("Signed out")
        } catch {
            XCTAssertEqual(error as? BattleServiceError, .signedOut)
        }
        await battles.refreshIfStale(store: records)
        XCTAssertTrue(server.battles.isEmpty)
        XCTAssertTrue((records.data.game ?? GameState()).battleHistory.isEmpty)
    }

    @MainActor func testTheLobbyRefreshWaitsFiveMinutes() async throws {
        let server = MemoryBattleBackend(nickname: "小明")
        let battles = service(server)
        let records = store()
        let start = Date()
        _ = try await battles.issue(deck: Battle.demoDeckA)
        await battles.refreshIfStale(store: records, now: start)
        XCTAssertTrue(battles.waiting.isEmpty)
        _ = try await battles.issue(deck: Battle.demoDeckA)
        await battles.refreshIfStale(store: records, now: start.addingTimeInterval(100))
        XCTAssertEqual(battles.waiting.count, 1, "Not again within five minutes")
        await battles.refreshIfStale(store: records, now: start.addingTimeInterval(400))
        XCTAssertTrue(battles.waiting.isEmpty)
        XCTAssertEqual((records.data.game ?? GameState()).battleHistory.count, 2)
    }

    @MainActor func testARefusedTokenIsRefreshedOnce() async throws {
        let server = OnceRefusedBackend()
        let battles = service(server)
        try await battles.loadNickname()
        XCTAssertEqual(server.calls, 2)
        XCTAssertEqual(battles.nickname, "小明")
    }

    func testMessagesForTheScreens() {
        XCTAssertEqual(BattleService.message(BattleTransportError.server("這個挑戰已經有人應戰了。")), "這個挑戰已經有人應戰了。")
        XCTAssertEqual(BattleService.message(BattleTransportError.offline), "連不上網路，請稍後再試。")
        XCTAssertEqual(BattleService.message(BattleTransportError.unauthorized), "登入已過期，請重新登入。")
        XCTAssertEqual(BattleService.message(AuthError.offline), BattleText.offline)
        XCTAssertEqual(BattleService.message(AuthError.expired), BattleText.expired)
        XCTAssertEqual(BattleService.message(AuthError.refused("不行")), "不行")
        XCTAssertEqual(BattleService.message(BattleServiceError.signedOut), BattleText.signedOut)
        XCTAssertEqual(BattleService.message(NSError(domain: "x", code: 1)), BattleText.unknown)
    }
}

/// Refuses the first token, as an expired access token is, then answers.
private final class OnceRefusedBackend: BattleBackend {
    private(set) var calls = 0

    func nickname(token: String) async throws -> String? {
        calls += 1
        if calls == 1 { throw BattleTransportError.unauthorized }
        return "小明"
    }

    func setNickname(_ nickname: String, token: String) async throws -> String { throw BattleTransportError.offline }
    func issue(deck: [DeckCard], token: String) async throws -> ServerBattle { throw BattleTransportError.offline }
    func peek(code: String, token: String) async throws -> ChallengePreview { throw BattleTransportError.offline }
    func accept(code: String, deck: [DeckCard], token: String) async throws -> ServerBattle { throw BattleTransportError.offline }
    func list(token: String) async throws -> [ServerBattle] { throw BattleTransportError.offline }
    func get(id: String, token: String) async throws -> ServerBattle { throw BattleTransportError.offline }
}
