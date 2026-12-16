import SwiftUI

/// 記一筆定投: this month's DCA from a prefilled sheet (fund, amount, an estimated share count). Nothing is saved
/// until 「記好了」, every field stays editable, and the entry lands in the trade log like any other buy.
/// On the skin's page and card like every other screen. 「記好了」 stays pinned under the fields so it is reachable at
/// the medium detent, and a failed save is said right above it: the app's alert sits under this sheet (QUICKDCA M4).
struct QuickDCASheet: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @ObservedObject private var membership = MembershipStore.shared
    let onDone: () -> Void

    @State private var loaded = false
    @State private var symbol = ""
    @State private var amountText = ""
    @State private var sharesText = ""
    @State private var broker = ""
    @State private var date = Date()
    @State private var note: String?
    /// The person typed the share count: it is theirs from then on, and no estimate replaces it.
    @State private var sharesEdited = false
    /// The person typed a broker: it stays theirs when the code changes.
    @State private var brokerEdited = false
    /// The code the broker was last chosen for, so opening the sheet keeps the preset's own broker.
    @State private var brokerCode = ""
    /// A save has started; stays set once it succeeds, so a second tap while the sheet closes records nothing.
    @State private var saving = false
    /// Why the last 「記好了」 did not save, shown in the sheet until a field changes.
    @State private var saveError: String?
    /// 「用說的」 (語音記帳, 會員＋AI) is open over this sheet.
    @State private var voice = false

    init(onDone: @escaping () -> Void) { self.onDone = onDone }

    private var code: String { symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    // Thousands separators are fine: on iPad (iPhone apps there get a full keyboard) "3,000" is easy to type.
    private var amount: Int? { Int(Self.digits(amountText)) }
    private var shares: Int? { Int(Self.digits(sharesText)) }
    private static func digits(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "").replacingOccurrences(of: "，", with: "")
    }
    /// Why 「記好了」 is off when a field has something typed that is not a whole number (empty fields say nothing).
    private var typedProblem: String? {
        if !Self.digits(amountText).isEmpty, amount.map({ $0 > 0 }) != true { return "金額請輸入大於 0 的整數（元）" }
        if !Self.digits(sharesText).isEmpty, shares.map({ $0 > 0 }) != true { return "股數請輸入大於 0 的整數" }
        return nil
    }
    private var known: Bool { !code.isEmpty && store.quickDCAKnows(code) }
    private var problem: QuickDCAProblem? { QuickDCA.problem(known: known, shares: shares, amount: amount) }

    var body: some View {
        NavigationStack {
            Page {
                if membership.showsAITools { voiceRow }
                fields
            }
            .navigationTitle("記一筆定投").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
            .safeAreaInset(edge: .bottom, spacing: 0) { saveBar }
        }
        .presentationDetents([.medium, .large])
        .silencesScrollTop()
        // The cached closes are read after the first screen: the default price waits for them (usually already done).
        .task { await store.ensureSideFiles(); load() }
        .onChange(of: symbol) { _, _ in estimate(); followBroker() }
        .onChange(of: amountText) { _, _ in estimate() }
        .onChange(of: [symbol, amountText, sharesText, broker]) { _, _ in saveError = nil }
        .sheet(isPresented: $voice) {
            // Saved by voice: this sheet closes with it, as after its own 「記好了」.
            VoiceEntrySheet(onClose: { voice = false }, onSaved: { voice = false; onDone() })
        }
    }

    /// 「用說的」: the same entry by voice (語音記帳), shown only where 會員＋AI's tools are listed.
    private var voiceRow: some View {
        HStack(spacing: 10) {
            Text("不想打字？說出來就好").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            Button("用說的") { voice = true }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("用說的")))
                .accessibilityIdentifier("quick-dca-voice")
        }
    }

    private var fields: some View {
        SkinSection(footer: "記好後會出現在交易紀錄，之後可以編輯，或刪除並還原持有。") {
            SkinFormRow("ETF 代號") {
                SkinField("例如 0050", text: $symbol, identifier: "quick-dca-symbol")
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
            }
            if !code.isEmpty, !known { errorLine("找不到這檔 ETF", id: "quick-dca-error") }
            SkinDivider(seed: 71)
            SkinFormRow("金額") {
                SkinField("每月投入", text: $amountText, unit: "元", keyboard: .numberPad, identifier: "quick-dca-amount")
            }
            SkinDivider(seed: 72)
            SkinDateRow("日期", selection: $date, latest: Date(), identifier: "quick-dca-date")
            SkinDivider(seed: 73)
            SkinFormRow("股數") {
                SkinField("成交股數", text: sharesBinding, unit: "股", keyboard: .numberPad, identifier: "quick-dca-shares")
            }
            if let note, !sharesEdited {
                Text(note).skinFont(.body(11)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.bottom, 6)
            }
            SkinDivider(seed: 74)
            SkinFormRow("券商（選填）") {
                SkinField("例如 國泰證券", text: brokerBinding, identifier: "quick-dca-broker")
            }
        }
    }

    /// Typing the share count makes it the person's own.
    private var sharesBinding: Binding<String> {
        Binding(get: { sharesText }, set: { value in
            guard value != sharesText else { return }
            sharesText = value
            sharesEdited = true
        })
    }

    /// Typing a broker makes it the person's own.
    private var brokerBinding: Binding<String> {
        Binding(get: { broker }, set: { value in
            guard value != broker else { return }
            broker = value
            brokerEdited = true
        })
    }

    /// 「記好了」, pinned under the fields, with the reason a save failed just above it.
    private var saveBar: some View {
        let blocked = problem != nil || saving
        return VStack(spacing: 8) {
            if let saveError { errorLine(saveError, id: "quick-dca-save-error") }
            else if let typedProblem { errorLine(typedProblem, id: "quick-dca-typed-error") }
            Button(action: save) { Text("記好了") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("記好了"), stretch: true))
                .disabled(blocked)
                .opacity(blocked ? 0.4 : 1)
                .accessibilityIdentifier("quick-dca-save")
        }
        .padding(.horizontal, 16).padding(.top, 10).padding(.bottom, 12)
        .background(skin.color(\.page).ignoresSafeArea())
    }

    private func errorLine(_ text: String, id: String) -> some View {
        Text(text).skinFont(.body(13)).foregroundStyle(Palette.red)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, 6)
            .accessibilityIdentifier(id)
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        let start = store.quickDCADraft()
        brokerCode = start.symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        symbol = start.symbol
        amountText = start.amount.map(String.init) ?? ""
        broker = start.broker
        date = start.date
        sharesText = start.shares.map(String.init) ?? ""
        note = start.closeNote
    }

    /// The code or the amount changed: the share count follows the latest close, until the person sets it themselves.
    private func estimate() {
        guard loaded, !sharesEdited else { return }
        let latest = store.quote(code)
        let estimate = QuickDCA.estimatedShares(amount: amount, close: latest?.price)
        sharesText = estimate.map(String.init) ?? ""
        note = estimate == nil ? nil : latest.flatMap { QuickDCA.closeNote(day: $0.date) }
    }

    /// A new code takes the broker it was bought at (QUICKDCA M9: an empty broker would open a third holding of a code
    /// held at two brokers), until the person picks the broker themselves.
    private func followBroker() {
        guard loaded, !brokerEdited, code != brokerCode else { return }
        brokerCode = code
        broker = QuickDCA.broker(for: code, portfolio: store.data) ?? ""
    }

    private func save() {
        guard !saving, problem == nil, let amount, let shares else { return }
        saving = true
        saveError = nil
        let draft = QuickDCADraft(symbol: code, amount: amount, shares: shares, date: date, broker: broker, closeNote: note)
        do {
            try store.logQuickDCA(draft)
            ConfirmFeedback.confirm(skin)
            onDone()
        } catch {
            saving = false
            saveError = "沒有記到：\(error.localizedDescription)"
        }
    }
}
