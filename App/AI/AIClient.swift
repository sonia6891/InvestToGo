import Foundation
import StoreKit
import UIKit

/// What the AI helper can be asked: the Edge Function's `kind`.
enum AIKind: String, CaseIterable, Codable {
    case ask, checkup
    case explainDividend = "explain_dividend"
    case narrative, prospectus
    case pdfHoldings = "pdf_holdings"
    case voiceEntry = "voice_entry"
}

/// Why an AI call came back without an answer, in the words the screen shows.
enum AIError: Error, Equatable, LocalizedError {
    /// No account on this phone, or its sign-in has expired.
    case notSignedIn
    /// No 會員＋AI subscription on this Apple ID (or the server could not confirm one).
    case notMember
    /// 前 7 天的 10 次試用用完了 (the server's `trial_over`).
    case trialOver
    /// This month's uses of this kind are spent; `cap` when the server said how many there are.
    case limitReached(cap: Int?)
    /// The subscription has been used by too many accounts this month.
    case shared
    /// The service is not switched on yet (the function or its SQL is not deployed, or no model key is set).
    case notOpen
    /// No network, or the server did not answer.
    case offline
    /// The connection broke or timed out after the request had gone: the server may have counted the use and the
    /// model may have answered, so the words do not say it was the network, nor that nothing was counted.
    case interrupted
    /// The model would not answer this.
    case refused
    case tooLarge
    case badRequest
    /// Anything else: the model or the server failed. The server always gives the use back when Anthropic answered
    /// with an error (nothing billed), but a useless answer the model was billed for only up to 5 times a month per
    /// kind; after that it counts, so the words never promise it was free.
    case failed

    var errorDescription: String? {
        switch self {
        case .notSignedIn: return "先登入帳號，我才能幫你喔。"
        case .notMember: return "這是會員＋AI 才有的功能，訂閱就能用！"
        case .trialOver: return "免費試用的 10 次用完了，訂會員＋AI 就能繼續用！"
        case .limitReached(let cap):
            if let cap { return "這個月的 \(cap) 次用完了，下個月 1 號再來找我！" }
            return "這個月的次數用完了，下個月 1 號再來找我！"
        case .shared: return "這個訂閱這個月登入太多帳號了，換回原本的帳號就能用。"
        case .notOpen: return "AI 還沒開放，晚點再來試試。"
        case .offline: return "要連上網路我才能幫你想喔。"
        case .interrupted: return "等太久或斷線了，我沒收到回答。這次可能已經算一次，等一下再試試。"
        case .refused: return "這題我不方便回答，換個問法試試？"
        case .tooLarge: return "太長了我看不完，縮短一點再試試。"
        case .badRequest: return "資料格式不對，更新一下 App 再試試。"
        case .failed: return "AI 暫時沒回應，等一下再試試。"
        }
    }

    /// The screen offers the 會員＋AI plan instead of 「再試一次」.
    var leadsToPlan: Bool { self == .notMember || self == .trialOver }

    /// The server's answer when it is not a 200: its `error` token first, else the HTTP status.
    static func from(status: Int, body: Data) -> AIError {
        let decoded = try? JSONDecoder().decode(ErrorBody.self, from: body)
        // A plain String (no token is ""), so each case is an ordinary string match.
        switch decoded?.error ?? "" {
        case "not_signed_in": return .notSignedIn
        case "member_required": return .notMember
        case "trial_over": return .trialOver
        case "limit": return .limitReached(cap: decoded?.cap)
        case "shared": return .shared
        case "refused": return .refused
        case "too_large": return .tooLarge
        case "bad_request", "method": return .badRequest
        case "ai_not_configured", "not_ready": return .notOpen
        case "ai_failed": return .failed
        default: break
        }
        switch status {
        case 401: return .notSignedIn
        case 402: return .notMember
        case 403: return .shared
        case 404, 503: return .notOpen
        case 413: return .tooLarge
        case 422: return .refused
        case 429: return .limitReached(cap: nil)
        case 400: return .badRequest
        default: return .failed
        }
    }

    private struct ErrorBody: Decodable {
        var error: String
        var cap: Int?
    }
}

/// An answer and this month's count for its kind (nil when the server did not send one).
struct AIAnswer<Output> {
    let output: Output
    let usage: AIUsageCount?
}
extension AIAnswer: Equatable where Output: Equatable {}

/// Talks to the Edge Function `etftogo-ai` (Backend/supabase/functions/etftogo-ai/index.ts) with the account's own
/// access token, the same base URL and `apikey` as cloud sync (`CloudConfig`), and the JWS of this Apple ID's current
/// 會員＋AI subscription, which the server verifies with Apple's certificates before any use is counted.
///
/// Nothing is cached or kept: each call sends what its screen showed under 「我只看這幾行喔」 and returns the answer.
/// The three parts are swappable for tests (`AIClientTests`) and for UI tests (`demo`).
struct AIClient {
    /// The account's access token; throws `AuthError` without one.
    var token: () async throws -> String
    /// The JWS of the current 會員＋AI transaction; nil when this Apple ID has none.
    var entitlement: () async -> String?
    /// Sends a request body with a token; returns the HTTP status and the body. Throws only for the network.
    var send: (_ body: Data, _ token: String) async throws -> (status: Int, body: Data)

    static let path = "functions/v1/etftogo-ai"

    /// The real service, or the canned answers of `--ui-testing --demo-ai`.
    @MainActor static var live: AIClient {
        if MembershipStore.demoAI(from: ProcessInfo.processInfo.arguments) { return demo }
        return AIClient(
            token: { try await AccountStore.shared.accessToken() },
            entitlement: {
                AIClient.entitlement(purchase: await AIClient.currentEntitlement(),
                                     developer: await MainActor.run { MembershipStore.shared.developer },
                                     trial: await MainActor.run { MembershipStore.shared.aiTrial })
            },
            send: { body, token in try await AIClient.post(body, token: token) })
    }

    /// What is sent as `entitlement`: the 會員＋AI purchase's JWS; for a 開發者帳號 without one, an empty string, and the
    /// server checks the developer list itself (etftogo-ai `developerSubscription`); otherwise nil (`AIError.notMember`).
    /// The same empty string during 前 7 天的 AI 試用 (`MembershipStore.aiTrial`): the server counts the account's 10 answers.
    nonisolated static func entitlement(purchase: String?, developer: Bool, trial: Bool = false) -> String? {
        purchase ?? ((developer || trial) ? "" : nil)
    }

    // MARK: Kinds

    func ask(_ messages: [AIChatMessage], pocket: AIPocketContext) async throws -> AIAnswer<AIAskReply> {
        try await run(.ask, input: AIAskInput(messages: messages, pocket: pocket))
    }
    func checkup(_ facts: AICheckupFacts) async throws -> AIAnswer<AICheckupResult> {
        try await run(.checkup, input: AICheckupInput(facts: facts))
    }
    func explainDividend(_ input: AIDividendInput) async throws -> AIAnswer<AIDividendExplanation> {
        try await run(.explainDividend, input: input)
    }
    func narrative(_ input: AINarrativeInput) async throws -> AIAnswer<AINarrative> {
        try await run(.narrative, input: input)
    }
    func prospectus(_ input: AIProspectusInput) async throws -> AIAnswer<AIProspectusSummary> {
        try await run(.prospectus, input: input)
    }
    func pdfHoldings(_ input: AIHoldingsTextInput) async throws -> AIAnswer<AIHoldingLots> {
        try await run(.pdfHoldings, input: input)
    }
    func voiceEntry(_ input: AIVoiceInput) async throws -> AIAnswer<AIVoiceEntry> {
        try await run(.voiceEntry, input: input)
    }

    /// This month's count of every kind. Needs a signed-in account, not a subscription.
    func usage() async throws -> AIUsage {
        let token = try await signedInToken()
        let body = try JSONEncoder().encode(UsageRequest())
        let (status, data) = try await exchange(body, token: token)
        guard status == 200 else { throw AIError.from(status: status, body: data) }
        guard let reply = try? JSONDecoder().decode(UsageReply.self, from: data) else { throw AIError.failed }
        return reply.usage
    }

    // MARK: The exchange

    /// Any kind: token, subscription, request, answer. Errors are always `AIError`.
    func run<Input: Encodable, Output: Decodable>(_ kind: AIKind, input: Input) async throws -> AIAnswer<Output> {
        let token = try await signedInToken()
        guard let jws = await entitlement() else { throw AIError.notMember }
        let body: Data
        do { body = try JSONEncoder().encode(Envelope(kind: kind.rawValue, entitlement: jws, input: input)) } catch { throw AIError.badRequest }
        let (status, data) = try await exchange(body, token: token)
        guard status == 200 else { throw AIError.from(status: status, body: data) }
        guard let reply = try? JSONDecoder().decode(Reply<Output>.self, from: data) else { throw AIError.failed }
        return AIAnswer(output: reply.output, usage: reply.usage)
    }

    private func signedInToken() async throws -> String {
        do { return try await token() } catch AuthError.offline { throw AIError.offline } catch { throw AIError.notSignedIn }
    }

    private func exchange(_ body: Data, token: String) async throws -> (status: Int, body: Data) {
        // The request runs on for a while if the app goes to the background meanwhile (a long prospectus), so it is
        // not cut off the moment the person switches apps.
        let task = await UIApplication.shared.beginBackgroundTask(withName: "AI")
        defer { if task != .invalid { Task { @MainActor in UIApplication.shared.endBackgroundTask(task) } } }
        do { return try await send(body, token) } catch let error as AIError { throw error } catch {
            // Sent, then cut off or out of time: not 「需要網路」.
            if let code = (error as? URLError)?.code, [.timedOut, .networkConnectionLost, .cancelled].contains(code) { throw AIError.interrupted }
            throw AIError.offline
        }
    }

    private struct Envelope<Input: Encodable>: Encodable {
        let kind: String
        let entitlement: String
        let input: Input
    }
    private struct UsageRequest: Encodable { let kind = "usage" }
    private struct Reply<Output: Decodable>: Decodable {
        let output: Output
        let usage: AIUsageCount?
    }
    private struct UsageReply: Decodable { let usage: AIUsage }

    // MARK: The real service

    private static let session = URLSession(configuration: .ephemeral)

    static func post(_ body: Data, token: String) async throws -> (status: Int, body: Data) {
        // A long prospectus can take the model a while: more room than cloud sync's 20 seconds.
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent(path), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 90)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = body
        let (data, response) = try await session.data(for: request)
        return ((response as? HTTPURLResponse)?.statusCode ?? 0, data)
    }

    /// The signed transaction of this Apple ID's current 會員＋AI subscription (月繳 or 年繳), as StoreKit received it
    /// from Apple. Only a verified, unrevoked one is sent; the server checks Apple's signature again.
    static func currentEntitlement() async -> String? {
        for await result in Transaction.currentEntitlements {
            guard case .verified(let transaction) = result, MembershipProducts.ai.contains(transaction.productID),
                  transaction.revocationDate == nil else { continue }
            return result.jwsRepresentation
        }
        return nil
    }
}

// MARK: - UI tests and screenshots

extension AIClient {
    /// `--ui-testing --demo-ai`: no network, no account, no purchase. Every answer is a fixed sample that says it is
    /// one, so a screenshot can never pass for advice.
    static var demo: AIClient {
        AIClient(token: { "demo" }, entitlement: { "demo" }, send: { body, _ in
            let kind = (try? JSONDecoder().decode(DemoKind.self, from: body))?.kind ?? ""
            guard let json = AIDemoAnswers.json(for: kind) else { return (400, Data(#"{"error":"bad_request"}"#.utf8)) }
            return (200, Data(json.utf8))
        })
    }
    private struct DemoKind: Decodable { let kind: String }
}

/// The canned answers of `AIClient.demo`, one per kind.
enum AIDemoAnswers {
    static let mark = "（示意回覆）"

    /// The monthly caps of the service (`etftogo.ai_cap` in 20261210_etftogo_ai_usage.sql), so the demo's counts
    /// look like the real ones.
    static let caps: [AIKind: Int] = [.ask: 200, .checkup: 20, .explainDividend: 60, .narrative: 20, .prospectus: 30,
                                      .pdfHoldings: 20, .voiceEntry: 150]

    /// Nil for a kind the demo has no sample of (the I2 kinds): the screen then shows its error.
    static func json(for kind: String) -> String? {
        let cap = AIKind(rawValue: kind).flatMap { caps[$0] } ?? 20
        let usage = #""usage":{"month":"2026-12","used":1,"cap":\#(cap)}"#
        switch kind {
        case AIKind.ask.rawValue:
            return #"{"kind":"ask","output":{"reply":"\#(mark)你的怪獸裡市值型占比最高。市值型 ETF 追蹤大型公司組成的指數，成分分散在很多家公司。"},\#(usage)}"#
        case AIKind.checkup.rawValue:
            return #"{"kind":"checkup","output":{"summary":"\#(mark)你的組合以市值型為主。","observations":[{"topic":"concentration","title":"集中度","body":"單一類型占一半以上時，這一類的漲跌會主導整個怪獸。"},{"topic":"dividendTiming","title":"配息時間","body":"配息集中在幾個月，其他月份就比較少現金流入。"}]},\#(usage)}"#
        case AIKind.explainDividend.rawValue:
            return #"{"kind":"explain_dividend","output":{"headline":"\#(mark)這次每股配 1 元","points":["除息日前一天還持有，才領得到這次配息。","發放日會直接匯進你的交割帳戶。"],"terms":[{"term":"除息日","meaning":"這天起買進的股票就領不到這次的配息。"}]},\#(usage)}"#
        case AIKind.narrative.rawValue:
            return #"{"kind":"narrative","output":{"title":"\#(mark)穩穩前進的一個月","story":"這個月你按時定期定額，也記下了配息，存股獸都幫你記下來了！"},\#(usage)}"#
        case "usage":
            // Nothing asked yet this month: each screen opens at 0 and its answer makes it 1.
            let entries: [String] = AIKind.allCases.map { (each: AIKind) -> String in
                let eachCap: Int = caps[each] ?? 20
                return #""\#(each.rawValue)":{"used":0,"cap":\#(eachCap)}"#
            }
            let kinds: String = entries.joined(separator: ",")
            return #"{"kind":"usage","usage":{"month":"2026-12","kinds":{\#(kinds)}}}"#
        default:
            return nil
        }
    }
}
