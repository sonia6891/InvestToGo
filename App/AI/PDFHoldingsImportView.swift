import SwiftUI
import UniformTypeIdentifiers

/// 集保 PDF 匯入 (備份與雲端): a 集保 statement PDF the person picks is read on this phone (PDFKit), its ETF codes and
/// balances found by rules (`TDCCStatement`), and listed for the person to check and give each a cost (a statement has
/// none). Only when the rules find nothing can a 會員＋AI subscriber send the text (never the file) to the AI reading.
/// The rows then go the broker import's way: `BrokerPreview.make(drafts:)`, its warnings, 「確認匯入」 and its dialog,
/// and `importBroker`, which keeps a recovery copy first. Nothing is written before that confirmation.
struct HoldingsPDFImportView: View {
    @EnvironmentObject private var store: PortfolioStore
    @State private var broker = ""
    @State private var account = "集保帳戶"
    @State private var picking = false
    @State private var fileName = ""
    @State private var reading = false
    /// An encrypted file waiting for its password.
    @State private var locked: Data?
    @State private var password = ""
    @State private var wrongPassword = false
    /// The file's text, kept on the phone for the AI reading; "" before a file is read.
    @State private var text = ""
    @State private var drafts: [ScreenshotImport.Draft] = []
    @State private var preview: BrokerPreview?
    @State private var replace = true
    @State private var confirmation = false
    @State private var message: String?
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    /// The rules found nothing in the last file: the AI reading is offered.
    @State private var unread = false

    var body: some View {
        Page {
            ToolPageHeader(code: "TDCC", title: "集保 PDF 匯入", subtitle: "讀出集保對帳單上的 ETF 股數，逐筆確認後匯入")
            PDFImportSource(broker: $broker, account: $account, reading: reading) { picking = true }
            if reading { LoadingFloat(art: .tools, text: "讀取中・正在讀 PDF 的文字").frame(maxWidth: .infinity) }
            if locked != nil {
                PDFPasswordCard(password: $password, failed: wrongPassword, unlock: unlock, cancel: cancelPassword)
            }
            if unread && drafts.isEmpty {
                PDFAIFallback(file: fileName, characters: text.count, sent: PDFHoldings.aiText(text).text.count,
                              working: working, failure: failure, usage: usage, send: askAI)
            }
            if unread || !drafts.isEmpty {
                PDFDraftList(drafts: $drafts, check: check)
            }
            if let preview {
                PDFImportPreview(preview: preview, replace: $replace) { confirmation = true }
            }
            if let message {
                SkinCard {
                    Text(message).skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("pdf-import-message")
                }
            }
            AIDisclaimer()
        }
        .navigationTitle("集保 PDF 匯入").navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $picking, allowedContentTypes: [.pdf]) { picked($0) }
        .confirmationDialog("將匯入庫存，並先保存一份復原備份。", isPresented: $confirmation, titleVisibility: .visible) {
            Button("匯入") { importNow() }
            Button("取消", role: .cancel) {}
        }
        .onChange(of: broker) { _, _ in preview = nil }
        .onChange(of: account) { _, _ in preview = nil }
        .onChange(of: drafts) { _, _ in preview = nil }
    }

    // MARK: Reading

    private func picked(_ result: Result<URL, Error>) {
        preview = nil; drafts = []; message = nil; failure = nil; unread = false; text = ""
        locked = nil; password = ""; wrongPassword = false; replace = true
        do {
            let url = try result.get()
            fileName = url.lastPathComponent
            let data = try DataChecks.readFile(url, limit: PDFText.fileLimit)
            read(data, password: nil)
        } catch { message = error.localizedDescription }
    }

    /// Reads the text off the main thread, plain first and line by line when the plain text gives nothing, and lists
    /// what the rules found.
    private func read(_ data: Data, password key: String?) {
        reading = true
        let listing = ScreenshotImport.Listing(store.funds.map { (code: $0.id, name: $0.name) })
        Task {
            do {
                let outcome = try await Task.detached(priority: .userInitiated) { () async throws -> (text: String, rows: [ScreenshotImport.Row]) in
                    let plain = try PDFText.read(data, password: key, limit: PDFHoldings.readLimit)
                    var rows = PDFHoldings.found([plain.text], in: listing)
                    if rows.isEmpty, let lined = try? PDFText.read(data, password: key, limit: PDFHoldings.readLimit, byLine: true) {
                        rows = PDFHoldings.found([lined.text], in: listing)
                    }
                    return (plain.text, rows)
                }.value
                locked = nil; password = ""; wrongPassword = false
                text = outcome.text
                // The fields show the region's numbers; `canonical()` reads what is typed back for the import.
                drafts = PDFHoldings.drafts(outcome.rows).map { $0.regional() }
                unread = drafts.isEmpty
                message = drafts.isEmpty
                    ? "對帳單裡沒有讀到 ETF 名單中的代號與股數。可以請 AI 幫忙讀（會員＋AI），或按「新增一筆」自己填。"
                    : "已從對帳單讀出 \(drafts.count) 檔 ETF 的股數，請逐筆對照確認。集保對帳單不會寫成本，請填入每一筆的總成本或每股價格。"
            } catch PDFText.Problem.locked {
                locked = data; wrongPassword = false
            } catch PDFText.Problem.wrongPassword {
                locked = data; wrongPassword = true
            } catch {
                message = error.localizedDescription
            }
            reading = false
        }
    }

    private func unlock() {
        guard let data = locked, !password.isEmpty else { return }
        read(data, password: password)
    }

    private func cancelPassword() {
        locked = nil; password = ""; wrongPassword = false
    }

    // MARK: AI reading (會員＋AI, only when the rules found nothing)

    private func askAI() {
        guard !working, !text.isEmpty else { return }
        working = true
        failure = nil
        let input = AIHoldingsTextInput(text: PDFHoldings.aiText(text).text, source: .pdf)
        let client = AIClient.docs
        // The PDF this answer is for: another one picked meanwhile is not filled with this one's holdings.
        let asked = text
        Task {
            do {
                let answer = try await client.pdfHoldings(input)
                if let count = answer.usage { usage = count }
                guard text == asked else { working = false; return }
                let made = PDFHoldings.drafts(answer.output.lots, knows: { code in store.funds.contains { $0.id == code } })
                drafts = made.drafts.map { $0.regional() }
                let first: String = made.drafts.isEmpty
                    ? "AI 也沒有找到 ETF 的代號與股數，可以按「新增一筆」自己填。"
                    : "AI 讀出 \(made.drafts.count) 筆，請逐筆對照對帳單確認，並填入成本。"
                var notes: [String] = [first]
                if made.left > 0 { notes.append("另有 \(made.left) 筆不在 ETF 名單，沒有列出。") }
                notes += answer.output.notes.map { (note: String) -> String in "AI 的提醒：" + note }
                message = notes.joined(separator: "\n")
            } catch let caught as AIError {
                if text == asked { failure = caught }
            } catch {
                if text == asked { failure = .failed }
            }
            working = false
        }
    }

    // MARK: Preview and import (the broker import's path)

    private func check() {
        // What was typed is read with the phone region's decimal separator ("17,5" is 17.5 in de-DE).
        let typed = drafts.map { $0.canonical() }
        if let problem = PDFHoldings.problem(typed) {
            preview = nil; message = problem
            return
        }
        do {
            preview = try BrokerPreview.make(drafts: typed, broker: broker, account: account, funds: store.funds)
            message = nil
        } catch { preview = nil; message = error.localizedDescription }
    }

    private func importNow() {
        guard let preview else { return }
        do {
            try store.importBroker(preview, replaceAccount: replace)
            message = "已匯入 \(preview.holdings.count) 筆。"
            self.preview = nil; drafts = []; unread = false; text = ""
        } catch { message = error.localizedDescription }
    }
}

/// The account the import is filed under, and the way in.
private struct PDFImportSource: View {
    @Binding var broker: String
    @Binding var account: String
    let reading: Bool
    let pick: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SkinSection("集保對帳單", footer: "同券商同暱稱會更新同一組庫存；請勿輸入完整帳號或密碼。") {
                Text("選集保的電子對帳單 PDF，存股獸會在手機上讀出 ETF 代號與股數。對帳單不會寫買進成本，讀出後請逐筆填入。")
                    .skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                    .padding(.vertical, 8)
                SkinDivider(seed: 1)
                SkinFormRow("券商名稱") { SkinField("例如 國泰證券", text: $broker, identifier: "pdf-import-broker") }
                SkinDivider(seed: 2)
                SkinFormRow("帳戶暱稱") { SkinField("例如 集保帳戶", text: $account, identifier: "pdf-import-account") }
            }
            Button("選擇集保對帳單 PDF", action: pick)
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("選擇集保對帳單 PDF"), stretch: true))
                .disabled(reading)
                .accessibilityIdentifier("pdf-import-pick")
            Text("檔案只在這支手機上讀取，不會上傳。").skinFont(.body(11)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// When the rules read nothing: the AI reading for a 會員＋AI subscriber, with what it sends; the plan otherwise.
private struct PDFAIFallback: View {
    @ObservedObject private var membership = MembershipStore.shared
    let file: String
    /// The text read, and how much of it is sent (less when it is longer than `PDFHoldings.textLimit`).
    let characters: Int
    let sent: Int
    let working: Bool
    let failure: AIError?
    let usage: AIUsageCount?
    let send: () -> Void

    var body: some View {
        if membership.hasAI {
            VStack(alignment: .leading, spacing: 12) {
                if working { AIWorking() }
                if let failure { AIErrorCard(error: failure, retry: send) }
                Button(action: send) { Text("請 AI 幫忙讀") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("請 AI 幫忙讀"), stretch: true))
                    .disabled(working)
                    .accessibilityIdentifier("pdf-import-ai")
                AISendPreview(lines: PDFHoldings.lines(file: file, characters: characters, sent: sent))
                AIUsageLine(usage: usage, kind: .pdfHoldings)
            }
        } else if membership.aiOnSale {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 6) {
                        MemberCrown().frame(width: 18, height: 18)
                        Text("格式認不出來的對帳單，會員＋AI 可以幫你讀。").skinFont(.body(13)).skinForeground(\.ink)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    NavigationLink(value: AppRoute.memberAI) { Text("看看會員＋AI") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("看看會員＋AI")))
                }
            }
        }
    }
}

/// The rows to check, each editable, with 「新增一筆」 always there and 「驗證並預覽」.
private struct PDFDraftList: View {
    @Binding var drafts: [ScreenshotImport.Draft]
    let check: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !drafts.isEmpty {
                SkinSection("對照對帳單確認 · \(drafts.count) 筆",
                            footer: "股數以股為單位（1 張 = 1,000 股）。成本填含手續費的台幣金額；同一檔的多筆會合併，平均成本＝總成本÷總股數。") {
                    VStack(spacing: 8) {
                        Button("成本全部當作每股價格") { for i in drafts.indices { drafts[i].perShare = true } }
                            .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("成本全部當作每股價格"), stretch: true))
                        Button("成本全部當作總金額") { for i in drafts.indices { drafts[i].perShare = false } }
                            .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("成本全部當作總金額"), stretch: true))
                    }
                    .padding(.vertical, 8)
                }
            }
            ForEach($drafts) { $draft in
                PDFDraftRow(draft: $draft, number: number(of: draft.id)) {
                    drafts.removeAll { $0.id == draft.id }
                }
            }
            HStack(spacing: 12) {
                Button("新增一筆") { drafts.append(ScreenshotImport.Draft()) }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("新增一筆"), stretch: true))
                    .accessibilityIdentifier("pdf-import-add")
                Button("驗證並預覽", action: check)
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("驗證並預覽集保"), stretch: true))
                    .disabled(drafts.isEmpty)
                    .accessibilityIdentifier("pdf-import-check")
            }
        }
    }

    /// The row's place in the list, from 1: worked out here so the `??` and `+` stay out of the ForEach's builder.
    private func number(of id: UUID) -> Int {
        let index: Int = drafts.firstIndex { (item: ScreenshotImport.Draft) -> Bool in item.id == id } ?? 0
        return index + 1
    }
}

/// One row: code, shares and the cost the person gives, with the figures they make and a cost far from the price.
private struct PDFDraftRow: View {
    @EnvironmentObject private var store: PortfolioStore
    @Binding var draft: ScreenshotImport.Draft
    let number: Int
    let remove: () -> Void

    private var code: String { draft.symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    private var price: Double? { code.isEmpty ? nil : store.quote(code)?.price }

    var body: some View {
        SkinSection("第 \(number) 筆 · \(title)") {
            SkinFormRow("代號") {
                SkinField("例如 0050 或 00878", text: $draft.symbol, identifier: "pdf-draft-symbol-\(number)")
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
            }
            SkinDivider(seed: 81)
            SkinFormRow("股數") {
                SkinField("請填寫", text: $draft.shares, unit: "股", keyboard: .numberPad, identifier: "pdf-draft-shares-\(number)")
            }
            SkinDivider(seed: 82)
            SkinFormRow("成本是") { SkinSegmented([false, true], selection: $draft.perShare, title: { $0 ? "每股價格" : "總金額" }) }
            SkinDivider(seed: 83)
            SkinFormRow(draft.perShare ? "每股成本" : "總成本") {
                SkinField("對帳單沒有，請填寫", text: $draft.cost, unit: "元", keyboard: .decimalPad, identifier: "pdf-draft-cost-\(number)")
            }
            notes
            Button("刪除這一筆", action: remove)
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("刪除這一筆")))
                .frame(maxWidth: .infinity, alignment: .trailing)
                .padding(.vertical, 8)
        }
    }

    private var title: String {
        guard !code.isEmpty else { return "新的一筆" }
        let name: String = store.funds.first { $0.id == code }?.name ?? "（不在 ETF 名單）"
        return "\(code) " + name
    }

    private var notes: some View {
        VStack(alignment: .leading, spacing: 4) {
            let typed = draft.canonical()
            if let shares = typed.shareCount, let total = typed.totalCost, let average = typed.averageCost {
                Text("\(decimal(shares)) 股 · 每股成本 \(priceText(average)) 元 · 總成本 \(money(total)) 元").skinForeground(\.sub)
                if let warning = BrokerPreview.costWarning(average: average, price: price) {
                    Text(warning).foregroundStyle(Palette.red)
                }
            }
        }
        .skinFont(.body(11))
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 4)
    }
}

/// What will be imported, as the broker import shows it, the replace switch and 「確認匯入」.
private struct PDFImportPreview: View {
    @EnvironmentObject private var store: PortfolioStore
    let preview: BrokerPreview
    @Binding var replace: Bool
    let confirm: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SkinSection("確認匯入內容") {
                PocketValueLine(title: "券商", value: preview.broker)
                SkinDivider(seed: 51)
                PocketValueLine(title: "筆數", value: "\(preview.holdings.count)")
                SkinDivider(seed: 52)
                PocketValueLine(title: "總成本（台幣）", value: money(preview.totalCost))
                ForEach(preview.holdings.prefix(20)) { h in
                    SkinDivider(seed: SkinSeed.of(h.id.uuidString))
                    VStack(alignment: .leading, spacing: 2) {
                        Text("\(h.symbol) \(h.name)").skinFont(.title(13)).skinForeground(\.ink)
                        Text("\(decimal(h.shares)) 股 · 總成本 \(money(h.cost)) · 平均 \(priceText(h.unitCost)) 元").skinFont(.body(11)).skinForeground(\.sub)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, 6)
                }
            }
            let warnings = preview.warnings(price: { store.quote($0)?.price })
            if !warnings.isEmpty {
                SkinCard {
                    VStack(alignment: .leading, spacing: 4) {
                        ForEach(warnings, id: \.self) { Text($0).foregroundStyle(Palette.red) }
                    }
                    .skinFont(.body(11))
                    .fixedSize(horizontal: false, vertical: true)
                }
            }
            SkinCard {
                VStack(alignment: .leading, spacing: 6) {
                    Toggle("替換此帳戶先前匯入的庫存", isOn: $replace).toggleStyle(.skin)
                    Text(replace ? "對帳單列出的是這個帳戶的全部庫存：會移除這個帳戶先前匯入、但這次沒有的部位。其他帳戶與手動紀錄保留。"
                                 : "只新增或更新這次的部位；沒列出的舊部位保留。")
                        .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
            }
            Button("確認匯入 \(preview.holdings.count) 筆", action: confirm)
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("確認匯入"), stretch: true))
                .accessibilityIdentifier("pdf-import-confirm")
        }
    }
}
