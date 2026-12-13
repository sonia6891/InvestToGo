import SwiftUI

/// One fund by code or name, in the skin's search box: while it is being typed in, up to six funds of the list show
/// under the box, those whose code starts with what is typed first, then those whose code or name contains it;
/// tapping one fills its code and tells `onPick` (e.g. to fill the name). A code typed in full needs no tap, so the
/// list goes away. The order follows the match and the list's own order: no fund is put forward over another.
/// Used by 新增持有, 新增配息紀錄 and 新增交易紀錄 (and offered to 三檔比較 and onboarding's 搜尋其他).
struct FundPickerField: View {
    @EnvironmentObject var store: PortfolioStore
    @Binding private var text: String
    private let prompt: String
    private let identifier: String?
    private let onPick: (Fund) -> Void
    @FocusState private var focused: Bool

    /// `identifier` goes on the text field (UI tests); each suggestion is "fund-pick-<code>".
    init(text: Binding<String>, prompt: String = "例如 0050 或 00878", identifier: String? = nil, onPick: @escaping (Fund) -> Void = { _ in }) {
        _text = text; self.prompt = prompt; self.identifier = identifier; self.onPick = onPick
    }

    var body: some View {
        let found = focused ? Self.matches(text, in: store.funds) : []
        VStack(alignment: .leading, spacing: 6) {
            SkinSearchField(text: $text, prompt: prompt, focus: $focused, identifier: identifier)
            if !found.isEmpty { suggestions(found) }
        }
    }

    private func suggestions(_ found: [Fund]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(found.enumerated()), id: \.element.id) { index, fund in
                if index > 0 { SkinDivider(seed: UInt64(index)) }
                Button { pick(fund) } label: { row(fund) }
                    .buttonStyle(.plain)
                    .accessibilityLabel("\(fund.id) \(fund.name)")
                    .accessibilityIdentifier("fund-pick-\(fund.id)")
            }
        }
        .padding(.horizontal, 12)
        .skinCardSurface()
    }

    private func row(_ fund: Fund) -> some View {
        HStack(spacing: 10) {
            Text(fund.id).skinFont(.mono(13)).skinForeground(\.ink)
            Text(fund.name).skinFont(.body(13)).skinForeground(\.sub).lineLimit(1)
            Spacer(minLength: 0)
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }

    private func pick(_ fund: Fund) {
        text = fund.id
        onPick(fund)
        focused = false
    }

    /// The suggestions for `query`: none when it is empty or already a listed code; else codes that start with it,
    /// then codes that contain it, then names (short or full) that contain it, each fund once, at most `limit`.
    static func matches(_ query: String, in funds: [Fund], limit: Int = 6) -> [Fund] {
        let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !typed.isEmpty, limit > 0 else { return [] }
        let code = typed.uppercased()
        if funds.contains(where: { $0.id == code }) { return [] }
        var seen = Set<String>()
        let unique = funds.filter { seen.insert($0.id).inserted }
        let starts = unique.filter { $0.id.hasPrefix(code) }
        let inCode = unique.filter { !$0.id.hasPrefix(code) && $0.id.contains(code) }
        let inName = unique.filter { fund in
            !fund.id.contains(code)
                && (fund.name.localizedCaseInsensitiveContains(typed) || (fund.fullName?.localizedCaseInsensitiveContains(typed) ?? false))
        }
        return Array((starts + inCode + inName).prefix(limit))
    }
}
