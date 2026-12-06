import XCTest
@testable import ETFToGo

/// 會員＋AI on the phone: what `AIClient` sends to `etftogo-ai`, how the server's answers and refusals reach the
/// screen, and the figures each screen builds and lists under 「會送出的資料」. No network: the transport is a fake.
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
        XCTAssertEqual(AICopy.disclaimer, "內容僅供參考，不構成投資建議")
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
        XCTAssertEqual(error(429, #"{"error":"limit","month":"2026-12","used":20,"cap":20}"#), .limitReached(cap: 20))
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
        XCTAssertEqual(AIError.limitReached(cap: 20).errorDescription, "這個月的次數用完了（每月 20 次），下個月 1 號會重新計算。")
        XCTAssertEqual(AIError.limitReached(cap: nil).errorDescription, "這個月的次數用完了，下個月 1 號會重新計算。")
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
        let list = (1...10).map { OfficialDistribution(ex: String(format: "2026-%02d-15", $0), pay: "", amount: $0 == 10 ? nil : 1) }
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

    func testTheConversationStartsWithAQuestion() {
        let turns = (0..<13).map { AIChatMessage(role: $0.isMultiple(of: 2) ? .user : .assistant, content: "\($0)") }
        let sent = AskPocket.history(turns)
        XCTAssertEqual(sent.first?.role, .user)
        XCTAssertEqual(sent.count, 11, "The last 12, less the answer they would start with")
        XCTAssertEqual(sent.last?.content, "12")
        XCTAssertEqual(AskPocket.history(Array(turns.prefix(3))).count, 3)
    }

    // MARK: The tools and the demo

    func testTheToolsOpenTheirScreens() {
        XCTAssertEqual(AITool.ask.route(now: now), .askPocket)
        XCTAssertEqual(AITool.checkup.route(now: now), .checkup)
        XCTAssertNil(AITool.explainDividend.route(now: now), "白話解讀 opens from a fund's 配息 page")
        XCTAssertEqual(AITool.narrative.route(now: now), .pocketNarrative(YearMonth(year: 2026, month: 11)))
        XCTAssertEqual(AITool.planLine, "口袋會員全部・問口袋・組合體檢・配息白話解讀・口袋戰報・說明書重點・語音記帳")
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
}
