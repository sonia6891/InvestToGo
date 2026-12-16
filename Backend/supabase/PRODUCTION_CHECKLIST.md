# 存股獸 1.0 上線清單

每一步都會改到正式環境，**都要使用者同意後才做**，照順序來。做完一步就在 `RELEASE_STATUS.md` 的 1.0 一節記下日期與結果。

- Supabase 專案：`bpovoxjdqdwhhlfwgpep`（https://bpovoxjdqdwhhlfwgpep.supabase.co），**跟 Meowmoir、產品工作站共用**。這裡的 SQL 只動 `etftogo` schema 和 `public.etftogo_*` 函式，不碰別的 App 的資料表。
- 指令從 `D:\Projects\ETFToGo\Backend` 執行（`supabase/functions/…` 在它底下）。這個資料夾沒有 `config.toml`，所以每個指令都帶 `--project-ref bpovoxjdqdwhhlfwgpep`。
- 也可以請 Claude 用 Supabase MCP 做（`apply_migration`、`deploy_edge_function`、`get_advisors`）；同樣要你先同意。
- 公開的 anon key 在 `App/Telemetry/UsageStats.swift`（`UsageStats.anonKey`），下面寫成 `$ANON`。

## 0. 先看一眼（只讀）

在 Supabase Dashboard › SQL Editor 跑，或請 Claude 用 `execute_sql`（只讀）：

```sql
-- pgcrypto 要在 extensions schema（對戰 SQL 呼叫 extensions.gen_random_bytes）。預期：extensions
select extnamespace::regnamespace from pg_extension where extname = 'pgcrypto';
-- etftogo 還沒建立時是 null；已經有的話代表雲端同步 SQL 套用過了
select to_regclass('etftogo.user_data'), to_regclass('etftogo.battles');
```

pgcrypto 不在 `extensions` 的話先停下來，告訴 Claude（要改 SQL）。

## 1. 套用雲端同步 SQL

檔案：`Backend/supabase/20261204_etftogo_cloud_sync.sql`（建 `etftogo.user_data`、`etftogo_sync_get`／`etftogo_sync_put`／`etftogo_delete_account`）。可以重複套用。

擇一：

- Dashboard › SQL Editor：貼上整個檔案 › Run。
- psql（連線字串在 Dashboard › Connect › Session pooler，密碼是資料庫密碼）：
  ```powershell
  psql "$env:SUPABASE_DB_URL" -v ON_ERROR_STOP=1 -1 -f supabase/20261204_etftogo_cloud_sync.sql
  ```
- Claude：`apply_migration`，name `etftogo_cloud_sync`，內容是整個檔案。

確認：

```sql
select to_regclass('etftogo.user_data');                                     -- etftogo.user_data
select proname from pg_proc where proname like 'etftogo\_%' order by 1;       -- etftogo_delete_account, etftogo_sync_get, etftogo_sync_put
```

## 2. 套用對戰 SQL

檔案：`Backend/supabase/20261207_etftogo_battles.sql`（`players`、`battles`、`code_tries`、`nickname_words`，對戰 RPC，並改寫 `etftogo_delete_account` 讓刪帳號也刪對戰與暱稱）。一定在第 1 步之後；可以重複套用。

- Dashboard › SQL Editor 貼上 › Run；或
  ```powershell
  psql "$env:SUPABASE_DB_URL" -v ON_ERROR_STOP=1 -1 -f supabase/20261207_etftogo_battles.sql
  ```
- 或 Claude：`apply_migration`，name `etftogo_battles`。

確認：

```sql
select count(*) from etftogo.nickname_words;   -- 88（合約 §C.2 的 81 個 contains + 7 個 exact）
select p.proname,
       has_function_privilege('anon', p.oid, 'execute')          as anon,       -- 全部 false
       has_function_privilege('authenticated', p.oid, 'execute') as signed_in   -- 全部 true
from pg_proc p join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public' and p.proname like 'etftogo\_%' order by 1;
select has_table_privilege('authenticated', 'etftogo.battles', 'select');      -- false
```

然後跑 advisors（Dashboard › Advisors › Security 與 Performance，或 Claude 的 `get_advisors`，兩種都跑）。預期會看到、而且是刻意的：

- `etftogo.code_tries`、`etftogo.nickname_words`、`etftogo.user_data`「RLS enabled, no policy」：只有 security definer 函式碰得到它們。
- 對戰 RPC 是 security definer：每一支都檢查 `auth.uid()`，只回答本人的資料。

其他新出現的警告貼給 Claude 看。

**如果要撤回對戰**（還沒有人用之前；用了之後會刪掉所有對戰資料）：

```sql
drop function if exists public.etftogo_battle_nickname(text), public.etftogo_battle_issue(jsonb),
  public.etftogo_battle_peek(text), public.etftogo_battle_accept(text, jsonb), public.etftogo_battle_list(),
  public.etftogo_battle_get(uuid);
drop function if exists etftogo.code_miss(uuid, text), etftogo.recent_tries(uuid), etftogo.cleanup_battles(),
  etftogo.battle_json(etftogo.battles, uuid), etftogo.iso(timestamptz), etftogo.check_deck(uuid, jsonb),
  etftogo.deck_cost(integer), etftogo.nickname_problem(text), etftogo.nickname_key(text), etftogo.nickname_fold(text);
drop table if exists etftogo.code_tries, etftogo.battles, etftogo.players, etftogo.nickname_words;
```

之後再套一次第 1 步的檔案，`etftogo_delete_account` 就回到只刪雲端備份的版本（它會自己略過不存在的對戰資料表）。

清理：等待中的挑戰在每次發出挑戰、列表時順便清。想每天自動清，可以開 pg_cron 後跑 SQL 檔最後註解掉的那一行（使用者決定，不是必要）。

## 3. 部署兩支 Edge Functions

`verify_jwt` 要開著（預設就是開，**不要**加 `--no-verify-jwt`）。兩支都不用 service role。

```powershell
cd D:\Projects\ETFToGo\Backend
supabase login                      # 第一次才需要，會開瀏覽器
supabase functions deploy etftogo-delete-account --project-ref bpovoxjdqdwhhlfwgpep
supabase functions deploy etftogo-battle --project-ref bpovoxjdqdwhhlfwgpep
```

沒開 Docker 時加 `--use-api`（由 Supabase 伺服器打包）。或請 Claude 用 `deploy_edge_function`（`verify_jwt: true`，entrypoint `index.ts`）。

確認（不會寫入任何資料）：

```powershell
supabase functions list --project-ref bpovoxjdqdwhhlfwgpep          # 兩支都在，狀態 ACTIVE
$ANON = "<UsageStats.anonKey 的值>"
$u = "https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-battle"
curl.exe -s -o NUL -w "%{http_code}`n" -X GET  $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON"   # 405
curl.exe -s -o NUL -w "%{http_code}`n" -X POST $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON" -H "Content-Type: application/json" -d '{\"action\":\"list\"}'   # 401（anon 不是登入的帳號）
curl.exe -s -o NUL -w "%{http_code}`n" -X POST $u -H "apikey: $ANON"    # 401（閘道擋掉沒有 token 的請求）
```

Dashboard › Edge Functions › 各函式 › Details 的「Enforce JWT verification」要是開的。

## 4. 設定 Apple 的 secrets（刪除帳號撤銷 Apple 授權用）

先看這個共用專案有沒有別的 App 已經用了同樣的名字：

```powershell
supabase secrets list --project-ref bpovoxjdqdwhhlfwgpep
```

- 沒有 `APPLE_TEAM_ID` 等名字：用下面的名字。
- **已經有**（別的 App 的）：不要覆蓋，每個名字前面加 `ETFTOGO_`（`ETFTOGO_APPLE_TEAM_ID`…）。函式會先讀 `ETFTOGO_` 開頭的。

在版本庫**外面**建一個檔（例如 `%USERPROFILE%\etftogo-apple.env`），用完就刪：

```
APPLE_TEAM_ID=XXXXXXXXXX
APPLE_KEY_ID=XXXXXXXXXX
APPLE_CLIENT_ID=com.sonia.etftogo
APPLE_PRIVATE_KEY="-----BEGIN PRIVATE KEY-----\nMIGT...\n-----END PRIVATE KEY-----"
```

- Team ID：Apple Developer › Membership。
- Key：Certificates, Identifiers & Profiles › Keys › 新增一把勾「Sign in with Apple」（Configure 選 `com.sonia.etftogo`）的金鑰，下載 `.p8`，記下 Key ID。`.p8` 的每一行換行寫成 `\n`。
- Client ID：App 的 Bundle ID `com.sonia.etftogo`（原生 Apple 登入的 id token audience）。

```powershell
supabase secrets set --project-ref bpovoxjdqdwhhlfwgpep --env-file "$env:USERPROFILE\etftogo-apple.env"
Remove-Item "$env:USERPROFILE\etftogo-apple.env"
supabase secrets list --project-ref bpovoxjdqdwhhlfwgpep          # 只看得到名字和摘要
```

`etftogo-battle` 不需要任何 secrets。

## 5. Supabase 登入設定（Apple、Google、回呼網址）

這個專案的登入設定三個 App 共用：**只新增，不刪別人的設定**；改 Google 之前先確認 Meowmoir、工作站用的是不是同一組用戶端。

1. **Apple Developer** › Identifiers › `com.sonia.etftogo` › 勾 **Sign in with Apple**（Enable as a primary App ID）› Save。
2. **Supabase Dashboard** › Authentication › Sign In / Providers › **Apple**：Enable；**Client IDs** 加上 `com.sonia.etftogo`（逗號分隔，原有的保留）。原生登入不需要 Secret Key。
3. ✅ 2026-12-07 已完成 **Google Cloud 專案 `sonia-be15a`（SONIA）**：同意畫面 App 名稱「存股獸」、支援信箱、首頁與隱私權政策、授權網域 `pocketjoystudio.com`，發布狀態「實際運作中」（只用 `openid`、`email`、`profile`，不用審核）。iOS 用戶端「存股獸 iOS」：`531486708440-jahlorjnm6g2bjhtfd2d9adjnpsb9aua.apps.googleusercontent.com`，套件 `com.sonia.etftogo`，沒有密鑰。（原本借用 Meow Work 專案的網頁用戶端，Google 頁面會寫「喵的，又要上班了」，所以改掉。）
4. ✅ 2026-12-07 已完成 **Supabase** › Sign In / Providers › **Google** › Client IDs：在最後加上上面的 iOS 用戶端（前面三個是 Meowmoir 的，順序不動，第一個仍是網頁 OAuth 用的）。同日也替 Meowmoir 的網頁用戶端補上 Client Secret（結尾 97GJ），原本是空的。
5. ✅ 2026-12-07 已完成 **Supabase** › URL Configuration › **Redirect URLs**：加了 `etftogo://auth-callback`。新版 App 不再走這條路，但 TestFlight 3.x 舊版還用它，先留著。

App 端：Google 登入直接開 Google 自己的頁面（存股獸的 iOS 用戶端、PKCE、nonce），拿 id token 給 Supabase（`grant_type=id_token`），跟 Apple 一樣；帶 `prompt=select_account`（每次都讓人選帳號）。Apple 登入要求姓名與電子郵件，姓名只拿來當對戰暱稱的建議。

確認在第 8 步的實機驗收做（Apple、Google 各登入一次）。

## 6. App Store Connect

App ID `6822974128`，Bundle ID `com.sonia.etftogo`。

1. **名稱與副標題**。擇一：
   - 網頁：App 資訊 › 名稱「存股獸」、副標題「ETF 圖鑑卡牌」（`marketing/listing/subtitle.txt`）。
   - TestFlight workflow（`testflight.yml`，`app_name` 預設就是存股獸）會改名稱。
   - 本機（需要 App Store Connect API 金鑰，Admin 角色；`pip install cryptography`）：
     ```powershell
     $env:ASC_KEY_ID = "<key id>"; $env:ASC_ISSUER_ID = "<issuer id>"; $env:ETF_BUNDLE_ID = "com.sonia.etftogo"
     $env:RUNNER_TEMP = "$env:TEMP\asc"; New-Item -ItemType Directory -Force "$env:RUNNER_TEMP\etf-signing" | Out-Null
     Copy-Item "<path>\AuthKey_<key id>.p8" "$env:RUNNER_TEMP\etf-signing\AuthKey.p8"
     python Scripts/asc_app.py rename 存股獸
     python Scripts/asc_app.py subtitle "ETF 圖鑑卡牌"
     Remove-Item -Recurse -Force "$env:RUNNER_TEMP\etf-signing"
     ```
2. **商店文字**（版本頁，繁體中文）：
   - 描述：`marketing/listing/description.txt`
   - 關鍵字：`marketing/listing/keywords.txt`
   - 推廣文字：`marketing/listing/promo.txt`
   - 支援網址 `https://investtogo.pocketjoystudio.com/support/`、行銷網址 `https://investtogo.pocketjoystudio.com/`
   - App 資訊 › 隱私權政策網址 `https://investtogo.pocketjoystudio.com/privacy/`
3. **App 隱私**（App Store Connect › App 隱私；要跟 `App/PrivacyInfo.xcprivacy` 一致，`Tests/InfoPlistKeysTests.swift` 會檢查清單本身）。不追蹤。

   | 類別 › 資料類型 | 與使用者連結 | 用途 |
   |---|---|---|
   | 聯絡資訊 › 姓名 | 是 | App 功能 |
   | 聯絡資訊 › 電子郵件地址 | 是 | App 功能 |
   | 識別碼 › 使用者 ID（帳號、對戰暱稱） | 是 | App 功能 |
   | 財務資訊 › 其他財務資訊（持有、交易、配息紀錄） | 是 | App 功能 |
   | 使用者內容 › 遊戲內容（對戰牌組與紀錄） | 是 | App 功能 |
   | 診斷 › 當機資料 | 否 | App 功能 |
   | 診斷 › 其他診斷資料 | 否 | App 功能 |
   | 使用資料 › 產品互動（匿名每日開啟） | 否 | 分析 |
   | 購買項目 › 購買記錄（訂閱通知，匿名安裝碼） | 否 | 分析 |
   | 識別碼 › 裝置 ID（匿名安裝碼，不是廣告識別碼） | 否 | 分析 |
   | 使用者內容 › 其他使用者內容（會員＋AI：按送出才傳的提問與文字，不保存） | 否 | App 功能 |
   | 使用資料 › 產品互動（會員＋AI 每月各功能用了幾次） | 是 | App 功能 |
   | 購買項目 › 購買記錄（會員＋AI 訂閱的單向雜湊，限制一份訂閱最多 3 個帳號） | 是 | App 功能 |

   會員＋AI 送出的持股與金額屬於上面「其他財務資訊」那一列。這三列只有在 I 節（會員＋AI）上線時才填；AI 不上線就不填，並請 Claude 把 `App/PrivacyInfo.xcprivacy` 裡會員＋AI 的那一段（OtherUserContent）拿掉。後兩列（與使用者連結的產品互動、購買記錄）只寫在這張表：隱私清單每種資料類型只寫一筆，那兩種已經是上面「否／分析」的匿名統計（`Tests/UsageStatsTests.swift` 這樣檢查）。

4. **年齡分級**：重新填問卷。對戰會讓對手看到你取的暱稱（使用者產生的內容，有不雅字詞過濾，只有拿到挑戰碼的人看得到）。
5. **截圖**：
   1. 跑一次 `native-ui.yml`（macOS，要花錢），下載 artifact `ETFToGo-store-screens`，解壓到 `marketing/raw/`。
   2. `python -I marketing/make_screens.py`：輸出 6.9 吋（1320×2868）到 `marketing/appstore/`、6.3 吋（1206×2622）到 `marketing/appstore-6.3/`。先看 `marketing/appstore/_overview.png`。缺圖的那張會被略過並列出來。
   3. 上傳 `01-lobby` 到 `09-skins`（共 9 張）到 iPhone 6.9 吋（和 6.3 吋）。
   4. 訂閱審查截圖：`marketing/appstore/subscription-review-member.png`（從 CI 的 `review-member-pocket.png` 原樣複製：會員頁選在月繳、怪獸會員 NT$150／月）放在怪獸會員（月繳，`tw.sonia.etftogo.member.pocket.monthly`）訂閱項目的「審查資訊」。那裡原本是舊名稱「口袋會員」、NT$120 的截圖，審查截圖只能換、不能刪，所以送審前一定要換成這張。`store-member.png` 是年繳（NT$1,290／年），只給怪獸會員（年繳）用。
6. **審查備註**：`marketing/listing/review-notes.txt`。送審**當天**用自己的帳號在 TestFlight 版發一個挑戰，把 6 位數挑戰碼填進方括號那裡（7 天後失效；過期的話審查員也能自己發）。
   - 2026-12-17 起，描述（第 2 步）和審查備註寫的都是「前 7 天全開、之後沒訂閱就是付費牆」（2026-12-08 到 12-16 是 3 天）：沒有免費版，付費牆上的「帳號與資料 › 帳號」找得到刪除帳號。App 改好這個版本之前，不要用這兩份送審。
7. 送審前，第 7 步的官網一定要先上線（隱私權政策網址要是新版）。

## 7. 官網（investtogo-site）

本機 `D:\Projects\investtogo-site` 已改好、未提交：首頁、隱私權政策、支援頁改名存股獸；隱私權政策補上姓名、對戰與暱稱（§D.11 那段原文）、刪除帳號會刪什麼、共用的登入紀錄會留下。

```powershell
cd D:\Projects\investtogo-site
git diff                                     # 先看過
git add index.html privacy/index.html support/index.html
git commit -m "存股獸：改名；隱私權政策補上姓名、對戰與暱稱，寫清楚刪除帳號刪什麼、留什麼"
git push
```

確認 `https://investtogo.pocketjoystudio.com/privacy/` 標題是「存股獸 隱私權政策」、生效日期 2026 年 12 月 6 日。

還沒換的：`assets/shots/*.jpg`（舊的 7 張截圖，畫面上寫四套外觀主題）、`assets/img/og.jpg` 與圖示。第 6 步做好新截圖後，再把 `marketing/appstore/0*.png` 縮成 600×1304 的 JPG 換上，並更新首頁 `#screens` 的清單。

**網頁試用版**（`WebPreview/`，公開在 `sonia6891/etftogo-web`）：檔案已改名存股獸，但仍是舊的五分頁介面。使用者決定：

- 重新發佈：`python -I WebPreview/build_pages.py <輸出資料夾>`，把輸出推到 `sonia6891/etftogo-web` 的 main；或
- 下架：關掉該 repo 的 GitHub Pages（或封存 repo）。

## 8. 實機驗收與紀錄

1. `testflight.yml` 上傳這個分支（`upload` 勾起來；要花錢）。
2. 照 `TEST_GUIDE.md` 在 iPhone 上驗：Apple 與 Google 登入、第一次同步、換手機還原、刪除帳號、恢復購買、兩個帳號對戰、分享圖片存進照片。
3. 結果（日期、建置號、哪支手機、哪些通過）寫進 `RELEASE_STATUS.md` 的 1.0 一節，並把 `docs/superpowers/plans/2026-12-04-account-login-and-cloud-sync.md` 對應的項目打勾。

## 其他組的上線步驟（由各組補上）

- **H：App Store 訂閱通知（store-notifications）**：待 H 組補上部署指令與要設定的 Server Notification 網址。
- **I：會員＋AI（`etftogo-ai`）**：見下面的「I. 會員＋AI」。
- **新版本提醒（2026-12-16）**：在 SQL Editor 套用 `20261216_etftogo_app_version.sql`（只新增 `etftogo.app_versions` 表與 `public.etftogo_app_version(text)`，給 anon 執行；兩列預設都是 `'0'`，套用後什麼都不會跳）。驗證：`select public.etftogo_app_version('ios');` 回 `{"latest": "0", "minimum": "0", "note": null}`。新版在 App Store／Google Play **上架之後**才改 `latest`；`minimum` 只在舊版真的不能用時才調高（會整個擋住舊版），指令寫在 SQL 檔開頭。**使用者同意後才做。**
- **刪帳號連登入紀錄（2026-12-17，擁有者選「沒用其他 App 才刪」）**：**送審前**做完，因為審查備註已改成「刪帳號會刪登入紀錄」。
  1. 在 SQL Editor 套用 `20261217_etftogo_delete_login.sql`（只新增 `public.etftogo_delete_login()`，給 authenticated 執行）。
  2. 重新部署 `etftogo-delete-account`（`supabase functions deploy etftogo-delete-account`，verify_jwt 照舊開著）。
  3. 驗證：用一個只登入過存股獸的測試帳號刪除帳號，Authentication › Users 裡那個帳號要消失；用一個也用過 Meowmoir 的帳號刪除，存股獸的資料要清空，但登入紀錄要留著，Meowmoir 照常能用。
  4. 隱私權政策「共用的登入紀錄會留下」那句，要改成「沒有在其他 App 使用時，登入紀錄也會刪除」。
  **使用者同意後才做。**

## I. 會員＋AI（問怪獸、組合體檢、配息白話解讀、怪獸戰報、說明書重點、集保／截圖匯入、語音記帳）

App 端在 `App/AI/`；伺服器是 `Backend/supabase/functions/etftogo-ai/`（`index.ts` + `entitlement.ts` + `plans.ts`）與 `Backend/supabase/20261210_etftogo_ai_usage.sql`。**每一步都要使用者同意後才做。** App 只在 App Store 回傳 `tw.sonia.etftogo.member.ai.monthly` 這個商品時才顯示會員＋AI 方案與各個入口，所以這一節沒做完之前送審，畫面上不會出現 AI。

1. **SQL**（第 1、2 步之後；可以重複套用）：`Backend/supabase/20261210_etftogo_ai_usage.sql`（`etftogo.ai_key`、`ai_usage`、`ai_tickets`、`ai_subscribers`、`ai_subscription_usage`，`etftogo_ai_take`／`etftogo_ai_give_back`／`etftogo_ai_usage`，並改寫 `etftogo_delete_account` 讓刪帳號也刪 AI 用量）。
   - Dashboard › SQL Editor 貼上 › Run；或 `psql "$env:SUPABASE_DB_URL" -v ON_ERROR_STOP=1 -1 -f supabase/20261210_etftogo_ai_usage.sql`；或 Claude 的 `apply_migration`，name `etftogo_ai_usage`。
   - 第一次套用時會在 `etftogo.ai_key` 產生一把隨機金鑰（256 位元），之後再套用不會換。下一步（I-2）要把它設成 Edge Function 的 secret `ETFTOGO_AI_KEY`。伺服器用這把金鑰做兩件事：
     - 把訂閱記成「金鑰＋App Store 交易編號」的 HMAC，沒有金鑰就算不出來。
     - 每次扣次數都附上簽名，SQL 驗過才扣。所以沒有人能繞過 Edge Function 直接呼叫 `etftogo_ai_take`，去用掉或卡住別人的訂閱，或塞進假的訂閱。
   - **不要中途換金鑰**：換了等於每份訂閱都換了名字，當月次數和 3 個帳號的名額都會重算。只有外洩時才換，而且 `etftogo.ai_key` 和 secret 要一起換。
   - 三個 SQL 檔裡的 `etftogo_delete_account` 都會刪這個帳號的 AI 用量（`ai_usage`、`ai_tickets`、`ai_subscribers`；第 1、2 步的版本在 AI 資料表存在時才刪），所以之後再套一次第 1 或第 2 步的檔案也沒關係。
   - 三個版本都**刻意不刪** `etftogo.ai_subscription_usage`。它只記每份訂閱每月每類用了幾次，用的是上面金鑰算出的雜湊：不存原始編號、沒有帳號 id、不連到 `auth.users`。留著它，刪帳號再重新登入也拿不回這個月已經用掉的次數。
   - 確認：
     ```sql
     select to_regclass('etftogo.ai_key'), to_regclass('etftogo.ai_usage'), to_regclass('etftogo.ai_tickets'),
            to_regclass('etftogo.ai_subscribers'), to_regclass('etftogo.ai_subscription_usage');   -- 五個都不是 null
     select count(*) = 1 and bool_and(length(key) = 64) from etftogo.ai_key;   -- true（只看這個，不要把 key 印出來）
     select p.oid::regprocedure,
            has_function_privilege('anon', p.oid, 'execute')          as anon,       -- 全部 false
            has_function_privilege('authenticated', p.oid, 'execute') as signed_in   -- 全部 true
     from pg_proc p join pg_namespace n on n.oid = p.pronamespace
     where n.nspname = 'public' and p.proname like 'etftogo\_ai\_%' order by 1;
       -- 只有 etftogo_ai_give_back(uuid,boolean)、etftogo_ai_take(text,text,text)、etftogo_ai_usage() 三列
     select has_function_privilege('authenticated', 'etftogo.ai_cap(text)', 'execute'),
            has_function_privilege('authenticated', 'etftogo.ai_proof(uuid,text)', 'execute');   -- false, false
     select pg_get_functiondef('public.etftogo_delete_account()'::regprocedure) like '%ai_usage%';                     -- true
     select pg_get_functiondef('public.etftogo_delete_account()'::regprocedure) not like '%ai_subscription_usage%';   -- true（刻意不刪）
     select c.relname,
            c.relrowsecurity                                       as rls,        -- 兩列都 true
            has_table_privilege('anon', c.oid, 'select')          as anon,       -- false
            has_table_privilege('authenticated', c.oid, 'select') as signed_in,  -- false
            (select count(*) from pg_policies p
             where p.schemaname = 'etftogo' and p.tablename = c.relname) as policies   -- 0
     from pg_class c where c.oid in ('etftogo.ai_key'::regclass, 'etftogo.ai_subscription_usage'::regclass);
     ```
   - 每月上限（`etftogo.ai_cap`）：問怪獸 200、組合體檢 20、配息白話解讀 60、怪獸戰報 20、公開說明書 30、對帳單／截圖匯入 20、語音記帳 150。
     - **每個帳號和每份訂閱都是這個數字**。同一份訂閱的帳號（最多 3 個）共用這一份次數；帳號和訂閱兩邊都還有次數，這次才算得下去。
     - 刪帳號再重新登入：帳號自己的次數從 0 算，但訂閱的次數不會，所以拿不到更多。
     - 訂閱先用完時，App 顯示「這個月的次數用完了（每月 N 次），下個月 1 號會重新計算。」
     - 「本月已用 X／N 次」顯示帳號和它這個月用過的訂閱兩者中較多的那個。唯一例外：剛刪帳號重新登入、還沒用過任何一次時，會先顯示帳號自己的 0，用過（或被擋）一次後就正確。
     - 要改上限，就改 SQL 檔裡 `etftogo.ai_cap` 的數字再套一次。
   - 失敗退回：
     - Anthropic 直接回錯誤（過載 529、限流 429、伺服器錯誤 5xx、我們的金鑰或額度問題等），這種請求不收費：一律退回，不算進下面的 5 次。
     - 模型有回答、照收費，但答案不能用（被截斷讀不出來、格式不對、模型不回答、空白），或連線中斷／逾時（可能已經收費）：每類每月最多退 5 次。帳號算一份，訂閱算一份，同一份訂閱的帳號共用訂閱那 5 次。之後再失敗就照算。
     - 兩種情況 App 都只顯示「AI 暫時沒有回應，請稍後再試。」，不說有沒有扣次數。
   - 成本上限：假設每次都送到各類最大、回覆用滿 max_tokens、一個中文字算 3 個 token，一份訂閱一個月最多約 US$2.4（上限次數再加 5 次收費的失敗）：
     - 問怪獸約 US$0.99、語音記帳 0.49、說明書重點 0.41、對帳單 0.18、配息解讀 0.13、體檢 0.12、戰報 0.07。
     - 每一次請求都在 10 萬 token 以下，不會整筆被收 5 倍。
     - 方案收入約 US$8–10（NT$390 扣稅與 Apple 抽成後）。
   - 已知限制（還沒處理）：
     - Apple 退款後，如果有人事先存下退款前的訂閱交易資料（JWS）、自己呼叫函式，在原本的到期日前仍能使用，最多一個月的上限。要堵住，得把 App Store 訂閱通知（H 組的 store-notifications）裡的退款／撤銷記下來，讓 `etftogo_ai_take` 拒絕。
     - 正式上線後要設 `ETFTOGO_AI_SANDBOX=off`（第 2 步），否則 TestFlight 的免費沙盒訂閱也能用 AI。
   - 只留這個月和上個月：`ai_usage`、`ai_subscribers`、`ai_subscription_usage` 更早的列，在下一次有人使用時刪掉；`ai_tickets` 一天後刪。
2. **金鑰**（secret）：
   ```powershell
   supabase secrets list --project-ref bpovoxjdqdwhhlfwgpep
   ```
   - **`ETFTOGO_AI_KEY`（必要）**：第 1 步之後，把 `etftogo.ai_key` 裡的金鑰設成這個 secret。由使用者自己做，不要把金鑰貼進對話給 Claude：
     ```powershell
     $k = (psql "$env:SUPABASE_DB_URL" -tA -c "select key from etftogo.ai_key").Trim()
     $f = Join-Path $env:TEMP "etftogo-ai-key.env"
     Set-Content -Encoding ascii -Path $f -Value "ETFTOGO_AI_KEY=$k"
     supabase secrets set --project-ref bpovoxjdqdwhhlfwgpep --env-file $f
     Remove-Item $f; Remove-Variable k
     ```
     - 也可以用 Dashboard：SQL Editor 執行 `select key from etftogo.ai_key;`，複製那 64 個字，貼到 Edge Functions › Secrets 新增 `ETFTOGO_AI_KEY`。
     - 沒設，或格式不對（不是 64 個小寫十六進位字）：每個請求都回「AI 服務還沒開放」，不扣任何次數。
     - 設了但跟資料庫裡的不同：扣次數那一步會被拒絕，一樣回「AI 服務還沒開放」、不扣次數。重新複製一次就好。
   - **`ETFTOGO_ANTHROPIC_API_KEY`（必要）**：存股獸自己的 Anthropic 金鑰。使用者 2026-12-07 決定另外開一把、不跟其他 App（包括喵的又上班）共用。函式**只讀這個名字**：專案裡共用的 `ANTHROPIC_API_KEY` 刻意不用，沒設這個就是「AI 服務還沒開放」，不扣次數、不花錢（`index_test.ts` 檢查這件事）。
     - 由使用者自己在 Claude 開發者平台（platform.claude.com，要組織管理員）做：
       1. Settings › Workspaces › Create workspace，名稱「存股獸」。
       2. 這個工作區的 Spend limits › Monthly limit › Change limit：測試期 US$10，上線後 US$50。花費上限是設在工作區上，不是單一把金鑰；只能比組織上限低；預設工作區不能設，所以一定要新開工作區。
       3. Settings › API keys，Workspace 選「存股獸」› Create key，取名 `etftogo-supabase`。金鑰只完整顯示一次，先複製。
       4. 馬上貼到 Supabase Dashboard › 專案 product-workstation › Edge Functions › Secrets，新增 `ETFTOGO_ANTHROPIC_API_KEY`。不要貼進對話給 Claude，也不要存進版本庫。函式還沒部署前先設也沒關係。
     - 用量和花費：platform.claude.com 的 Usage、Cost 頁，選「存股獸」工作區。上限一到，Anthropic 回錯誤、那次不收錢；App 顯示「AI 暫時沒有回應，請稍後再試。」，次數退回（不算進每類 5 次）。
   - 設定方式同第 4 步：寫進版本庫外面的 env 檔，`supabase secrets set --project-ref bpovoxjdqdwhhlfwgpep --env-file <檔案>`，用完刪掉。
   - 選用：
     - `ETFTOGO_AI_SANDBOX=off`：正式上線後**要設**，不再接受沙盒／TestFlight 的訂閱。預設接受，方便 TestFlight 驗收。
     - `ETFTOGO_AI_MODEL`：換模型用，預設 `claude-haiku-5-5`。
     - `ETFTOGO_AI_BUNDLE_ID`：預設 `com.sonia.etftogo`。
3. **部署**（`verify_jwt` 開著，不用 service role；整個資料夾一起上傳，`index.ts` 會 import `entitlement.ts` 和 `plans.ts`）：
   ```powershell
   cd D:\Projects\ETFToGo\Backend
   supabase functions deploy etftogo-ai --project-ref bpovoxjdqdwhhlfwgpep
   ```
   或 Claude 的 `deploy_edge_function`：`verify_jwt: true`，entrypoint `index.ts`，files 要有 `index.ts`、`entitlement.ts`、`plans.ts`；`entitlement_test.ts`、`plans_test.ts`、`index_test.ts` 不用上傳。
   - 本機先驗（不會連線，不會花錢）：在 `functions/etftogo-ai` 裡跑 `deno check index.ts` 和 `deno test --allow-env entitlement_test.ts plans_test.ts index_test.ts`。
     - `plans_test.ts` 會把每一類請求都做到最大，確認送給模型的全部文字（系統提示、資料、對話、回答格式）：說明書重點不超過 28,000 字，其他每類不超過 12,000 字。以一個字最多約 3 個 token 算，都在 10 萬 token 以下。
     - `index_test.ts` 確認哪些失敗算「沒收費」（Anthropic 回了錯誤狀態碼的才算）。
     - `entitlement_test.ts` 確認訂閱名稱是用金鑰算的 HMAC。
   - 每類送出的上限在 `plans.ts` 的 `LIMITS`（字數照 JavaScript 的字串長度算：中文一字算 1，emoji 算 2）：
     - 問怪獸：怪獸摘要 5,000 字；最近 11 則對話，每個問題 500 字、每則回答 1,200 字、合計 6,000 字，超過先丟最舊的。
     - 組合體檢 8,000 字；怪獸戰報 4,000 字；說明書重點 24,000 字；對帳單／截圖 10,000 字。
     - 語音記帳：一句 300 字，最多 50 檔。
     - 長文字超過就截斷。怪獸摘要、體檢資料、戰報這類 JSON 超過就拒絕；App 送之前會先拿掉占比最小的持股，並在「會送出的資料」寫出拿掉幾檔。
     - App 端用一樣的數字（`AskPocket`、`AIPocketContext.sendLimit`、`AICheckupFacts.sendLimit`、`ProspectusInput.textLimit`、`PDFHoldings.textLimit`、`VoiceEntry.transcriptLimit`），要改就兩邊一起改。
   - 確認（不會寫入、不會呼叫模型）：
     ```powershell
     $u = "https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-ai"
     curl.exe -s -o NUL -w "%{http_code}`n" -X GET  $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON"   # 405
     curl.exe -s -w "`n%{http_code}`n" -X POST $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON" -H "Content-Type: application/json" -d '{\"kind\":\"usage\"}'   # 401 not_signed_in（兩個 secret 都設好時；少一個會是 503 ai_not_configured）
     curl.exe -s -o NUL -w "%{http_code}`n" -X POST $u -H "apikey: $ANON"    # 401（閘道擋掉）
     ```
   - Dashboard › Edge Functions › etftogo-ai › Details 的「Enforce JWT verification」要是開的。
4. **Advisors**（Security 與 Performance 都跑）。預期、刻意的：`etftogo.ai_key`、`etftogo.ai_tickets`、`etftogo.ai_subscribers`、`etftogo.ai_subscription_usage` 顯示「RLS enabled, no policy」（只有 security definer 函式碰得到）。其他新警告貼給 Claude。
5. **App Store Connect › 訂閱**：在怪獸會員的同一個訂閱群組裡新增自動續訂訂閱
   - 產品 ID `tw.sonia.etftogo.member.ai.monthly`，參考名稱「會員＋AI 月費」，期間 1 個月，價格 NT$390／月（設計文件 2026-11-11 決議 18）。年繳見下面 5a。
   - 群組裡的等級排在怪獸會員**之上**（升級立即生效、降級在下一期）。
   - 本地化（繁體中文）：顯示名稱「會員＋AI」，描述「怪獸會員全部＋AI：問怪獸、組合體檢、配息解讀、怪獸戰報、說明書重點、集保匯入、語音記帳」（Apple 上限 45 字；跟 `Scripts/asc_app.py` 的 `AI_TEXTS` 一致）
   - 審查資訊：截圖要拍會員頁上的**會員＋AI 方案卡**（App Store Connect 說截圖要清楚顯示賣的項目，上傳後只能換、不能刪）。CI 的 App Store 截圖步驟會另外拍一張 `build/store/review-member-ai.png`（`--demo-store --demo-ai-plan --demo-monthly --open memberAI`：會員頁選好會員＋AI、月繳 NT$390／月），放在 `ETFToGo-store-screens` 裡；`store-member.png` 是怪獸會員年繳，不能拿來用。審查備註補一句「AI 回覆由 Anthropic 的模型產生，只在使用者按送出時傳送畫面上列出的資料，內容僅供參考，不構成投資建議」。
   - 送審時跟 App 版本一起送（第一個訂閱項目要隨版本審核）。
   - **也可以讓 CI 建**：手動執行 GitHub Actions 的「Build and inspect native ETF UI」（native-ui）時勾選 `asc_subscription`（同時在蘋果後台建立會員人工智慧訂閱方案），工作 `asc-subscription`（`core` 的測試通過後、等模擬器那個工作拍完截圖才跑）會跑 `Scripts/asc_app.py subscription`，照上面建好會員＋AI：產品、等級、上架地區、價格、各語言的本地化（描述用 Apple 上限 45 字內、列出七項 AI 工具的版本）和審查備註。它不刪任何東西、**不會送審**（送審仍跟 App 版本一起）；已經有的訂閱只改群組等級（把會員＋AI 排到怪獸會員上面），會員＋AI 已有的上架地區只會補、不會少。審查截圖用上一點的 `review-member-ai.png`，只有檔案在、不是空白畫面、尺寸是 App Store 收的 iPhone 尺寸時才上傳（上傳後只能在 App Store Connect 換）；拍不到時其他照建，截圖改成自己在 App Store Connect › 會員＋AI › 審查資訊上傳。還有沒做完的事，這個工作就會是紅的，並在警告裡一項一項列出來。
5a. **年繳**（使用者 2026-12-07，`docs/2026-12-07-membership-pricing.md`）：同一個群組再加兩個一年期的自動續訂訂閱。App 已經會賣（`MembershipProducts.pocketYearly`／`aiYearly`；App Store 有年繳價格時會員頁才出現月繳／年繳切換），AI 伺服器（`Backend/supabase/functions/etftogo-ai/index.ts`）兩個會員＋AI 產品都收，要**重新部署 etftogo-ai** 才生效。
   - **怪獸會員改名、改價、換審查截圖，CI 會做**（2026-12-08 起）：勾 `asc_subscription` 跑 native-ui 時，`Scripts/asc_app.py pocket` 排在最前面，把怪獸會員（月繳）和訂閱群組的繁體中文名稱從「口袋會員」改成「怪獸會員」、台灣價格改成 NT$150（其他地區用等值價，App Store Connect 要日期在後的話就明天生效）、舊的審查截圖換成 `review-member-pocket.png`。改不了的會列在警告裡，再照下面兩點自己改。
   - **怪獸會員改名**（2026-12-07 起 App 裡叫怪獸會員，App Store Connect 裡還是舊的「口袋會員」，`subscription`／`yearly` 不會改已經有的本地化）：App Store Connect › 訂閱 › 訂閱群組的本地化（群組顯示名稱）和 `tw.sonia.etftogo.member.pocket.monthly` 的每個語言本地化，顯示名稱都改成新名字：繁體中文「怪獸會員」。App 只有繁體中文，做的是台灣的 ETF（2026-12-08）：腳本只寫繁體中文，App Store Connect 裡如果有簡體中文、英文或其他語言的本地化，它不加、不改也不刪；不要的話自己在 App Store Connect 刪掉。購買時 App Store 跳出的確認畫面顯示的是這個名稱；`asc_app.py yearly` 也是拿它加「（年繳）」當怪獸會員（年繳）的名稱，中文名稱還是口袋會員時，那個語言它不會建，會列在還沒完成裡。要在跑 `yearly` 之前改好。
   - **怪獸會員（月繳）改價**（使用者 2026-12-07：NT$120 → NT$150／月，年繳一起定成 NT$1,290）：`tw.sonia.etftogo.member.pocket.monthly` 已經在 App Store Connect，腳本不會改已經有的價格，要自己改：App Store Connect › 訂閱 › 怪獸會員 › 訂閱價格 › 調整價格，台灣選 NT$150，其他地區用 Apple 依台灣算的等值價，生效日選最近的一天。還沒上架、沒有真的訂閱者，所以「保留現有訂閱者的價格」選哪個都一樣（沙盒／TestFlight 的訂閱不算）。上架後再漲價就要通知訂閱者，所以送審前改好。
   - `tw.sonia.etftogo.member.pocket.yearly`，參考名稱「怪獸會員（年繳）」，NT$1,290／年，等級和怪獸會員（月繳）同一級。
   - `tw.sonia.etftogo.member.ai.yearly`，參考名稱「會員＋AI（年繳）」，NT$2,990／年，等級和會員＋AI（月繳）同一級。
   - 同一級：月繳、年繳互換是跨級（下一期生效），不算升級或降級；會員＋AI 的兩個都要在怪獸會員的兩個之上。
   - `Scripts/asc_app.py yearly [ai-yearly.png|-] [pocket-yearly.png|-]`（要先跑過 `subscription`）照上面建：產品、等級、上架地區（照怪獸會員）、台灣價格和 Apple 的等值價、每個語言的本地化（名稱加「（年繳）」）、審查備註，給了截圖就上傳。CI 會拍 `review-member-ai-yearly.png`（會員＋AI 選在年繳）；怪獸會員年繳可以用 `store-member.png`（會員頁預設就是怪獸會員・年繳 NT$1,290）。和 `subscription` 一樣：不刪、不送審，還有沒做完的就以 exit 1 列出來。
6. **官網隱私權政策**：`D:\Projects\investtogo-site\privacy\index.html` 已加上「九、AI 助手（會員＋AI）」（後面各節順延到十三），並已在本機改成這一版的做法（還沒提交）：
   - 「四、登出與刪除帳號」：刪除的是這個帳號的 AI 使用次數，以及訂閱驗證時記下的這個帳號；訂閱本身的每月使用次數不含帳號識別碼，照第九節保留到期滿。
   - 「九、AI 助手」：
     - 問怪獸最多最近 11 則、說明書約 2 萬 4 千字、對帳單 1 萬字、語音 300 字。
     - 訂閱的雜湊用只有伺服器知道的金鑰算。
     - 同一份訂閱的帳號共用每月次數；訂閱的次數刪帳號時不刪；只保留當月與上個月。
   - 跟第 7 步一起提交推上去，推之前把頁首「生效日期」改成上線那天。會員＋AI 開賣前，官網上必須已經是這一版：舊版寫「刪帳號會刪 AI 使用次數」，跟保留訂閱次數的做法不符。
7. **實機驗收**（TestFlight 沙盒帳號訂閱會員＋AI）：
   - 問怪獸問一題、組合體檢一次（成就「體檢完成」解鎖）、配息頁的「白話解讀」、怪獸月報的「怪獸戰報」。
   - 每個畫面底下都有「內容僅供參考，不構成投資建議」；畫面上的「本月已用 X／N 次」有跟著加。
   - 沒訂閱的帳號看到鎖住的卡片；登出時看到「請先登入」。
   - 每個 AI 請求都回「AI 服務還沒開放」時，先查第 2 步的 `ETFTOGO_AI_KEY` 是否跟 `etftogo.ai_key` 相同。
   - 確認次數有記：
   ```sql
   select kind, used, returned from etftogo.ai_usage
   where user_id = '<測試帳號 id>' and month = etftogo.ai_month(0);
   select s.kind, s.used, s.returned
   from etftogo.ai_subscription_usage s
   join etftogo.ai_subscribers m on m.subscription = s.subscription and m.month = s.month
   where m.user_id = '<測試帳號 id>' and s.month = etftogo.ai_month(0);   -- 這個帳號用的訂閱，數字跟著記
   ```
   - 遇到失敗時：Anthropic 回錯誤的那次，`used` 減 1、`returned` 不變；模型有回答但不能用的那次，`used` 減 1、`returned` 加 1。
8. **撤回**（還沒有人用之前）：先再套一次第 2 步的檔案（這個檔的 `etftogo_delete_account` 直接刪 AI 資料表，表一拿掉刪帳號就會出錯；第 2 步的版本會跳過不存在的表），再執行：
   ```sql
   drop function if exists public.etftogo_ai_take(text, text, text), public.etftogo_ai_give_back(uuid, boolean), public.etftogo_ai_usage();
   drop function if exists etftogo.ai_proof(uuid, text), etftogo.ai_cap(text), etftogo.ai_month(integer);
   drop table if exists etftogo.ai_tickets, etftogo.ai_subscribers, etftogo.ai_subscription_usage, etftogo.ai_usage, etftogo.ai_key;
   ```
   然後 `supabase secrets unset ETFTOGO_AI_KEY --project-ref bpovoxjdqdwhhlfwgpep`、`supabase functions delete etftogo-ai --project-ref bpovoxjdqdwhhlfwgpep`；ASC 把該訂閱項目下架。
