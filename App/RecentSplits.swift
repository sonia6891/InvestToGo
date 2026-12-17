import Foundation

/// 證交所's ETF splits (TWTCAU, 分割及反分割) of about the last `windowDays` days, for the 分割 question on 怪獸's
/// holdings (`SplitQuestionCard`) and the split-adjusted 近一年殖利率. Kept on the phone beside the records
/// (`portfolio.json.splits`), never in the synced records. Asked for at most once a Taipei day, from launch and every
/// return to the front (`followMarket`), never in UI tests. Offline, or when the request fails, the list on file stays
/// and nothing is said: the list only brings questions and corrections, nothing waits on it.
///
/// Other code reads `events` (every cached split) or `of(_:)` (one code's); Android has the same in `MarketData.splits`.
@MainActor final class RecentSplits: ObservableObject {
    static let shared = RecentSplits()
    /// How far back the list reaches: the questions look a year back, the yields a year before an ex-date.
    static let windowDays = 400
    /// A failed request is tried again on a later return, not before this many minutes.
    static let retryMinutes: TimeInterval = 20

    private struct Cached: Codable {
        var fetchedDay: String
        var events: [SplitEvent]
    }

    /// Every cached split, as 證交所 lists them (each once). Empty until the file is read or the first download.
    @Published private(set) var events: [SplitEvent] = []
    private var fetchedDay: String?
    private var attemptAt: Date?
    private var running = false
    private let file: URL
    private let enabled: Bool
    private let fetch: @Sendable (URL) async throws -> Data

    init(file: URL? = nil, enabled: Bool = !ProcessInfo.processInfo.arguments.contains("--ui-testing"),
         fetch: @escaping @Sendable (URL) async throws -> Data = { try await PublicHTTP.get($0) }) {
        self.file = file ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("ETFToGo/portfolio.json.splits")
        self.enabled = enabled
        self.fetch = fetch
        load()
    }

    /// `symbol`'s cached splits, oldest first.
    func of(_ symbol: String) -> [SplitEvent] { events.filter { $0.symbol == symbol }.sorted { $0.resumeDate < $1.resumeDate } }

    private func load() {
        guard let bytes = try? Data(contentsOf: file), let cached = try? JSONDecoder().decode(Cached.self, from: bytes),
              cached.events.allSatisfy({ $0.ratio > 0 && $0.ratio.isFinite && !$0.symbol.isEmpty && DataChecks.date($0.resumeDate) != nil })
        else { return }
        fetchedDay = cached.fetchedDay
        events = cached.events
    }

    /// Downloads the list unless today's is on the phone (or a try failed less than `retryMinutes` ago); quiet on failure.
    func refresh(now: Date = Date()) async {
        guard enabled, !running else { return }
        let today = DataChecks.day(now)
        guard fetchedDay != today, !Connectivity.shared.offline else { return }
        if let attemptAt, now.timeIntervalSince(attemptAt) < Self.retryMinutes * 60 { return }
        attemptAt = now
        running = true
        defer { running = false }
        do {
            let url = OfficialHistory.splitsURL(from: now.addingTimeInterval(-Double(Self.windowDays) * 86_400), to: now)
            let fresh = SplitAdjust.distinct(try OfficialHistory.splits(try await fetch(url)))
            fetchedDay = today
            events = fresh
            if let bytes = try? JSONEncoder().encode(Cached(fetchedDay: today, events: fresh)) {
                try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
                try? bytes.write(to: file, options: .atomic)
            }
        } catch {
            // Offline, 證交所 busy or a changed format: the list on file stays.
        }
    }
}
