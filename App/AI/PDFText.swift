import SwiftUI
import PDFKit

/// The text of a PDF the person picked, read on this phone with PDFKit. Only text ever leaves the screen that reads
/// it; the file itself is never uploaded or kept. Pages are read in order and cut at a page boundary once `limit`
/// is reached, so a screen can say how much of a long prospectus was read. Lengths are UTF-16 units, as the Edge
/// Function counts them (`AIText`), so a limit equal to the server's means the server keeps every character read.
enum PDFText {
    /// What was read.
    struct Extract: Equatable {
        var text: String
        /// The document's page count.
        var pages: Int
        /// The pages whose text is in `text`.
        var readPages: Int
        /// True when `text` stops before the document ends.
        var clipped: Bool
    }

    enum Problem: Error, Equatable, LocalizedError {
        case unreadable, locked, wrongPassword, noText
        var errorDescription: String? {
            switch self {
            case .unreadable: return "這個檔案打不開，請確認是 PDF 檔。"
            case .locked: return "這份 PDF 有密碼，請輸入密碼再讀取。"
            case .wrongPassword: return "密碼不對，請再試一次。"
            case .noText: return "這份 PDF 讀不到文字，可能整份都是圖片，換一份試試。"
            }
        }
    }

    /// Bigger files are not opened: a prospectus or a statement is a few MB.
    static let fileLimit = 50_000_000

    /// Reads up to `maxPages` pages, stopping once `limit` UTF-16 units are in. `byLine` reads each page line by line
    /// (PDFKit's line selections), which keeps a table's cells of one row together on layouts where the plain page
    /// text puts each column on its own lines. The password unlocks an encrypted file and is not kept.
    /// Synchronous and not tied to the main actor: screens run it off the main thread.
    static func read(_ data: Data, password: String? = nil, limit: Int, maxPages: Int = 300, byLine: Bool = false) throws -> Extract {
        guard let document = PDFDocument(data: data) else { throw Problem.unreadable }
        if document.isLocked {
            guard let password, !password.isEmpty else { throw Problem.locked }
            guard document.unlock(withPassword: password) else { throw Problem.wrongPassword }
        }
        let count = document.pageCount
        var pages: [String] = []
        var total = 0
        for index in 0..<min(count, maxPages) {
            guard let page = document.page(at: index) else { pages.append(""); continue }
            let text = tidy(byLine ? lines(of: page) : (page.string ?? ""))
            pages.append(text)
            total += text.utf16.count
            if total >= limit { break }
        }
        let result = clip(pages: pages, limit: limit, pageCount: count)
        guard !result.text.isEmpty else { throw Problem.noText }
        return result
    }

    /// A page's text one visual line at a time.
    private static func lines(of page: PDFPage) -> String {
        guard let selection = page.selection(for: page.bounds(for: .mediaBox)) else { return page.string ?? "" }
        return selection.selectionsByLine().compactMap { $0.string }.joined(separator: "\n")
    }

    /// Whole pages while they fit in `limit`; the first page with text is cut to the limit when even it is longer.
    /// Pages without text (pictures) count as read but add nothing.
    static func clip(pages: [String], limit: Int, pageCount: Int) -> Extract {
        var pieces: [String] = []
        var read = 0
        var total = 0
        var cut = false
        for page in pages {
            let extra: Int = page.isEmpty ? 0 : page.utf16.count + (pieces.isEmpty ? 0 : 1)
            if total + extra > limit {
                if pieces.isEmpty {
                    pieces.append(AIText.prefix(page, utf16: limit))
                    read += 1
                }
                cut = true
                break
            }
            if !page.isEmpty { pieces.append(page) }
            read += 1
            total += extra
        }
        return Extract(text: pieces.joined(separator: "\n"), pages: pageCount, readPages: read, clipped: cut || read < pageCount)
    }

    /// Each line with its runs of spaces made one space, and blank lines dropped.
    static func tidy(_ text: String) -> String {
        // In typed steps: one chain of shorthand closures around the overloaded `joined` is slow to type-check.
        let cleaned: [String] = text.components(separatedBy: .newlines).map { (line: String) -> String in
            line.split(whereSeparator: { (c: Character) -> Bool in c.isWhitespace }).joined(separator: " ")
        }
        return cleaned.filter { !$0.isEmpty }.joined(separator: "\n")
    }
}

/// Asks for the password of an encrypted PDF. The password is used once to open the file on this phone and is never
/// kept or sent.
struct PDFPasswordCard: View {
    @Binding var password: String
    let failed: Bool
    let unlock: () -> Void
    let cancel: () -> Void

    var body: some View {
        SkinSection("這份 PDF 有密碼", footer: "密碼只用來在這支手機上打開檔案，不會存下，也不會送出。") {
            VStack(alignment: .leading, spacing: 10) {
                if failed {
                    Text(PDFText.Problem.wrongPassword.localizedDescription).skinFont(.body(12)).foregroundStyle(Palette.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
                SecureField("PDF 密碼", text: $password)
                    .skinFont(.body(15)).skinForeground(\.ink)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .padding(.horizontal, 14).frame(minHeight: 44)
                    .skinSlotFrame(filled: true)
                    .accessibilityIdentifier("pdf-password")
                HStack(spacing: 10) {
                    Button("取消", action: cancel)
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("取消密碼"), stretch: true))
                    Button("打開", action: unlock)
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("打開密碼"), stretch: true))
                        .disabled(password.isEmpty)
                        .accessibilityIdentifier("pdf-unlock")
                }
            }
            .padding(.vertical, 8)
        }
    }
}
