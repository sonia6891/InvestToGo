import SwiftUI
import UIKit

// MARK: - The draft

/// What 語音記帳 made of a sentence, for the person to check: every field is editable text, and nothing is saved before
/// 「記好了」. A buy is saved as 記一筆 saves one (`logQuickDCA`), a dividend as the 配息 form saves one (`saveDividend`).
/// A sale is never saved from here: 新增交易紀錄 works out what it realised.
struct VoiceDraft: Equatable {
    enum Kind: String, CaseIterable { case buy = "買進", dividend = "配息" }

    /// Nil until it is known (the model could not tell, or heard a sale).
    var kind: Kind?
    /// The model heard a sale.
    var sold = false
    var symbol = ""
    var shares = ""
    /// A buy's price per share, or a dividend's amount per share.
    var price = ""
    /// A buy's total paid, or a dividend's amount received.
    var amount = ""
    var date: Date
    /// What the model says to check, shown as it is.
    var note = ""

    init(date: Date) { self.date = date }

    var code: String { symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }

    /// The model's answer as a draft. Today (or no date) is now; another day is its noon in Taiwan, so it stays that
    /// day on the phone, and a buy is never later than now.
    static func make(_ entry: AIVoiceEntry, now: Date) -> VoiceDraft {
        var draft = VoiceDraft(date: now)
        switch entry.kind {
        case .buy: draft.kind = .buy
        case .dividend: draft.kind = .dividend
        case .sell: draft.sold = true
        case .unknown: break
        }
        draft.symbol = entry.code.uppercased()
        draft.shares = entry.shares > 0 ? plain(entry.shares) : ""
        draft.price = entry.price > 0 ? plain(entry.price) : ""
        draft.amount = entry.amount > 0 ? plain(entry.amount) : ""
        draft.date = day(entry.date, now: now, buy: draft.kind == .buy)
        draft.note = entry.note
        return draft
    }

    static func day(_ text: String, now: Date, buy: Bool) -> Date {
        guard !text.isEmpty, text != DataChecks.day(now), let midnight = DataChecks.date(text) else { return now }
        let noon = midnight.addingTimeInterval(12 * 3600)
        return buy ? min(noon, now) : noon
    }

    /// Whole shares, as 記一筆 takes them.
    var shareCount: Int? {
        guard let value = Self.number(shares), value > 0, value < 1e10, value == value.rounded() else { return nil }
        return Int(value)
    }

    /// What the buy cost in all, in whole dollars: the amount said, else shares × price.
    var buyAmount: Int? {
        let total: Double
        if let value = Self.number(amount), value > 0 {
            total = value.rounded()
        } else if let count = shareCount, let unit = Self.number(price), unit > 0 {
            total = (Double(count) * unit).rounded()
        } else {
            return nil
        }
        guard total >= 1 && total < 1e12 else { return nil }
        return Int(total)
    }

    /// The buy as 記一筆 saves it: what was paid in all is the debit (the buy's cost) and next time's amount.
    func quickDCA(broker: String) -> QuickDCADraft {
        QuickDCADraft(symbol: code, amount: buyAmount, shares: shareCount, debit: buyAmount, date: date, broker: broker, closeNote: nil)
    }

    /// The dividend record: what was received (the amount said, else shares × per-share amount). With shares and the
    /// per-share amount it also keeps them, and the gap to what was received as the deduction, as the 配息 form does.
    /// A payment date still ahead is filed as announced (投信公告), otherwise as received (證券帳務).
    func dividend(now: Date) -> Dividend? {
        let count: Double? = Self.number(shares).flatMap { (v: Double) -> Double? in v > 0 && v < 1e10 ? v : nil }
        let unit: Double? = Self.number(price).flatMap { (v: Double) -> Double? in v > 0 && v < 1e6 ? v : nil }
        let said: Double? = Self.number(amount).flatMap { (v: Double) -> Double? in v > 0 && v < 1e12 ? v : nil }
        var gross: Double?
        if let count, let unit { gross = (count * unit).rounded() }
        guard let received = said ?? gross, received > 0 else { return nil }
        let source: DividendSource = date > now ? .announcement : .broker
        var item = Dividend(symbol: code, date: date, amount: received, status: source.status)
        item.source = source.rawValue
        if let count, let unit, let gross, gross >= received {
            item.shares = count
            item.perShare = unit
            item.deduction = gross - received
        }
        return item
    }

    /// Why 「記好了」 can't save yet, in the screen's words; nil when it can.
    func problem(knows: (String) -> Bool, now: Date) -> String? {
        guard let kind else {
            return sold ? "賣出不從這裡記，請到「新增交易紀錄」記。" : "看不出是買進還是配息，請選一個。"
        }
        guard !code.isEmpty else { return "還沒有 ETF 代號，請填入。" }
        guard knows(code) else { return "找不到 \(code) 這檔 ETF，請確認代號。" }
        switch kind {
        case .buy:
            guard shareCount != nil else { return "請填成交股數（整數）。" }
            guard buyAmount != nil else { return "請填成交金額，或每股價格。" }
            guard date <= now else { return "買進的日期不能在未來。" }
            return nil
        case .dividend:
            return dividend(now: now) == nil ? "請填領到的金額，或股數與每股配息。" : nil
        }
    }

    /// What is in a field, read with the phone region's decimal separator ("150,5" is 150.5 in de-DE).
    static func number(_ text: String) -> Double? { typedNumber(text) }

    /// What the app writes into a field: a plain number in the region's decimal mark, read back by `number`.
    static func plain(_ value: Double) -> String { plainNumber(value) }
}

/// The request and what the screen says about it.
enum VoiceEntry {
    /// The Edge Function's limits (LIMITS.voiceTranscript and voiceFunds in its plans.ts), in UTF-16 units: one
    /// spoken entry is a sentence, and the server keeps all of what is sent.
    static let transcriptLimit = 300
    static let fundLimit = 50
    /// A fund's name is cut to this, as the server cuts it.
    static let nameLimit = 40

    /// The words (at most 300 UTF-16 units), today's date in Taiwan, and the person's own funds by code and name (at
    /// most 50, each once) so a spoken name can be matched to a code.
    static func input(transcript: String, held: [(code: String, name: String)], now: Date) -> AIVoiceInput {
        var seen = Set<String>()
        var funds: [AIVoiceInput.FundRef] = []
        for fund in held where !fund.code.isEmpty && seen.insert(fund.code).inserted {
            funds.append(AIVoiceInput.FundRef(code: fund.code, name: AIText.prefix(fund.name, utf16: nameLimit)))
            if funds.count == fundLimit { break }
        }
        let words = AIText.prefix(transcript.trimmingCharacters(in: .whitespacesAndNewlines), utf16: transcriptLimit)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return AIVoiceInput(transcript: words, today: DataChecks.day(now), funds: funds)
    }

    /// 「會送出的資料」.
    static func lines(_ input: AIVoiceInput) -> [String] {
        [input.transcript.isEmpty ? "你說的內容（轉成的文字）：還沒有" : "你說的內容（轉成的文字）：「\(input.transcript)」",
         "今天的日期：\(input.today)",
         input.funds.isEmpty ? "你持有的 ETF：沒有，代號要說出來" : "你持有的 ETF 代號與名稱，共 \(input.funds.count) 檔，用來對出你說的是哪一檔",
         "不會送出：錄音、股數與金額以外的怪獸資料、帳號名稱與 e-mail"]
    }

    /// Words the recognizer should expect: the funds' names and codes.
    static func hints(_ held: [(code: String, name: String)]) -> [String] {
        var seen = Set<String>()
        return held.flatMap { [$0.name, $0.code] }.filter { !$0.isEmpty && seen.insert($0).inserted }
    }
}

// MARK: - Screens

/// 語音記帳 from 工具箱's AI 助手.
struct VoiceEntryView: View {
    var body: some View {
        Page {
            ToolPageHeader(code: "AI×VOICE", title: "語音記帳", subtitle: AIDocTool.voice.pitch)
            AIDocGate(.voice) { VoiceEntryContent(onSaved: {}) }
            AIDisclaimer()
        }
        .navigationTitle("語音記帳").navigationBarTitleDisplayMode(.inline)
    }
}

/// 「用說的」 from 記一筆定投: the same tool in a sheet of its own. Screens it opens (the plan, 新增交易紀錄) are pushed
/// inside this sheet, so `lobbyNavigation.push` is pointed at the sheet's own stack.
struct VoiceEntrySheet: View {
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.skin) private var skin
    @State private var path: [AppRoute] = []
    let onClose: () -> Void
    let onSaved: () -> Void

    init(onClose: @escaping () -> Void, onSaved: @escaping () -> Void) {
        self.onClose = onClose
        self.onSaved = onSaved
    }

    var body: some View {
        NavigationStack(path: $path) {
            Page {
                AIDocGate(.voice) { VoiceEntryContent(onSaved: onSaved) }
                AIDisclaimer()
            }
            .navigationTitle("用說的記一筆").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: onClose) { Text("關閉").skinFont(.body(15)).foregroundStyle(skin.color(\.ink)) }
                        .accessibilityIdentifier("voice-close")
                }
            }
            .navigationDestination(for: AppRoute.self) { RouteView(route: $0) }
        }
        .environment(\.lobbyNavigation, sheetNavigation)
        .presentationDetents([.large])
    }

    private var sheetNavigation: LobbyNavigation {
        var inSheet = navigation
        inSheet.push = { route in path.append(route) }
        return inSheet
    }
}

/// The tool itself: the microphone, the words (spoken or typed), what is sent, the draft and 「記好了」.
struct VoiceEntryContent: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @StateObject private var ears = VoiceRecognizer()
    @State private var draft: VoiceDraft?
    @State private var broker = ""
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    @State private var saving = false
    @State private var saveError: String?
    @State private var saved: String?
    let onSaved: () -> Void

    private var held: [(code: String, name: String)] { store.data.holdings.map { (code: $0.symbol, name: $0.name) } }

    var body: some View {
        let input = VoiceEntry.input(transcript: ears.transcript, held: held, now: Date())
        VStack(alignment: .leading, spacing: 16) {
            VoiceMicCard(ears: ears, hints: VoiceEntry.hints(held))
            SkinSection("你說的內容", footer: "可以直接修改，也可以不用語音、直接打字。") {
                SkinField("例如 昨天買 0050 一張，成交金額 15 萬", text: $ears.transcript, identifier: "voice-transcript")
                    .padding(.vertical, 6)
            }
            if let saved {
                Text(saved).skinFont(.body(13)).skinForeground(\.accent).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("voice-saved")
            }
            if let draft {
                VoiceDraftForm(draft: draftBinding(draft), broker: $broker, saving: saving, saveError: saveError) { save() }
            }
            if working { AIWorking() }
            if let failure { AIErrorCard(error: failure) { makeDraft() } }
            Button(draft == nil ? "整理成一筆" : "重新整理一次") { makeDraft() }
                .buttonStyle(SkinButtonStyle(primary: draft == nil, seed: SkinSeed.of("整理成一筆"), stretch: true))
                // Not while listening, nor while the last words are still on their way (「說完了」 was just pressed).
                .disabled(working || input.transcript.isEmpty || ears.state == .listening || ears.state == .finishing)
                .accessibilityIdentifier("voice-make")
            AISendPreview(lines: VoiceEntry.lines(input))
            AIUsageLine(usage: usage, kind: .voiceEntry)
        }
        .onDisappear { ears.cancel() }
    }

    private func draftBinding(_ start: VoiceDraft) -> Binding<VoiceDraft> {
        Binding(get: { draft ?? start }, set: { draft = $0; saveError = nil })
    }

    private func makeDraft() {
        let request = VoiceEntry.input(transcript: ears.transcript, held: held, now: Date())
        guard !working, !request.transcript.isEmpty else { return }
        ears.stop()
        working = true
        failure = nil
        saved = nil
        saveError = nil
        let client = AIClient.docs
        Task {
            do {
                let answer = try await client.voiceEntry(request)
                if let count = answer.usage { usage = count }
                let made = VoiceDraft.make(answer.output, now: Date())
                draft = made
                broker = QuickDCA.broker(for: made.code, portfolio: store.data) ?? ""
            } catch let caught as AIError {
                failure = caught
            } catch {
                failure = .failed
            }
            working = false
        }
    }

    /// 「記好了」: through the same store calls as 記一筆 and the 配息 form, after the person has checked every field.
    private func save() {
        guard !saving, let current = draft, let kind = current.kind,
              current.problem(knows: { store.quickDCAKnows($0) }, now: Date()) == nil else { return }
        saving = true
        saveError = nil
        do {
            switch kind {
            case .buy:
                try store.logQuickDCA(current.quickDCA(broker: broker))
                ConfirmFeedback.confirm(skin)
            case .dividend:
                guard let item = current.dividend(now: Date()) else { saving = false; return }
                let rewarded = store.pendingReward
                try store.saveDividend(item, rewardNew: true)
                // A rewarded log confirms through the root toast's coin drop; anything else confirms here.
                if store.pendingReward == rewarded { ConfirmFeedback.confirm(skin) }
            }
            draft = nil
            ears.transcript = ""
            saving = false
            saved = kind == .buy ? "記好了！這筆買進已在交易紀錄。" : "記好了！這筆配息已在配息紀錄。"
            onSaved()
        } catch {
            saving = false
            saveError = "沒有記到：\(error.localizedDescription)"
        }
    }
}

/// The microphone button and what it is doing, or why speech can't be used (typing still works).
private struct VoiceMicCard: View {
    @ObservedObject var ears: VoiceRecognizer
    let hints: [String]
    @Environment(\.openURL) private var openURL

    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(ears.state == .listening ? "正在收音，說完按「說完了」（最多 30 秒）"
                     : ears.state == .finishing ? "正在整理最後幾個字…" : "例如「昨天買 0050 一張，成交金額 15 萬」或「今天 00878 配息入帳 1,200 元」")
                    .skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                Button(ears.state == .listening ? "說完了" : "按一下開始說") { toggle() }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("按一下開始說"), stretch: true))
                    .disabled(ears.state == .finishing)
                    .accessibilityIdentifier("voice-mic")
                if case .blocked(let reason) = ears.state {
                    Text(reason).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("voice-blocked")
                    Button("前往設定") { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("前往設定")))
                }
            }
        }
    }

    private func toggle() {
        if ears.state == .listening {
            ears.stop()
        } else {
            Task { await ears.start(hints: hints) }
        }
    }
}

/// The draft as a form in the skin: what kind of record, the code, the figures, the date, then 「記好了」.
private struct VoiceDraftForm: View {
    @EnvironmentObject private var store: PortfolioStore
    @Binding var draft: VoiceDraft
    @Binding var broker: String
    let saving: Bool
    let saveError: String?
    let save: () -> Void

    var body: some View {
        let now = Date()
        let problem = draft.problem(knows: { store.quickDCAKnows($0) }, now: now)
        let blocked = problem != nil || saving
        VStack(alignment: .leading, spacing: 12) {
            SkinSection("存股獸整理的這一筆", subtitle: "每一格都可以改，按「記好了」才會記下") {
                SkinFormRow("這一筆是") { kindChips }
                SkinDivider(seed: 91)
                SkinFormRow("ETF 代號", subtitle: fundName) {
                    SkinField("例如 0050", text: $draft.symbol, identifier: "voice-draft-symbol")
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                }
                SkinDivider(seed: 92)
                if draft.kind == .dividend { VoiceDividendRows(draft: $draft) } else { VoiceBuyRows(draft: $draft, broker: $broker) }
                SkinDivider(seed: 97)
                SkinDateRow(draft.kind == .dividend ? "發放日" : "日期", selection: $draft.date,
                            latest: draft.kind == .dividend ? nil : now, identifier: "voice-draft-date")
                if !draft.note.isEmpty {
                    Text("存股獸提醒：" + draft.note).skinFont(.body(11)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.vertical, 6)
                }
            }
            if let line = saveError ?? problem {
                Text(line).skinFont(.body(13)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("voice-problem")
            }
            if draft.sold && draft.kind == nil {
                NavigationLink(value: AppRoute.tradeForm) { Text("到「新增交易紀錄」記賣出") }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("新增交易紀錄"), stretch: true))
            }
            Button("記好了", action: save)
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("記好了"), stretch: true))
                .disabled(blocked)
                .opacity(blocked ? 0.4 : 1)
                .accessibilityIdentifier("voice-save")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("voice-draft")
    }

    private var fundName: String? {
        let code = draft.code
        guard !code.isEmpty else { return nil }
        return store.funds.first { $0.id == code }?.name ?? store.data.holdings.first { $0.symbol == code }?.name
    }

    private var kindChips: some View {
        HStack(spacing: 4) {
            ForEach(VoiceDraft.Kind.allCases, id: \.self) { kind in
                SkinChip(kind.rawValue, selected: draft.kind == kind) {
                    draft.kind = kind
                    draft.sold = false
                }
            }
        }
    }
}

private struct VoiceBuyRows: View {
    @Binding var draft: VoiceDraft
    @Binding var broker: String

    var body: some View {
        SkinFormRow("股數") {
            SkinField("成交股數", text: $draft.shares, unit: "股", keyboard: .numberPad, identifier: "voice-draft-shares")
        }
        SkinDivider(seed: 93)
        SkinFormRow("成交金額") {
            SkinField("總共多少錢", text: $draft.amount, unit: "元", keyboard: .numberPad, identifier: "voice-draft-amount")
        }
        SkinDivider(seed: 94)
        SkinFormRow("每股價格（選填）", subtitle: "沒有成交金額時用來算") {
            SkinField("例如 150.5", text: $draft.price, unit: "元", keyboard: .decimalPad, identifier: "voice-draft-price")
        }
        if VoiceDraft.number(draft.amount) == nil, let total = draft.buyAmount {
            Text("成交金額以 股數 × 每股價格 算：\(money(Double(total))) 元").skinFont(.body(11)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.bottom, 6)
        }
        SkinDivider(seed: 95)
        SkinFormRow("券商（選填）") {
            SkinField("例如 國泰證券", text: $broker, identifier: "voice-draft-broker")
        }
    }
}

private struct VoiceDividendRows: View {
    @Binding var draft: VoiceDraft

    var body: some View {
        SkinFormRow("領到的金額", subtitle: "扣稅、手續費後入帳的金額") {
            SkinField("例如 1200", text: $draft.amount, unit: "元", keyboard: .decimalPad, identifier: "voice-draft-amount")
        }
        SkinDivider(seed: 93)
        SkinFormRow("股數（選填）") {
            SkinField("配息的股數", text: $draft.shares, unit: "股", keyboard: .numberPad, identifier: "voice-draft-shares")
        }
        SkinDivider(seed: 94)
        SkinFormRow("每股配息（選填）") {
            SkinField("例如 0.5", text: $draft.price, unit: "元", keyboard: .decimalPad, identifier: "voice-draft-price")
        }
        Text("未來的發放日會記成「已公告」，今天以前的記成「已入帳」。").skinFont(.body(11)).skinForeground(\.sub)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.vertical, 6)
    }
}
