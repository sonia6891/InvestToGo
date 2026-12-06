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
3. **Google Cloud Console**（OAuth 用戶端所在的專案）：
   - OAuth 同意畫面：App 名稱「存股獸」、支援信箱、隱私權政策 `https://investtogo.pocketjoystudio.com/privacy/`；範圍只要 `openid`、`email`、`profile`。如果這組用戶端跟別的 App 共用，同意畫面只能有一個名字，由使用者決定。
   - 憑證 › OAuth 用戶端 ID（類型「網頁應用程式」）› 已授權的重新導向 URI：`https://bpovoxjdqdwhhlfwgpep.supabase.co/auth/v1/callback`。
4. **Supabase** › Sign In / Providers › **Google**：Enable，填上一步的用戶端 ID 與密鑰（已經有別的 App 的設定就沿用，不要換掉）。
5. **Supabase** › Authentication › URL Configuration › **Redirect URLs**：加 `etftogo://auth-callback`（原有的保留，Site URL 不改）。

App 端：Google 登入帶 `prompt=select_account`（每次都讓人選帳號）；Apple 登入要求姓名與電子郵件，姓名只拿來當對戰暱稱的建議。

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
   4. 訂閱審查截圖：`marketing/appstore/subscription-review-member.png` 放在口袋會員訂閱項目的「審查資訊」。
6. **審查備註**：`marketing/listing/review-notes.txt`。送審**當天**用自己的帳號在 TestFlight 版發一個挑戰，把 6 位數挑戰碼填進方括號那裡（7 天後失效；過期的話審查員也能自己發）。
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

## I. 會員＋AI（問口袋、組合體檢、配息白話解讀、口袋戰報）

App 端在 `App/AI/`；伺服器是 `Backend/supabase/functions/etftogo-ai/`（`index.ts` + `entitlement.ts`）與 `Backend/supabase/20261210_etftogo_ai_usage.sql`。**每一步都要使用者同意後才做。** App 只在 App Store 回傳 `tw.sonia.etftogo.member.ai.monthly` 這個商品時才顯示會員＋AI 方案與各個入口，所以這一節沒做完之前送審，畫面上不會出現 AI。

1. **SQL**（第 1、2 步之後；可以重複套用）：`Backend/supabase/20261210_etftogo_ai_usage.sql`（`etftogo.ai_usage`、`ai_tickets`、`ai_subscribers`，`etftogo_ai_take`／`etftogo_ai_give_back`／`etftogo_ai_usage`，並改寫 `etftogo_delete_account` 讓刪帳號也刪 AI 用量）。
   - Dashboard › SQL Editor 貼上 › Run；或 `psql "$env:SUPABASE_DB_URL" -v ON_ERROR_STOP=1 -1 -f supabase/20261210_etftogo_ai_usage.sql`；或 Claude 的 `apply_migration`，name `etftogo_ai_usage`。
   - 三個 SQL 檔裡的 `etftogo_delete_account` 都會刪 AI 用量（第 1、2 步的版本在 AI 資料表存在時才刪），所以之後再套一次第 1 或第 2 步的檔案也沒關係。
   - 確認：
     ```sql
     select to_regclass('etftogo.ai_usage'), to_regclass('etftogo.ai_tickets'), to_regclass('etftogo.ai_subscribers');
     select p.proname,
            has_function_privilege('anon', p.oid, 'execute')          as anon,       -- 全部 false
            has_function_privilege('authenticated', p.oid, 'execute') as signed_in   -- 全部 true
     from pg_proc p join pg_namespace n on n.oid = p.pronamespace
     where n.nspname = 'public' and p.proname like 'etftogo\_ai\_%' order by 1;  -- etftogo_ai_give_back, etftogo_ai_take, etftogo_ai_usage
     select has_function_privilege('authenticated', 'etftogo.ai_cap(text)', 'execute');   -- false
     select pg_get_functiondef('public.etftogo_delete_account()'::regprocedure) like '%ai_usage%';   -- true
     ```
   - 每月上限（`etftogo.ai_cap`）：問口袋 200、組合體檢 20、配息白話解讀 60、口袋戰報 20、公開說明書 30、對帳單／截圖匯入 20、語音記帳 150。要改就改 SQL 檔裡的數字再套一次。
2. **Anthropic 金鑰**（secret）：
   ```powershell
   supabase secrets list --project-ref bpovoxjdqdwhhlfwgpep
   ```
   - 想讓存股獸的 AI 費用跟別的 App 分開：在 console.anthropic.com 建一把新金鑰，設成 `ETFTOGO_ANTHROPIC_API_KEY`（函式先讀它，沒有才讀共用的 `ANTHROPIC_API_KEY`）。建議在 Anthropic Console 幫這把金鑰設每月花費上限。
   - 設定方式同第 4 步：寫進版本庫外面的 env 檔，`supabase secrets set --project-ref bpovoxjdqdwhhlfwgpep --env-file <檔案>`，用完刪掉。
   - 選用：`ETFTOGO_AI_SANDBOX=off`（正式上線後不再接受沙盒／TestFlight 的訂閱；預設接受，方便 TestFlight 驗收）、`ETFTOGO_AI_MODEL`（換模型用，預設 `claude-haiku-5-5`）、`ETFTOGO_AI_BUNDLE_ID`（預設 `com.sonia.etftogo`）。
3. **部署**（`verify_jwt` 開著，不用 service role；整個資料夾一起上傳，`index.ts` 會 import `entitlement.ts`）：
   ```powershell
   cd D:\Projects\ETFToGo\Backend
   supabase functions deploy etftogo-ai --project-ref bpovoxjdqdwhhlfwgpep
   ```
   或 Claude 的 `deploy_edge_function`（`verify_jwt: true`，entrypoint `index.ts`，files 要有 `index.ts` 和 `entitlement.ts`；`entitlement_test.ts` 不用上傳）。
   - 本機先驗（不會連線，不會花錢）：`deno check index.ts`、`deno test entitlement_test.ts`（在 `functions/etftogo-ai` 裡）。
   - 確認（不會寫入、不會呼叫模型）：
     ```powershell
     $u = "https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-ai"
     curl.exe -s -o NUL -w "%{http_code}`n" -X GET  $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON"   # 405
     curl.exe -s -w "`n%{http_code}`n" -X POST $u -H "apikey: $ANON" -H "Authorization: Bearer $ANON" -H "Content-Type: application/json" -d '{\"kind\":\"usage\"}'   # 401 not_signed_in
     curl.exe -s -o NUL -w "%{http_code}`n" -X POST $u -H "apikey: $ANON"    # 401（閘道擋掉）
     ```
   - Dashboard › Edge Functions › etftogo-ai › Details 的「Enforce JWT verification」要是開的。
4. **Advisors**（Security 與 Performance 都跑）。預期、刻意的：`etftogo.ai_tickets`、`etftogo.ai_subscribers`「RLS enabled, no policy」（只有 security definer 函式碰得到）。其他新警告貼給 Claude。
5. **App Store Connect › 訂閱**：在口袋會員的同一個訂閱群組裡新增自動續訂訂閱
   - 產品 ID `tw.sonia.etftogo.member.ai.monthly`，參考名稱「會員＋AI 月費」，期間 1 個月，價格 NT$390／月（設計文件 2026-11-11 決議 18；年費 NT$2,990 這版還沒做）。
   - 群組裡的等級排在口袋會員**之上**（升級立即生效、降級在下一期）。
   - 本地化（繁體中文）：顯示名稱「會員＋AI」，描述「口袋會員全部，再加上 AI 助手：問口袋、組合體檢、配息白話解讀、口袋戰報。」
   - 審查資訊：截圖用 `--ui-testing --demo-ai --open member` 拍會員頁（會員＋AI 方案卡）；審查備註補一句「AI 回覆由 Anthropic 的模型產生，只在使用者按送出時傳送畫面上列出的資料，內容僅供參考，不構成投資建議」。
   - 送審時跟 App 版本一起送（第一個訂閱項目要隨版本審核）。
6. **官網隱私權政策**：`D:\Projects\investtogo-site\privacy\index.html` 已加上「九、AI 助手（會員＋AI）」（後面各節順延到十三）。跟第 7 步一起提交推上去。
7. **實機驗收**（TestFlight 沙盒帳號訂閱會員＋AI）：問口袋問一題、組合體檢一次（成就「體檢完成」解鎖）、配息頁的「白話解讀」、口袋月報的「口袋戰報」；每個畫面底下都有「內容僅供參考，不構成投資建議」；沒訂閱的帳號看到鎖住的卡片；登出時看到「請先登入」。用 `select kind, used from etftogo.ai_usage where user_id = '<測試帳號 id>'` 確認次數有記、失敗的那次有退回。
8. **撤回**（還沒有人用之前）：先再套一次第 2 步的檔案（這個檔的 `etftogo_delete_account` 直接刪 AI 資料表，表一拿掉刪帳號就會出錯；第 2 步的版本會跳過不存在的表），再執行：
   ```sql
   drop function if exists public.etftogo_ai_take(text, text), public.etftogo_ai_give_back(uuid), public.etftogo_ai_usage();
   drop function if exists etftogo.ai_cap(text), etftogo.ai_month(integer);
   drop table if exists etftogo.ai_tickets, etftogo.ai_subscribers, etftogo.ai_usage;
   ```
   然後 `supabase functions delete etftogo-ai --project-ref bpovoxjdqdwhhlfwgpep`；ASC 把該訂閱項目下架。
