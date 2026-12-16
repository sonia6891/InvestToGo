# 前 3 天全開，到期鎖住整個 App（硬付費牆）｜2026-12-08

> **長度改回 7 天（2026-12-17）**：老闆：「前七天功能全开，然后之后付费墙出来」。`MemberOpenInfo.days = 7`（iPhone 和 Android），
> 第 7 天跳最後一天的說明，第 8 天起付費牆；其他規則（不綁卡、到期鎖住整個 App、AI 工具不含、伺服器記起算日）照本文不變。
> Keychain／`noBackupFilesDir` 的紀錄只存起算時間、天數不存在紀錄裡，所以不用搬資料：還在 3 天裡的手機直接變成 7 天；
> 第一次打開已經過了 3 天、還不到 7 天的手機（TestFlight 測試者），更新後付費牆會拿掉，到滿 7 天再鎖。
> 以下「3 天」「第 4 天」保留做紀錄，現在分別是 7 天、第 8 天。

取代 `2026-11-22-member-open-7-days-design.md`（7 天全開、到期回到免費版）。

## 老闆的決定（2026-12-08，聊天）

- 「我要維持又上班了的，他們的方式直接扣款。」
- 「前三天功能全開，之後就直接扣款了。前三天功能全開，然後三天一到就跳方案頁就鎖起來了，就只有年訂閱跟綁卡就這樣子而已啦。」

照「又上班了」（`D:\Projects\meow-work-app`，`docs/superpowers/specs/2026-12-02-hard-paywall-design.md`）的做法：
試用是 App 自己的，不綁卡、不會自動扣款；時間到不訂閱就不能用；按訂閱，蘋果直接扣款。沒有 StoreKit 免費試用（introductory offer）。

## 規則

**3 天**
- `MemberOpenInfo.days = 3`：第一次打開起 3 × 24 小時，記在 Keychain（同一個項目 `ETFToGo.MemberOpen` / `seven-days`，名字不改：改了每支手機都會重新起算）。時鐘往回調不會重開（`latest`，照舊）。
- 這 3 天：所有功能、怪獸會員工具、全部外觀主題都打開（跟現在的 7 天一樣，`MembershipStore.has`）。AI 工具不在裡面（每次回答都要花錢，伺服器只認會員＋AI 的訂閱）。
- 已經用超過 3 天的手機（TestFlight 測試者）：更新後馬上鎖住。還沒上架，沒有真的使用者。

**到期鎖住（`MembershipStore.paywalled`）**
- 鎖住 = 這支手機的 3 天有開始時間、已經過了（`open.ended`，或用跟 `openNow` 一樣的即時時鐘判斷 `memberOpen.date >= end`）、時鐘沒有往回（`!open.clockBehind`），而且不是會員（`!isMember`）、不是示範會員（`!demoMember`），而且 StoreKit 已經回答過（`answered`；UI 測試 `--ui-testing` 不等）。
- 訂閱過又到期（退訂、退款）也一樣鎖住。
- 「沒有開始時間」不鎖：Keychain 還讀不到（手機開機後還沒解鎖）、Keychain 存不進去（極少見）、UI 測試沒給 `--member-open`、單元測試的 host。這幾種照舊（會員工具關著、其他照常），不能讓測試或讀不到 Keychain 的手機全部被鎖住。

**鎖住時看到什麼**
- `LaunchGate`（`App/ETFToGoApp.swift`）在開場動畫、新手引導、Face ID 鎖、登入（`AccountGate`）之後，用 `PaywallView` 取代 `RootView`。大廳、所有分頁、表單、通知都不在畫面上；資料一筆都不動。
- `PaywallView`：自己的 `NavigationStack { MemberView(lockedOut: true) }.appRoutes()`，帶 `PortfolioStore`、外觀主題環境。識別碼 `member-paywall`。
- `MemberView(lockedOut: true)`：
  - 最上面一張卡：「3 天全開結束了」「訂閱怪獸會員或會員＋AI，就能繼續使用存股獸。你的紀錄和設定都保留著，訂閱後馬上回來。」（識別碼 `member-paywall-card`）
  - 方案卡、月繳／年繳（照舊預設年繳）、購買、恢復購買、條款、隱私權照舊。
  - 不顯示：3 天的橫幅、會員工具清單、AI 工具清單；「外觀」那一列不能點進去。
  - 多一區「帳號與資料」（識別碼 `member-paywall-account`、`member-paywall-backup`）：帳號（登出、刪除帳號、管理訂閱：`AppRoute.account`），匯出備份（`AppRoute.backup`）。Apple 5.1.1(v) 要求一定找得到刪除帳號。
- 買到了（`owned` 變了）→ `paywalled` 變 false → 回到大廳。
- `LaunchGate` 自己在回到前景時叫 `MembershipStore.shared.refreshOpen()`（`RootView` 不在時它那段不會跑）。3 天結束的那一刻照舊由 `scheduleOpenTurn` 叫醒。
- 評分提示（`reviewReady`）在鎖住時不問。

**提示**
- 第 1 天：一次，說 3 天開始、何時結束、不用綁卡、不會自動扣款、3 天後要訂閱才能繼續用、資料都會留著。
- 最後一天（第 3 天）：一次（取代原本第 5 天那則；rawValue 沿用 `"day5"`，已看過的紀錄不會重跳），說明天這個時間以後要訂閱才能繼續用，按鈕「看看方案」。
- 原本到期後的「總結」和 3 天後的「再考慮」都拿掉：到期直接是付費牆。
- 大廳橫幅、會員頁的 3 天卡照舊，數字跟著 `days`；不說「免費版」。

**會員頁沒有免費版了**
- 比較表拿掉「免費」那一欄；「記帳・配息・圖鑑・對戰」兩個方案都有。標題改成只算付費方案。
- 拿掉「免費版也能一直用…」那一行。
- `openEnds`：「到 {end} 結束；不用綁卡，到期後要訂閱才能繼續使用。」

## 不做的事

- 不開 StoreKit 免費試用，不改 App Store Connect 的方案（月繳、年繳都照舊在賣，頁面預設年繳）。
- 提醒（定期定額、配息、除息）照常響，點進來看到付費牆。到價提醒本來就只給會員。
- 不加遠端開關。

## 測試

- PocketCore：第 1–3 天開、第 4 天結束；最後一天提示在第 3 天；沒有 ended／again。
- MembershipStore：第 4 天 `paywalled`；會員、示範會員、沒有開始時間、時鐘往回、StoreKit 還沒回答都不鎖；在兩次 refresh 中間到期也鎖。
- UI：`--member-open 2` 橫幅「還剩 2 天」；`--member-open 4` 看到 `member-paywall`、`member-buy`、`member-paywall-account`，看不到大廳；`--member-open 4 --open backtest` 一樣是付費牆。
