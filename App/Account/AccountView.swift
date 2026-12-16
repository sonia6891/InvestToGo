import StoreKit
import SwiftUI

/// 設定 › 帳號與雲端備份 (§3): how this phone is signed in, when it last synced, 立即同步, 管理訂閱, 登出, 刪除帳號與雲端資料.
/// Built from the skin kit's sections and rows, so it wears every skin like the rest of the app (SKIN-MEMBER).
struct AccountView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var account = AccountStore.shared
    @ObservedObject private var sync = CloudSync.shared
    @ObservedObject private var membership = MembershipStore.shared
    @ObservedObject private var developer = DeveloperAccess.shared
    @Environment(\.skin) private var skin
    @State private var signingOut = false
    @State private var deleting = false
    @State private var working = false
    /// The App Store's 管理訂閱 sheet is up (MANAGE-SUB).
    @State private var managing = false
    @State private var message: String?

    var body: some View {
        Page {
            if let session = account.session {
                accountSection(session)
                backupSection
            } else {
                signInSection
            }
            dataSection
            subscriptionSection
            if developer.listed { developerSection }
            if account.session != nil { leaving }
        }
        .navigationTitle("帳號與雲端備份").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("登出後，這支手機上的資料要保留還是清除？", isPresented: $signingOut, titleVisibility: .visible) {
            Button("保留資料並登出") { account.signOut(clearPhone: false, store: store) }
            Button("清除這支手機的資料並登出", role: .destructive) { Task { await signOutClearing() } }
            Button("取消", role: .cancel) { }
        } message: {
            Text("雲端備份不受影響，之後登入同一個帳號就會回來。")
        }
        .confirmationDialog("刪除帳號與雲端資料？", isPresented: $deleting, titleVisibility: .visible) {
            Button("刪除，並清除這支手機的資料", role: .destructive) { Task { await delete(clearPhone: true) } }
            Button("刪除，但保留這支手機的資料") { Task { await delete(clearPhone: false) } }
            Button("取消", role: .cancel) { }
        } message: {
            Text("雲端上的資料會全部刪除且無法復原。用 Apple 登入過的帳號，接著會請你再用 Apple 確認一次。")
        }
        .manageSubscriptionsSheet(isPresented: $managing)
        .onChange(of: managing) { _, open in
            // A cancellation or a change of plan made in Apple's sheet shows as soon as it closes.
            if !open { Task { await membership.refreshMembership() } }
        }
    }

    // MARK: Sections

    private func accountSection(_ session: AuthSession) -> some View {
        let relay = session.email?.hasSuffix("privaterelay.appleid.com") == true
        return SkinSection("帳號", footer: relay ? "這是 Apple 的「隱藏我的電子郵件」轉寄信箱。" : nil) {
            SkinFormRow("登入方式") { value(session.providerName) }
            SkinDivider(seed: 2)
            SkinFormRow("信箱") { value(session.email ?? "（未提供）") }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("account-card")
    }

    /// After 「先不登入」 (SIGNIN-FALLBACK): no account on this phone, and a way to sign in.
    private var signInSection: some View {
        SkinSection("帳號", footer: "登入後，持股與紀錄會備份到雲端，換手機也不會不見。") {
            SkinFormRow("目前沒有登入", subtitle: "資料只存在這支手機") {
                SkinButton("登入") { account.askToSignIn() }
                    .accessibilityIdentifier("account-sign-in")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("account-card")
    }

    private var backupSection: some View {
        SkinSection("雲端備份") {
            HStack(spacing: 8) {
                Image(systemName: statusIcon).foregroundStyle(statusColor).accessibilityHidden(true)
                Text(statusText).skinFont(.body(15)).foregroundStyle(skin.color(\.ink)).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .frame(minHeight: 44)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("account-sync-status")
            if let last = sync.lastSynced {
                Text("上次同步：\(last.formatted(date: .numeric, time: .shortened))")
                    .skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
            }
            Button { Task { await sync.sync(check: true) } } label: { Text(sync.status == .syncing ? "同步中…" : "立即同步") }
                .buttonStyle(SkinButtonStyle(primary: false, seed: 4))
                .disabled(sync.status == .syncing || account.phase != .ready)
                .padding(.vertical, 8)
                .accessibilityIdentifier("account-sync-now")
        }
    }

    private var dataSection: some View {
        SkinSection("同步的範圍") {
            note("會同步的資料", "持股、交易與配息紀錄、收藏與比較清單、到價提醒、記一筆預設、遊戲進度與圖鑑、試算與目標設定、外觀主題、提醒設定、我的券商 App（只記是哪一家）。每次修改後幾秒內自動上傳；換手機登入同一個帳號就會回來。")
            SkinDivider(seed: 5)
            note("不會同步的資料", "富果金鑰、App 上鎖密碼與 Face ID 只存在這支手機；會員資格由 Apple 管理，換手機用「恢復購買」；報價與走勢會自動重新下載。")
        }
    }

    /// 開發者帳號 (`DeveloperAccess`): only for an account on the server's developer list. Off, the app is as anyone
    /// else sees it, the paywall included; the paywall's 帳號 row leads back here to switch it on again.
    private var developerSection: some View {
        SkinSection("開發者", footer: "關掉就跟一般使用者一樣，7 天後會看到付費牆，方便測試。AI 工具仍要訂閱會員＋AI（TestFlight 裡購買不會扣款）。") {
            Toggle("全部功能打開", isOn: $developer.on).toggleStyle(.skin)
                .accessibilityIdentifier("account-developer")
        }
    }

    /// MANAGE-SUB: Apple's own subscription page, where 怪獸會員 is cancelled or changed.
    private var subscriptionSection: some View {
        SkinSection("會員訂閱") {
            SkinFormRow("怪獸會員", subtitle: membership.isMember ? "訂閱中・可在這裡取消或更改" : "取消或更改訂閱") {
                Button { managing = true } label: { Text("管理訂閱") }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: 6))
                    .accessibilityIdentifier("account-manage-subscription")
            }
        }
    }

    /// 登出 and 刪除帳號, with what deleting does.
    private var leaving: some View {
        VStack(spacing: 10) {
            if let message {
                Text(message).skinFont(.body(13)).foregroundStyle(skin.color(\.up)).fixedSize(horizontal: false, vertical: true)
            }
            Button { signingOut = true } label: { Text("登出") }
                .buttonStyle(SkinButtonStyle(primary: false, seed: 8, stretch: true))
                .disabled(working)
                .accessibilityIdentifier("account-sign-out")
            Button(role: .destructive) { deleting = true } label: {
                Text("刪除帳號與雲端資料").skinFont(.title(14)).foregroundStyle(skin.color(\.up))
                    .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(working)
            .accessibilityIdentifier("account-delete")
            if working { ProgressView().tint(skin.color(\.ink)).frame(maxWidth: .infinity) }
            Text("刪除後，雲端上這個帳號的存股獸資料會全部刪除且無法復原；用 Apple 登入過的帳號會同時撤銷對存股獸的授權。")
                .skinFont(.body(11)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: Pieces

    private func value(_ text: String) -> some View {
        Text(text).skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
            .multilineTextAlignment(.trailing).lineLimit(2).minimumScaleFactor(0.8)
    }

    private func note(_ title: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).skinFont(.title(15)).foregroundStyle(skin.color(\.ink))
            Text(text).skinFont(.body(13)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// Sends what is not in the cloud yet, then clears and signs out; when that cannot be sent, nothing happens and
    /// this says why (`AccountStore.signOutClearingPhone`).
    private func signOutClearing() async {
        message = nil
        working = true
        defer { working = false }
        if !(await account.signOutClearingPhone(store: store)) {
            message = "還有變更沒備份到雲端，所以沒有清除也沒有登出。請連上網路後再試一次，或選「保留資料並登出」。"
        }
    }

    private func delete(clearPhone: Bool) async {
        message = nil
        working = true
        defer { working = false }
        do {
            try await account.deleteAccount(clearPhone: clearPhone, store: store)
        } catch AuthError.cancelled {
            message = "已取消，帳號沒有刪除。"
        } catch {
            message = "帳號沒有刪除：\(error.localizedDescription)"
        }
    }

    // MARK: Sync status

    private var statusText: String {
        switch sync.status {
        case .syncing: return "同步中…"
        case .waiting(let text): return text
        case .failed(let text): return text
        case .synced, .idle: return sync.pending ? "有變更尚未同步" : "已同步"
        }
    }

    private var statusIcon: String {
        switch sync.status {
        case .syncing: return "arrow.triangle.2.circlepath"
        case .waiting: return "icloud.slash"
        case .failed: return "exclamationmark.icloud"
        case .synced, .idle: return sync.pending ? "icloud.and.arrow.up" : "checkmark.icloud"
        }
    }

    /// The skin's own red and green (its 漲 and 跌 colours, Taiwan's way round) and its accent for waiting.
    private var statusColor: Color {
        switch sync.status {
        case .failed: return skin.color(\.up)
        case .waiting: return skin.color(\.accent)
        default: return sync.pending ? skin.color(\.accent) : skin.color(\.down)
        }
    }
}
