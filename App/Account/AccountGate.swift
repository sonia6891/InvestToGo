import AuthenticationServices
import SwiftUI

/// What stands before the app until the account is ready (§3): the sign-in screen, then the first sync. Shown after the
/// opening (and the lock), and on the first launch between the splash and the onboarding pages.
struct AccountGate: View {
    @ObservedObject private var account = AccountStore.shared
    @Environment(\.skin) private var skin

    var body: some View {
        Group {
            switch account.phase {
            case .signedOut: SignInScreen()
            case .firstSync: FirstSyncScreen()
            case .ready: Color.clear
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(skin.color(\.page).ignoresSafeArea())
    }
}

/// 登入: Apple (the system's button) and Google, no 略過 (使用者 2026-12-04: 必須登入才能用) unless the fallback is on
/// (`AccountStore.skipAllowed`). A sign-in that failed for want of the network offers 重試 with the same way.
struct SignInScreen: View {
    /// The two ways of signing in, so 重試 runs the one that failed.
    enum Way: Equatable { case apple, google }

    @Environment(\.skin) private var skin

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                Spacer(minLength: 40)
                SkinStage(size: 150) { MascotMotion().padding(10) }
                    .accessibilityHidden(true)
                VStack(spacing: 10) {
                    Text("存股獸").skinFont(.title(30)).foregroundStyle(skin.color(\.ink))
                    Text("登入後，持股與紀錄會備份到雲端，換手機也不會不見。")
                        .skinFont(.body(15)).foregroundStyle(skin.color(\.sub))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityElement(children: .combine)
                SignInPanel()
                Spacer(minLength: 20)
            }
            .padding(.horizontal, 28)
        }
        .scrollBounceBehavior(.basedOnSize)
    }

    /// The way 重試 runs again after `failure`: only a failure for want of the network is worth repeating as it is.
    nonisolated static func retryWay(after failure: Error, from way: Way) -> Way? {
        (failure as? AuthError) == AuthError.offline ? way : nil
    }
}

/// The sign-in buttons and what goes with them (an error, 重試, the privacy note): on the sign-in screen, and over the
/// last frame of the opening film when signed out (使用者 2026-12-13: 動畫結束的時候放登入入口，Google 跟 Apple).
/// `onFilm`: light text and the white Apple button, over the dark film.
struct SignInPanel: View {
    typealias Way = SignInScreen.Way
    var onFilm = false

    @ObservedObject private var account = AccountStore.shared
    @ObservedObject private var connectivity = Connectivity.shared
    @Environment(\.skin) private var skin
    @State private var nonce = ""
    @State private var working = false
    @State private var error: String?
    /// The way that last failed because the phone was offline (SIGNIN-RETRY); nil after any other outcome.
    @State private var failed: Way?

    private var subColor: Color { onFilm ? Color.white.opacity(0.78) : skin.color(\.sub) }

    var body: some View {
            VStack(spacing: onFilm ? 14 : 22) {
                if let message = error ?? account.notice {
                    Text(message).skinFont(.body(13)).foregroundStyle(skin.color(\.down))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("login-error")
                }
                if failed != nil {
                    SkinButton("重試") { Task { await retry() } }
                        .disabled(working)
                        .accessibilityIdentifier("login-retry")
                }
                VStack(spacing: 12) {
                    appleButton
                    Button { Task { await google() } } label: {
                        HStack(spacing: 10) {
                            Text("G").font(.system(size: 19, weight: .bold, design: .rounded))
                            Text("使用 Google 帳號登入")
                        }
                        .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(SkinButtonStyle(primary: false))
                    .accessibilityIdentifier("login-google")
                }
                .disabled(working)
                .opacity(working ? 0.5 : 1)
                if working { ProgressView().tint(onFilm ? .white : skin.color(\.ink)) }
                if AccountStore.skipAllowed() { later }
                VStack(spacing: 6) {
                    Text("我們只用登入取得一組帳號代號與信箱，用來把你的資料備份到存股獸的雲端、跟你的帳號綁在一起；不會取得你的密碼，也不會發文或寄信。")
                    Link("隱私權政策", destination: MemberView.privacy).bold()
                }
                .skinFont(.body(onFilm ? 11 : 12)).foregroundStyle(subColor)
                .tint(onFilm ? .white : nil)
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }
        .onChange(of: connectivity.offline) { _, offline in
            // Back online after a sign-in failed for want of it: the message says so, and 重試 stays.
            if !offline, failed != nil { error = "網路恢復了，再試一次吧。" }
        }
    }

    /// SIGNIN-FALLBACK: shown only while skipping is allowed (off in the shipped app).
    private var later: some View {
        Button { account.skipSignIn() } label: {
            Text("先不登入").skinFont(.title(14)).foregroundStyle(subColor).frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.plain)
        .disabled(working)
        .accessibilityIdentifier("login-later")
    }

    @ViewBuilder private var appleButton: some View {
        if account.simulated {
            Button { account.signInSimulated() } label: { Text("透過 Apple 登入").frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: true))
                .accessibilityIdentifier("login-apple")
        } else {
            SignInWithAppleButton(.signIn) { request in
                // Apple's sheet makes the scene inactive with the app behind it: no App 上鎖 cover flashing there.
                MainActor.assumeIsolated { AppLock.shared.beginSystemPrompt() }
                nonce = AuthCrypto.randomString(length: 32)
                request.requestedScopes = [.fullName, .email]
                request.nonce = AuthCrypto.sha256Hex(nonce)
            } onCompletion: { result in
                MainActor.assumeIsolated { AppLock.shared.endSystemPrompt() }
                Task { await apple(result) }
            }
            .signInWithAppleButtonStyle(onFilm || skin.lightText ? .white : .black)
            .frame(height: 50)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .accessibilityIdentifier("login-apple")
        }
    }

    private func apple(_ result: Result<ASAuthorization, Error>) async {
        error = nil
        failed = nil
        working = true
        defer { working = false }
        do {
            switch result {
            case .success(let authorization): try await account.signIn(apple: AppleSignIn.read(authorization, nonce: nonce))
            case .failure(let failure): throw AppleSignIn.mapped(failure)
            }
        } catch {
            show(error, from: .apple)
        }
    }

    /// 重試 with Apple: the system's button cannot be pressed from code, so Apple's sheet is asked for directly.
    private func appleAgain() async {
        error = nil
        failed = nil
        if account.simulated { account.signInSimulated(); return }
        working = true
        defer { working = false }
        do {
            let credential = try await AppleSignIn.request()
            try await account.signIn(apple: credential)
        } catch {
            show(error, from: .apple)
        }
    }

    private func google() async {
        error = nil
        failed = nil
        if account.simulated { account.signInSimulated(); return }
        working = true
        defer { working = false }
        do { try await account.signInWithGoogle() } catch { show(error, from: .google) }
    }

    private func retry() async {
        switch failed {
        case .apple?: await appleAgain()
        case .google?: await google()
        case nil: break
        }
    }

    /// Closing a sheet says nothing; being offline offers 重試 with the same way.
    private func show(_ failure: Error, from way: Way) {
        failed = SignInScreen.retryWay(after: failure, from: way)
        guard (failure as? AuthError) != AuthError.cancelled else { return }
        error = failure.localizedDescription
    }
}

/// The first sync after signing in (§3 第一次登入): done without asking when one side is empty; otherwise the three
/// answers, 合併 first. Records another account left on this phone are always asked about: 放進這個帳號 or 從空白開始
/// when this account's cloud is empty, else the three answers with none suggested (replacing this phone with the
/// cloud's then leaves nothing of the other account's). Offline or failed: 重試, or 換一個帳號.
struct FirstSyncScreen: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var account = AccountStore.shared
    @ObservedObject private var sync = CloudSync.shared
    @Environment(\.skin) private var skin
    @State private var question: FirstSyncQuestion?
    @State private var working = true
    @State private var error: String?
    @State private var confirming: FirstSyncChoice?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Spacer(minLength: 30)
                if let question {
                    choices(question)
                } else {
                    VStack(spacing: 16) {
                        Text("正在連線雲端備份").skinFont(.title(24)).foregroundStyle(skin.color(\.ink))
                        if let error {
                            Text(error).skinFont(.body(14)).foregroundStyle(skin.color(\.down))
                                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                                .accessibilityIdentifier("first-sync-error")
                            SkinButton("重試") { Task { await begin() } }
                                .accessibilityIdentifier("first-sync-retry")
                            switchAccount
                        } else {
                            ProgressView().tint(skin.color(\.ink))
                            Text("第一次登入會比對手機和雲端上的資料，請稍候。").skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
                                .multilineTextAlignment(.center)
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
                Spacer(minLength: 20)
            }
            .padding(.horizontal, 24)
        }
        .scrollBounceBehavior(.basedOnSize)
        .task { await begin() }
        .confirmationDialog(confirmWords.title, isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } }), titleVisibility: .visible) {
            if let choice = confirming {
                Button(confirmWords.button, role: .destructive) { Task { await finish(choice) } }
            }
            Button("取消", role: .cancel) { confirming = nil }
        } message: {
            Text(confirmWords.message)
        }
    }

    /// The question's words (Android `FirstSyncWords`).
    static func title(otherAccount: Bool) -> String {
        otherAccount ? "這支手機上有另一個帳號留下的紀錄" : "手機和雲端都有資料"
    }
    static func body(otherAccount: Bool, cloudHasRecords: Bool) -> String {
        if !otherAccount { return "這個帳號在雲端已經有備份，這支手機上也有紀錄。要怎麼處理？" }
        return cloudHasRecords ? "這支手機上的紀錄屬於之前登入的另一個帳號，這個帳號在雲端也已經有備份。要怎麼處理？"
            : "這支手機上的紀錄屬於之前登入的另一個帳號，這個帳號的雲端還沒有資料。要把它們放進這個帳號嗎？"
    }
    /// Before replacing a side: what goes, and that a recovery copy is kept first.
    static func confirm(_ choice: FirstSyncChoice, cloudHasRecords: Bool) -> (title: String, message: String, button: String) {
        let kept = "被取代的那一份會先存成復原副本，之後仍可從「備份與雲端」找回。"
        if choice == .fresh, !cloudHasRecords {
            return ("從空白開始？", "這支手機上另一個帳號的紀錄會先存成復原副本，之後仍可從「備份與雲端」找回，然後清空。", "從空白開始")
        }
        if choice == .keepCloud || choice == .fresh { return ("用雲端的資料取代這支手機？", kept, "用雲端的取代") }
        return ("用這支手機的資料取代雲端？", kept, "用這支手機的取代")
    }
    private var confirmWords: (title: String, message: String, button: String) {
        Self.confirm(confirming ?? .keepPhone, cloudHasRecords: question?.cloud?.payload.hasContent == true)
    }

    private func choices(_ question: FirstSyncQuestion) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            // A way out (owner 2026-12-17: 「沒有辦法關掉它」): back to the sign-in screen, nothing on the phone or in the
            // cloud changed, the same as 換一個帳號登入.
            HStack {
                Spacer()
                Button { account.signOut(clearPhone: false, store: store) } label: {
                    Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(skin.color(\.sub))
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("取消登入，回到登入畫面")
                .accessibilityIdentifier("first-sync-close")
            }
            .padding(.bottom, -24)
            let cloudCopy = question.cloud.flatMap { $0.payload.hasContent ? $0 : nil }
            VStack(alignment: .leading, spacing: 6) {
                Text(Self.title(otherAccount: question.otherAccount)).skinFont(.title(24)).foregroundStyle(skin.color(\.ink))
                    .fixedSize(horizontal: false, vertical: true)
                Text(Self.body(otherAccount: question.otherAccount, cloudHasRecords: cloudCopy != nil))
                    .skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            HStack(spacing: 10) {
                summary("這支手機", question.phone, updated: nil)
                if let cloudCopy { summary("雲端", cloudCopy.payload, updated: cloudCopy.updatedAt) }
            }
            if let error {
                Text(error).skinFont(.body(13)).foregroundStyle(skin.color(\.down)).fixedSize(horizontal: false, vertical: true)
            }
            if cloudCopy == nil {
                // Another account's records and nothing in this account's cloud: take them in, or start empty.
                Button { Task { await finish(.keepPhone) } } label: {
                    VStack(spacing: 2) {
                        Text("放進這個帳號")
                        Text("這些紀錄會上傳到這個帳號的雲端備份").skinFont(.body(11)).opacity(0.8)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(SkinButtonStyle(primary: false))
                .accessibilityIdentifier("first-sync-adopt")
                Button { confirming = .fresh } label: {
                    VStack(spacing: 2) {
                        Text("不要，從空白開始")
                        Text("手機上的紀錄會先存成復原副本，再清空").skinFont(.body(11)).opacity(0.8)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(SkinButtonStyle(primary: false))
                .accessibilityIdentifier("first-sync-fresh")
            } else {
                Button { Task { await finish(.merge) } } label: {
                    VStack(spacing: 2) {
                        Text(question.otherAccount ? "合併兩邊" : "合併兩邊（建議）")
                        Text("兩邊的紀錄都保留，同一筆以手機上的為準").skinFont(.body(11)).opacity(0.8)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(SkinButtonStyle(primary: !question.otherAccount))
                .accessibilityIdentifier("first-sync-merge")
                // Another account's records: the cloud's copy comes in on an emptied phone (no settings of the other's stay).
                Button { confirming = question.otherAccount ? .fresh : .keepCloud } label: { Text("用雲端的取代這支手機").frame(maxWidth: .infinity) }
                    .buttonStyle(SkinButtonStyle(primary: false))
                    .accessibilityIdentifier("first-sync-cloud")
                Button { confirming = .keepPhone } label: { Text("用這支手機的取代雲端").frame(maxWidth: .infinity) }
                    .buttonStyle(SkinButtonStyle(primary: false))
                    .accessibilityIdentifier("first-sync-phone")
            }
            if working { ProgressView().tint(skin.color(\.ink)).frame(maxWidth: .infinity) }
            switchAccount
        }
        .disabled(working)
    }

    private func summary(_ title: String, _ payload: SyncPayload, updated: Date?) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 4) {
                Text(title).skinFont(.title(15))
                Text("持股 \(payload.records.holdings.count) 筆").skinFont(.body(13))
                Text("交易 \((payload.records.trades ?? []).count) 筆").skinFont(.body(13))
                Text("配息 \(payload.records.dividends.count) 筆").skinFont(.body(13))
                Text("等級 \(GameRules.level(xp: payload.records.game?.xp ?? 0))").skinFont(.body(13))
                if let updated {
                    Text("更新於 \(updated.formatted(date: .numeric, time: .shortened))").skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var switchAccount: some View {
        Button { account.signOut(clearPhone: false, store: store) } label: {
            Text("取消，換一個帳號登入").skinFont(.title(14)).foregroundStyle(skin.color(\.sub)).frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("first-sync-switch")
    }

    private func begin() async {
        error = nil
        working = true
        defer { working = false }
        do {
            switch try await sync.beginFirstSync() {
            case .done: break
            case .ask(let next): question = next
            case .skipped: account.openWithoutSync()
            }
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func finish(_ choice: FirstSyncChoice) async {
        confirming = nil
        error = nil
        working = true
        defer { working = false }
        do {
            try await sync.finishFirstSync(choice, cloud: question?.cloud)
        } catch {
            let message = error.localizedDescription
            // Another phone synced (or the cloud failed) meanwhile: the comparison is made again.
            if error is SyncTransportError { question = nil; await begin() }
            self.error = message
        }
    }
}
