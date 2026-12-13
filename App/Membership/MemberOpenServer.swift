import Foundation

/// 前 3 天全開's start, as the server keeps it for the signed-in account (the owner, 2026-12-12: 「不可以重新再拿到三天」).
/// The Keychain alone gave new days to an erased iPhone or a new one; the server keeps the first date it saw for the
/// account (Backend/supabase/20261212_etftogo_member_open.sql, the Edge Function etftogo-member), and the phone takes
/// the earlier start and the server's clock (`MemberOpenDays.adopt`). The phone sends its own start as `since`: the
/// server may only move its date back with it, never forward.
///
/// Asked when an account signs in or changes, and on a return to the front at most every 6 hours. No network, no
/// answer or an error leaves the phone's own record as it is. Never asked under `--ui-testing`, in unit tests, or with
/// the simulated account. Only the account (by its token) and the phone's start go to the server; it keeps a keyed hash
/// of the account id, never the id itself.
@MainActor final class MemberOpenServer {
    static let shared = MemberOpenServer()

    /// How long a return to the front waits before asking again for the same account.
    nonisolated static let interval: TimeInterval = 6 * 3_600

    private let membership: MembershipStore
    private let enabled: Bool
    private var lastUser: String?
    private var lastAsked: Date?

    init(membership: MembershipStore = .shared,
         enabled: Bool = !ProcessInfo.processInfo.arguments.contains("--ui-testing")
             && ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil) {
        self.membership = membership
        self.enabled = enabled
    }

    /// Whether to ask now: always for another account, else once `interval` has passed (pure, for tests).
    nonisolated static func due(user: String, lastUser: String?, lastAsked: Date?, now: Date) -> Bool {
        guard user == lastUser, let lastAsked else { return true }
        return now.timeIntervalSince(lastAsked) >= interval || now < lastAsked
    }

    func refresh(account: AccountStore = .shared, now: Date = Date()) async {
        guard enabled, !account.simulated, let user = account.session?.userID,
              Self.due(user: user, lastUser: lastUser, lastAsked: lastAsked, now: now) else { return }
        lastUser = user
        lastAsked = now
        let since = membership.memberOpen.record()?.start
        guard let token = try? await account.accessToken(),
              let answer = try? await Self.ask(token: token, since: since),
              account.session?.userID == user else {
            // Asked again at the next chance rather than in 6 hours.
            if lastUser == user { lastAsked = nil }
            return
        }
        if membership.memberOpen.adopt(serverStart: answer.startedAt, serverNow: answer.serverNow) {
            membership.refreshOpen()
        }
    }

    struct Answer: Equatable {
        var startedAt: Date
        var serverNow: Date
    }

    /// etftogo-member {"kind":"open","platform":"ios"} for the account of `token`.
    nonisolated static func ask(token: String, since: Date?) async throws -> Answer {
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent("functions/v1/etftogo-member"),
                                 cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = body(since: since)
        let (bytes, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        guard let status = (response as? HTTPURLResponse)?.statusCode, (200..<300).contains(status) else {
            throw URLError(.badServerResponse)
        }
        return try answer(bytes)
    }

    nonisolated static func body(since: Date?) -> Data {
        var fields: [String: String] = ["kind": "open", "platform": "ios"]
        if let since { fields["since"] = iso(since) }
        return (try? JSONSerialization.data(withJSONObject: fields, options: [.sortedKeys])) ?? Data()
    }

    /// {"kind":"open","startedAt":"2026-12-12T11:08:06.382Z","serverNow":"…"}; the fraction of a second is optional.
    nonisolated static func answer(_ bytes: Data) throws -> Answer {
        guard let object = try JSONSerialization.jsonObject(with: bytes) as? [String: Any],
              object["kind"] as? String == "open",
              let started = (object["startedAt"] as? String).flatMap(Self.date),
              let serverNow = (object["serverNow"] as? String).flatMap(Self.date) else {
            throw URLError(.cannotParseResponse)
        }
        return Answer(startedAt: started, serverNow: serverNow)
    }

    nonisolated static func date(_ text: String) -> Date? {
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return fractional.date(from: text) ?? ISO8601DateFormatter().date(from: text)
    }

    nonisolated static func iso(_ date: Date) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter.string(from: date)
    }
}
