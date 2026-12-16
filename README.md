# 存股獸 · 原生 iPhone App

> 發佈狀態與測試證據一律以 [RELEASE_STATUS.md](RELEASE_STATUS.md) 為準；這份 README 只說明工程本身。GitHub 上有提交不代表已測試或已上架。

存股獸（原名「投資袋著走」「ETF 袋著走」）是給台灣 ETF 投資人的記錄、試算與收集遊戲：記下買進、定期定額與配息，收集每一檔 ETF 的圖鑑卡，用訓練點幫卡片升級，再用 6 位數挑戰碼跟朋友卡牌對戰。原始碼版本 1.0，最低 iOS 18。

## 畫面怎麼走

- **大廳**：開 App 先到大廳，存股獸站在台座上。下方四個入口是找 ETF、配息、怪獸、工具，成就在左上；兩側的小圓物件是圖鑑、對戰、提醒、通知、月報、會員。沒有分頁列。
- **登入**：開場之後先登入（Apple 或 Google，沒有略過），第一次同步完成才進大廳。設定在「怪獸 › 設定」（右上齒輪），帳號在「設定 › 帳號與雲端備份」。
- **外觀主題**：黑金（一開始就有）、手繪（Lv5）、像素（Lv10）、收成（除息季成就）、縫線（怪獸會員）。每個畫面都穿目前的主題。
- **怪獸會員**：自動續訂，月繳（`tw.sonia.etftogo.member.pocket.monthly`）或年繳（`tw.sonia.etftogo.member.pocket.yearly`），會員頁預設年繳；另有會員＋AI（`tw.sonia.etftogo.member.ai.monthly`／`.ai.yearly`）。沒有免費版：裝好 App 的前 7 天全部打開（不用綁卡、不會自動扣款，AI 工具除外）；7 天後沒訂閱，付費牆（`PaywallView`）取代整個 App，只留方案、購買、恢復購買和「帳號與資料」（帳號、刪除帳號、匯出備份）。訂閱時由 Apple 直接扣款。設計見 [`2026-12-08-three-days-then-paywall-design.md`](docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md)（2026-12-17 起長度改回 7 天，其他照舊）。
- **對戰**：數值是純遊戲規則，跟 ETF 的費用、配息、漲跌都無關；App 任何地方都不暗示哪一檔比較好。

## 工程結構

| 資料夾 | 內容 |
|---|---|
| `App/` | SwiftUI App（大廳、圖鑑、對戰、帳號與同步、會員、外觀主題、工具） |
| `PocketCore/` | 只用 Foundation 的規則與資料（同步、遊戲、對戰、訓練、每日一題），編進 App，也在 Linux 用 `swift test` 測 |
| `Widget/`、`WidgetShared/` | 連續定投小工具 |
| `Tests/`、`UITests/` | 單元測試與 UI 測試（`StoreScreensUITests` 只在 CI 的 store-screens 步驟跑） |
| `Backend/supabase/` | 雲端同步與對戰的 SQL、Edge Functions，上線步驟在 [PRODUCTION_CHECKLIST.md](Backend/supabase/PRODUCTION_CHECKLIST.md) |
| `Scripts/` | App Store Connect（`asc_app.py`）、簽署、字型子集、截圖檢查等工具 |
| `WebPreview/` | 舊的網頁試用版（見下方） |
| `docs/superpowers/` | 設計規格（specs）與實作計畫、合約（plans） |
| `marketing/` | 商店文案與截圖排版，只在本機（`.git/info/exclude`），不進版本庫 |

## 建置

1. 裝 Xcode 27（CI 用 GitHub 的 `xcode-27` 建置機與其中最新的 Xcode 27；2027 年 4 月起上傳 App Store 必須用 iOS 27 SDK）和 XcodeGen。
2. 執行 `xcodegen generate`，用產生的 `ETFToGo.xcodeproj` 開啟。**版本庫裡那份 `ETFToGo.xcodeproj` 是舊的**（2026-11-14 之後沒更新，缺大廳、圖鑑、帳號等來源），CI 每次都重新產生；請不要直接開它。
3. 測試用 Bundle ID 是 `tw.sonia.etftogo.uireview`；正式封存用 CI 變數 `ETF_BUNDLE_ID`（`com.sonia.etftogo`），App Store Connect App ID `6822974128`。

CI：

- `native-ui.yml`：PocketCore 的 Linux `swift test`、App 編譯、單元與 UI 測試、外觀主題截圖矩陣、App Store 原始截圖（artifact `ETFToGo-store-screens`）、Release 編譯。
- `testflight.yml`：簽署、上傳 TestFlight，並用 `Scripts/asc_app.py` 改 App 名稱、交給內部測試群組。
- 兩個都是手動觸發（`workflow_dispatch`），macOS 建置要花錢，跑之前先確認。

## 資料存在哪裡

- **手機上**：`Application Support/ETFToGo/portfolio.json`，原子寫入、iOS 檔案保護；可重新取得的走勢另存 `portfolio.json.histories`，不計入 5 MB 上限、不進備份。損壞的檔案會保留，不會被空資料蓋掉。匯入前的復原副本在同一個資料夾的 `Recovery`。
- **雲端備份**：登入後，紀錄、到價提醒、遊戲進度與可同步的設定存在 Supabase 專案 `bpovoxjdqdwhhlfwgpep` 的 `etftogo` schema（`Backend/supabase/20261204_etftogo_cloud_sync.sql`），只有本人讀得到。這個專案的登入服務跟同一位開發者的其他 App 共用。
- **對戰**：暱稱、出戰的 5 張卡與對戰紀錄存在同一個 schema（`20261207_etftogo_battles.sql`），只有對戰雙方看得到；挑戰碼和亂數種子由伺服器產生。
- **刪除帳號**：「設定 › 帳號與雲端備份 › 刪除帳號與雲端資料」刪掉這個 App 在伺服器上的所有資料（雲端備份、對戰、暱稱）；共用的登入紀錄（帳號 ID、電子郵件）會留著，隱私權政策有寫清楚。
- **金鑰**：富果行情金鑰、登入 session 都在 Keychain，不進備份。

## 行情與資料來源

上市櫃 ETF 名單、收盤價與配息公告來自證交所、櫃買中心的公開資料；成分股來自各投信公開頁面；年度費用來自投信投顧公會。使用者可以自備富果個人金鑰看盤中報價，沒有金鑰時每個功能都照常可用。`App` 沒有示範資料，新安裝是空的；`--ui-testing` 與 `--demo-store` 等參數只在測試時用。

## 網頁試用版（WebPreview/）

Mac 還沒能編譯時期用來在手機上試介面的單頁網頁（`WebPreview/index.html`，`python -I WebPreview/build_pages.py <輸出資料夾>` 產生發佈檔）。它停在舊的五分頁介面，沒有大廳、圖鑑、登入與對戰，已改用存股獸的名稱。是否繼續公開（`sonia6891/etftogo-web`）由使用者決定，見 `Backend/supabase/PRODUCTION_CHECKLIST.md` 最後一步。

## 文件

- 發佈與驗證：[RELEASE_STATUS.md](RELEASE_STATUS.md)、[TEST_GUIDE.md](TEST_GUIDE.md)（1.0 實機驗收）。
- 上線步驟（每一步都要使用者同意）：[Backend/supabase/PRODUCTION_CHECKLIST.md](Backend/supabase/PRODUCTION_CHECKLIST.md)。
- 0.3.0 時期的功能核對：[FEATURE_GAP_AUDIT.md](FEATURE_GAP_AUDIT.md)（已封存）。
