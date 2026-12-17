# Android 功能對照表

iPhone 有的每一個畫面與功能，在 Android 上的進度。第一版上架的條件是這張表全部「完成」。

- **完成（向量）**：規則已移到 `android/core`，用 `SharedFixtures/vectors` 和 iPhone 對答案，兩邊的 CI（`.github/workflows/android.yml`）每次都跑。
- **待做**：還沒有 Android 畫面或功能。
- **等 iPhone 合併**：iPhone 的功能還在分支上，合併到 main 之後才移植。
- **完成**：Android 畫面與功能已做好、有測試，行為與 iPhone 相同。
- iPhone 之後新增的功能，補一列，標「Android 待跟上」。
- 2026-12-12：找 ETF、ETF 詳情、圖鑑、成就牆、資料來源與行情連線移植完成；`core/models/FundFacets.kt`（iPhone `Theme.swift` 的 Fund 擴充）新增為核心規則。
- 2026-12-12：Android 地基（外觀主題設計系統、導覽殼、資料層、Google Play 帳單、網路白名單）見 `app/ARCHITECTURE.md`。每個 iPhone `AppRoute` 在 Android 都有同名 route；還沒移植的頁面顯示「Android 還在做」。
- 2026-12-11：11/22 之後 iPhone 新增的功能補在第四節（依 `docs/2026-12-08-feature-guide.md` 與 `App/HomeScreens.swift` 的 `AppRoute`）。App 名稱改為「存股獸」，商品與價格以第四節為準（第二節 6.9 的「口袋會員」與舊價格已作廢）。

## 一、規則核心（A1）

| iPhone 畫面或功能 | iPhone 識別碼或 route | Android 狀態 | 對應測試 |
|---|---|---|---|
| 資料檢查、代號、日期、穩定識別碼、雜湊、台股開盤時間、漲跌顏色 | `Support/*`（DataChecks、StableID、SHA256、TaiwanMarket、TrendRole、Upcoming） | 完成（向量） | `vectors/support`；`support/SupportTests`、`TaiwanMarketTests`、`CoreJsonTests` |
| 數字與日期文字（金額、價格、百分比、萬） | `Support/Formatters.swift` | 完成（向量） | `vectors/format`（依 iPhone 繁體中文設定手寫）；`support/FormattersTests` |
| 資料模型、備份讀寫、舊格式匯入 | `Models/*`、`Import/LegacyImport.swift` | 完成（向量） | `vectors/models`；`models/PortedAppTests`、`ModelMiscTests` |
| 目標反推、組合試算、規劃 | `Models/GoalPlanner.swift`、`Combo.swift`、`Planning.swift` | 完成（向量） | `vectors/models`；`models/GoalPlannerTests` |
| 到價提醒判斷 | `Models/PriceAlert.swift` | 完成（向量） | `vectors/models`；`models/PriceAlertTests` |
| 官方資料、富果、投信持股、年度費用、ETF 名單 | `Sources/*` | 完成（向量） | `vectors/sources`；`sources/*Tests` |
| 等級、經驗、金幣、連續定投、任務、成就、圖鑑、大廳重播 | `Game/*` | 完成（向量） | `vectors/game`；`game/*Tests` |
| 回測、口袋月報／年報、賣出成本、持股變化 | `Analytics/*` | 完成（向量） | `vectors/analytics`；`analytics/*Tests` |
| 券商 CSV 匯入、截圖匯入解析 | `Import/BrokerImportCore.swift`、`ScreenshotImport.swift` | 完成（向量） | `vectors/importing`；`importing/BrokerImportTests`、`ScreenshotImportTests` |
| 外觀主題資料、方塊數字、口袋形狀 | `Design/*`、`Resources/skins.json` | 完成（向量） | `vectors/design`；`design/BlockGlyphsTests`、`PocketDesignTests` |
| 記一筆（本月定投快速記錄） | `Game/QuickDCA.swift` | 完成 | `game/QuickDCATests`；`data/RecordFlowsTest`（估算股數、收盤價說明、找不到這檔 ETF、存檔） |

## 二、設計文件第 6 節的功能

| iPhone 畫面或功能 | iPhone 識別碼或 route | Android 狀態 | 對應測試 |
|---|---|---|---|
| 6.1 開場動畫 | 開場動畫（設計文件 7.10） | 完成（2026-12-12，見第四節「開場動畫」） | `ui/OpeningTest` |
| 6.1 新手引導 4 頁（習慣、每月金額與 ETF、提醒、開始） | 新手引導 | 完成（文字照 iPhone；提醒只存設定與要通知權限，還不會真的排通知，見 ARCHITECTURE） | `ui/OpeningTest`（Onboarding） |
| 6.1 大廳：連續定投月數、四角入口、等級列、本月任務卡與「記一筆」 | 大廳 | 完成（`ui/lobby/LobbyScreen.kt`） | `ui/LobbyLogicTest`、`ui/LobbyHeroTest` |
| 6.1 六角快選、「‹ 大廳」、返回手勢、第一層下滑回大廳 | 導覽 | 待做（Android 殼已有：底部列 `bar-lobby`／`bar-back`／`bar-title`、快選 `quick-<功能>`、系統返回、第一層下拉回大廳；各功能畫面待移植） | `nav/RouteListTest` |
| 6.1 大廳動態與獎勵重播、LEVEL×UP | `LobbyReplay` | 完成（重播：任務打勾、金幣跳數、訓練點、經驗條與升級閃光；金幣飛行改成就地跳數。LEVEL×UP 的「分享這一刻」圖片照 iPhone 分享） | `vectors/game/lobbyreplay-*`；`ui/LobbyLogicTest`（時間表、播放結果、LevelUp 文字） |
| 6.2 搜尋、分類籤、完整分類、分類依據、我的自選 | `feature(.find)`、`watchlist` | 完成（首頁帶入搜尋 `discoverRequest` 未做） | `ui/find/FindLogicTest` |
| 6.2 ETF 詳情：價格、走勢、持股、配息、資訊、風險、費用、官方配息、加入口袋、用這檔試算 | `fundDetail` | 完成（主動式 ETF 持股異動區塊未做。報價照 iPhone：沒金鑰用證交所／櫃買每日收盤價並顯示「看即時價」開 Yahoo 股市；有金鑰時盤中由富果串流，這頁優先訂閱） | `ui/detail/DetailTextTest`；`data/market/*Test`、`LiveFeedTest` |
| 6.2 圖鑑卡、第一次收進的翻卡 | `dexCard` | 完成（金幣商店的卡框、卡背照 iPhone 畫在圖鑑卡與翻卡上；落卡音效未做） | `ui/dex/DexModelTest`；`ui/shop/CoinShopTest` |
| 6.3 口袋：總市值、配置條、持有列、三個分頁 | `feature(.pocket)` | 完成（`ui/pocket/PocketScreen.kt`；下拉更新用 material3 `PullToRefreshBox`；放大鏡直接開找 ETF，不像 iPhone 會把游標放進搜尋框） | `ui/pocket/PocketLogicTest` |
| 6.3 新增與編輯持有、交易紀錄、資產配置、持股透視 | `holdingForm`、`tradeForm`、`trades`、`allocation`、`exposure` | 交易紀錄、記一筆交易完成（`ui/records/TradesScreen.kt`）；持股透視完成（`ui/research/ExposureScreen.kt`）；新增與編輯持有共用同一張表、資產配置完成（`ui/pocket/HoldingScreens.kt`） | `records/RecordsBatchOneTest`、`ui/pocket/PocketLogicTest`、`ui/HoldingFormTest` |
| 6.3 資產總覽 | `overview` | 完成（`ui/pocket/OverviewScreens.kt`；走勢圖只標最高、最低與首尾日期） | `ui/pocket/PocketLogicTest` |
| 6.4 配息首頁：今年已領、12 個月打勾圈、月曆、即將除息、近期配息 | `feature(.dividends)`、`recentDividends` | 完成（`ui/dividends/DividendsScreen.kt`、`DividendRecordScreens.kt`） | `ui/dividends/DividendLogicTest` |
| 6.4 配息明細、新增編輯、確認入帳、年度統計與 CSV、本月股息 | `dividendDetail`、`dividendForm`、`dividendDone`、`yearDividends`、`monthDividends` | 完成（CSV 同 iPhone 兩步：匯出 CSV → 分享） | `ui/dividends/DividendLogicTest` |
| 6.5 定期定額、股息複利、領息目標、三檔比較、費用比較、組合試算 | `plan`、`calculator`、`goal`、`comparison`、`combo` | 完成（畫面；未在模擬器逐頁截圖比對） | `ui/tools/ToolCalculatorsTest` |
| 6.5 券商匯入（CSV）與截圖匯入 | `broker` | 完成（`ui/backup/BrokerScreen.kt`：CSV 用系統檔案挑選器；截圖用相片挑選器、Google ML Kit 中文文字辨識（Play 服務下載模型，在手機上辨識，免費；模擬器的 Play 服務下載不到模型，待實機驗證），解析用 core `ScreenshotImport`；ML Kit 沒有「語言校正」開關，iPhone 的兩次辨識在 Android 是一次） | `vectors/importing`；`records/BackupBatchTest`；`ai/AIClientTest`（文案） |
| 6.5 備份匯出與匯入 | `backup` | 完成（`ui/backup/BackupScreen.kt`、`data/BackupFlows.kt`；「儲存或分享備份」與復原副本的「分享」照 iPhone 開系統分享選單：`share/ShareFiles.kt`，FileProvider 只開放快取的 `shared/`） | `vectors/models/backup*`；`records/BackupBatchTest` |
| 6.5 提醒中心 | `reminders` | 完成（`ui/records/RemindersScreen.kt`；除息、配息入帳、扣款日提醒真的排程：`reminders/`，存計畫、一個不精確鬧鐘 `setAndAllowWhileIdle`，重開機重設；只在打開提醒時要通知權限） | `records/RecordsBatchOneTest` |
| 6.5 資料來源狀態、立即更新、富果金鑰 | `sources`、`connection` | 完成（富果盤中即時 `data/market/LiveFeed.kt` 照 iPhone `LiveFeed.swift`：WebSocket aggregates 頻道，金鑰只在 auth 訊息；免費方案 1 連線 5 檔訂閱、其餘 REST 輪詢，付費方案全市場快照；只在 App 在前景且台股盤中時跑，進背景就停並存下最後成交價；市場報價列顯示盤中即時／連線中／收盤後／連線提醒） | `data/market/MarketDataTest`、`LiveFeedTest`、`FugleKeyStore` 測試 |
| 6.6 成就牆、圖鑑系列、定投紀錄 | `feature(.achievements)`、`dcaHistory` | 完成 | `vectors/game`；`ui/game/AchievementsModelTest` |
| 6.7 外觀主題 5 套與主題選單（輪播、長按試穿、解鎖） | `skins` | 完成（輪播用 HorizontalPager，長按 0.35 秒全螢幕試穿、放開還原；換卡時 iPhone 有「滴答」音效，Android 只有觸感回饋） | `vectors/design/skins-*`；`ui/skins/SkinStatusTest` |
| 6.7 收成主題（除息季限定） | `skins.json` 第 5 套 | 等 iPhone 合併 | — |
| 6.8 重疊成分 | `exposure`（會員部分） | 完成（`MemberLock(.overlap)`） | `ui/tools/MemberToolsTest` |
| 6.8 主動式 ETF 追蹤 | `activeTracking` | 完成（`ui/member/ActiveTrackingScreen.kt`；會員打開時安靜更新） | `vectors/analytics/snapshotdiff-*`；`records/PriceAlertsTest` |
| 6.8 多情境試算 | `combo`（樂觀、保守、壓力測試） | 完成（`MemberLock(.scenarios)`、`ComboGate`） | `ui/tools/ToolCalculatorsTest` |
| 6.8 存錢目標反推 | `goalPlanner` | 完成 | `vectors/models/goalplanner-*`；`ui/tools/MemberToolsTest` |
| 6.8 口袋月報／年報 | `report` | 完成（`ui/member/ReportScreen.kt`；「分享」照 iPhone 把卡片圖片 PNG 交給系統分享選單） | `vectors/analytics/pocketreport-*`；`records/PriceAlertsTest`（MemberPagesTest） |
| 6.8 回測 | `backtest` | 完成 | `vectors/analytics/backtest-*`；`ui/tools/MemberToolsTest` |
| 6.8 到價提醒 | `priceAlerts`、`priceAlert` | 頁面與「打開 App 時檢查」完成（`ui/member/PriceAlertsScreen.kt`、`reminders/PriceAlertMonitor.kt`，五分鐘內不重查、先存再通知、點通知開到價提醒）；背景約每小時檢查完成（`reminders/PriceAlertWork.kt`，WorkManager 2.12.0，需要網路，會員且有開著的提醒才排程） | `vectors/models/alertengine-*`；`records/PriceAlertsTest`、`reminders/PriceAlertWorkTest` |
| 6.9 會員頁與 Google Play 付款、恢復購買 | `member` | 完成（`ui/member/MemberScreen.kt`；價格讀 Google Play，讀取中以 NT$ 定價當標籤；實機購買要等 Play Console 建好商品才能測） | `member/MemberPageTest`、`billing/PlanChangeTest`、`billing/MembershipStoreTest` |
| 6.10 設定、隱私（含 App 上鎖）、關於、通知中心、資料來源、離線細條、讀取失敗與重試 | `settings`、`privacy`、`about`、`notices`、`sources` | 設定、隱私（含 App 上鎖）、關於、資料來源、讀取失敗與重試、通知中心完成；離線細條只在找 ETF 頁（iPhone 在每頁最上方） | `data/market/MarketDataTest`；`ui/settings/SettingsPagesTest`；`lock/AppLockTest` |
| 6.11 主畫面小工具（小、中） | 小工具 | 完成（`widget/StreakWidget.kt`，Jetpack Glance 1.2.0：小工具挑選器裡兩個「連續定投」，2×2 對 iPhone 小、4×2 對 iPhone 中，說明「連續定投的月數與本月任務」，都可拉大縮小、夠寬就顯示本月任務；外觀主題的底色與上緣色條、連續月數、斷掉後的最長紀錄、本月任務；點一下回大廳；讀 App 寫的 `widget.json`（`WidgetSync`：每次存檔、換外觀主題、回到前景、登出清除時寫，只在內容不同時寫並請小工具重畫），台北月初自己換月（不精確鬧鐘），讀不到檔案時畫灰條、15 分鐘後再試；挑選器預覽 Android 12 以上用版面、9–11 用圖。跟 iPhone 不同：Android 沒有圓體數字字型，用系統粗體；Android 沒有當機回報，寫檔失敗不回報） | `game/WidgetSnapshotTests`；`widget/StreakWidgetTest` |

## 三、iPhone `AppRoute` 逐項核對（`App/HomeScreens.swift`，45 個）

| iPhone 畫面或功能 | iPhone 識別碼或 route | Android 狀態 | 對應測試 |
|---|---|---|---|
| 物件入口畫面（找 ETF、配息、口袋、工具、成就） | `feature(Feature)` | 找 ETF、成就、工具箱、配息、口袋完成（工具箱照 iPhone `ToolsView`：7 張卡片、試算／研究比較／紀錄與通知／會員工具／AI 助手／資料與備份六組，怪獸會員項目戴皇冠；各工具頁已移植，集保 PDF 匯入已完成） | `ui/find/FindLogicTest`、`ui/game/AchievementsModelTest`、`ui/tools/ToolsModelTest`、`ui/dividends/DividendLogicTest`、`ui/pocket/PocketLogicTest` |
| 定投紀錄（全部月份） | `dcaHistory` | 完成 | `game/DCAStreakTests`；`data/RecordFlowsTest`（回補）；`ui/LobbyLogicTest`（年份、記一筆、回補說明） |
| 資產總覽 | `overview` | 完成 | `ui/pocket/PocketLogicTest` |
| 本月股息 | `monthDividends(next:)` | 完成 | `ui/dividends/DividendLogicTest` |
| 通知中心 | `notices` | 完成（`ui/records/NoticesScreen.kt`；大廳「通知」物件的紅點已接 `AppNotice.unreadCount`） | `records/RecordsBatchOneTest`、`ui/lobby/LobbyBadgeTest` |
| 設定 | `settings` | 完成（最上面的訂閱方案、外觀主題、隱藏金額、音效、市值扣除預估賣出費用與各券商折扣、我的券商 App、帳號同步狀態、各設定頁入口；列前的 SF Symbols 圖示 Android 不畫） | `ui/settings/SettingsPagesTest` |
| 資料來源 | `sources` | 完成 | `data/market/MarketDataTest` |
| 隱私與 App 上鎖 | `privacy` | 完成（App 上鎖：6 位數密碼的加鹽雜湊用 Android Keystore 封存在 noBackupFilesDir；指紋／臉部用 AndroidX BiometricPrompt；忘記密碼用手機的螢幕鎖定或生物辨識確認；進背景先遮住畫面，Android 13 以上最近使用的畫面也不顯示內容。當機回報、匿名使用統計兩張卡 Android 沒有這些功能所以不放；AI 卡含語音記帳那段，換成安卓的說法：能在手機上辨識就在手機上辨識，否則交給手機的系統語音辨識服務） | `lock/AppLockTest`；`ui/settings/SettingsPagesTest` |
| 快速登入（生物辨識、九宮格圖案密碼） | `quickLogin` | 完成（設定 › 快速登入：先開 App 上鎖，再開指紋／臉部解鎖與圖案密碼；圖案至少 4 點，只存加鹽雜湊，用 Android Keystore 封存在 noBackupFilesDir 的另一個檔；圖案和密碼的錯誤次數合併計算；忘記密碼或關閉上鎖時圖案一併關閉；解鎖畫面可「改用密碼」） | `lock/AppLockTest`（`LockPatternTest`、`thePattern*`） |
| 關於 | `about` | 完成 | `ui/settings/SettingsPagesTest` |
| 近期配息 | `recentDividends` | 完成 | `ui/dividends/DividendLogicTest` |
| 年度配息統計 | `yearDividends` | 完成 | `ui/dividends/DividendLogicTest` |
| 配息明細 | `dividendDetail(UUID)` | 完成 | `ui/dividends/DividendLogicTest` |
| 新增與編輯配息 | `dividendForm(id:symbol:officialEx:holding:)` | 完成 | `ui/dividends/DividendLogicTest` |
| 確認入帳 | `dividendDone(UUID)` | 完成 | — |
| 持有明細 | `holdingDetail(UUID)` | 完成 | `ui/dividends/DividendLogicTest` |
| 新增與編輯持有 | `holdingForm(id:symbol:)` | 完成（新增與編輯同一張外觀主題表單，舊的 A2 新增畫面移除） | `ui/HoldingFormTest`、`ui/pocket/PocketLogicTest` |
| 記一筆交易 | `tradeForm` | 完成（含券商手續費列、交易明細的編輯與刪除／同時還原持有） | `records/RecordsBatchOneTest` |
| 我的自選 | `watchlist` | 完成 | `ui/find/FindLogicTest` |
| 分類依據 | `basis(String)` | 完成 | `ui/find/FindLogicTest` |
| 圖鑑卡 | `dexCard(String)` | 完成 | `ui/dex/DexModelTest` |
| ETF 詳情 | `fundDetail(String)` | 完成 | `ui/detail/DetailTextTest` |
| 股息複利試算 | `plan` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 領息目標試算 | `goal` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 定期定額試算 | `calculator` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 三檔比較 | `comparison` | 完成（成分股頁照 iPhone 推新的一頁：`AppRoute.Components`，iPhone 以 `NavigationLink` 推 `ComponentsView`） | `ui/tools/ToolCalculatorsTest`、`nav/RouteListTest` |
| 持股透視 | `exposure` | 完成 | `ui/tools/MemberToolsTest` |
| 備份 | `backup` | 完成（見 6.5） | `records/BackupBatchTest` |
| 券商匯入 | `broker` | 完成（CSV 與截圖，見 6.5） | `records/BackupBatchTest` |
| 富果金鑰（進階連線） | `connection` | 完成（金鑰以 Android Keystore 加密存在 noBackupFilesDir） | `data/market/FugleClientTest` 等 |
| 提醒中心 | `reminders` | 完成（見 6.5） | `records/RecordsBatchOneTest` |
| 怪獸會員（原列名「口袋會員」已作廢） | `member` | 完成（同第四節「會員方案頁」） | `member/MemberPageTest` |
| 外觀主題 | `skins` | 完成（見 6.7） | `ui/skins/SkinStatusTest` |
| 存錢目標反推 | `goalPlanner` | 完成 | `ui/tools/MemberToolsTest` |
| 回測 | `backtest` | 完成 | `ui/tools/MemberToolsTest` |
| 主動式 ETF 追蹤 | `activeTracking` | 完成（見 6.8） | `records/PriceAlertsTest` |
| 口袋月報／年報 | `report` | 完成（見 6.8） | `records/PriceAlertsTest`（MemberPagesTest） |
| 到價提醒清單 | `priceAlerts` | 完成（背景檢查見 6.8） | `records/PriceAlertsTest` |
| 到價提醒（帶入代號） | `priceAlert(String)` | 完成 | `records/PriceAlertsTest` |
| 外觀元件預覽（只在除錯版） | `skinKitPreview` | 待做（除錯用；正式版照 iPhone 沒有入口：`--open skinKit` 只在除錯版有效） | — |
| 組合試算 | `combo` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 組合試算：加入標的 | `comboAdding(String)` | 完成（同 iPhone：該檔的定期定額試算） | `ui/tools/ToolCalculatorsTest` |
| 組合試算：設定 | `comboSettings` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 組合試算：結果 | `comboResult` | 完成 | `ui/tools/ToolCalculatorsTest` |
| 交易紀錄 | `trades`、`tradesMonth` | 完成（三個篩選、交易明細；定投紀錄的月份會開該月） | `records/RecordsBatchOneTest` |
| 資產配置 | `allocation` | 完成 | `ui/pocket/PocketLogicTest` |

## 四、11/22 之後 iPhone 新增的功能（2026-12-11 補列）

| iPhone 畫面或功能 | iPhone 識別碼或 route | Android 狀態 | 對應測試 |
|---|---|---|---|
| 規則核心：怪獸跟真實持股成長 | `Game/MonsterGrowth.swift` | Android 待跟上 | — |
| 規則核心：圖鑑三階段、角色、角色故事與畫格 | `Game/Dex.swift`、`DexStage.swift`、`dex-character*.json` | 完成 | `game/DexTests`、`DexStageTests` |
| 規則核心：卡牌對戰、招式、訓練、相剋輪、獎勵與每日上限 | `Game/Battle.swift`、`BattleMoves.swift`、`Training.swift` | 完成（core `game/Battle.kt`、`BattleMoves.kt`、`Training.kt`；畫面用的暱稱規則、回放腳本、牌組與挑戰碼、對戰伺服器回應的讀法也在 core：`NicknameRules.kt`、`BattleReplayScript.kt`、`BattleDeck.kt`、`BattleServer.kt`） | `game/BattleTests`、`BattleRewardTests`、`TrainingTests`、`BattleScreensTests` |
| 規則核心：面對面對戰（種子、對戰識別碼、蓋牌承諾、訊息分包） | `Game/FaceToFace*.swift`、`SharedFixtures/face-to-face` | 完成（core `game/FaceToFace*.kt`，對過 `SharedFixtures/face-to-face/vectors.json`） | `game/FaceToFaceTests` |
| 規則核心：每日一題、簽到 | `Game/DailyQuiz.swift`、`quiz-bank.json` | 完成（大廳每日卡與每日一題視窗；開 App 自動簽到） | `game/DailyQuizTests`、`game/TrainingTests`；`data/RecordFlowsTest`（開 App 簽到） |
| 規則核心：金幣商店（外觀主題卡、裝扮） | `Game/Cosmetics.swift` | 完成（core `Cosmetics`；畫法 `ui/shop/CosmeticRendering.kt` 照 iPhone `CosmeticRendering.swift`） | `ui/shop/CoinShopTest` |
| 規則核心：扣款日提醒排程、小工具資料 | `Game/DCAReminderPlan.swift`、`WidgetSnapshot.swift` | 扣款日提醒排程完成（core `DCAReminderPlan` 已移植，app `reminders/ReminderSync.kt` 依設定與紀錄重排，點通知開記一筆）；小工具資料完成（app `widget/WidgetSync.kt` 照 iPhone `WidgetSync` 寫 `widget.json`） | `records/RecordsBatchOneTest`；`widget/StreakWidgetTest` |
| 規則核心：前 7 天全開、到期鎖住、會員功能清單 | `Models/MemberOpen.swift`、`MemberFeature.swift` | 完成（core `models/MemberOpen.kt`、`MemberFeature.kt`） | core `models/MemberOpenTests` |
| 規則核心：雲端同步合併 | `Sync/SyncPayload.swift` | 已在 core（`core/sync/SyncPayload.kt`），app 端已接上 | `sync/SyncPayloadTests` |
| 規則核心：配息指標、價值指標、估值、產業分布 | `Analytics/DividendMetrics.swift`、`ValueMetrics.swift`、`IndustryExposure.swift`、`Sources/ValuationCore.swift` | 完成 | `analytics/DividendMetricsTests`、`ValueMetricsTests`、`IndustryExposureTests`；app `ValuationClientTest` |
| 規則核心：收成主題（第 5 套外觀主題） | `Resources/skins.json` | 完成（`ui/design/AppSkins.kt` 改用 core 的 `Skins`；配息記在 7–9 月解鎖） | `design/AppSkinsTest`；`game/DividendSeasonTests`；`data/RecordFlowsTest` |
| App 名稱「存股獸」 | `strings.xml` `app_name` | 完成 | — |
| 開場動畫（存股獸動畫） | `ETFToGoApp.swift` 開場 | 完成（時間照 iPhone；每次冷啟動都播（2026-12-17 起，不再一天一次）；略過鍵 `opening-skip`；第一次開停在「→ 輕點開始 ←」；點通知打開時照 iPhone 略過開場：`OpeningLaunch`） | `ui/OpeningTest`、`ui/opening/OpeningLaunchTest` |
| Google 登入（Android 只有 Google）、登入過期、帳號被刪 | `Account/ProviderSignIn.swift`、`AuthClient.swift`、`AccountGate.swift` | 程式完成，等老闆在 Google Cloud 建網頁與 Android 用戶端、填 `CloudConfig.googleWebClientId` 後實機登入一次才算完成（2026-12-12） | `account/AuthTest`、`AccountStoreTest` |
| 第一次同步：合併、用雲端取代、用手機取代、復原副本；之後改了 2 秒內背景同步、回前景與恢復網路時再同步 | `Account/CloudSync.swift` | 完成（同一組 Supabase 函式與同一份 payload JSON，iPhone 與 Android 共用一份雲端備份；尚未用真帳號對實際雲端跑過） | `account/CloudSyncTest`、`data/AppDataSyncTest` |
| 帳號與雲端備份頁、登出、刪除帳號與雲端資料 | `account`（`AccountView.swift`） | 程式完成，還沒在手機上看過畫面（2026-12-12 模擬器不在）；「會員訂閱・管理訂閱」留給會員移植 | `account/AccountStoreTest`、`CloudSyncTest` |
| 開發者帳號（付費牆與 AI 工具開放測試） | `Account/DeveloperAccess.swift` | 完成（`AppStore.developer`，經 `MembershipStore` 接到付費牆與會員功能） | `account/DeveloperAccessTest` |
| 大廳：頂端三塊牌子、怪獸會員全開橫幅、小獸 3D、四個圓形物件、底部列 | `Lobby/*`、`Mascot3D.swift` | 完成（小獸用 iPhone 同一批預先算好的 3D 影格 `Mascot3D/*.clip` 播放；通知的紅點已接未讀數；圖鑑、成就的紅點數字等那些頁面移植後再接；金幣商店的大廳裝飾照 iPhone 畫在台子後面） | `billing/MembershipStoreTest`；`ui/OpeningTest`（影格檔）；`ui/LobbyLogicTest` |
| 大廳：「＋ 記一筆本月定投」小卡 | `Lobby/QuickDCASheet.swift` | 完成（含「用說的」：會員＋AI 有賣或已開時出現，在同一個記一筆底部面板裡換成「用說的記一筆」，「關閉」回表單，記好了一起關；iPhone 是疊第二層面板，Android 底部面板只疊一層，所以換內容；從裡面開別的頁時先關面板再開） | `data/RecordFlowsTest`；`ui/LobbyLogicTest` |
| 大廳：打開我的券商 | `Lobby/BrokerLink.swift` | 完成（Android 開 Google Play 搜尋該 App 名稱；各券商 Play 套件名稱未查證，見 ARCHITECTURE） | `ui/LobbyLogicTest`（固定拼音順序、沒有「推薦」） |
| 每日卡（對戰頁最上面）、怪獸月報出爐卡（大廳） | `Battle/DailyCard.swift`、大廳卡片 | 完成（2026-12-13 照 iPhone 796b586：每日卡從大廳移到對戰頁最上面，大廳底部列「對戰」紅點＝還沒看的對戰＋今天還沒簽到時 1（紀錄讀不到時不算簽到），識別碼 `dock-battle`；月報卡只給會員，用 `memberHas(REPORT)`；月報頁已移植） | `game/DailyQuizTests`；`ui/LobbyLogicTest`；`ui/lobby/DockBadgesTest` |
| 大廳：本月任務多一格每月輪替的「試試○○」 | `Game/TryQuest.swift`、`Lobby/TryQuestPlaces.swift` | 完成（2026-12-13 照 iPhone e24d3e7：core `game/TryQuest.kt`、`Quests.lobby`；`GameState.featuresTried` 存檔與雲端同步都保留，合併取較早的月份；每個畫面經 `AppRoutes.kt` 的 `TriedFeatureNote` 記下；「本月任務 x / 3」仍只算三個；識別碼 `lobby-quest-try`；iPhone 的獎勵字樣呼吸動畫 Android 沒做） | core `game/TryQuestTests`；`ui/lobby/TryQuestPlaceTest`；共用向量 `vectors/game/gamestate-script.json`、`vectors/models/portfolio-decodebackup.json` 補上 `featuresTried` |
| 等級說明、金幣說明 | `Lobby/LevelInfoSheet.swift`、`CoinInfoSheet.swift` | 完成 | `ui/LobbyLogicTest` |
| 圖鑑收藏冊、圖鑑卡三階段、翻卡揭曉 | `dexBook`、`dexCard`、`Dex/*` | 完成 | `ui/dex/DexModelTest` |
| 卡牌對戰首頁、暱稱 | `battleHome`、`NicknameSheet.swift` | 完成（`ui/battle/BattleHomeScreen.kt`、`BattleSheets.kt`：怎麼玩第一次自動打開、相剋輪、取暱稱；伺服器 `etftogo-battle` 同一支；`--ui-testing` 用記憶體伺服器，挑戰碼 123456）。差異：Google 登入不留姓名，暱稱欄不預填 | `battle/BattleServiceTest`；core `game/BattleScreensTests` |
| 挑牌組、發出挑戰（6 位數挑戰碼）、輸入挑戰碼應戰 | `deckBuilder`、`challenge` | 完成（`ui/battle/DeckBuilderScreen.kt`：出戰順序、我的卡、挑戰碼面板、應戰；上一副牌組存在手機 `battle.lastDeck`） | `battle/BattleServiceTest`；core `game/BattleScreensTests` |
| 對戰回放 | `battleReplay` | 完成（`ui/battle/BattleReplayScreen.kt`：同一份回放腳本與時間；移除動畫時加文字紀錄；打開即清紅點） | core `game/BattleScreensTests`（回放字幕與畫格） |
| 卡牌訓練 | `cardTraining` | 完成（`ui/battle/CardTrainingScreen.kt`：升級、素質、重新分配確認、Lv10 選擇、訓練點怎麼來） | core `game/TrainingTests` |
| 對戰頁「訓練卡片」：先挑卡再訓練 | `trainingPicker` | 完成（2026-12-13 照 iPhone 796b586：`ui/battle/TrainingPickerScreen.kt`，一排三張、大字級兩張；`--open trainingPicker` 只給 UI 測試） | `ui/battle/TrainingPickerTest`；`nav/RouteListTest` |
| 挑戰連結 `etftogo://battle?code=…` | 深層連結 | 完成（`AndroidManifest.xml` intent-filter；`battle/BattleLinks.kt`，殼層從大廳打開應戰；只收 6 位半形數字） | `battle/BattleServiceTest`；core `game/BattleScreensTests`（`codeFromLink`） |
| 面對面藍牙對戰（開房間、加入、跟小存練習），iPhone 對 Android | `faceToFace`、`Battle/Nearby/*` | 程式完成（`battle/nearby/*`、`ui/battle/FaceToFaceScreen.kt`；同一組 UUID、分包、流程；開房間時把手機藍牙名稱暫時改成房號、離開就改回）；還沒用兩支實機、也還沒和 iPhone 實際連過 | `battle/FaceToFaceSessionTest`；core `game/FaceToFaceTests`；`SharedFixtures/face-to-face` |
| 金幣商店 | `coinShop`、`Shop/*` | 完成（卡框、卡背、大廳裝飾；點名字試穿、買前確認、買下馬上換上；大廳記得的金幣數跟著扣掉） | `ui/shop/CoinShopTest` |
| 配息行事曆 | `dividendCalendar` | 完成（`ui/dividends/DividendCalendarScreen.kt`） | `ui/dividends/DividendLogicTest` |
| 持有的配息紀錄 | `holdingDividends(UUID)` | 完成 | `ui/dividends/DividendLogicTest` |
| 某月交易紀錄 | `tradesMonth(YearMonth)` | Android 待跟上 | — |
| 成分股反查【怪獸會員】 | `stockLookup` | 完成 | `ui/find/FindLogicTest`、`data/market/HoldingsClientTest` |
| 產業分布【怪獸會員】 | `industry` | 完成（同 iPhone：打開持股透視的產業分布分頁） | `ui/detail/DetailTextTest`；`ui/tools/MemberToolsTest` |
| ETF 價值分析、詳情 › 價值【怪獸會員】 | `valueAnalysis`、`fundValue(String)` | 完成 | `ui/detail/DetailTextTest`、`data/market/ValuationClientTest` |
| 問怪獸【會員＋AI】 | `askPocket` | 完成（`ui/ai/AskPocketScreen.kt`；「我只看這幾行喔」、包含金額開關、對話照 iPhone 截 11 輪／500／1,200／6,000；共用部件在 `ui/ai/AIParts.kt`、鎖卡 `AILock`；`--ui-testing --demo-ai` 用示意回覆不連網） | `ai/AIContractsTest` |
| 組合體檢【會員＋AI】 | `checkup` | 完成（`ui/ai/CheckupScreen.kt`；占比、內建費用表、成分重疊、除息月份在手機算好才送；答完記「體檢完成」） | `ai/AIContractsTest` |
| 配息白話解讀【會員＋AI】 | `dividendExplain(String)` | 完成（`ui/ai/DividendExplainScreen.kt`；只送官方公告最新 8 筆） | `ai/AIContractsTest` |
| 怪獸戰報【會員＋AI】 | `pocketNarrative(YearMonth)` | 完成（`ui/ai/PocketNarrativeScreen.kt`；月份切換、包含領息金額開關照怪獸月報的設定開始；費用比較不送） | `ai/AIContractsTest` |
| 說明書重點【會員＋AI】 | `prospectus` | 完成（`ui/ai/ProspectusScreen.kt`；系統檔案挑選器選 PDF，PdfBox-Android 在手機上讀成文字，最多 24,000 字、整頁為單位；固定五個標題） | `ai/AIContractsTest` |
| 語音記帳【會員＋AI】 | `voiceEntry` | 完成（`ui/ai/VoiceEntryScreen.kt`、`VoiceRecognizer.kt`：Android 12 以上手機有中文模型時用 `createOnDeviceSpeechRecognizer` 在手機上辨識，否則用手機的系統語音辨識服務；不存錄音；說完了／離開畫面／30 秒停止；按開始才要麥克風權限；說完就自動整理成一筆，對一下再按「記好了」，打字或改過才用「整理成一筆」。大廳記一筆小卡的「用說的」已接上） | `ai/VoiceDraftTest`、`data/VoiceSaveTest`、`ai/AIContractsTest` |
| 集保 PDF 匯入 | `holdingsPDF` | 完成（`ui/backup/HoldingsPdfScreen.kt`；PDF 文字用 PdfBox-Android 在手機上讀（內建 `getTextContents` 要 API 35）；規則在 core `importing/PDFHoldings.kt`；讀不到時會員＋AI 走 `ai/AIClient` 的 `etftogo-ai` `pdf_holdings`，送 Google Play 購買憑證） | `importing/PDFHoldingsParseTests`；`ai/AIClientTest` |
| 會員方案頁：怪獸會員 NT$150／月、NT$1,290／年；會員＋AI NT$390／月、NT$2,990／年 | `member`、`memberAI`、`Membership/*` | 完成（`member`、`memberAI` 同一頁，`memberAI` 預選會員＋AI；月繳／年繳、省 X%、平均每月、「會員＋AI 還多了這些」（每個 AI 工具一句話）、比一比表、工具清單、「在 iPhone 訂閱的只在 iPhone 有效」） | `member/MemberPageTest` |
| Google Play 帳款服務（程式庫 9.2.1）、恢復購買、管理訂閱 | `Membership/MemberView.swift`（StoreKit 的對應） | 完成（`BillingGateway` 介面；改方案用 `SubscriptionProductReplacementParams`：升級到會員＋AI 馬上生效，其他下一期生效；管理訂閱開 Google Play 訂閱頁；暫停中的訂閱不算會員） | `billing/PlanChangeTest`、`billing/EntitlementTest`、`member/MemberPageTest` |
| 前 7 天全開（不綁卡）、全開橫幅、第 8 天起只剩方案頁 | `Membership/MemberLock.swift`、`MemberOpenViews.swift`、`PaywallView.swift` | 完成（開始時間存在 `noBackupFilesDir`，另存一份到 Google Block Store 讓同一支手機重裝不重來，見 `billing/MemberOpenStorage.kt`；`MemberLock`／`AILock` 可給各畫面套用；方案頁照 iPhone 有自己的一疊頁面，「帳號」「備份」開的是真正的帳號頁與備份頁，系統返回或「‹ 方案」回方案） | `billing/MemberAccessTest`、`billing/MemberOpenStorageTest`、`billing/MembershipStoreTest`、`billing/MemberServerTest` |
| 刪掉重裝不能重新拿到 7 天（Google 備份關著也一樣）；沒有 Google Play 服務的手機 7 天後也鎖；記住上次確認的付費 | iPhone 1.0.1 另接（`etftogo-member` open） | 完成（擁有者 2026-12-12）：起算日另記在伺服器（帳號＋雜湊後的裝置識別碼，取最早的；以伺服器時間判斷），`billing/MemberServer.kt`；Play 10 秒沒回應或沒有 Play 服務時，以上次確認的付費狀態為準（35 天內，或伺服器說的付費到期日），沒有確認過付費就照常鎖，`billing/EntitlementCache.kt`。要部署後端才會生效 | `billing/MemberServerTest` |
| 挽回（到期後回來的方案頁） | `Membership/*` | 完成（曾是會員、到期或退款後：方案頁卡片寫「嗚…會員到期了」） | `billing/MembershipStoreTest` |
| 年繳續訂前 7 天提醒 | `Membership/YearlyRenewalReminder.swift` | 完成（擁有者 2026-12-12 要做）：續訂日由伺服器 `etftogo-member` 的 renewal 向 Google Play Developer API 查；續訂前 7 天 09:00 一則通知，文案同 iPhone；不主動要通知權限；重開機會重設；`billing/YearlyRenewalReminder.kt`。要部署後端與設服務帳戶 secret 才會生效 | `billing/MemberServerTest` |
| 後端：AI 驗證 Google Play 購買 | `Backend/supabase/functions/etftogo-ai/entitlement.ts` | Android 待跟上 | — |
| 評分邀請 | `Review/ReviewPrompt.swift` | Android 待跟上 | — |
| 新版本提醒（「有新版本」可關、「請更新存股獸」蓋住整個 App） | `AppVersionCheck`（iPhone 同時在寫）；後端 `Backend/supabase/20261216_etftogo_app_version.sql` | 程式完成（2026-12-16，`update/AppVersionCheck.kt`、`ui/update/AppUpdateViews.kt`；冷啟動與每次回前景檢查，伺服器最多每 6 小時問一次、答案存在手機；沒網路、逾時、錯誤、`null` 什麼都不顯示，只有存著的 minimum 高於這版時照樣蓋住；`--ui-testing` 不檢查）。後端 SQL 還沒套用到正式資料庫，套用前呼叫會失敗而不顯示；畫面還沒在手機上看過 | `update/AppVersionRulesTest`、`AppVersionCheckTest` |
| 當機回報、匿名使用統計（可關） | `Telemetry/*` | Android 待跟上 | — |
| 小工具預覽（除錯用） | `widgetPreview` | 完成（入口只在除錯版，跟 iPhone 一樣正式版沒有入口；萬一被開到，正式版也畫真的小工具樣子，不是「還在做」；真正的主畫面小工具見 6.11） | `game/WidgetSnapshotTests` |
| 規則核心：股息收成（iPhone 1.0.1，PR #20） | `Game/DividendHarvest.swift`（`claude/release-1.0.1`） | Android 待跟上 | — |
| 規則核心：定期定額連勝與回補（iPhone 1.0.1，PR #20） | `Game/DCAStreak.swift`（`claude/release-1.0.1`） | Android 待跟上 | — |
| 配息頁的股息收成區塊（iPhone 1.0.1） | `App/Harvest.swift`（`claude/release-1.0.1`） | 完成（`ui/dividends/DividendViews.kt` `HarvestSection`，用 core `DividendHarvest`） | `game/DividendHarvestTests` |
| 定投紀錄：連勝以買入紀錄計算、回補月份標「補」、本月是否已投入（iPhone 1.0.1） | `dcaHistory`（`DCAHistoryView.swift`） | 完成 | `game/DCAStreakTests`；`data/RecordFlowsTest` |
