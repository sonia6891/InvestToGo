import SwiftUI

/// 取暱稱: the name opponents see. Checked with the server's own rules as the person types (`NicknameRules`), then
/// saved to the account. A first nickname starts from the name Apple gave at sign-in when this phone kept one
/// (`AccountStore.appleName`), otherwise empty; the person still edits and confirms it, and an e-mail address is never
/// offered as a nickname. With `local`, for 面對面對戰 without a cloud nickname (design 2026-12-08 §5.7): the same
/// `NicknameRules` check, then kept on this phone as `GameState.faceToFaceNickname`; the server is never called.
struct NicknameSheet: View {
    @ObservedObject private var service = BattleService.shared
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss
    @State private var text: String
    @State private var saving = false
    @State private var failure: String?
    @FocusState private var focused: Bool
    private let local: Bool
    private let onSaved: () -> Void

    /// `initial` is the nickname being changed, if any; `local` keeps it on this phone only (面對面對戰).
    init(initial: String = "", local: Bool = false, onSaved: @escaping () -> Void = {}) {
        _text = State(initialValue: initial)
        self.local = local
        self.onSaved = onSaved
    }

    private var problem: NicknameRules.Problem? { NicknameRules.problem(text) }

    /// What is wrong, once there is something typed to be wrong about.
    private var shownProblem: String? {
        if let failure { return failure }
        guard !text.isEmpty, let problem else { return nil }
        return NicknameRules.message(problem)
    }

    var body: some View {
        NavigationStack {
            Page {
                SkinSection("暱稱", footer: BattleText.privacy) {
                    SkinField("2–10 個字", text: $text, identifier: "nickname-field", focus: $focused)
                        .padding(.vertical, 8)
                }
                if let shownProblem {
                    Text(shownProblem)
                        .skinFont(.body(13))
                        .foregroundStyle(skin.color(\.accent))
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("nickname-error")
                }
                Button(action: save) { Text(saving ? "儲存中…" : "儲存") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("儲存"), stretch: true))
                    .disabled(problem != nil || saving)
                    .opacity(problem != nil || saving ? 0.4 : 1)
                    .accessibilityIdentifier("nickname-save")
            }
            .navigationTitle("取暱稱").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Text("取消").skinFont(.body(15)) }
                        .accessibilityIdentifier("nickname-cancel")
                }
            }
        }
        .presentationDetents([.large])
        .silencesScrollTop()
        .onChange(of: text) { _, _ in failure = nil }
        .onAppear {
            if text.isEmpty, let name = AccountStore.shared.appleName { text = Self.suggestion(fromAppleName: name) }
            focused = true
        }
    }

    /// The Apple name as a first nickname: folded like the server does, and cut to the 10 characters a nickname may
    /// have (a long Western name then still fits, and the person can shorten it to taste).
    nonisolated static func suggestion(fromAppleName name: String) -> String {
        let folded = NicknameRules.fold(name)
        guard folded.unicodeScalars.count > NicknameRules.maxLength else { return folded }
        var cut = String.UnicodeScalarView()
        for scalar in folded.unicodeScalars.prefix(NicknameRules.maxLength) { cut.append(scalar) }
        return NicknameRules.fold(String(cut))
    }

    private func save() {
        guard problem == nil, !saving else { return }
        saving = true
        failure = nil
        focused = false
        if local {
            saveLocally()
            return
        }
        Task {
            do {
                try await service.setNickname(text)
                saving = false
                onSaved()
                dismiss()
            } catch {
                saving = false
                failure = BattleService.message(error)
            }
        }
    }

    /// 面對面對戰's nickname, folded as the cloud one is, kept with the game progress (it is backed up with it, but
    /// never sent to the battle server or shown to anyone but the phone across the table).
    private func saveLocally() {
        let folded = NicknameRules.fold(text)
        do {
            try store.updateGame { $0.faceToFaceNickname = folded }
            saving = false
            onSaved()
            dismiss()
        } catch {
            saving = false
            failure = BattleText.unknown
        }
    }
}
