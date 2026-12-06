import SwiftUI
import UniformTypeIdentifiers

/// 說明書重點 (會員＋AI): the person picks a prospectus PDF, the phone reads its text (PDFKit, whole pages from the
/// first, at most 24,000 UTF-16 units: the front of a prospectus holds the fund overview with its fees, distribution
/// policy and risks), shows what will be sent and how many pages that is, and the model sorts it under fixed headings:
/// 投資目標, 追蹤指數, 費用, 配息政策, 主要風險. The answer says it comes from the file the person chose; nothing of
/// their pocket is sent.
struct ProspectusSummaryView: View {
    var body: some View {
        Page {
            ToolPageHeader(code: "AI×DOC", title: "說明書重點", subtitle: AIDocTool.prospectus.pitch)
            AIDocGate(.prospectus) { ProspectusContent() }
            AIDisclaimer()
        }
        .navigationTitle("說明書重點").navigationBarTitleDisplayMode(.inline)
    }
}

private struct ProspectusContent: View {
    @EnvironmentObject private var store: PortfolioStore
    @State private var picking = false
    @State private var reading = false
    @State private var fileName = ""
    @State private var extract: PDFText.Extract?
    @State private var locked: Data?
    @State private var password = ""
    @State private var wrongPassword = false
    @State private var code = ""
    @State private var showText = false
    @State private var result: AIProspectusSummary?
    @State private var resultFile = ""
    @State private var working = false
    @State private var failure: AIError?
    @State private var usage: AIUsageCount?
    @State private var message: String?

    private var cleanCode: String { code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    private var name: String { store.funds.first { $0.id == cleanCode }?.name ?? "" }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            pick
            if reading { LoadingFloat(art: .tools, text: "讀取中・正在讀說明書的文字").frame(maxWidth: .infinity) }
            if locked != nil {
                PDFPasswordCard(password: $password, failed: wrongPassword, unlock: unlock, cancel: cancelPassword)
            }
            if let message {
                Text(message).skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("prospectus-message")
            }
            if let result { ProspectusResultView(summary: result, file: resultFile) }
            if working { AIWorking() }
            if let failure { AIErrorCard(error: failure) { run() } }
            if let extract { ready(extract) }
            AIUsageLine(usage: usage, kind: .prospectus)
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.pdf]) { picked($0) }
    }

    private var pick: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button(extract == nil ? "選擇說明書 PDF" : "換一份 PDF") { picking = true }
                .buttonStyle(SkinButtonStyle(primary: extract == nil, seed: SkinSeed.of("選擇說明書 PDF"), stretch: true))
                .disabled(reading || working)
                .accessibilityIdentifier("prospectus-pick")
            Text("公開說明書可到投信官網或公開資訊觀測站下載。檔案只在手機上讀成文字，送出的只有文字。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
    }

    /// The file is read: its code (guessed, editable), 「整理重點」 and what it sends.
    @ViewBuilder private func ready(_ extract: PDFText.Extract) -> some View {
        if extract.text.count < ProspectusInput.minimum {
            Text("這份 PDF 讀到的文字太少，可能整份都是圖片，換一份試試。").skinFont(.body(13)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            SkinSection("這份說明書") {
                SkinFormRow("ETF 代號", subtitle: name.isEmpty ? "選填，看不出來可以空著" : name) {
                    SkinField("例如 00878", text: $code, identifier: "prospectus-code")
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                }
            }
            Button(result == nil ? "整理重點" : "再整理一次") { run() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("整理重點"), stretch: true))
                .disabled(working)
                .accessibilityIdentifier("prospectus-run")
            AISendPreview(lines: ProspectusInput.lines(file: fileName, code: cleanCode, name: name, extract: extract)) {
                SkinChip(showText ? "收起文字" : "看要送出的文字", selected: showText) { showText.toggle() }
                if showText {
                    Text(ProspectusInput.peek(extract.text)).skinFont(.mono(11)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                }
            }
        }
    }

    private func picked(_ outcome: Result<URL, Error>) {
        message = nil; failure = nil; locked = nil; password = ""; wrongPassword = false
        do {
            let url = try outcome.get()
            let data = try DataChecks.readFile(url, limit: PDFText.fileLimit)
            extract = nil; result = nil; showText = false
            fileName = url.lastPathComponent
            read(data, key: nil)
        } catch { message = error.localizedDescription }
    }

    /// Reads the text off the main thread and guesses the fund from the codes it names most.
    private func read(_ data: Data, key: String?) {
        reading = true
        let known = Set(store.funds.map { $0.id })
        Task {
            do {
                let found = try await Task.detached(priority: .userInitiated) { () async throws -> PDFText.Extract in
                    try PDFText.read(data, password: key, limit: ProspectusInput.textLimit)
                }.value
                locked = nil; password = ""; wrongPassword = false
                extract = found
                code = ProspectusInput.guessCode(in: found.text, known: known) ?? ""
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
        read(data, key: password)
    }

    private func cancelPassword() {
        locked = nil; password = ""; wrongPassword = false
    }

    private func run() {
        guard let extract, !working, extract.text.count >= ProspectusInput.minimum else { return }
        working = true
        failure = nil
        let input = AIProspectusInput(code: cleanCode, name: name, text: extract.text)
        let file = fileName
        let client = AIClient.docs
        Task {
            do {
                let answer = try await client.prospectus(input)
                result = answer.output
                resultFile = file
                if let count = answer.usage { usage = count }
            } catch let caught as AIError {
                failure = caught
            } catch {
                failure = .failed
            }
            working = false
        }
    }
}

/// What the prospectus request holds and how the screen describes it.
enum ProspectusInput {
    /// Read and sent at most, in UTF-16 units: the Edge Function's LIMITS.prospectusText, which keeps the whole request
    /// within 28,000 characters (far from the size the model bills at five times the price). It keeps all of it.
    static let textLimit = 24_000
    /// Fewer characters than this is no prospectus text (the Edge Function refuses it too).
    static let minimum = 50

    /// The listed code the text names most often in its first 20,000 characters (the cover and the first pages name
    /// the fund); the first one named wins a tie. Nil when it names none.
    static func guessCode(in text: String, known: Set<String>) -> String? {
        let head = String(text.prefix(20_000)).uppercased()
        var counts: [String: Int] = [:]
        var order: [String] = []
        var start = head.startIndex
        while start < head.endIndex,
              let found = head.range(of: #"(?<![0-9A-Z])[0-9]{4,6}[A-Z]?(?![0-9A-Z])"#, options: .regularExpression, range: start..<head.endIndex) {
            let code = String(head[found])
            if known.contains(code) {
                if counts[code] == nil { order.append(code) }
                counts[code, default: 0] += 1
            }
            start = found.upperBound
        }
        return order.max { (counts[$0] ?? 0) < (counts[$1] ?? 0) }
    }

    /// 「會送出的資料」.
    static func lines(file: String, code: String, name: String, extract: PDFText.Extract) -> [String] {
        var lines = ["從「\(file)」讀出的文字：第 1 到 \(extract.readPages) 頁，共 \(extract.text.count) 字（只有文字，不傳檔案本身）"]
        if extract.clipped {
            lines.append("說明書很長，只送前 \(extract.readPages) 頁（全份 \(extract.pages) 頁）；後面的內容不會整理到")
        }
        lines.append(code.isEmpty ? "ETF 代號：沒有填" : "ETF 代號與名稱：\(code) \(name)")
        lines.append("不會送出：檔案、你的持股與金額、帳號名稱與 e-mail")
        return lines
    }

    /// The start of the text, to look at before sending.
    static func peek(_ text: String) -> String {
        text.count > 2000 ? String(text.prefix(2000)) + "…" : text
    }
}

/// The answer under fixed headings, so every prospectus reads the same way.
enum ProspectusLayout {
    struct Block: Equatable {
        var title: String
        var lines: [String]
        /// False when the answer had nothing under this heading.
        var found: Bool
    }

    enum Slot: CaseIterable {
        case goal, index, fees, dividend, risks
        var title: String {
            switch self {
            case .goal: return "投資目標"
            case .index: return "追蹤指數"
            case .fees: return "費用"
            case .dividend: return "配息政策"
            case .risks: return "主要風險"
            }
        }
    }

    static let missing = "這份文字裡沒有找到這一項。"

    /// The heading a section of the answer belongs under, by its title; nil for one of its own (選股方式, say).
    static func slot(of title: String) -> Slot? {
        if title.contains("風險") { return .risks }
        if title.contains("費") { return .fees }
        if title.contains("配息") || title.contains("分配") { return .dividend }
        if title.contains("指數") || title.contains("追蹤") { return .index }
        if title.contains("目標") || title.contains("目的") { return .goal }
        return nil
    }

    /// The five headings in order (fees as 「item：value」 lines, risks as points, each followed by sections filed
    /// under it), then the answer's other sections.
    static func blocks(_ summary: AIProspectusSummary) -> [Block] {
        var filed: [Slot: [String]] = [:]
        var extras: [Block] = []
        for section in summary.sections where !section.body.isEmpty {
            if let slot = Self.slot(of: section.title) {
                filed[slot, default: []].append(section.body)
            } else {
                extras.append(Block(title: section.title, lines: [section.body], found: true))
            }
        }
        filed[.fees, default: []] += summary.fees.map { "\($0.item)：\($0.value)" }
        filed[.risks, default: []] += summary.risks
        let fixed = Slot.allCases.map { slot -> Block in
            let lines = (filed[slot] ?? []).filter { !$0.isEmpty }
            return Block(title: slot.title, lines: lines.isEmpty ? [missing] : lines, found: !lines.isEmpty)
        }
        return fixed + extras
    }
}

/// 「以下根據你選的檔案…」, the model's one-line summary, then the headings.
private struct ProspectusResultView: View {
    let summary: AIProspectusSummary
    let file: String

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("以下根據你選的檔案「\(file)」整理，內容以說明書原文為準。").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
            if !summary.summary.isEmpty {
                Text(summary.summary).skinFont(.body(14)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
            }
            ForEach(Array(ProspectusLayout.blocks(summary).enumerated()), id: \.offset) { _, block in
                AIAnswerCard(block.title) {
                    ForEach(Array(block.lines.enumerated()), id: \.offset) { _, line in
                        lineText(line, in: block)
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("prospectus-result")
    }

    /// One line of a heading's card: bulleted when the card has more than one, dimmed when nothing was found.
    private func lineText(_ line: String, in block: ProspectusLayout.Block) -> some View {
        let shown: String = block.lines.count > 1 ? "・" + line : line
        let color: KeyPath<SkinColors, UInt32> = block.found ? \SkinColors.ink : \SkinColors.sub
        return Text(shown).skinFont(.body(13))
            .skinForeground(color)
            .fixedSize(horizontal: false, vertical: true)
    }
}
