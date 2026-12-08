# 面對面對戰：送審說明（草稿，2026-12-08）

**草稿，還沒給使用者看。送出前一定要先給使用者看並取得同意，才能貼進 App Store Connect 或 Google Play Console。**

依據：設計第 11 節（`docs/superpowers/specs/2026-12-08-face-to-face-battle-design.md`）。
附件：練習賽影片，CI 產出的 artifact `ETFToGo-practice-video`（`xcrun simctl io recordVideo` 錄的模擬器畫面，對手是程式內的假對手「小存」）。

---

## App Store（App Review Information 的 Notes）

### English

Face-to-face battle (new feature)

This version adds a face-to-face card battle for two people in the same place. One player taps "開房間" (Host a room) and the other taps "加入" (Join). The two phones connect over Bluetooth Low Energy, exchange a nickname and the five chosen cards, and then play the same battle replay the app already has.

- A real face-to-face battle needs two phones with Bluetooth turned on. The Bluetooth permission prompt appears the first time the feature is used.
- Bluetooth is used only to connect to a nearby phone. It is not used for location, and the app does not read the device location.
- No sign-in and no internet connection are needed for face-to-face battles. Data goes only between the two phones.
- To try the full flow with ONE device: from the lobby tap "對戰" on the daily card, then on the battle home tap "面對面對戰", then tap "跟小存練習" (Practice with Xiao Cun, our in-app opponent). The practice match runs the same screens and the same match logic (join, start, pick cards, ready, replay, result), does not use Bluetooth and does not ask for the Bluetooth permission. Practice matches give no rewards and are not recorded.
- Attached is a screen recording of a practice match, recorded on the iOS Simulator. The opponent in the recording is the in-app practice opponent, not a real second phone.
- The battle home opens without any cards, but "開房間", "加入" and "跟小存練習" are enabled only after at least 5 cards are collected. Opening an ETF detail page collects its card, so open at least 5 ETF detail pages first.
- 〔送出前請確認：主送審說明已附審查用的登入方式（App 啟動時會要求登入）〕
- The app is in Traditional Chinese only.

### 中文

面對面對戰（新功能）

這個版本新增兩個人在同一個地方玩的面對面卡牌對戰。一個人按「開房間」，另一個人按「加入」，兩支手機用藍牙低功耗（BLE）連線，交換暱稱和出戰的 5 張卡，然後播放 App 原本就有的對戰回放。

・真正的面對面對戰需要兩支手機、都開藍牙。第一次使用時才會跳出藍牙權限詢問。
・藍牙只用來連到旁邊的手機，不用來定位，App 也不會讀取手機的位置。
・面對面對戰不用登入、不用連網，資料只在兩支手機之間傳。
・審查時只有一支手機也能看到完整流程：從大廳每日卡上按「對戰」進入對戰首頁，按「面對面對戰」，再按「跟小存練習」。練習賽跑的是同樣的畫面和同一套對戰邏輯（加入、開打、挑牌、準備好了、回放、結果），不用藍牙，也不會要求藍牙權限。練習賽不給獎勵，也不會記錄。
・附上一段練習賽的螢幕錄影，是在 iOS 模擬器錄的。影片裡的對手是 App 內建的練習對手，不是真的第二支手機。
・對戰首頁不用卡就能打開，但「開房間」「加入」「跟小存練習」要收集 5 張以上的圖鑑卡才能按。打開一檔 ETF 的介紹頁就會收集到牠的卡，所以請先打開至少 5 檔。
・〔送出前請確認：主送審說明已附審查用的登入方式（App 啟動時會要求登入）〕
・App 只有繁體中文。

---

## Google Play（Play Console 的 App access / 審查說明）

草稿註記：Android 版的對戰（含面對面對戰）還沒做。等 Android 版做好、使用者用 iPhone 和 Android 手機互測通過之後，才依實際內容修改這一段。下面照設計第 11 節預先寫好。

Face-to-face battle (new feature)

Two players in the same place can play a card battle over Bluetooth Low Energy: one taps "開房間" (Host a room), the other taps "加入" (Join). The phones exchange a nickname and the five chosen cards, then play the battle replay.

- A real face-to-face battle needs two phones with Bluetooth turned on. On Android 12 and newer the app asks for the "Nearby devices" permission (scan, advertise, connect) the first time the feature is used. The scan permission is declared with neverForLocation: Bluetooth is used only to connect to a nearby phone, not to find the location of the device or the user. On Android 11 and older the system requires a location permission for BLE scanning; the app does not read the location.
- No sign-in and no internet connection are needed. Data goes only between the two phones.
- To try the full flow with ONE device: from the lobby tap "對戰" on the daily card, then on the battle home tap "面對面對戰", then tap "跟小存練習" (practice with the in-app opponent). It runs the same screens and match logic without Bluetooth or any permission prompt. Practice matches give no rewards and are not recorded.
- A screen recording of a practice match is attached (recorded on a simulator; the opponent is the in-app practice opponent, not a real second phone).
- The battle home opens without any cards, but "開房間", "加入" and "跟小存練習" are enabled only after at least 5 cards are collected; opening an ETF detail page collects its card, so open at least 5 first.
- 〔送出前請確認：主送審說明已附審查用的登入方式（App 啟動時會要求登入）〕
- 〔送出前請確認：上面的 Android 權限與行為，要對照實際出貨的 Android manifest 再檢查一次〕
- Some phones cannot host a room (hardware cannot act as a BLE peripheral); on those the "開房間" button is greyed out and says so, and the phone can still join a room.
- Phones without BLE can still install the app (uses-feature bluetooth_le is not required); they just cannot use face-to-face battle.
- The app is in Traditional Chinese only.

Data safety form: the "Nearby devices" permission needs its purpose written in the form (connect to a nearby phone for face-to-face battles). Ask the owner before submitting.
