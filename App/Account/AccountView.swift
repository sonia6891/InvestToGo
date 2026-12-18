import SwiftUI

/// 設定 › 帳號與雲端備份 (§3): how this phone is signed in, when it last synced, 立即同步, 登出, 刪除帳號與雲端資料.
struct AccountView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var account = AccountStore.shared
    @ObservedObject private var sync = CloudSync.shared
    @State private var signingOut = false
    @State private var deleting = false
    @State private var deleteClears = false
    @State private var working = false
    @State private var message: String?

    var body: some View {
        Page {
            Card {
                Text("帳號").font(.headline).foregroundStyle(Palette.ink)
                LabeledContent("登入方式", value: account.session?.providerName ?? "—").padding(.top, 8)
                LabeledContent("信箱", value: account.session?.email ?? "（未提供）").padding(.top, 4)
                if account.session?.email?.hasSuffix("privaterelay.appleid.com") == true {
                    Text("這是 Apple 的「隱藏我的電子郵件」轉寄信箱。").font(.caption).foregroundStyle(Palette.muted).padding(.top, 4)
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("account-card")
            Card {
                Text("雲端備份").font(.headline).foregroundStyle(Palette.ink)
                HStack(spacing: 8) {
                    Image(systemName: statusIcon).foregroundStyle(statusColor)
                    Text(statusText).font(.subheadline).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                }
                .padding(.top, 8)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("account-sync-status")
                if let last = sync.lastSynced {
                    Text("上次同步：\(last.formatted(date: .numeric, time: .shortened))").font(.caption).foregroundStyle(Palette.muted).padding(.top, 4)
                }
                Button(sync.status == .syncing ? "同步中…" : "立即同步") { Task { await sync.sync(check: true) } }
                    .buttonStyle(.bordered).disabled(sync.status == .syncing || account.phase != .ready).padding(.top, 8)
                    .accessibilityIdentifier("account-sync-now")
            }
            Card {
                Text("會同步的資料").font(.headline).foregroundStyle(Palette.ink)
                Text("持股、交易、配息、收藏、比較清單、遊戲進度和圖鑑都會同步。「記一筆」的預設值、試算、目標、主題和提醒設定也會保留。換手機前，請先確認同步完成。")
                    .font(.subheadline).foregroundStyle(Palette.muted).padding(.top, 6)
                Text("不會同步的資料").font(.headline).foregroundStyle(Palette.ink).padding(.top, 10)
                Text("富果金鑰和 App 上鎖設定不會同步。換手機後，請重新設定密碼或 Face ID。報價和走勢會自動下載。會員請用原本的 Apple 帳號「恢復購買」。")
                    .font(.subheadline).foregroundStyle(Palette.muted).padding(.top, 6)
            }
            if let message { Text(message).font(.footnote).foregroundStyle(Palette.red) }
            Button("登出") { signingOut = true }
                .buttonStyle(.bordered).frame(maxWidth: .infinity).disabled(working)
                .accessibilityIdentifier("account-sign-out")
            Button("刪除帳號與雲端資料", role: .destructive) { deleting = true }
                .font(.subheadline).frame(maxWidth: .infinity).disabled(working)
                .accessibilityIdentifier("account-delete")
            if working { ProgressView().frame(maxWidth: .infinity) }
            Text("這個帳號在存股獸的雲端資料會永久刪除，無法復原。如果你用 Apple 登入，也會一併取消對存股獸的授權。")
                .font(.caption).foregroundStyle(Palette.muted)
        }
        .navigationTitle("帳號與雲端備份").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("登出後，這支手機上的資料要保留還是清除？", isPresented: $signingOut, titleVisibility: .visible) {
            Button("保留資料並登出") { account.signOut(clearPhone: false, store: store) }
            Button("清除這支手機的資料並登出", role: .destructive) { account.signOut(clearPhone: true, store: store) }
            Button("取消", role: .cancel) { }
        } message: {
            Text("已同步的資料會留在雲端。清除手機資料前，請確認同步已完成，否則可能會失去最近的紀錄。")
        }
        .confirmationDialog("刪除帳號與雲端資料？", isPresented: $deleting, titleVisibility: .visible) {
            Button("刪除，並清除這支手機的資料", role: .destructive) { Task { await delete(clearPhone: true) } }
            Button("刪除，但保留這支手機的資料") { Task { await delete(clearPhone: false) } }
            Button("取消", role: .cancel) { }
        } message: {
            Text("雲端上的資料會全部刪除且無法復原。用 Apple 登入的帳號，接著會請你再用 Apple 確認一次。")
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

    private var statusColor: Color {
        switch sync.status {
        case .failed: return Palette.red
        case .waiting: return Palette.orange
        default: return sync.pending ? Palette.orange : Palette.green
        }
    }
}
