import SwiftUI
import UIKit

// 新版本提醒 (owner 2026-12-16): not an over-the-air update — a native app may not download code that changes what it
// does (App Review Guideline 2.5.2) — but the server saying which version is the newest in the App Store and which is
// the oldest still allowed (Backend/supabase/20261216_etftogo_app_version.sql, `etftogo_app_version`):
//   * running < minimum → 「請更新存股獸」 covers the app until it is updated (only for a version that no longer works);
//   * running < latest  → a 「有新版本」 note, closed with 「稍後」 for good for that version; at most one big prompt per
//     launch (`LaunchPrompt`), never over the opening, the first-launch flow or the lock;
//   * no answer (offline, the function not there yet, a bad reply) → nothing, except a minimum kept from an earlier
//     answer, which still covers the app.
// The server is asked at most once every 6 hours, on launch and on coming back to the front. Never under --ui-testing,
// in the unit-test host, previews or Debug builds (`UsageGate`). Android does the same (android/…/AppVersionCheck).

/// The server's answer for this platform.
struct AppVersionAnswer: Codable, Equatable {
    var latest: String
    var minimum: String
    var note: String?
}

enum AppVersionDecision: Equatable {
    case none
    /// A newer version is in the store; the person may close it.
    case optional(latest: String, note: String?)
    /// This version is no longer allowed.
    case required(note: String?)
}

enum AppVersionRules {
    /// The App Store page of 存股獸 (App Store Connect App ID 6822974128).
    static let storeURL = URL(string: "https://apps.apple.com/app/id6822974128")!
    /// How long an answer is kept before the server is asked again.
    static let checkEvery: TimeInterval = 6 * 60 * 60

    /// "2.0.1" → [2, 0, 1]; nil for anything but one to four dot-separated whole numbers.
    static func parts(_ version: String) -> [Int]? {
        let pieces = version.trimmingCharacters(in: .whitespaces).split(separator: ".", omittingEmptySubsequences: false)
        guard (1...4).contains(pieces.count) else { return nil }
        var numbers: [Int] = []
        for piece in pieces {
            guard !piece.isEmpty, piece.allSatisfy({ $0.isASCII && $0.isNumber }), let number = Int(piece) else { return nil }
            numbers.append(number)
        }
        return numbers
    }

    /// Whether `a` is an older version than `b` ("2.0" < "2.0.1", "2.0" == "2.0.0"); nil when either cannot be read.
    static func older(_ a: String, than b: String) -> Bool? {
        guard let x = parts(a), let y = parts(b) else { return nil }
        for index in 0..<max(x.count, y.count) {
            let left = index < x.count ? x[index] : 0, right = index < y.count ? y[index] : 0
            if left != right { return left < right }
        }
        return false
    }

    /// What to show for the running version, given the server's answer and the newest version already closed with 稍後.
    static func decide(running: String, answer: AppVersionAnswer?, dismissed: String?) -> AppVersionDecision {
        guard let answer else { return .none }
        if older(running, than: answer.minimum) == true { return .required(note: cleaned(answer.note)) }
        guard older(running, than: answer.latest) == true else { return .none }
        if let dismissed, older(dismissed, than: answer.latest) != true { return .none }
        return .optional(latest: answer.latest, note: cleaned(answer.note))
    }

    private static func cleaned(_ note: String?) -> String? {
        guard let text = note?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return nil }
        return text
    }

    /// The server is asked again once the kept answer is older than `checkEvery` (or the clock went back).
    static func due(checkedAt: Date?, now: Date) -> Bool {
        guard let checkedAt else { return true }
        let age = now.timeIntervalSince(checkedAt)
        return age < 0 || age >= checkEvery
    }
}

/// Asks the server and holds what to show.
@MainActor final class AppVersionCheck: ObservableObject {
    static let answerKey = "appVersion.answer", checkedKey = "appVersion.checkedAt", dismissedKey = "appVersion.dismissed"

    static let shared = AppVersionCheck(
        defaults: .standard,
        allowed: UsageGate.allowed(arguments: ProcessInfo.processInfo.arguments, environment: ProcessInfo.processInfo.environment),
        running: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "",
        now: { Date() },
        fetch: { try await AppVersionCheck.fetch() })

    /// What the answer asks for (a closed optional note is `.none`).
    @Published private(set) var decision: AppVersionDecision = .none

    private let defaults: UserDefaults
    private let allowed: Bool
    private let running: String
    private let now: () -> Date
    private let fetch: () async throws -> AppVersionAnswer?
    private var asking = false

    init(defaults: UserDefaults, allowed: Bool, running: String, now: @escaping () -> Date,
         fetch: @escaping () async throws -> AppVersionAnswer?) {
        self.defaults = defaults
        self.allowed = allowed
        self.running = running
        self.now = now
        self.fetch = fetch
        if allowed { decision = AppVersionRules.decide(running: running, answer: kept, dismissed: dismissed) }
    }

    var kept: AppVersionAnswer? {
        get { defaults.data(forKey: Self.answerKey).flatMap { try? JSONDecoder().decode(AppVersionAnswer.self, from: $0) } }
        set { defaults.set(newValue.flatMap { try? JSONEncoder().encode($0) }, forKey: Self.answerKey) }
    }

    private var dismissed: String? { defaults.string(forKey: Self.dismissedKey) }

    /// On launch and on coming back to the front: the kept answer at once, the server's when it is due.
    func refresh() async {
        guard allowed else { return }
        decision = AppVersionRules.decide(running: running, answer: kept, dismissed: dismissed)
        // Covered by 「請更新」: asked on every open, so lowering `minimum` on the server frees the app at once.
        var covered = false
        if case .required = decision { covered = true }
        guard !asking, covered || AppVersionRules.due(checkedAt: defaults.object(forKey: Self.checkedKey) as? Date, now: now()) else { return }
        asking = true
        defer { asking = false }
        // A failure keeps the earlier answer and asks again on the next open. No row (a null answer, or the function
        // taken away) is an answer too: it clears a kept minimum, so removing the row frees a covered app.
        let answer: AppVersionAnswer?
        do { answer = try await fetch() } catch { return }
        kept = answer
        defaults.set(now(), forKey: Self.checkedKey)
        decision = AppVersionRules.decide(running: running, answer: answer, dismissed: dismissed)
    }

    /// 稍後 on the 「有新版本」 note: that version is not asked again.
    func later() {
        guard case .optional(let latest, _) = decision else { return }
        defaults.set(latest, forKey: Self.dismissedKey)
        decision = .none
    }

    /// `etftogo_app_version('ios')`; nil when the server has no row (or answers null).
    nonisolated static func fetch() async throws -> AppVersionAnswer? {
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent("rest/v1/rpc/etftogo_app_version"),
                                 cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(CloudConfig.anonKey)", forHTTPHeaderField: "Authorization")
        request.httpBody = Data(#"{"p_platform":"ios"}"#.utf8)
        let (bytes, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        guard let status = (response as? HTTPURLResponse)?.statusCode else { throw URLError(.badServerResponse) }
        // 404: the function is not there (not applied yet, or removed to switch the check off): nothing to show.
        if status == 404 { return nil }
        guard (200..<300).contains(status) else { throw URLError(.badServerResponse) }
        return try answer(bytes)
    }

    /// PostgREST answers a function returning jsonb with the object, or a bare `null`.
    nonisolated static func answer(_ bytes: Data) throws -> AppVersionAnswer? {
        if String(decoding: bytes, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines) == "null" { return nil }
        return try JSONDecoder().decode(AppVersionAnswer.self, from: bytes)
    }
}

/// 「請更新存股獸」: covers the whole app while this version is no longer allowed. No way past it but the App Store.
struct RequiredUpdateView: View {
    let note: String?
    @Environment(\.skin) private var skin
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(spacing: 18) {
            Spacer()
            Text("請更新存股獸").skinFont(.title(26)).foregroundStyle(skin.color(\.ink))
                .accessibilityAddTraits(.isHeader)
            Text(note ?? "這個版本已經停止支援，請到 App Store 更新到最新版本，你的資料都會保留。")
                .skinFont(.body(15)).foregroundStyle(skin.color(\.sub))
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            SkinButton("前往更新") { openURL(AppVersionRules.storeURL) }
                .accessibilityIdentifier("update-required-go")
            Spacer()
        }
        .padding(.horizontal, 32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(skin.color(\.page).ignoresSafeArea())
        // VoiceOver stays on this screen too, not on the app under it.
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityIdentifier("update-required")
    }
}
