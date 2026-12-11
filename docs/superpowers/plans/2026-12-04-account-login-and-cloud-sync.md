# 實作計畫：Apple／Google 登入與雲端同步

設計：`docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md`
分支：`claude/etf-name-and-login`
驗證：本機沒有 Swift，PocketCore 由 CI 的 Linux 工作跑 `swift test`，App 由 macOS 工作編譯與 UI 測試。推送前要使用者同意。

## 1. 同步核心（PocketCore，純邏輯）
- [x] `PocketCore/Sources/PocketCore/Sync/SyncPayload.swift`：`SyncSettings`（同步／不同步的設定清單、讀寫 UserDefaults）、`SyncPayload`（去掉快取、帶上到價提醒、5 MB 上限、解碼沿用備份檢查）、`SyncMerge`（第一次登入的三種選擇、依穩定 ID 合併）、`SyncState`（版本號決定上傳／下載／合併）。
- [x] `PocketCore/Tests/PocketCoreTests/SyncPayloadTests.swift`。
- [ ] CI 的 `swift test` 通過（待推送）。

## 2. 後台（Supabase，共用的使用統計專案）
- [x] `Backend/supabase/20261204_etftogo_cloud_sync.sql`：`etftogo` schema、`user_data` 表、`etftogo_sync_get`／`etftogo_sync_put`（版本號樂觀鎖）／`etftogo_delete_account`。
- [x] 確認這個專案的帳號（auth.users）被其他 App 共用（Meowmoir、工作站）：刪除帳號改成只刪本 App 資料，不刪 auth.users。工作站的資料表以成員角色把關，陌生帳號登入讀不到。
- [x] Edge Function `Backend/supabase/functions/etftogo-delete-account/index.ts`：Apple 帳號用新的授權碼向 Apple 換 token 並撤銷，再以使用者自己的 token 呼叫 `etftogo_delete_account`。
- [ ] 使用者同意後套用 SQL 到線上專案；`get_advisors` 檢查安全性。（步驟與指令：`Backend/supabase/PRODUCTION_CHECKLIST.md` 第 1 步；對戰的 `20261207_etftogo_battles.sql` 接在它後面，第 2 步。）
- [ ] 部署 Edge Function（verify_jwt 開），設定 secrets：`APPLE_TEAM_ID`、`APPLE_KEY_ID`、`APPLE_PRIVATE_KEY`、`APPLE_CLIENT_ID`。（`PRODUCTION_CHECKLIST.md` 第 3、4 步，連同 `etftogo-battle`。）

## 3. App：登入
- [x] `App/Account/AuthClient.swift`：Supabase Auth（Apple id token、Google PKCE、refresh），session 存 Keychain（僅此裝置）。
- [x] `App/Account/ProviderSignIn.swift`：Apple（刪除帳號時重新授權用）、Google（`ASWebAuthenticationSession`，回呼 `etftogo://auth-callback`）。
- [x] `App/Account/AccountStore.swift`：未登入／第一次同步／可使用；登出、過期、在別支手機被刪除、刪除帳號。UI 測試與單元測試主機用模擬帳號（`--signed-out` 從未登入開始）。
- [x] `App/Account/AccountGate.swift`：登入頁（Apple 系統按鈕、Google，沒有略過）＋第一次同步的選擇畫面。
- [x] `LaunchGate`：開場（與 App 上鎖）之後、大廳之前擋住；第一次開啟時在開場畫面之後、新手引導之前。雲端還原後已完成新手引導的帳號直接進大廳。新手引導第 4 頁拿掉「稍後再說」。
- [x] `project.yml`：`com.apple.developer.applesignin`；`Scripts/asc_signing.py` 檢查 App ID 有 Sign in with Apple，雲端簽署路徑的 App entitlements 帶上它；TestFlight 檢查匯出的 IPA 有這個權限。

## 4. App：同步
- [x] `App/Account/CloudSync.swift`：紀錄、到價提醒、設定任一變更後 2 秒上傳；回到前景最多每 30 秒檢查一次；進背景時立刻送出；離線排隊；版本衝突走 `SyncState`；紀錄讀不到（鎖住或損壞）時完全不同步。
- [x] 第一次登入：一邊空就不問；兩邊都有就問（合併建議）；被取代的那份先存成復原副本。
- [x] 寫回：records 走 `commit`（保留手機上的報價與走勢快取）、到價提醒走 `saveAlerts`、設定走 `SyncSettings.write`，外觀主題與音效即時套用。
- [x] 設定 ›「帳號與雲端備份」（`App/Account/AccountView.swift`）：登入方式與信箱、同步狀態、立即同步、登出（保留／清除）、刪除帳號與雲端資料。
- [x] 測試：`Tests/AccountSyncTests.swift`（兩支手機經記憶體雲端同步、第一次登入的合併、登出保留資料、PKCE）；UI 測試 `testSignInGateAndAccountPage`。

## 5. 外部設定（使用者操作）
1. **Apple 開發者網站** › Certificates, Identifiers & Profiles：
   - Identifiers › App 的 Bundle ID（`ETF_BUNDLE_ID`）› 勾選 **Sign in with Apple**（Enable as a primary App ID）› Save。
   - Keys › 新增一把勾選 Sign in with Apple 的金鑰，下載 `.p8`，記下 Key ID 與 Team ID（給 Edge Function 撤銷授權用）。
2. **Google Cloud Console**：
   - OAuth 同意畫面：App 名稱「存股獸」、支援信箱、隱私權政策網址 `https://investtogo.pocketjoystudio.com/privacy/`；範圍只要 email、profile、openid。
   - 憑證 › 建立 OAuth 用戶端 ID › 類型「網頁應用程式」› 已授權的重新導向 URI 填 `https://bpovoxjdqdwhhlfwgpep.supabase.co/auth/v1/callback`。記下用戶端 ID 與密鑰。
3. **Supabase**（專案 bpovoxjdqdwhhlfwgpep）› Authentication：
   - Providers › Apple：開啟；Client IDs 填 App 的 Bundle ID（原生登入只需要這個）。
   - Providers › Google：開啟；填上一步的用戶端 ID 與密鑰。
   - URL Configuration › Redirect URLs：加入 `etftogo://auth-callback`。
   - 注意：這個專案的登入設定與 Meowmoir、工作站共用，開啟 Apple 不影響它們；改 Google 設定前先確認那兩邊用的是不是同一組用戶端。

## 6. 隱私
- [x] `App/PrivacyInfo.xcprivacy`：加上與使用者連結的 UserID、EmailAddress、OtherFinancialInfo（App 功能用途，不追蹤）。
- [x] App 內：隱私與安全的「資料存放」、使用統計說明改寫；設定加「帳號與雲端備份」。
- [x] 官網 `investtogo-site`（本機改好，未推送）：隱私權政策重寫（帳號、雲端備份、登出與刪除、共用登入服務）；首頁與支援頁不再說「不用註冊、只存在手機」，名稱改「存股獸」（2026-12-06 再補：姓名、對戰與暱稱，以及刪除帳號留下共用登入紀錄這條規則）。
- [ ] App Store Connect › App 隱私權：新增「與你連結的資料」：聯絡資訊（電子郵件、姓名）、識別碼（使用者 ID）、財務資訊（其他財務資訊）、使用者內容（遊戲內容：對戰牌組與紀錄），用途都只勾「App 功能」，不用於追蹤。完整清單見 `PRODUCTION_CHECKLIST.md` 第 6 步。

## 7. 驗證與發佈
- [ ] 使用者同意後推送 `claude/etf-name-and-login`，CI：Linux `swift test`（SyncPayloadTests）、macOS 編譯、單元與 UI 測試、`test_asc_signing.py`。
- [ ] 外部設定完成、SQL 與 Edge Function 上線後，TestFlight 上傳；使用者真機驗證 Apple、Google 登入、換機還原、刪除帳號。
