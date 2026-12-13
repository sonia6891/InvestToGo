import Foundation

/// 開發者帳號 (使用者 2026-12-08:「把我…列為開發者帳號，不然你這樣把我鎖住，我沒有辦法做測試」): an account on the
/// server's list `etftogo.developers` (Backend/supabase/20261211_etftogo_developers.sql) sees the app as a member does
/// (`MembershipStore.developer`: every member tool and skin, never the paywall) while its own switch in 帳號與雲端備份 is
/// on; off, it sees the app as anyone else, the paywall included, to test it. The AI tools are not opened by it: the
/// server asks for the 會員＋AI purchase itself.
///
/// The list is asked through `etftogo_is_developer()` with the account's own token, so no email or account id is in the
/// app. The answer is kept on the phone for the account it was given to, so a launch without network, or before the
/// answer comes, is the same as the last one; another account, a sign-out or a "no" drops it. Never asked under
/// `--ui-testing` or with the simulated account.
@MainActor final class DeveloperAccess: ObservableObject {
    static let shared = DeveloperAccess()

    /// The account id last answered as on the list.
    nonisolated static let listedKey = "developer.listedUser"
    /// The developer's switch (default on).
    nonisolated static let onKey = "developer.on"

    /// The signed-in account is on the list (as last answered for it).
    @Published private(set) var listed = false
    /// The developer's own switch: off shows the app as anyone else sees it.
    @Published var on: Bool {
        didSet {
            defaults.set(on, forKey: Self.onKey)
            apply()
        }
    }

    private let defaults: UserDefaults
    private let membership: MembershipStore
    private let enabled: Bool
    /// Counts `refresh` runs, so one overtaken by a newer one (another account signed in meanwhile) drops its answer.
    private var asks = 0

    init(defaults: UserDefaults = .standard, membership: MembershipStore = .shared,
         enabled: Bool = !ProcessInfo.processInfo.arguments.contains("--ui-testing")
             && ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil) {
        self.defaults = defaults
        self.membership = membership
        self.enabled = enabled
        on = defaults.object(forKey: Self.onKey) as? Bool ?? true
    }

    /// Whether `user` is the account the kept answer belongs to (pure, for the launch before any answer).
    nonisolated static func listed(user: String?, kept: String?) -> Bool {
        guard let user, !user.isEmpty else { return false }
        return user == kept
    }

    /// The kept answer for the account signed in now, at once (a launch shows no paywall flash for a developer).
    func load(user: String?) {
        listed = enabled && Self.listed(user: user, kept: defaults.string(forKey: Self.listedKey))
        apply()
    }

    /// Asks the server for the signed-in account, then keeps the answer. Left as it was when the server cannot be
    /// reached.
    func refresh(account: AccountStore = .shared) async {
        let user = account.session?.userID
        load(user: user)
        guard enabled, !account.simulated, let user else { return }
        asks += 1
        let ask = asks
        guard let token = try? await account.accessToken(),
              let answer = try? await Self.ask(token: token),
              ask == asks, account.session?.userID == user else { return }
        if answer {
            defaults.set(user, forKey: Self.listedKey)
        } else if defaults.string(forKey: Self.listedKey) == user {
            defaults.removeObject(forKey: Self.listedKey)
        }
        listed = answer
        apply()
    }

    private func apply() {
        membership.developer = listed && on
    }

    /// `etftogo_is_developer()` for the account of `token`: true or false, or an error when there is no answer.
    nonisolated static func ask(token: String) async throws -> Bool {
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent("rest/v1/rpc/etftogo_is_developer"),
                                 cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = Data("{}".utf8)
        let (bytes, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        guard let status = (response as? HTTPURLResponse)?.statusCode, (200..<300).contains(status) else {
            throw URLError(.badServerResponse)
        }
        return try answer(bytes)
    }

    /// PostgREST answers a function returning boolean with a bare `true` or `false`.
    nonisolated static func answer(_ bytes: Data) throws -> Bool {
        guard let value = try JSONSerialization.jsonObject(with: bytes, options: .fragmentsAllowed) as? Bool else {
            throw URLError(.cannotParseResponse)
        }
        return value
    }
}
