import XCTest
@testable import ETFToGo

/// 會員＋AI on the phone: what `AIClient` sends to `etftogo-ai`, how the server's answers and refusals reach the
/// screen, and the figures each screen builds and lists under 「我只看這幾行喔」. No network: the transport is a fake.
final class AIClientTests: XCTestCase {
    /// What the fake transport was handed.
    private final class Recorder {
        var bodies: [Data] = []
        var tokens: [String] = []
    }

    /// 2026-12-06 12:00, Taipei.
    private let now = ISO8601DateFormatter().date(from: "2026-12-06T04:00:00Z")!

    private func client(status: Int = 200, reply: String, entitlement: String? = "signed-jws",
                        token: @escaping () async throws -> String = { "access-token" },
                        recorder: Recorder = Recorder()) -> AIClient {
        AIClient(token: token, entitlement: { entitlement }, send: { body, token in
            recorder.bodies.append(body)
            recorder.tokens.append(token)
            return (status, Data(reply.utf8))
        })
    }

    private func taipei(_ year: Int, _ month: Int, _ day: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: year, month: month, day: day, hour: 12))!
    }

    private func catalogue(_ holding: Holding) -> Fund {
        Fund.starters.first { $0.id == holding.symbol } ?? Fund(id: holding.symbol, name: holding.name, strategy: .unclassified)
    }

    private var holdings: [Holding] {
        [Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 50, broker: "A", strategy: .saving),
         Holding(symbol: "0056", name: "元大高股息", shares: 2000, unitCost: 30, broker: "A", strategy: .income),
         Holding(symbol: "0050", name: "元大台灣50", shares: 500, unitCost: 60, broker: "B", strategy: .saving)]
    }

    private func pocket(amounts: Bool, priced: Set<String> = ["0050", "0056"]) -> AIPocketContext {
        let prices = ["0050": 100.0, "0056": 35.0]
        return AIPocketContext.make(holdings: holdings,
                                    dividends: [Dividend(symbol: "0050", date: taipei(2026, 11, 20), amount: 1200, status: .paid),
                                                Dividend(symbol: "0056", date: taipei(2025, 11, 1), amount: 900, status: .paid),
                                                Dividend(symbol: "0056", date: taipei(2026, 12, 20), amount: 700, status: .announced)],
                                    fund: { self.catalogue($0) }, value: { holding in
                                        priced.contains(holding.symbol) ? prices[holding.symbol].map { $0 * holding.shares } : nil
                                    }, amounts: amounts, now: now)
    }

    // MARK: The contract

    func testTheKindsAreTheServersKinds() {
        XCTAssertEqual(AIKind.allCases.map(\.rawValue),
                       ["ask", "checkup", "explain_dividend", "narrative", "prospectus", "pdf_holdings", "voice_entry"])
        XCTAssertEqual(AIClient.path, "functions/v1/etftogo-ai")
        XCTAssertEqual(AICopy.disclaimer, "我說的僅供參考，不是投資建議喔")
    }

    func testAnAnswerComesBackWithThisMonthsCount() async throws {
        let recorder = Recorder()
        let ai = client(reply: #"{"kind":"ask","output":{"reply":"市值型占比最高。"},"usage":{"month":"2026-12","used":3,"cap":200}}"#,
                        recorder: recorder)
        let answer = try await ai.ask([AIChatMessage(role: .user, content: "哪一類最多？")], pocket: pocket(amounts: false))
        XCTAssertEqual(answer.output, AIAskReply(reply: "市值型占比最高。"))
        XCTAssertEqual(answer.usage, AIUsageCount(month: "2026-12", used: 3, cap: 200))
        XCTAssertEqual(answer.usage?.left, 197)
        XCTAssertEqual(recorder.tokens, ["access-token"])

        let sent = try XCTUnwrap(JSONSerialization.jsonObject(with: try XCTUnwrap(recorder.bodies.first)) as? [String: Any])
        XCTAssertEqual(Set(sent.keys), ["kind", "entitlement", "input"])
        XCTAssertEqual(sent["kind"] as? String, "ask")
        XCTAssertEqual(sent["entitlement"] as? String, "signed-jws")
        let input = try XCTUnwrap(sent["input"] as? [String: Any])
        let messages = try XCTUnwrap(input["messages"] as? [[String: Any]])
        XCTAssertEqual(messages.count, 1)
        XCTAssertEqual(Set(messages[0].keys), ["role", "content"], "The message's local id never leaves the phone")
        XCTAssertEqual(messages[0]["role"] as? String, "user")
        let sentPocket = try XCTUnwrap(input["pocket"] as? [String: Any])
        XCTAssertEqual(sentPocket["amountsIncluded"] as? Bool, false)
        XCTAssertNil(sentPocket["dividends12Months"], "Without amounts no dividend sum is sent")
    }

    func testEachKindSendsItsOwnName() async throws {
        let recorder = Recorder()
        let ai = client(reply: #"{"output":{}}"#, recorder: recorder)
        _ = try await ai.explainDividend(AIDividendInput(code: "0056", name: "元大高股息", frequency: "季配", announcements: []))
        _ = try await ai.narrative(AINarrativeInput(period: "2026 年 11 月", card: .init(dividends: nil, dcaMonths: 1, reconciles: 0,
                                                                                       newDexCards: 0, level: 3, xpEarned: nil,
                                                                                       feeSavings: nil, notes: [])))
        _ = try await ai.prospectus(AIProspectusInput(code: "0050", name: "元大台灣50", text: "說明書"))
        _ = try await ai.pdfHoldings(AIHoldingsTextInput(text: "0050 1000", source: .screenshot))
        _ = try await ai.voiceEntry(AIVoiceInput(transcript: "昨天買了一張0050", today: "2026-12-06", funds: []))
        let kinds = try recorder.bodies.map { body -> String? in
            (try JSONSerialization.jsonObject(with: body) as? [String: Any])?["kind"] as? String
        }
        XCTAssertEqual(kinds, ["explain_dividend", "narrative", "prospectus", "pdf_holdings", "voice_entry"])
    }

    // MARK: Refusals

    func testServerRefusalsBecomeTheScreensWords() {
        func error(_ status: Int, _ body: String) -> AIError { AIError.from(status: status, body: Data(body.utf8)) }
        XCTAssertEqual(error(402, #"{"error":"member_required","message":"…"}"#), .notMember)
        // 前 7 天的 10 次試用用完了: its own words, and the screen still offers the plan.
        XCTAssertEqual(error(402, #"{"error":"trial_over","trial":true,"used":10,"cap":10}"#), .trialOver)
        XCTAssertTrue(AIError.trialOver.leadsToPlan)
        XCTAssertEqual(AIUsageCopy.line(used: 3, cap: 10, trial: true), "免費試用還剩 7 次")
        XCTAssertEqual(AIUsageCopy.line(used: 10, cap: 10, trial: true), "免費試用用完了")
        XCTAssertEqual(AIClient.entitlement(purchase: nil, developer: false, trial: true), "")
        XCTAssertNil(AIClient.entitlement(purchase: nil, developer: false))
        XCTAssertEqual(error(429, #"{"error":"limit","month":"2026-12","used":20,"cap":20}"#), .limitReached(cap: 20))
        // The subscription's count (one cap shared by its accounts, the same number as an account's) ran out.
        XCTAssertEqual(error(429, #"{"error":"limit","month":"2026-12","used":20,"cap":20,"scope":"subscription"}"#),
                       .limitReached(cap: 20))
        // A body without figures still reads as the limit, in the general words.
        XCTAssertEqual(error(429, #"{"error":"limit","month":"2026-12"}"#), .limitReached(cap: nil))
        XCTAssertEqual(error(403, #"{"error":"shared"}"#), .shared)
        XCTAssertEqual(error(401, #"{"error":"not_signed_in"}"#), .notSignedIn)
        XCTAssertEqual(error(422, #"{"error":"refused"}"#), .refused)
        XCTAssertEqual(error(413, #"{"error":"too_large"}"#), .tooLarge)
        XCTAssertEqual(error(400, #"{"error":"bad_request"}"#), .badRequest)
        XCTAssertEqual(error(503, #"{"error":"ai_not_configured"}"#), .notOpen)
        XCTAssertEqual(error(503, #"{"error":"not_ready"}"#), .notOpen)
        XCTAssertEqual(error(502, #"{"error":"ai_failed"}"#), .failed)
        // Without a token the status decides: the function not deployed yet, the gateway, anything else.
        XCTAssertEqual(error(404, "Not Found"), .notOpen)
        XCTAssertEqual(error(401, ""), .notSignedIn)
        XCTAssertEqual(error(429, ""), .limitReached(cap: nil))
        XCTAssertEqual(error(500, ""), .failed)

        XCTAssertTrue(AIError.notMember.leadsToPlan)
        XCTAssertFalse(AIError.failed.leadsToPlan)
        XCTAssertEqual(AIError.limitReached(cap: 20).errorDescription, "這個月的 20 次用完了，下個月 1 號再來找我！")
        XCTAssertEqual(AIError.limitReached(cap: nil).errorDescription, "這個月的次數用完了，下個月 1 號再來找我！")
    }

    /// The usage line says nothing while plenty is left (the owner, 2026-12-18: no counts for their own sake).
    func testUsageLineOnlyWhenFewAreLeft() {
        XCTAssertNil(AIUsageCopy.line(used: 3, cap: 200))
        XCTAssertNil(AIUsageCopy.line(used: 179, cap: 200))
        XCTAssertEqual(AIUsageCopy.line(used: 180, cap: 200), "這個月還剩 20 次")
        XCTAssertNil(AIUsageCopy.line(used: 16, cap: 20))
        XCTAssertEqual(AIUsageCopy.line(used: 17, cap: 20), "這個月還剩 3 次")
        XCTAssertEqual(AIUsageCopy.line(used: 20, cap: 20), "這個月用完了")
        XCTAssertNil(AIUsageCopy.line(used: 0, cap: 0))
    }

    func testWithoutTheSubscriptionNothingIsSent() async {
        let recorder = Recorder()
        let ai = client(reply: "{}", entitlement: nil, recorder: recorder)
        do {
            _ = try await ai.explainDividend(AIDividendInput(code: "0056", name: "元大高股息", frequency: "", announcements: []))
            XCTFail("No subscription, no request")
        } catch {
            XCTAssertEqual(error as? AIError, .notMember)
        }
        XCTAssertTrue(recorder.bodies.isEmpty)
    }

    func testWithoutAnAccountNothingIsSent() async {
        let recorder = Recorder()
        let signedOut = client(reply: "{}", token: { throw AuthError.expired }, recorder: recorder)
        do { _ = try await signedOut.usage(); XCTFail("Signed out") } catch { XCTAssertEqual(error as? AIError, .notSignedIn) }
        let offline = client(reply: "{}", token: { throw AuthError.offline }, recorder: recorder)
        do { _ = try await offline.usage(); XCTFail("Offline") } catch { XCTAssertEqual(error as? AIError, .offline) }
        XCTAssertTrue(recorder.bodies.isEmpty)
    }

    func testANetworkFailureIsOfflineAndABrokenAnswerFailed() async {
        let unreachable = AIClient(token: { "t" }, entitlement: { "j" }, send: { _, _ in throw URLError(.notConnectedToInternet) })
        do { _ = try await unreachable.narrative(AINarrativeInput(period: "", card: .init(dividends: nil, dcaMonths: 0, reconciles: 0, newDexCards: 0, level: 1, xpEarned: nil, feeSavings: nil, notes: []))); XCTFail("Offline") } catch {
            XCTAssertEqual(error as? AIError, .offline)
        }
        // Sent, then out of time: not 「需要網路」, and it does not promise nothing was counted.
        let slow = AIClient(token: { "t" }, entitlement: { "j" }, send: { _, _ in throw URLError(.timedOut) })
        do { _ = try await slow.narrative(AINarrativeInput(period: "", card: .init(dividends: nil, dcaMonths: 0, reconciles: 0, newDexCards: 0, level: 1, xpEarned: nil, feeSavings: nil, notes: []))); XCTFail("Interrupted") } catch {
            XCTAssertEqual(error as? AIError, .interrupted)
        }
        let broken = client(reply: "<html>gateway</html>")
        do { _ = try await broken.checkup(AICheckupFacts.make(pocket: pocket(amounts: false), fee: { _ in nil }, components: { _ in nil },
                                                               distributions: { _ in [] }, now: now)); XCTFail("Broken") } catch {
            XCTAssertEqual(error as? AIError, .failed)
        }
        let limited = client(status: 429, reply: #"{"error":"limit","cap":20}"#)
        do { _ = try await limited.ask([AIChatMessage(role: .user, content: "嗨")], pocket: pocket(amounts: false)); XCTFail("Limit") } catch {
            XCTAssertEqual(error as? AIError, .limitReached(cap: 20))
        }
    }

    func testUsageNeedsAnAccountButNotTheSubscription() async throws {
        let recorder = Recorder()
        let ai = client(reply: #"{"kind":"usage","usage":{"month":"2026-12","kinds":{"ask":{"used":4,"cap":200},"checkup":{"used":0,"cap":20}}}}"#,
                        entitlement: nil, recorder: recorder)
        let usage = try await ai.usage()
        XCTAssertEqual(usage.count(.ask), AIUsageCount(month: "2026-12", used: 4, cap: 200))
        XCTAssertEqual(usage.count(.checkup)?.left, 20)
        XCTAssertNil(usage.count(.narrative))
        let sent = try XCTUnwrap(JSONSerialization.jsonObject(with: try XCTUnwrap(recorder.bodies.first)) as? [String: Any])
        XCTAssertEqual(sent["kind"] as? String, "usage")
        XCTAssertNil(sent["entitlement"])
    }

    // MARK: Lenient answers

    func testAnswersMissingFieldsStillDecode() throws {
        let decoder = JSONDecoder()
        let checkup = try decoder.decode(AICheckupResult.self, from: Data(#"{"observations":[{"topic":"weather","title":"其他"},{"topic":"fees","title":"費用","body":"b"}]}"#.utf8))
        XCTAssertEqual(checkup.summary, "")
        XCTAssertEqual(checkup.observations.map(\.kind), [.other, .fees])
        XCTAssertEqual(checkup.observations[0].body, "")
        let voice = try decoder.decode(AIVoiceEntry.self, from: Data(#"{"action":"buy","code":"0050","shares":1000}"#.utf8))
        XCTAssertEqual(voice.kind, .buy)
        XCTAssertEqual(voice.shares, 1000)
        XCTAssertEqual(voice.price, 0)
        XCTAssertEqual(voice.date, "")
        XCTAssertEqual(try decoder.decode(AIVoiceEntry.self, from: Data(#"{"action":"short"}"#.utf8)).kind, .unknown)
        XCTAssertEqual(try decoder.decode(AIHoldingLots.self, from: Data("{}".utf8)), AIHoldingLots(lots: [], notes: []))
        let lots = try decoder.decode(AIHoldingLots.self, from: Data(#"{"lots":[{"code":"0056","name":"元大高股息","shares":2000,"unitCost":33.5,"date":"2026-11-02"}]}"#.utf8))
        XCTAssertEqual(lots.lots, [AIHoldingLots.Lot(code: "0056", name: "元大高股息", shares: 2000, unitCost: 33.5, date: "2026-11-02")])
        let summary = try decoder.decode(AIProspectusSummary.self, from: Data(#"{"summary":"s","fees":[{"item":"經理費","value":"0.32%"}]}"#.utf8))
        XCTAssertEqual(summary.fees, [AIProspectusSummary.Fee(item: "經理費", value: "0.32%")])
        XCTAssertTrue(summary.sections.isEmpty && summary.risks.isEmpty)
        let explained = try decoder.decode(AIDividendExplanation.self, from: Data(#"{"headline":"h","terms":[{"term":"除息日"}]}"#.utf8))
        XCTAssertEqual(explained.points, [])
        XCTAssertEqual(explained.terms, [AIDividendExplanation.Term(term: "除息日", meaning: "")])
        XCTAssertEqual(try decoder.decode(AINarrative.self, from: Data(#"{"story":"s"}"#.utf8)), AINarrative(title: "", story: "s"))
    }

    // MARK: What each screen sends

    func testThePocketAddsLotsTogetherAndWeighsByValue() throws {
        let context = pocket(amounts: true)
        XCTAssertEqual(context.asOf, "2026-12-06")
        XCTAssertEqual(context.weightBasis, "value")
        XCTAssertEqual(context.funds.map(\.code), ["0050", "0056"])
        let first = context.funds[0]
        XCTAssertEqual(first.shares, 1500, "Two lots of 0050, one code")
        XCTAssertEqual(first.cost, 80_000)
        XCTAssertEqual(first.value, 150_000)
        XCTAssertEqual(first.weight, 0.682, accuracy: 0.0001)
        XCTAssertEqual(first.series, DexSeries.marketCap.rawValue)
        XCTAssertEqual(context.funds[1].series, DexSeries.highDividend.rawValue)
        XCTAssertEqual(context.series.map(\.series), [DexSeries.marketCap.rawValue, DexSeries.highDividend.rawValue])
        // Only the paid record of the past 12 months: not the one from 2025, not the announced one.
        XCTAssertEqual(context.dividendCount12Months, 1)
        XCTAssertEqual(context.dividends12Months, 1200)
        XCTAssertEqual(context.dividendsByMonth, [AIPocketContext.Month(month: "2026-11", amount: 1200)])
        XCTAssertTrue(context.lines.contains { $0.contains("NT$") })
    }

    func testWithoutAmountsNoDollarFigureIsSent() throws {
        let context = pocket(amounts: false)
        XCTAssertFalse(context.amountsIncluded)
        XCTAssertTrue(context.funds.allSatisfy { $0.cost == nil && $0.value == nil })
        XCTAssertNil(context.dividends12Months)
        XCTAssertTrue(context.dividendsByMonth.isEmpty)
        XCTAssertEqual(context.dividendCount12Months, 1)
        XCTAssertFalse(context.lines.joined().contains("NT$"))
        let sent = try XCTUnwrap(JSONSerialization.jsonObject(with: try JSONEncoder().encode(context)) as? [String: Any])
        XCTAssertNil(sent["dividends12Months"])
        XCTAssertEqual((sent["dividendsByMonth"] as? [Any])?.count, 0)
        let funds = try XCTUnwrap(sent["funds"] as? [[String: Any]])
        XCTAssertEqual(funds.count, 2)
        for fund in funds { XCTAssertNil(fund["cost"]); XCTAssertNil(fund["value"]) }
        XCTAssertNil(sent["fundsLeftOut"], "Nothing was left out, so no count is sent")
    }

    func testAFundWithoutAPriceWeighsTheWholePocketByCost() {
        let context = pocket(amounts: true, priced: ["0050"])
        XCTAssertEqual(context.weightBasis, "cost")
        XCTAssertEqual(context.funds.map(\.code), ["0050", "0056"])
        XCTAssertEqual(context.funds[0].weight, 0.571, accuracy: 0.0001)
        XCTAssertNil(context.funds[1].value)
        XCTAssertEqual(context.funds[1].cost, 60_000)
    }

    func testTheCheckupFactsHaveNoAmountAndNoScore() throws {
        let components = [
            "0050": ComponentSnapshot(symbol: "0050", date: "2026-11-30", components: [FundComponent(symbol: "2330", name: "台積電", weight: 50),
                                                                                     FundComponent(symbol: "2317", name: "鴻海", weight: 10)], source: "test"),
            "0056": ComponentSnapshot(symbol: "0056", date: "2026-11-30", components: [FundComponent(symbol: "2330", name: "台積電", weight: 5),
                                                                                     FundComponent(symbol: "2454", name: "聯發科", weight: 3)], source: "test"),
        ]
        let notices = [
            "0050": [OfficialDistribution(ex: "2026-10-21", pay: "2026-11-20", amount: 1.0),
                     OfficialDistribution(ex: "2026-07-17", pay: "2026-08-12", amount: 1.0),
                     OfficialDistribution(ex: "2025-10-20", pay: "2025-11-14", amount: 1.0)],
            "0056": [OfficialDistribution(ex: "2026-10-22", pay: "2026-11-13", amount: 0.8)],
        ]
        let facts = AICheckupFacts.make(pocket: pocket(amounts: false), fee: { $0 == "0050" ? 0.43 : nil },
                                        components: { components[$0] }, distributions: { notices[$0] ?? [] }, now: now)
        XCTAssertEqual(facts.funds.map(\.payMonths), [[7, 10], [10]], "Only ex-dates of the past year")
        XCTAssertEqual(facts.payMonths, [AICheckupFacts.MonthCount(month: 7, funds: 1), AICheckupFacts.MonthCount(month: 10, funds: 2)])
        XCTAssertEqual(facts.overlaps, [AICheckupFacts.Pair(a: "0050", b: "0056", sharedStocks: 1, sharedWeightPercent: 5)])
        XCTAssertEqual(facts.weightedFeePercent ?? 0, 0.43, accuracy: 0.0001)
        XCTAssertEqual(facts.feeKnownWeight, 0.682, accuracy: 0.0001)
        let json = String(decoding: try JSONEncoder().encode(AICheckupInput(facts: facts)), as: UTF8.self)
        XCTAssertFalse(json.contains("cost") || json.contains("value\":") || json.contains("score"), json)
        XCTAssertFalse(facts.lines.joined().contains("NT$"))
    }

    func testTheDividendNoticesAreTheNewestEight() throws {
        XCTAssertNil(AIDividendInput.make(code: "0056", name: "元大高股息", frequency: "季配", list: []))
        let list: [OfficialDistribution] = (1...10).map { (month: Int) -> OfficialDistribution in
            let amount: Double? = month == 10 ? nil : 1.0
            return OfficialDistribution(ex: String(format: "2026-%02d-15", month), pay: "", amount: amount)
        }
        let input = try XCTUnwrap(AIDividendInput.make(code: "0056", name: "元大高股息", frequency: nil, list: list.shuffled()))
        XCTAssertEqual(input.frequency, "")
        XCTAssertEqual(input.announcements.count, 8)
        XCTAssertEqual(input.announcements.first?.exDate, "2026-10-15")
        XCTAssertEqual(input.announcements.last?.exDate, "2026-03-15")
        XCTAssertEqual(input.announcements.first?.perShare, 0, "Not announced yet")
        XCTAssertTrue(input.lines[1].contains("金額未公告"))
    }

    func testTheStoryGetsTheReportCardButNeverTheFeeComparison() {
        let card = ReportCard(title: "2026 年 11 月", dividends: 3_200.4, dcaMonths: 1, reconciles: 1, newDexCards: 2, level: 5,
                              xpEarned: 180, notes: ["領息 2 筆，來自 1 檔。"], feeSavings: 500)
        let shown = AINarrativeInput.make(card, showDividends: true)
        XCTAssertEqual(shown.period, "2026 年 11 月")
        XCTAssertEqual(shown.card.dividends, 3_200)
        XCTAssertNil(shown.card.feeSavings)
        XCTAssertEqual(shown.card.newDexCards, 2)
        XCTAssertEqual(shown.card.notes, ["領息 2 筆，來自 1 檔。"])
        let hidden = AINarrativeInput.make(card, showDividends: false)
        XCTAssertNil(hidden.card.dividends)
        XCTAssertFalse(hidden.lines.joined().contains("NT$"))
    }

    func testVoiceAskRequiresConsentAndFinalWords() {
        XCTAssertNil(AskPocket.question("0050", final: true, allowed: false))
        XCTAssertNil(AskPocket.question("我的配息", final: false, allowed: true))
        XCTAssertNil(AskPocket.question("  \n ", final: true, allowed: true))
        XCTAssertNil(AskPocket.question("……？", final: true, allowed: true))
        XCTAssertEqual(AskPocket.question("  0050  ", final: true, allowed: true), "0050")
        XCTAssertEqual(AskPocket.question("  我的配息？\n", final: true, allowed: true), "我的配息？")
        XCTAssertNotEqual(AskPocket.voiceKey, AIConsent.key)
        XCTAssertNotEqual(AskPocket.voiceKey, AskPocket.amountsKey)
    }

    func testVoiceAskKeepsTheServerLimitWithoutSplittingCharacters() {
        let prefix = String(repeating: "問", count: AskPocket.questionLimit - 1)
        XCTAssertEqual(AskPocket.question(prefix + "😀", final: true, allowed: true), prefix)
    }

    func testTheConversationStartsWithAQuestion() {
        let turns: [AIChatMessage] = (0..<13).map { (i: Int) -> AIChatMessage in
            let role: AIChatMessage.Role = i.isMultiple(of: 2) ? .user : .assistant
            return AIChatMessage(role: role, content: "\(i)")
        }
        let sent = AskPocket.history(turns)
        XCTAssertEqual(sent.first?.role, .user)
        XCTAssertEqual(sent.count, 11, "The last 11, which start with a question")
        XCTAssertEqual(sent.first?.content, "2")
        XCTAssertEqual(sent.last?.content, "12")
        XCTAssertEqual(AskPocket.history(Array(turns.prefix(3))).count, 3)
        // Two questions in a row (the first went unanswered): the last 11 start with an answer, which is left out.
        let roles: [AIChatMessage.Role] = [.user, .assistant, .user, .user, .assistant, .user,
                                           .assistant, .user, .assistant, .user, .assistant, .user]
        let unanswered = roles.enumerated().map { AIChatMessage(role: $0.element, content: "\($0.offset)") }
        XCTAssertEqual(AskPocket.history(unanswered).map(\.content), (2..<12).map { "\($0)" })
    }

    /// The same numbers and steps as `conversation` in Backend/supabase/functions/etftogo-ai/plans.ts (plans_test.ts
    /// checks the server side with the same cases), so the server never cuts what the phone sent.
    func testTheConversationIsCutAsTheServerCutsIt() {
        XCTAssertEqual([AskPocket.questionLimit, AskPocket.turnLimit, AskPocket.replyLimit, AskPocket.conversationLimit],
                       [500, 11, 1_200, 6_000])
        func turn(_ role: AIChatMessage.Role, _ text: String) -> AIChatMessage { AIChatMessage(role: role, content: text) }

        // Long turns: each cut, then the oldest dropped until all fit 6,000, a question first.
        let long = (0..<11).map { i in
            i.isMultiple(of: 2) ? turn(.user, String(repeating: "問", count: 5_000)) : turn(.assistant, String(repeating: "答", count: 5_000))
        }
        let kept = AskPocket.history(long)
        let total = kept.reduce(0) { $0 + $1.content.utf16.count }
        XCTAssertLessThanOrEqual(total, AskPocket.conversationLimit)
        XCTAssertEqual(kept.first?.role, .user)
        XCTAssertEqual(kept.last?.content, String(repeating: "問", count: AskPocket.questionLimit))
        XCTAssertTrue(kept.allSatisfy { (message: AIChatMessage) -> Bool in
            let limit: Int = message.role == .user ? AskPocket.questionLimit : AskPocket.replyLimit
            return message.content.utf16.count <= limit
        })
        // 6 × 500 + 5 × 1,200 = 9,000: the two oldest questions and answers go, 5,600 are left.
        XCTAssertEqual(kept.count, 7)
        XCTAssertEqual(total, 4 * 500 + 3 * 1_200)

        // The largest conversation the phone keeps goes whole.
        let largest = (0..<7).map { i in
            i.isMultiple(of: 2) ? turn(.user, String(repeating: "問", count: 500)) : turn(.assistant, String(repeating: "答", count: 1_200))
        }
        XCTAssertEqual(AskPocket.history(largest).map(\.content), largest.map(\.content))

        // Counted in UTF-16 units as JavaScript counts: an emoji is two, and is never cut in half.
        let emoji = AskPocket.history([turn(.user, String(repeating: "😀", count: 400))])
        XCTAssertEqual(emoji.first?.content, String(repeating: "😀", count: 250))
        XCTAssertEqual(emoji.first?.content.utf16.count, 500)
    }

    func testTextIsCutBetweenCharactersInUTF16Units() {
        XCTAssertEqual(AIText.prefix("說明書", utf16: 2), "說明")
        XCTAssertEqual(AIText.prefix("說明書", utf16: 10), "說明書")
        XCTAssertEqual(AIText.prefix("a😀b", utf16: 2), "a", "A character the cut would split is left out whole")
        XCTAssertEqual(AIText.prefix("a😀b", utf16: 3), "a😀")
        XCTAssertEqual(AIText.prefix("👍🏽x", utf16: 3), "", "One character of four units")
        XCTAssertEqual(AIText.jsonLength(AIPocketContext.Slice(series: "市值型", weight: 0.5)),
                       #"{"series":"市值型","weight":0.5}"#.utf16.count)
    }

    func testABigPocketLeavesOutItsSmallestFunds() throws {
        let funds = (0..<100).map { i in
            AIPocketContext.Fund(code: String(format: "%05d", i), name: "測試用的一檔很長很長的 ETF 名稱 \(i)", series: "市值型",
                                 shares: 1_000, cost: 100_000, value: 120_000, weight: Double(100 - i) / 5_050)
        }
        let whole = AIPocketContext(asOf: "2026-12-06", weightBasis: "value", funds: funds, series: [.init(series: "市值型", weight: 1)],
                                    dividendCount12Months: 3, dividends12Months: 1_200,
                                    dividendsByMonth: [.init(month: "2026-11", amount: 1_200)], amountsIncluded: true)
        XCTAssertGreaterThan(AIText.jsonLength(whole), 5_000)
        let sent = whole.fitted()
        XCTAssertLessThanOrEqual(AIText.jsonLength(sent), AIPocketContext.sendLimit)
        XCTAssertLessThan(AIPocketContext.sendLimit, 5_000, "Within the server's LIMITS.askPocket, with room to spare")
        XCTAssertGreaterThan(sent.funds.count, 10)
        XCTAssertEqual(sent.funds, Array(funds.prefix(sent.funds.count)), "The largest are kept")
        XCTAssertEqual(sent.fundsLeftOut, funds.count - sent.funds.count)
        XCTAssertEqual(sent.series, whole.series)
        XCTAssertEqual(sent.dividends12Months, 1_200)
        // As many as fit: one more would not.
        var more = sent
        more.funds = Array(funds.prefix(sent.funds.count + 1))
        more.fundsLeftOut = funds.count - more.funds.count
        XCTAssertGreaterThan(AIText.jsonLength(more), AIPocketContext.sendLimit)
        // The screen and the model are both told.
        XCTAssertTrue(sent.lines.contains("另有 \(funds.count - sent.funds.count) 檔占比較小的持股沒有送出（資料太長）"))
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: try JSONEncoder().encode(sent)) as? [String: Any])
        XCTAssertEqual(json["fundsLeftOut"] as? Int, funds.count - sent.funds.count)

        // A pocket that fits is sent as it is, with no count.
        let small = pocket(amounts: true)
        XCTAssertEqual(small.fitted(), small)
        XCTAssertNil(small.fundsLeftOut)
        XCTAssertFalse(small.lines.joined().contains("另有"))
    }

    func testBigCheckupFactsLeaveOutTheSmallestFundsAndTheirOverlaps() {
        let funds = (0..<150).map { i in
            AICheckupFacts.Fund(code: String(format: "%05d", i), name: "測試用的一檔很長很長的 ETF 名稱 \(i)", series: "高股息",
                                weight: 0.006, annualFeePercent: 0.3, payMonths: [1, 4, 7, 10])
        }
        let whole = AICheckupFacts(weightBasis: "cost", funds: funds, series: [.init(series: "高股息", weight: 1)],
                                   overlaps: [.init(a: "00000", b: "00001", sharedStocks: 3, sharedWeightPercent: 1),
                                              .init(a: "00000", b: "00149", sharedStocks: 2, sharedWeightPercent: 0.5)],
                                   weightedFeePercent: 0.3, feeKnownWeight: 1,
                                   payMonths: [1, 4, 7, 10].map { AICheckupFacts.MonthCount(month: $0, funds: 150) })
        let sent = whole.fitted()
        XCTAssertLessThanOrEqual(AIText.jsonLength(sent), AICheckupFacts.sendLimit)
        XCTAssertLessThan(AICheckupFacts.sendLimit, 8_000, "Within the server's LIMITS.checkupFacts")
        XCTAssertEqual(sent.funds, Array(funds.prefix(sent.funds.count)))
        XCTAssertEqual(sent.fundsLeftOut, funds.count - sent.funds.count)
        XCTAssertEqual(sent.overlaps, [whole.overlaps[0]], "An overlap naming a fund left out goes too")
        XCTAssertEqual(sent.payMonths, whole.payMonths, "The months still count every fund")
        XCTAssertTrue(sent.lines.contains("另有 \(funds.count - sent.funds.count) 檔占比較小的持股沒有送出（資料太長）"))
    }

    // MARK: The tools and the demo

    func testTheToolsOpenTheirScreens() {
        XCTAssertEqual(AITool.ask.route(now: now), .askPocket)
        XCTAssertEqual(AITool.checkup.route(now: now), .checkup)
        XCTAssertNil(AITool.explainDividend.route(now: now), "白話解讀 opens from a fund's 配息 page")
        XCTAssertEqual(AITool.narrative.route(now: now), .pocketNarrative(YearMonth(year: 2026, month: 11)))
        XCTAssertEqual(AITool.planLine, "怪獸會員全部功能・問怪獸・組合體檢・配息白話解讀・怪獸戰報・說明書重點・語音記帳")
    }

    func testTheDemoAnswersSayTheyAreSamples() async throws {
        let demo = AIClient.demo
        let reply = try await demo.ask([AIChatMessage(role: .user, content: "嗨")], pocket: pocket(amounts: false))
        XCTAssertTrue(reply.output.reply.hasPrefix(AIDemoAnswers.mark))
        let checkup = try await demo.checkup(AICheckupFacts.make(pocket: pocket(amounts: false), fee: { _ in nil }, components: { _ in nil },
                                                                 distributions: { _ in [] }, now: now))
        XCTAssertTrue(checkup.output.summary.hasPrefix(AIDemoAnswers.mark))
        XCTAssertFalse(checkup.output.observations.isEmpty)
        let explained = try await demo.explainDividend(AIDividendInput(code: "0056", name: "元大高股息", frequency: "", announcements: []))
        XCTAssertTrue(explained.output.headline.hasPrefix(AIDemoAnswers.mark))
        let story = try await demo.narrative(AINarrativeInput(period: "", card: .init(dividends: nil, dcaMonths: 0, reconciles: 0, newDexCards: 0, level: 1, xpEarned: nil, feeSavings: nil, notes: [])))
        XCTAssertTrue(story.output.title.hasPrefix(AIDemoAnswers.mark))
        let usage = try await demo.usage()
        XCTAssertEqual(usage.count(.ask)?.cap, 200)
        do { _ = try await demo.prospectus(AIProspectusInput(code: "0050", name: "", text: "")); XCTFail("No sample") } catch {
            XCTAssertEqual(error as? AIError, .badRequest)
        }
    }

    /// 開發者帳號 without a purchase: an empty entitlement goes, and the server checks the developer list itself.
    func testADeveloperWithoutAPurchaseSendsAnEmptyEntitlement() {
        XCTAssertEqual(AIClient.entitlement(purchase: "jws", developer: true), "jws", "a purchase is always sent")
        XCTAssertEqual(AIClient.entitlement(purchase: "jws", developer: false), "jws")
        XCTAssertEqual(AIClient.entitlement(purchase: nil, developer: true), "")
        XCTAssertNil(AIClient.entitlement(purchase: nil, developer: false), "anyone else: 會員＋AI first")
    }
}
