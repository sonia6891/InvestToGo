import Foundation

/// Why the battle service did not call the server at all.
enum BattleServiceError: Error, Equatable {
    /// No account on this phone: battles need one (the opponent must be able to find the challenge).
    case signedOut
}

/// 對戰 (contract 2026-12-06 §C.4): the nickname, the challenges this account is waiting on, and the battles it has
/// played, kept in `GameState` like any other progress. Every call goes with the account's own access token; nothing
/// is called while the phone is signed out.
@MainActor final class BattleService: ObservableObject {
    static let shared = BattleService()

    @Published private(set) var nickname: String?
    /// The nickname has been asked for at least once this launch (nil then means the account has none).
    @Published private(set) var nicknameLoaded = false
    /// Challenges this account issued that nobody has accepted yet, newest first.
    @Published private(set) var waiting: [ServerBattle] = []
    /// What recording each battle paid this launch, by battle id: the replay's result says it.
    @Published private(set) var rewards: [String: BattleReward] = [:]

    let backend: BattleBackend
    private let accountOverride: AccountStore?
    private let syncOverride: (() async -> Void)?
    private var lastRefresh: Date?

    /// `backend` nil: in memory for a simulated launch (UI tests, unit tests), the Edge Function otherwise. `account`
    /// nil is `AccountStore.shared`; `sync` nil is `CloudSync.shared.sync()` (tests pass their own).
    init(backend: BattleBackend? = nil, account: AccountStore? = nil, sync: (() async -> Void)? = nil) {
        if let backend {
            self.backend = backend
        } else if AccountStore.simulatedLaunch() {
            self.backend = MemoryBattleBackend(arguments: ProcessInfo.processInfo.arguments)
        } else {
            self.backend = SupabaseBattleBackend()
        }
        accountOverride = account
        syncOverride = sync
    }

    private var account: AccountStore { accountOverride ?? AccountStore.shared }

    var signedIn: Bool { account.session != nil }

    // MARK: Calls

    func loadNickname() async throws {
        let name = try await authorized { token in try await self.backend.nickname(token: token) }
        nickname = name
        nicknameLoaded = true
    }

    /// Checked here first with the server's own rules, so a refused nickname costs no round trip.
    func setNickname(_ text: String) async throws {
        if let problem = NicknameRules.problem(text) { throw BattleTransportError.server(NicknameRules.message(problem)) }
        let folded = NicknameRules.fold(text)
        let saved = try await authorized { token in try await self.backend.setNickname(folded, token: token) }
        nickname = saved
        nicknameLoaded = true
    }

    /// Syncs first, so the server checks the deck against this phone's latest training and cards.
    func issue(deck: [DeckCard]) async throws -> ServerBattle {
        guard signedIn else { throw BattleServiceError.signedOut }
        await runSync()
        let battle = try await authorized { token in try await self.backend.issue(deck: deck, token: token) }
        waiting.removeAll { $0.id == battle.id }
        waiting.insert(battle, at: 0)
        return battle
    }

    func peek(code: String) async throws -> ChallengePreview {
        try await authorized { token in try await self.backend.peek(code: code, token: token) }
    }

    /// Syncs first, accepts, and keeps the battle in the game progress. Returns the battle's id for its replay.
    func accept(code: String, deck: [DeckCard], store: PortfolioStore) async throws -> String {
        guard signedIn else { throw BattleServiceError.signedOut }
        await runSync()
        let battle = try await authorized { token in try await self.backend.accept(code: code, deck: deck, token: token) }
        guard let record = battle.record() else { throw BattleTransportError.server(BattleText.unreadable) }
        keep(record, store: store)
        return record.id
    }

    /// Finished battles go into the game progress (each is paid once, whenever it is first seen); waiting ones are
    /// listed for sharing.
    func refresh(store: PortfolioStore) async throws {
        let battles = try await authorized { token in try await self.backend.list(token: token) }
        lastRefresh = Date()
        for battle in battles where battle.status == .done {
            if let record = battle.record() { keep(record, store: store) }
        }
        // In typed steps: filter and sort chained as shorthand closures are slow to type-check.
        let open: [ServerBattle] = battles.filter { (battle: ServerBattle) -> Bool in
            battle.status == .waiting && battle.side == .a
        }
        waiting = open.sorted { (x: ServerBattle, y: ServerBattle) -> Bool in x.createdAt > y.createdAt }
    }

    /// The lobby's refresh: only when signed in and at least five minutes after the last try; failures stay quiet
    /// (the battle screen says what went wrong when it is opened).
    func refreshIfStale(store: PortfolioStore, now: Date = Date()) async {
        guard signedIn else { return }
        if let lastRefresh, now.timeIntervalSince(lastRefresh) < 300 { return }
        lastRefresh = now
        try? await refresh(store: store)
    }

    // MARK: Recording

    /// Records a finished battle once (`GameState.recordBattle`) and checks the achievements it may unlock.
    @discardableResult func keep(_ record: BattleRecord, store: PortfolioStore) -> BattleReward {
        var reward = BattleReward(new: false, coins: 0, training: 0)
        try? store.updateGame { reward = $0.recordBattle(record, now: Date()) }
        try? store.updateGame { _ = $0.refreshAchievements(store.data, now: Date()) }
        if reward.new { rewards[record.id] = reward }
        return reward
    }

    // MARK: Helpers

    private func runSync() async {
        if let syncOverride { await syncOverride() } else { await CloudSync.shared.sync() }
    }

    /// Calls with the account's token; a refused token is refreshed once and the call tried again (as
    /// `CloudSync.authorized` does).
    private func authorized<T>(_ call: (String) async throws -> T) async throws -> T {
        guard signedIn else { throw BattleServiceError.signedOut }
        let token = try await account.accessToken()
        do {
            return try await call(token)
        } catch BattleTransportError.unauthorized {
            return try await call(account.accessToken(refresh: true))
        }
    }

    /// What a battle screen shows for a failed call.
    nonisolated static func message(_ error: Error) -> String {
        if let transport = error as? BattleTransportError {
            switch transport {
            case .server(let text): return text
            case .offline: return BattleText.offline
            case .unauthorized: return BattleText.expired
            }
        }
        if let auth = error as? AuthError {
            switch auth {
            case .offline: return BattleText.offline
            case .expired, .cancelled: return BattleText.expired
            case .refused(let text): return text
            }
        }
        if let service = error as? BattleServiceError {
            switch service {
            case .signedOut: return BattleText.signedOut
            }
        }
        return BattleText.unknown
    }
}
