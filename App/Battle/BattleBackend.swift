import Foundation

// 對戰的後台用戶端 (contract 2026-12-06 §C.3): the app talks only to the etftogo-battle Edge Function
// (Backend/supabase/functions/etftogo-battle/index.ts), with the signed-in account's own access token. What goes over
// the wire is a nickname, a challenge code and five cards (code, order, series, level, stat points): never a holding,
// an amount, an e-mail address or anything else from the records.

enum BattleTransportError: Error, Equatable {
    /// The access token was refused: refreshed once and tried again.
    case unauthorized
    /// No network, or the server did not answer.
    case offline
    /// What the server said, shown as is (the Edge Function's messages are already in Traditional Chinese).
    case server(String)
}

protocol BattleBackend: AnyObject {
    func nickname(token: String) async throws -> String?
    func setNickname(_ nickname: String, token: String) async throws -> String
    func issue(deck: [DeckCard], token: String) async throws -> ServerBattle
    func peek(code: String, token: String) async throws -> ChallengePreview
    func accept(code: String, deck: [DeckCard], token: String) async throws -> ServerBattle
    func list(token: String) async throws -> [ServerBattle]
    func get(id: String, token: String) async throws -> ServerBattle
}

/// A battle as the server shows it to this account (§B.6). Until it is done the opponent, deck b, the seed and
/// accepted_at are null.
struct ServerBattle: Decodable, Equatable, Identifiable {
    enum Status: String, Decodable { case waiting, done, expired }
    let id: String
    let code: String
    let status: Status
    /// a: this account issued it; b: this account accepted it.
    let side: BattleSide
    let challenger: String
    let opponent: String?
    let deckA: [DeckCard]
    let deckB: [DeckCard]?
    let seed: String?
    let createdAt: Date
    let expiresAt: Date
    let acceptedAt: Date?

    enum CodingKeys: String, CodingKey {
        case id, code, status, side, challenger, opponent, seed
        case deckA = "deck_a", deckB = "deck_b", createdAt = "created_at", expiresAt = "expires_at", acceptedAt = "accepted_at"
    }

    /// The finished battle as this phone keeps it, played again from the two decks and the seed. Nil unless it is
    /// done with a valid seed and two valid decks.
    func record() -> BattleRecord? {
        guard status == .done, let deckB, let seed, let value = Battle.seed(hex: seed),
              let result = Battle.simulate(deckA: deckA, deckB: deckB, seed: value) else { return nil }
        return BattleRecord(id: id.lowercased(), playedAt: acceptedAt ?? createdAt, mySide: side,
                            opponent: side == .a ? (opponent ?? "") : challenger,
                            deckA: deckA, deckB: deckB, seed: seed, winner: result.winner,
                            winsA: result.winsA, winsB: result.winsB)
    }
}

/// One card of a challenge seen before accepting it: its code and series only (no order, level or stats).
struct PreviewCard: Decodable, Equatable, Hashable {
    let code: String
    /// The series' English key (`DexSeries.key`).
    let series: String
    var dexSeries: DexSeries? { DexSeries(key: series) }
}

struct ChallengePreview: Decodable, Equatable {
    let code: String
    let challenger: String
    let cards: [PreviewCard]
    let expiresAt: Date
    enum CodingKeys: String, CodingKey { case code, challenger, cards; case expiresAt = "expires_at" }
}

// MARK: Replies

/// The Edge Function's 200 bodies: `{"ok":true, "<key>": value}`.
struct BattleNicknameReply: Decodable { let nickname: String? }
struct BattleOneReply: Decodable { let battle: ServerBattle }
struct BattleChallengeReply: Decodable { let challenge: ChallengePreview }

/// The list keeps every battle it can read: one this build can not (a series a later build added) is left out
/// rather than hiding all the others.
struct BattleListReply: Decodable {
    let battles: [ServerBattle]

    private enum CodingKeys: String, CodingKey { case battles }
    private struct Skip: Decodable {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        var items = try c.nestedUnkeyedContainer(forKey: .battles)
        var read: [ServerBattle] = []
        while !items.isAtEnd {
            if let battle = try? items.decode(ServerBattle.self) {
                read.append(battle)
                continue
            }
            // A failed decode does not move past the element: step over it, and stop if even that fails.
            guard (try? items.decode(Skip.self)) != nil else { break }
        }
        battles = read
    }
}

/// The server's dates: ISO 8601 in UTC, with or without a fraction of a second.
enum BattleDates {
    static func parse(_ text: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: text) { return date }
        formatter.formatOptions = [.withInternetDateTime]
        // Postgres can give microseconds; without the fraction the time is still right to the second.
        return formatter.date(from: text.replacingOccurrences(of: #"\.\d+"#, with: "", options: .regularExpression))
    }

    static func decoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let text = try decoder.singleValueContainer().decode(String.self)
            guard let date = parse(text) else {
                throw DecodingError.dataCorrupted(DecodingError.Context(codingPath: decoder.codingPath,
                                                                        debugDescription: "Not an ISO 8601 date"))
            }
            return date
        }
        return decoder
    }
}

// MARK: Supabase

/// The etftogo-battle Edge Function, called the way `SupabaseSyncBackend` calls the sync functions.
final class SupabaseBattleBackend: BattleBackend {
    private let session = URLSession(configuration: .ephemeral)
    private let endpoint = CloudConfig.base.appendingPathComponent("functions/v1/etftogo-battle")

    func nickname(token: String) async throws -> String? {
        let bytes = try await post(["action": "nickname"], token: token)
        return try Self.decode(BattleNicknameReply.self, bytes).nickname
    }

    func setNickname(_ nickname: String, token: String) async throws -> String {
        let bytes = try await post(["action": "nickname", "nickname": nickname], token: token)
        guard let saved = try Self.decode(BattleNicknameReply.self, bytes).nickname else {
            throw BattleTransportError.server(BattleText.unreadable)
        }
        return saved
    }

    func issue(deck: [DeckCard], token: String) async throws -> ServerBattle {
        let cards = try Self.deckObject(deck)
        let bytes = try await post(["action": "issue", "deck": cards], token: token)
        return try Self.decode(BattleOneReply.self, bytes).battle
    }

    func peek(code: String, token: String) async throws -> ChallengePreview {
        let bytes = try await post(["action": "peek", "code": code], token: token)
        return try Self.decode(BattleChallengeReply.self, bytes).challenge
    }

    func accept(code: String, deck: [DeckCard], token: String) async throws -> ServerBattle {
        let cards = try Self.deckObject(deck)
        let bytes = try await post(["action": "accept", "code": code, "deck": cards], token: token)
        return try Self.decode(BattleOneReply.self, bytes).battle
    }

    func list(token: String) async throws -> [ServerBattle] {
        let bytes = try await post(["action": "list"], token: token)
        return try Self.decode(BattleListReply.self, bytes).battles
    }

    func get(id: String, token: String) async throws -> ServerBattle {
        let bytes = try await post(["action": "get", "id": id], token: token)
        return try Self.decode(BattleOneReply.self, bytes).battle
    }

    private func post(_ body: [String: Any], token: String) async throws -> Data {
        var request = URLRequest(url: endpoint, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let bytes: Data
        let response: URLResponse
        do { (bytes, response) = try await session.data(for: request) } catch { throw BattleTransportError.offline }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if let problem = Self.problem(status: status, body: bytes) { throw problem }
        return bytes
    }

    /// What a reply means when it is not a success; nil for 2xx. 401 is a token to refresh. Any other failure says
    /// what the function said; a 404 with no message of its own is the platform's (the function is not deployed yet).
    static func problem(status: Int, body: Data) -> BattleTransportError? {
        if (200..<300).contains(status) { return nil }
        if status == 401 { return .unauthorized }
        let object = try? JSONSerialization.jsonObject(with: body) as? [String: Any]
        if let said = object?["error"] as? String, !said.isEmpty { return .server(said) }
        if status == 404 { return .server(BattleText.notOpen) }
        return .server(BattleText.serverDown(status))
    }

    /// The deck as JSON objects, in the wire format `DeckCard` encodes (§A.17).
    static func deckObject(_ deck: [DeckCard]) throws -> Any {
        try JSONSerialization.jsonObject(with: JSONEncoder().encode(deck))
    }

    static func decode<T: Decodable>(_ type: T.Type, _ bytes: Data) throws -> T {
        do { return try BattleDates.decoder().decode(type, from: bytes) } catch { throw BattleTransportError.server(BattleText.unreadable) }
    }
}

// MARK: Memory

/// The battle server in memory, for unit tests, UI tests and screenshots (`AccountStore.simulatedLaunch()`). It plays
/// the contract's demo: code 123456 is 「小存」's challenge with `Battle.demoDeckB`; a challenge this phone issues gets
/// code 654321 and is accepted by 「小存」 the next time the list is read. Both use `Battle.demoSeed`.
final class MemoryBattleBackend: BattleBackend {
    static let demoCode = "123456"
    static let issuedCode = "654321"
    static let missingCode = "000000"
    static let demoChallenger = "小存"
    static let demoNickname = "測試玩家"

    private(set) var storedNickname: String?
    /// This account's battles, newest first.
    private(set) var battles: [ServerBattle] = []
    private var demoTaken = false
    private var counter = 0
    private let now: () -> Date
    private let demoExpires: Date

    init(nickname: String? = nil, now: @escaping () -> Date = { Date() }) {
        storedNickname = nickname
        self.now = now
        demoExpires = now().addingTimeInterval(7 * 86_400)
    }

    /// `--demo-nickname` starts with a nickname, as an account that has battled before.
    convenience init(arguments: [String]) {
        self.init(nickname: arguments.contains("--demo-nickname") ? MemoryBattleBackend.demoNickname : nil)
    }

    func nickname(token: String) async throws -> String? { storedNickname }

    func setNickname(_ nickname: String, token: String) async throws -> String {
        if let problem = NicknameRules.problem(nickname) { throw BattleTransportError.server(NicknameRules.message(problem)) }
        let folded = NicknameRules.fold(nickname)
        storedNickname = folded
        return folded
    }

    func issue(deck: [DeckCard], token: String) async throws -> ServerBattle {
        guard let name = storedNickname else { throw BattleTransportError.server(BattleText.nicknameRequired) }
        guard Battle.isValid(deck) else { throw BattleTransportError.server(BattleText.deckShape) }
        let start = now()
        let battle = ServerBattle(id: nextID(), code: Self.issuedCode, status: .waiting, side: .a, challenger: name,
                                  opponent: nil, deckA: deck, deckB: nil, seed: nil, createdAt: start,
                                  expiresAt: start.addingTimeInterval(7 * 86_400), acceptedAt: nil)
        battles.insert(battle, at: 0)
        return battle
    }

    func peek(code: String, token: String) async throws -> ChallengePreview {
        try check(code)
        let cards = Battle.demoDeckB.map { PreviewCard(code: $0.code, series: $0.series.key) }.sorted { $0.code < $1.code }
        return ChallengePreview(code: code, challenger: Self.demoChallenger, cards: cards, expiresAt: demoExpires)
    }

    func accept(code: String, deck: [DeckCard], token: String) async throws -> ServerBattle {
        guard let name = storedNickname else { throw BattleTransportError.server(BattleText.nicknameRequired) }
        try check(code)
        guard Battle.isValid(deck) else { throw BattleTransportError.server(BattleText.deckShape) }
        let at = now()
        let battle = ServerBattle(id: nextID(), code: code, status: .done, side: .b, challenger: Self.demoChallenger,
                                  opponent: name, deckA: Battle.demoDeckB, deckB: deck, seed: Battle.demoSeed,
                                  createdAt: at.addingTimeInterval(-3_600), expiresAt: demoExpires, acceptedAt: at)
        demoTaken = true
        battles.insert(battle, at: 0)
        return battle
    }

    /// Reading the list is when 「小存」 accepts the challenges this phone issued.
    func list(token: String) async throws -> [ServerBattle] {
        battles = battles.map { (battle: ServerBattle) -> ServerBattle in
            guard battle.status == .waiting, battle.side == .a else { return battle }
            return ServerBattle(id: battle.id, code: battle.code, status: .done, side: .a, challenger: battle.challenger,
                                opponent: Self.demoChallenger, deckA: battle.deckA, deckB: Battle.demoDeckB,
                                seed: Battle.demoSeed, createdAt: battle.createdAt, expiresAt: battle.expiresAt,
                                acceptedAt: now())
        }
        return battles
    }

    func get(id: String, token: String) async throws -> ServerBattle {
        guard let battle = battles.first(where: { $0.id == id }) else { throw BattleTransportError.server(BattleText.battleNotFound) }
        return battle
    }

    /// The same refusals as the server, in its order: a code this phone issued, then one that is not the demo's,
    /// then the demo's once it has been accepted.
    private func check(_ code: String) throws {
        if battles.contains(where: { $0.side == .a && $0.code == code }) { throw BattleTransportError.server(BattleText.ownChallenge) }
        guard code == Self.demoCode else { throw BattleTransportError.server(BattleText.codeNotFound) }
        if demoTaken { throw BattleTransportError.server(BattleText.codeUsed) }
    }

    private func nextID() -> String {
        counter += 1
        return "memory-\(counter)"
    }
}
