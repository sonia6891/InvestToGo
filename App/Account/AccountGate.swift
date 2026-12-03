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

/// 登入: Apple (the system's button) and Google, no 略過 (使用者 2026-12-04: 必須登入才能用).
struct SignInScreen: View {
    @ObservedObject private var account = AccountStore.shared
    @Environment(\.skin) private var skin
    @State private var nonce = ""
    @State private var working = false
    @State private var error: String?

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                Spacer(minLength: 40)
                SkinStage(size: 150) { SkinImage(.pocketIcon).padding(28) }
                    .accessibilityHidden(true)
                VStack(spacing: 10) {
                    Text("ETF 袋著走").skinFont(.title(30)).foregroundStyle(skin.color(\.ink))
                    Text("登入後，持股與紀錄會備份到雲端，換手機也不會不見。")
                        .skinFont(.body(15)).foregroundStyle(skin.color(\.sub))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityElement(children: .combine)
                if let message = error ?? account.notice {
                    Text(message).skinFont(.body(13)).foregroundStyle(skin.color(\.down))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("login-error")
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
                if working { ProgressView().tint(skin.color(\.ink)) }
                VStack(spacing: 6) {
                    Text("我們只用登入取得一組帳號代號與信箱，用來把你的資料備份到你自己的雲端空間；不會取得你的密碼，也不會發文或寄信。")
                    Link("隱私權政策", destination: MemberView.privacy).bold()
                }
                .skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 20)
            }
            .padding(.horizontal, 28)
        }
        .scrollBounceBehavior(.basedOnSize)
    }

    @ViewBuilder private var appleButton: some View {
        if account.simulated {
            Button { account.signInSimulated() } label: { Text("透過 Apple 登入").frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: true))
                .accessibilityIdentifier("login-apple")
        } else {
            SignInWithAppleButton(.signIn) { request in
                nonce = AuthCrypto.randomString(length: 32)
                request.requestedScopes = [.email]
                request.nonce = AuthCrypto.sha256Hex(nonce)
            } onCompletion: { result in
                Task { await apple(result) }
            }
            .signInWithAppleButtonStyle(skin.lightText ? .white : .black)
            .frame(height: 50)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .accessibilityIdentifier("login-apple")
        }
    }

    private func apple(_ result: Result<ASAuthorization, Error>) async {
        error = nil
        working = true
        defer { working = false }
        do {
            switch result {
            case .success(let authorization): try await account.signIn(apple: AppleSignIn.read(authorization, nonce: nonce))
            case .failure(let failure): throw AppleSignIn.mapped(failure)
            }
        } catch AuthError.cancelled {
            // Closing Apple's sheet says nothing.
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func google() async {
        error = nil
        if account.simulated { account.signInSimulated(); return }
        working = true
        defer { working = false }
        do { try await account.signInWithGoogle() } catch AuthError.cancelled { } catch { self.error = error.localizedDescription }
    }
}

/// The first sync after signing in (§3 第一次登入): done without asking when one side is empty; otherwise the three
/// answers, 合併 first. Offline or failed: 重試, or 換一個帳號.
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
        .confirmationDialog(confirmTitle, isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } }), titleVisibility: .visible) {
            if let choice = confirming {
                Button(choice == .keepCloud ? "用雲端的取代" : "用這支手機的取代", role: .destructive) { Task { await finish(choice) } }
            }
            Button("取消", role: .cancel) { confirming = nil }
        } message: {
            Text("被取代的那一份會先存成復原副本，之後仍可從「資料備份與還原」找回。")
        }
    }

    private var confirmTitle: String {
        confirming == .keepCloud ? "用雲端的資料取代這支手機？" : "用這支手機的資料取代雲端？"
    }

    private func choices(_ question: FirstSyncQuestion) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 6) {
                Text("手機和雲端都有資料").skinFont(.title(24)).foregroundStyle(skin.color(\.ink))
                Text("這個帳號在雲端已經有備份，這支手機上也有紀錄。要怎麼處理？").skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            HStack(spacing: 10) {
                summary("這支手機", question.phone, updated: nil)
                summary("雲端", question.cloud.payload, updated: question.cloud.updatedAt)
            }
            if let error {
                Text(error).skinFont(.body(13)).foregroundStyle(skin.color(\.down)).fixedSize(horizontal: false, vertical: true)
            }
            Button { Task { await finish(.merge) } } label: {
                VStack(spacing: 2) {
                    Text("合併兩邊（建議）")
                    Text("兩邊的紀錄都保留，同一筆以手機上的為準").skinFont(.body(11)).opacity(0.8)
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(SkinButtonStyle(primary: true))
            .accessibilityIdentifier("first-sync-merge")
            Button { confirming = .keepCloud } label: { Text("用雲端的取代這支手機").frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: false))
                .accessibilityIdentifier("first-sync-cloud")
            Button { confirming = .keepPhone } label: { Text("用這支手機的取代雲端").frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: false))
                .accessibilityIdentifier("first-sync-phone")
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
            Text("換一個帳號登入").skinFont(.title(14)).foregroundStyle(skin.color(\.sub)).frame(maxWidth: .infinity, minHeight: 44)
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
