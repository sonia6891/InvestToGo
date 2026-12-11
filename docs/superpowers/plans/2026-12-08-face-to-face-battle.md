# 面對面對戰（藍牙）實作計畫

> **給代理執行者：** 必須搭配 superpowers:subagent-driven-development（建議）或 superpowers:executing-plans，逐項執行。步驟用核取方塊（`- [ ]`）追蹤。

**目標：** 兩支手機用藍牙低功耗（BLE）直接對戰，不經過伺服器；另有「跟小存練習」，一支手機就能走完流程。

**架構：**
- 協定全部放在 PocketCore，不碰藍牙、不讀時鐘，Linux 也能測：
  - 牌組的標準寫法、信封、種子、對戰編號
  - 訊息與切塊
  - 狀態機 `FaceToFaceMatch`
- App 端由 `FaceToFaceSession` 把狀態機接到一條 `NearbyLink`。這條連線有三種實作：
  - CoreBluetooth（真的藍牙）
  - 記憶體版（測試、`--demo-nearby`）
  - 練習賽的假對手小存（另一端跑同一套狀態機）
- 戰鬥規則、回放、獎勵沿用現有程式。

**技術：** Swift 5／SwiftUI（iOS 18）、CoreBluetooth、PocketCore 自帶的 `SHA256Digest`；向量產生器用 Python 3 標準庫 `hashlib`。

**設計：** `docs/superpowers/specs/2026-12-08-face-to-face-battle-design.md`（以下簡稱「設計」；數字和文字一律照它）

**分支：** `claude/face-to-face-battle-design`（從 `claude/complete-app` 切出）

## 共通限制

- **本機沒有 Swift 編譯器。**
  - PocketCore 由 CI 的 Linux 工作跑 `swift test --package-path PocketCore`；App 由 macOS 工作編譯、跑單元測試和 UI 測試（`.github/workflows/native-ui.yml`，手動觸發）。
  - 每項工作照順序「先寫測試、再寫程式」，在本機 commit，但**不在本機跑**。
  - 全部做完才推送一次、跑一次 CI（任務 10）。每次 CI 都要花錢。
  - 照計畫裡的宣告逐字寫，不要自創名字，力求一次編得過。
- PocketCore 只能 `import Foundation`，不准用 `hashValue`。
- App 程式不寫 `import PocketCore`；App 測試用 `@testable import ETFToGo`，PocketCore 測試用 `@testable import PocketCore`。
- 所有文字用台灣繁體中文。畫面上的訊息逐字照設計 5.8 節。名詞用「外觀主題」，不用「皮膚」。
- 新畫面一律穿外觀主題（`Page`、`SkinCard`、`SkinButtonStyle`、`.skinFont`），寫法跟 `BattleHomeView` 一樣。
- 不改後台：不動 Supabase、不動 `etftogo-battle`。
- 不推送、不送審、不碰 App Store Connect。只有任務 10 推送一次。
- 隱私權政策的新句子要先給使用者看，同意後才發布（任務 9）。
- 協定的固定值（Android 會共用，寫死，不准改）：
  - 協定版本：`1`
  - 服務 UUID：`886F7732-DA90-4D80-91F7-67875D9CF5D6`
  - 「給房間」特徵 UUID：`6A4C0C44-37F6-4F2D-8770-A7436E189C12`
  - 「給加入者」特徵 UUID：`EF8D3505-EDAF-4C0B-9B13-2F897F1B120E`
  - 開牌逾時：30 秒
  - 一則訊息最長：16,384 位元組

## 審查重點

規格沒寫明、但最可能出問題的五種情況，以及預期的行為。每一條都在負責的任務裡加了測試：

1. **對方送來超長的長度前綴**（例如宣稱 4 GB）：要結束這場，不能先配置記憶體或一直等下去。測試在任務 2。
2. **同一則訊息收到兩次**（藍牙重送），例如兩次 `commit` 或兩次 `reveal`：當成順序錯誤結束這場；如果已經記錄了，也不能重複記錄或重複發獎勵。測試在任務 4、5。
3. **對方傳來的暱稱是空字串、超長或含不雅字**：顯示成「對手」，紀錄裡也存「對手」。測試在任務 5。
4. **開牌期間 App 切到背景再回來**：連線已斷，要顯示「連線中斷了，這場不算」，不能卡在「對方準備好了」。測試在任務 5（模擬斷線）。
5. **還沒收集滿 5 張卡就開房間**：要在開房間前就擋下（沿用 `BattleText.collectMore`），不能連上了才發現挑不出牌。測試在任務 7（UI）。

---

## 檔案結構

| 檔案 | 新增／修改 | 負責 |
|---|---|---|
| `PocketCore/Sources/PocketCore/Game/FaceToFace.swift` | 新增 | 固定值、牌組標準寫法、信封、種子、對戰編號、nonce 檢查 |
| `PocketCore/Sources/PocketCore/Game/FaceToFaceMessage.swift` | 新增 | 訊息型別、JSON 編解碼、切塊與組回 |
| `PocketCore/Sources/PocketCore/Game/FaceToFaceMatch.swift` | 新增 | 狀態機 |
| `PocketCore/Sources/PocketCore/Game/Battle.swift` | 修改 | `BattleKind`、`BattleRecord.kind` |
| `PocketCore/Sources/PocketCore/Game/GameState.swift` | 修改 | `faceToFaceNickname` |
| `PocketCore/Sources/PocketCore/Sync/SyncPayload.swift` | 修改 | 合併 `faceToFaceNickname` |
| `Scripts/face_to_face_vectors.py` | 新增 | 產生共用測試向量（獨立於 Swift 的第二份實作） |
| `SharedFixtures/face-to-face/vectors.json` | 新增 | 共用測試向量（Android 共用） |
| `PocketCore/Tests/PocketCoreTests/FaceToFaceTests.swift` | 新增 | 任務 1–3 的測試 |
| `App/Battle/Nearby/NearbyLink.swift` | 新增 | 連線介面、事件型別 |
| `App/Battle/Nearby/MemoryNearbyLink.swift` | 新增 | 記憶體版連線（成對） |
| `App/Battle/Nearby/PracticeOpponent.swift` | 新增 | 假對手小存（練習賽、`--demo-nearby`） |
| `App/Battle/Nearby/FaceToFaceSession.swift` | 新增 | 接起連線和狀態機、逾時、暱稱、記錄 |
| `App/Battle/Nearby/BluetoothNearbyLink.swift` | 新增 | CoreBluetooth 實作 |
| `App/Battle/Nearby/FaceToFaceViews.swift` | 新增 | 面對面對戰的畫面 |
| `App/Battle/DeckSlotsEditor.swift` | 新增 | 從 `DeckBuilderView` 抽出的挑牌區 |
| `App/Battle/DeckBuilderView.swift` | 修改 | 改用 `DeckSlotsEditor` |
| `App/Battle/BattleReplayView.swift` | 修改 | 可以直接給一場紀錄；面對面與練習賽的結尾按鈕 |
| `App/Battle/BattleHomeView.swift` | 修改 | 入口；紀錄列的「面對面」標籤 |
| `App/Battle/NicknameSheet.swift` | 修改 | 只存在手機上的模式 |
| `App/HomeScreens.swift`、`App/Lobby/Feature.swift` | 修改 | 路由 `faceToFace` |
| `project.yml` | 修改 | 藍牙使用說明 |
| `Tests/FaceToFaceSessionTests.swift` | 新增 | 任務 5 的測試 |
| `Tests/InfoPlistKeysTests.swift` | 修改 | 檢查藍牙 key |
| `UITests/FaceToFaceUITests.swift` | 新增 | 任務 7 的 UI 測試與截圖 |
| `.github/workflows/native-ui.yml` | 修改 | 錄練習賽影片 |
| `docs/2026-12-07-battle-guide.md` | 修改 | 面對面對戰說明 |

---

### 任務 1：牌組標準寫法、信封、種子、共用向量

**檔案：**
- 新增：`PocketCore/Sources/PocketCore/Game/FaceToFace.swift`
- 新增：`Scripts/face_to_face_vectors.py`
- 新增：`SharedFixtures/face-to-face/vectors.json`
- 新增：`PocketCore/Tests/PocketCoreTests/FaceToFaceTests.swift`

**介面：**
- 用到：`DeckCard`、`StatAllocation`、`DexSeries.key`（`Battle.swift`）；`SHA256Digest.hash(_ data: Data) -> [UInt8]`（`Support/SHA256.swift`）
- 提供：
```swift
enum FaceToFace {
    static let protocolVersion = 1
    static let serviceUUID = "886F7732-DA90-4D80-91F7-67875D9CF5D6"
    static let toHostUUID = "6A4C0C44-37F6-4F2D-8770-A7436E189C12"
    static let toGuestUUID = "EF8D3505-EDAF-4C0B-9B13-2F897F1B120E"
    static let revealTimeout: TimeInterval = 30
    static let maxMessageBytes = 16_384
    static func canonical(_ deck: [DeckCard]) -> String
    static func commitment(deck: [DeckCard], nonce: String) -> String      // 64 個小寫十六進位字元
    static func digest(nonceA: String, nonceB: String) -> String           // 64 個小寫十六進位字元
    static func seed(nonceA: String, nonceB: String) -> String             // digest 的前 16 個字元
    static func battleID(nonceA: String, nonceB: String) -> String        // "f2f-" + digest 的第 17–48 個字元
    static func isNonce(_ text: String) -> Bool                            // 剛好 64 個小寫十六進位字元
    static func hex(_ bytes: [UInt8]) -> String
    static func roomCode(_ text: String) -> Bool                           // 剛好 4 個 ASCII 數字
}
```

- [ ] **步驟 1：寫向量產生器 `Scripts/face_to_face_vectors.py`**
  - 只用標準庫（`hashlib`、`json`）。照設計 5.5 節的字串逐字實作：
    - 標準寫法：`code,order,seriesKey,level,atk,def,hp,spd,lv10`，`lv10` 沒有就寫 `-`，5 張依 `order` 排好後用 `;` 連起來。
    - 信封：`SHA256("etftogo-f2f-v1|commit|" + nonce + "|" + canonical)`
    - `d`：`SHA256("etftogo-f2f-v1|seed|" + nonceA + "|" + nonceB)`
    - 種子：`d[0:16]`
    - 對戰編號：`"f2f-" + d[16:48]`
  - 輸出 `SharedFixtures/face-to-face/vectors.json`，內容如下：
```json
{"version":1,"cases":[{"name":"…","deckA":[…DeckCard JSON…],"deckB":[…],"nonceA":"…","nonceB":"…",
  "canonicalA":"…","canonicalB":"…","commitA":"…","commitB":"…","digest":"…","seed":"…","battleID":"…"}],
 "frames":[…任務 2 加…]}
```
  - 至少三組：
    1. `Battle.demoDeckA` 對 `Battle.demoDeckB`；nonceA 是 64 個 `0`，nonceB 是 64 個 `f`。
    2. 一副有練過的牌組：包含 level 10、`alloc` 有值、`lv10` 是 `"boost"`、亂序輸入（`order` 不照順序）；nonce 用 `hashlib.sha256(b"a").hexdigest()` 和 `hashlib.sha256(b"b").hexdigest()`。
    3. 同一副牌組、只差一個 nonce 字元，用來證明信封不同。

- [ ] **步驟 2：執行產生器**

  執行：`python Scripts/face_to_face_vectors.py`
  預期：寫出 `SharedFixtures/face-to-face/vectors.json`；再跑一次檔案內容不變（`git diff --stat` 為空）。

- [ ] **步驟 3：寫失敗的測試 `FaceToFaceTests.swift`（第一部分）**
```swift
func testVectorsMatch() throws        // 讀 Fixtures.data("face-to-face/vectors.json")；每組的 canonical、commitment、digest、seed、battleID 都相等
func testCanonicalSortsByOrder()      // 把 demoDeckA 反轉後，canonical 不變
func testCanonicalWritesNoChoiceAsDash() // demoDeckA 的 canonical 以 "0050,1,marketCap,1,0,0,0,0,-;" 開頭
func testSeedIsReadableByBattle()     // Battle.seed(hex: FaceToFace.seed(nonceA:nonceB:)) != nil
func testBattleIDIsTheSameOnBothPhones() // battleID 只依 nonceA、nonceB 決定，"f2f-" 開頭，總長 36
func testNonceShape()                 // 64 個 "a" → true；63 個 → false；大寫 → false；有 "g" → false
func testRoomCode()                   // "4821" → true；"482" → false；"48a1" → false；全形「４８２１」→ false
```

- [ ] **步驟 4：在 `FaceToFace.swift` 實作上述介面**

  用 `SHA256Digest.hash(Data(text.utf8))`。`StatAllocation` 的四個欄位依 atk、def、hp、spd 的順序寫。

- [ ] **步驟 5：Commit**
```bash
git add Scripts/face_to_face_vectors.py SharedFixtures/face-to-face PocketCore/Sources/PocketCore/Game/FaceToFace.swift PocketCore/Tests/PocketCoreTests/FaceToFaceTests.swift
git commit -m "feat(battle): face-to-face commitments, seed and shared vectors"
```

### 任務 2：訊息與切塊

**檔案：**
- 新增：`PocketCore/Sources/PocketCore/Game/FaceToFaceMessage.swift`
- 修改：`Scripts/face_to_face_vectors.py`、`SharedFixtures/face-to-face/vectors.json`（加上 `frames`）
- 修改：`PocketCore/Tests/PocketCoreTests/FaceToFaceTests.swift`

**介面：**
- 用到：`DeckCard` 的 JSON 格式（`Codable`）、`BattleSide`
- 提供：
```swift
enum FaceToFaceMessage: Equatable {
    case hello(version: Int, nickname: String)
    case start
    case commit(hash: String)
    case reveal(deck: [DeckCard], nonce: String)
    case result(winner: BattleSide, winsA: Int, winsB: Int)
    case again, bye, busy
    func encoded() -> Data                      // JSON；key 照設計 5.4：t、v、nick、h、deck、n、w、wa、wb
    static func decode(_ data: Data) -> FaceToFaceMessage?   // 看不懂（缺欄位、未知的 t、型別不對）就回傳 nil
}
enum FaceToFaceFraming {
    static func chunks(_ message: Data, size: Int) -> [Data]  // 4 位元組 big-endian 長度 + 內容，切成每塊最多 size 位元組；size 小於 5 時當成 20
}
struct FaceToFaceReassembler {
    enum Failure: Error, Equatable { case tooLong }
    mutating func append(_ chunk: Data) throws -> [Data]      // 回傳這次組好的完整訊息（可能 0、1 或多則）
}
```

- [ ] **步驟 1：產生器加 `frames`**
  - 加兩組：`hello`（暱稱「小存」）的 JSON 分別切成 20 和 185 位元組一塊，每塊寫成十六進位字串。
  - JSON 的 key 順序：照 `t` 開頭，其餘照設計表格的順序。
  - 執行 `python Scripts/face_to_face_vectors.py`。

- [ ] **步驟 2：寫失敗的測試**
```swift
func testEveryMessageRoundTrips()         // 8 種訊息 encoded → decode 相等
func testHelloWireFormat()                // decode(#"{"t":"hello","v":1,"nick":"小存"}"#) == .hello(version: 1, nickname: "小存")
func testUnknownMessageIsNil()            // {"t":"dance"}、{"t":"commit"}（缺 h）、非 JSON → nil
func testFramesMatchVectors()             // 把 vectors 的 frames 依序丟進 Reassembler，得到一則 hello；chunks(…, size: 20) 的切法跟向量一樣
func testChunksAtTwentyAndAtMTU()         // 一則 reveal 用 20 和 185 位元組切，組回後相等
func testExactlyFullChunk()               // 內容長度讓最後一塊剛好滿
func testTwoMessagesInOneChunk()          // 兩則訊息黏在同一塊裡 → 回傳兩則
func testOversizedLengthIsRefused()       // 長度前綴 0xFFFFFFFF → throws .tooLong，而且不會配置那麼大的記憶體（審查重點 1）
```
  `.tooLong` 的界線：長度大於 `FaceToFace.maxMessageBytes` 就丟出。

- [ ] **步驟 3：實作**

  `decode` 先用 `JSONSerialization` 讀出 `t`，再依類型讀欄位。`deck` 用 `JSONDecoder` 解成 `[DeckCard]`。

- [ ] **步驟 4：Commit**
```bash
git commit -am "feat(battle): face-to-face messages and framing"
```
（新檔先 `git add`。）

### 任務 3：紀錄種類、手機上的暱稱、同步合併

**檔案：**
- 修改：`PocketCore/Sources/PocketCore/Game/Battle.swift`（`BattleRecord` 和它的 `init(from:)`）
- 修改：`PocketCore/Sources/PocketCore/Game/GameState.swift`（欄位、`CodingKeys`、`init(from:)`）
- 修改：`PocketCore/Sources/PocketCore/Sync/SyncPayload.swift`（`combined`）
- 測試：`PocketCore/Tests/PocketCoreTests/BattleRewardTests.swift`、`GameMergeTests.swift`、`GameStateTests.swift`

**介面：**
- 提供：
  - `enum BattleKind: String, Codable { case cloud, faceToFace, practice }`
  - `BattleRecord.kind: BattleKind = .cloud`（放在 `seen` 前面，memberwise init 有預設值，現有呼叫不用改）
  - `GameState.faceToFaceNickname: String? = nil`
- 規則：
  - `BattleRecord` 解碼時用 `(try? c.decodeIfPresent(BattleKind.self, forKey: .kind)) ?? .cloud`。讀不到或是未知的值，都當 `cloud`。
  - `GameState` 用 `try c.decodeIfPresent(String.self, forKey: .faceToFaceNickname)`。
  - 合併：`g.faceToFaceNickname = a.faceToFaceNickname ?? b.faceToFaceNickname`（這支手機的優先，跟 `habit` 一樣）。（設計 5.7 已寫明。）
  - `practice` 的紀錄永遠不進 `battleHistory`（由任務 5 的 session 保證）。

- [ ] **步驟 1：寫失敗的測試**
```swift
// BattleRewardTests
func testOldRecordReadsAsCloud()                      // 沒有 kind 的 JSON → .cloud
func testUnknownKindReadsAsCloud()                    // "kind":"teleport" → .cloud
func testFaceToFaceSharesTheDailyTrainingCap()        // 同一天 3 場 cloud 之後，1 場 faceToFace 的 reward.training == 0
func testFaceToFaceSharesTheDailyCoinCap()            // 5 場 cloud 勝之後，faceToFace 勝 reward.coins == 0
// GameStateTests
func testFaceToFaceNicknameRoundTripsAndDefaultsToNil()
// GameMergeTests
func testFaceToFaceNicknamePrefersThisPhone()         // a 是 "阿明"、b 是 "小存" → "阿明"；a 是 nil → "小存"
func testMergedHistoryKeepsTheKind()                  // 合併後 faceToFace 紀錄的 kind 不變
```

- [ ] **步驟 2：實作上述三處修改**

- [ ] **步驟 3：Commit**
```bash
git commit -am "feat(battle): record kind and the phone's own battle nickname"
```

### 任務 4：狀態機 `FaceToFaceMatch`

**檔案：**
- 新增：`PocketCore/Sources/PocketCore/Game/FaceToFaceMatch.swift`
- 修改：`PocketCore/Tests/PocketCoreTests/FaceToFaceTests.swift`

**介面：**
- 用到：任務 1、2；`Battle.isValid`、`Battle.simulate`、`Battle.seed(hex:)`、`BattleRecord`；`BattleKind`（任務 3）
- 提供：
```swift
enum FaceToFaceFailure: Equatable { case versionMismatch, protocolError, deckMismatch, disconnected, opponentLeft, busy }

struct FaceToFaceMatch {
    enum Phase: Equatable {
        case greeting          // 已連上，等對方的 hello
        case confirming        // 看到對方暱稱，等雙方按「開打」
        case picking           // 挑牌中
        case committed         // 自己按了「準備好了」
        case finished          // 雙方開牌都通過，record 已有值
        case failed(FaceToFaceFailure)
    }
    init(side: BattleSide, nickname: String, kind: BattleKind, opponentName: @escaping (String) -> String)
    private(set) var phase: Phase
    private(set) var opponentNickname: String?     // 已經過 opponentName 處理
    private(set) var opponentStarted: Bool
    private(set) var opponentReady: Bool            // 收到對方的 commit
    private(set) var record: BattleRecord?          // finished 之後一直保留，直到 again
    private(set) var resultMismatch: Bool
    mutating func connected() -> [FaceToFaceMessage]                              // [.hello]
    mutating func tapStart() -> [FaceToFaceMessage]
    mutating func ready(deck: [DeckCard], nonce: String, now: Date) -> [FaceToFaceMessage]
    mutating func receive(_ message: FaceToFaceMessage, now: Date) -> [FaceToFaceMessage]
    mutating func tapAgain() -> [FaceToFaceMessage]                                // 回到 picking，清掉這場的 nonce 和信封
    mutating func leave() -> [FaceToFaceMessage]                                   // [.bye]
    mutating func disconnected()                                                   // finished 時不變；其他階段 → failed(.disconnected)
}
```
- 規則（設計 5.4–5.6）：
  - 雙方都收到 `start`（自己按了，也收到對方的）才進 `picking`。
  - 雙方都 commit 之後，A 送出 `reveal`；B 收到 A 的 `reveal` 並檢查通過，才送出自己的 `reveal`。
  - 開牌檢查依序是 `Battle.isValid`，然後重算信封比對。
  - 雙方開牌都通過就 `simulate`，產生 `BattleRecord`：`id` 用 battleID、`playedAt` 用 now、`seed` 用 seed、`kind` 用 init 傳進來的值、`opponent` 用 `opponentNickname`。然後進 `finished`，並送出 `.result`。
  - 收到對方的 `result` 跟自己的不同 → `resultMismatch = true`，紀錄保留。
  - 收到 `busy` → `failed(.busy)`；收到 `bye` → `failed(.opponentLeft)`（`finished` 時收到 `bye` 也保留 record）。
  - 其他不在預期中的訊息 → `failed(.protocolError)`，回傳 `[]`。

- [ ] **步驟 1：寫失敗的測試**（用一個測試輔助函式 `exchange(_ a: inout FaceToFaceMatch, _ b: inout FaceToFaceMatch, …)`，把一方的輸出送給另一方，直到雙方都沒有訊息要送）
```swift
func testHappyPathBothRecordTheSameBattle()   // 同一個 id、相反的 mySide、同樣的 winner／winsA／winsB；用 demo 牌組加 vectors 第 1 組的 nonce 時，seed 等於向量的 seed
func testRematchGivesANewBattle()             // tapAgain 之後再打一場：新的 id，兩場的 record 都對
func testHostNeverRevealsBeforeGuestCommits() // A 已 ready、B 還沒 → A 的所有輸出裡沒有 .reveal
func testGuestRevealsOnlyAfterCheckingHost()  // A 的 reveal 被竄改（換一張卡）→ B 進 failed(.deckMismatch)，B 的輸出裡沒有 .reveal
func testEarlyRevealIsAProtocolError()        // 還沒 commit 就收到 reveal → failed(.protocolError)
func testDuplicateCommitIsAProtocolError()    // 審查重點 2
func testDuplicateRevealAfterFinishKeepsTheRecord() // finished 後又收到 reveal → phase 仍是 finished，record 不變（審查重點 2）
func testInvalidDeckIsRefused()               // 6 張、重複卡、level 2 但 alloc 總和 3 → .deckMismatch
func testVersionMismatch()                    // 收到 hello(version: 2) → failed(.versionMismatch)
func testDisconnectBeforeRevealRecordsNothing()
func testDisconnectAfterFinishKeepsTheRecord()
func testGuestRecordsEvenIfItsRevealIsLost()  // B 的 reveal 沒送到 A：B 是 finished，A 在 disconnected 之後是 failed(.disconnected)（設計 5.6 第 5 點）
func testResultMismatchIsFlagged()            // 收到不同的 .result → resultMismatch == true，record 仍在
func testBusyAndBye()
```

- [ ] **步驟 2：實作 `FaceToFaceMatch`**

  每個 phase 裡能接受哪些訊息，寫成一個 `switch (phase, message)`，其他組合一律當 `protocolError`。

- [ ] **步驟 3：Commit**
```bash
git commit -m "feat(battle): face-to-face match state machine"
```

### 任務 5：連線介面、記憶體連線、假對手、`FaceToFaceSession`

**檔案：**
- 新增：`App/Battle/Nearby/NearbyLink.swift`、`MemoryNearbyLink.swift`、`PracticeOpponent.swift`、`FaceToFaceSession.swift`
- 新增：`Tests/FaceToFaceSessionTests.swift`

**介面：**
- 用到：任務 1–4；`BattleService.keep(_:store:)`、`BattleService.nickname`、`BattleService.loadNickname()`；`NicknameRules.problem(_:)`、`NicknameRules.fold(_:)`；`PortfolioStore.updateGame`；`AccountStore.simulatedLaunch()`；`Battle.demoDeckB`
- 提供：
```swift
enum NearbyRadio: Equatable { case unknown, on, off, unauthorized, unsupported }
struct NearbyRoom: Identifiable, Equatable { let id: String; let code: String; let signal: Int }
enum NearbyEvent: Equatable {
    case radio(NearbyRadio), rooms([NearbyRoom]), cannotHost, connected, received(Data), disconnected
}
@MainActor protocol NearbyLink: AnyObject {
    var onEvent: ((NearbyEvent) -> Void)? { get set }
    func host(roomCode: String)
    func browse()
    func join(_ room: NearbyRoom)
    func send(_ message: Data)        // 一則完整訊息；切塊由實作負責
    func close()
}
@MainActor final class MemoryNearbyLink: NearbyLink {
    static func pair() -> (host: MemoryNearbyLink, guest: MemoryNearbyLink)
    var dropOutgoing: Bool            // 之後送出的訊息全部丟掉（模擬最後一則沒送到）
    func cut()                        // 雙方都收到 .disconnected
    func inject(_ data: Data)         // 讓對方收到任意位元組
}
@MainActor final class PracticeOpponent {
    static let nickname = "小存"
    /// 另一端跑一個 FaceToFaceMatch：收到 hello 回 hello、收到 start 回 start、自己收到 commit 時馬上用 Battle.demoDeckB commit
    init(link: MemoryNearbyLink, side: BattleSide, nonce: @escaping () -> String)
}
@MainActor final class FaceToFaceSession: ObservableObject {
    enum Mode: Equatable { case host, guest, practice }
    enum Screen: Equatable { case idle, hosting(code: String), browsing, confirming, picking, waiting, replay(BattleRecord), failed(String) }
    @Published private(set) var screen: Screen
    @Published private(set) var radio: NearbyRadio
    @Published private(set) var rooms: [NearbyRoom]
    @Published private(set) var opponent: String?
    @Published private(set) var opponentReady: Bool
    @Published private(set) var resultMismatch: Bool
    @Published private(set) var canHost: Bool
    init(mode: Mode, link: NearbyLink, nickname: String, store: PortfolioStore, service: BattleService = .shared,
         now: @escaping () -> Date = Date.init, nonce: @escaping () -> String = FaceToFaceSession.randomNonce,
         revealTimeout: TimeInterval = FaceToFace.revealTimeout, roomCode: @escaping () -> String = FaceToFaceSession.randomRoomCode)
    func begin()                      // host：host(roomCode)；guest：browse()；practice：開始跟小存連線
    func join(_ room: NearbyRoom)
    func start()
    func ready(deck: [DeckCard])
    func again()
    func leave()
    nonisolated static func randomNonce() -> String     // SecRandomCopyBytes 32 位元組 → FaceToFace.hex
    nonisolated static func randomRoomCode() -> String  // "0000"…"9999"
    nonisolated static func opponentName(_ raw: String) -> String   // 合規則 → NicknameRules.fold；不合 → "對手"
    static func myNickname(service: BattleService, game: GameState) -> String?   // service.nickname ?? game.faceToFaceNickname
    static func link(for mode: Mode, arguments: [String]) -> NearbyLink          // practice 或（模擬啟動 + --demo-nearby）→ 記憶體版加小存；其他 → BluetoothNearbyLink（任務 8）
}
```
- 行為：
  - **記錄與獎勵**：狀態機進 `finished` 時，`kind == .faceToFace` 才呼叫 `service.keep(record, store:)`；練習賽不記錄。之後 `screen = .replay(record)`。
  - **逾時**：雙方 commit 之後 `revealTimeout` 秒內沒有進 `finished`，就當斷線。
  - **螢幕不熄**：`begin()` 時 `UIApplication.shared.isIdleTimerDisabled = true`，`leave()` 和 `deinit` 時改回 false。
  - **錯誤文字**：`failed` 對應的文字逐字照設計 5.8 節，常數放在 `BattleText`（`BattleParts.swift`），名字用 `f2f` 開頭，例如 `BattleText.f2fBluetoothOff`。
  - **結果對不上**：`resultMismatch` 變成 true 時，送一筆 Sentry：`CrashReporting.capture(FaceToFaceResultMismatch(version: FaceToFace.protocolVersion), context: "face-to-face", offline: false)`。`struct FaceToFaceResultMismatch: Error { let version: Int }` 宣告在 `FaceToFaceSession.swift`，只帶版本號，不帶暱稱或牌組（設計 5.6）。
  - **暱稱快取**：只要 `service.nickname` 有值，就寫進 `game.faceToFaceNickname`，離線時也能用雲端暱稱。
  - **測試與 `--demo-nearby` 的 nonce**：模擬啟動時 nonce 固定（A 用 64 個 `0`、B 用 64 個 `f`），截圖才會穩定；正式版用 `randomNonce`。

- [ ] **步驟 1：寫失敗的測試 `Tests/FaceToFaceSessionTests.swift`**（兩個 session 接 `MemoryNearbyLink.pair()`，各用一個記憶體 `PortfolioStore`，`BattleService` 用 `MemoryBattleBackend`）
```swift
func testBothPhonesRecordTheSameFaceToFaceBattle()   // 兩邊的 battleHistory.first?.id 相同、kind == .faceToFace、mySide 相反
func testRewardIsPaidOnceEvenIfReceivedTwice()       // 同一個 record 再 keep 一次 → coins 不變（審查重點 2）
func testPracticeRecordsNothing()                    // practice 打完：battleHistory 是空的、coins 不變，screen 是 .replay
func testOpponentNameFilter()                        // ""、11 個字、不雅字 → "對手"；"小存" → "小存"（審查重點 3）
func testOpponentRecordUsesFilteredName()            // 對方送不雅字暱稱 → record.opponent == "對手"
func testDisconnectWhileWaitingShowsTheMessage()     // commit 後 cut() → screen == .failed(BattleText.f2fDisconnected)（審查重點 4）
func testRevealTimeout()                             // dropOutgoing 讓對方收不到；revealTimeout 0.1 秒 → .failed(BattleText.f2fDisconnected)
func testGuestRecordsWhenItsLastMessageIsLost()      // B 的 reveal 被丟掉：B 有紀錄、A 沒有
func testNicknamePrefersCloud()                      // service 有 "阿明"、game 有 "小存" → "阿明"，而且 game.faceToFaceNickname 被更新成 "阿明"
func testGarbageBytesEndTheMatch()                   // inject(Data([0xFF])) → .failed(BattleText.f2fBroken)
```

- [ ] **步驟 2：依序實作 `NearbyLink.swift`、`MemoryNearbyLink.swift`、`PracticeOpponent.swift`、`FaceToFaceSession.swift`**

  `MemoryNearbyLink` 用 `Task { @MainActor in … }` 非同步送出，模擬真的連線順序。

- [ ] **步驟 3：Commit**
```bash
git commit -m "feat(battle): face-to-face session over an in-memory link, practice opponent"
```

### 任務 6：挑牌區抽出來；回放可以直接給一場紀錄

**檔案：**
- 新增：`App/Battle/DeckSlotsEditor.swift`
- 修改：`App/Battle/DeckBuilderView.swift`、`App/Battle/BattleReplayView.swift`

**介面：**
- 提供：
```swift
struct DeckSlotsEditor: View {
    init(slots: Binding<[String]>, candidates: [Fund], game: GameState, series: @escaping (String) -> DexSeries)
}
enum ReplayEnding { case cloud, faceToFace(again: () -> Void, leave: () -> Void), practice(again: () -> Void, leave: () -> Void) }
// BattleReplayView 新增：
init(record: BattleRecord, ending: ReplayEnding)
// 原本的 init(id:) 保留，等於 source = .stored(id)、ending = .cloud
```
- 規則：
  - `DeckSlotsEditor` 是 `DeckBuilderView` 現有的牌組格子、我的卡列表、上下箭頭搬過去的。accessibility id（`deck-card-<code>` 等）完全不變。
  - `DeckBuilderView` 只留送出、暱稱、挑戰碼的部分。
  - `BattleReplayView` 用 `private enum Source { case stored(String), given(BattleRecord) }` 讀紀錄。
  - `.faceToFace` 的結尾：「再打一場」（`f2f-again`）和「離開」（`f2f-leave`），取代「回對戰首頁」。
  - `.practice` 的結尾多一行「練習賽不算獎勵」（`f2f-practice-note`），按鈕是「再練一場」（`f2f-again`）和「離開」（`f2f-leave`）。
  - `markSeen` 只對 `stored` 有作用。面對面那場由 session 的 `keep` 存進紀錄後，回放會用 `given` 顯示，所以 session 記錄後要立刻呼叫 `store.updateGame { $0.markBattleSeen(id) }`，大廳才不會留下紅點（設計 5.6）。

- [ ] **步驟 1：搬移，不改行為**

  現有的 `BattleUITests` 就是這一步的測試，不新增測試。

- [ ] **步驟 2：加上 `ReplayEnding` 和 `init(record:ending:)`**

- [ ] **步驟 3：Commit**
```bash
git commit -m "refactor(battle): deck slots editor and replay from a given record"
```

### 任務 7：畫面、入口、示範參數、UI 測試、截圖、練習賽影片

**檔案：**
- 新增：`App/Battle/Nearby/FaceToFaceViews.swift`、`UITests/FaceToFaceUITests.swift`
- 修改：`App/Battle/BattleHomeView.swift`、`App/Battle/NicknameSheet.swift`、`App/HomeScreens.swift`、`App/Lobby/Feature.swift`、`App/Lobby/DemoArguments.swift`（說明 `--demo-nearby`）、`.github/workflows/native-ui.yml`

**介面：**
- 用到：任務 5、6
- 提供：
  - `AppRoute.faceToFace`（`HomeScreens.swift` 的 enum 加一個 case，對應 `FaceToFaceHomeView()`；`Feature.swift` 第 105 行那組歸到「對戰」）
  - `--open faceToFace`（`Feature.swift`，測試時用）
  - `NicknameSheet(initial:local:onSaved:)`：`local: true` 時用 `NicknameRules` 檢查，存進 `store.updateGame { $0.faceToFaceNickname = folded }`，不呼叫伺服器
- 畫面（都放在 `FaceToFaceViews.swift`）：
  - `FaceToFaceHomeView`：三個按鈕。
    - 「開房間」（`f2f-host`）：`canHost == false` 時變灰，並顯示「這支手機只能加入房間，請朋友開房間」。
    - 「加入」（`f2f-join`）。
    - 「跟小存練習」（`f2f-practice`）。
    - 收集不到 5 張卡時，三個按鈕都不能按，顯示 `BattleText.collectMore`（審查重點 5）。
    - 沒有暱稱時，先跳 `NicknameSheet(local: true)`。
  - **房間畫面**：開房間的人看到「房號 4821，等朋友加入…」（`f2f-room-code` 顯示 4 位數）；加入的人看到房間列表，每列 id 是 `f2f-room-<code>`，沒有房間時顯示設計 5.8 的文字。
  - **確認畫面**：「要和『小存』對戰嗎？」，按鈕「開打」（`f2f-start`）。
  - **挑牌畫面**：`DeckSlotsEditor`，一開始用 `BattleDeck.prefill(preselect: nil, last: BattleDeck.last(), available:)` 排好上一次的牌組（「再打一場」也一樣），按「準備好了」時 `BattleDeck.save(slots)`；加上「準備好了」（`f2f-ready`），並顯示對方的狀態（`f2f-status`：「對方挑牌中…」或「對方準備好了」）。
  - **回放**：`BattleReplayView(record:ending:)`。`resultMismatch` 時，上方顯示設計 5.8 的「結果對不上」文字。
  - **錯誤**：`f2f-error` 顯示文字。藍牙權限被拒時加「打開設定」（`f2f-settings`，開 `UIApplication.openSettingsURLString`）。
- 入口：`BattleHomeView` 在「發出挑戰」下面加「面對面對戰」（`battle-f2f`），不用登入就看得到。
- 紀錄列：`kind == .faceToFace` 的那幾列加 `SkinTag("面對面")`（`battle-row-tag-f2f`）。
- `--demo-nearby`：開房間後 1 秒，小存加入；加入時列表出現一間房「4821」，房主是小存。

- [ ] **步驟 1：寫失敗的 UI 測試 `UITests/FaceToFaceUITests.swift`**（`launch` 和 `tap` 照 `BattleUITests` 的寫法；牌組用同一組 5 張）
```swift
func testHostAgainstXiaoCun()      // --demo-cards --demo-nickname --demo-nearby：battle-f2f → f2f-host → f2f-room-code 存在 → f2f-start → 5 張 → f2f-ready → replay-skip → replay-result 存在 → f2f-again → f2f-ready 存在 → f2f-leave
func testJoinXiaoCunsRoom()        // f2f-join → f2f-room-4821 → f2f-start → … → replay-result
func testPracticeGivesNoReward()   // --demo-cards --demo-nickname：f2f-practice → … → f2f-practice-note 存在；回對戰首頁後沒有 battle-row-tag-f2f
func testHistoryShowsTheFaceToFaceTag() // testHostAgainstXiaoCun 的流程打完、回到對戰首頁 → battle-row-tag-f2f 存在
func testNeedsFiveCards()          // 沒有 --demo-cards：f2f-host 不能按（isEnabled == false）（審查重點 5）
func testLocalNicknameWithoutSignIn() // --signed-out --demo-cards --demo-nearby：f2f-host → nickname-field 輸入「阿明」→ nickname-save → f2f-room-code 存在
func testFaceToFaceScreensInEverySkin() // 每款外觀主題：房間畫面、挑牌等待畫面、練習賽結果，各 capture 一張
```

- [ ] **步驟 2：實作畫面、路由、入口、`NicknameSheet` 的 local 模式、紀錄列標籤、`--demo-nearby`**

- [ ] **步驟 3：`native-ui.yml` 錄練習賽影片**

  在「Publish the opening videos」之後加一段：
  - 先 `xcrun simctl io "$DEVICE" recordVideo --codec h264 --force build/practice/practice.mp4 &` 開始錄影。
  - 跑 `xcodebuild test-without-building … -only-testing:ETFToGoUITests/FaceToFaceUITests/testPracticeGivesNoReward`（其餘參數照第 436 行）。
  - 結束後 `kill -INT` 停止錄影。
  - 用 `actions/upload-artifact@v4` 上傳成 `ETFToGo-practice-video`，保留 14 天。
  - 這段失敗只出 warning，不擋整個工作。

- [ ] **步驟 4：Commit**
```bash
git commit -m "feat(battle): face-to-face screens, practice match, UI tests and practice video"
```

### 任務 8：CoreBluetooth 連線與權限

**檔案：**
- 新增：`App/Battle/Nearby/BluetoothNearbyLink.swift`
- 修改：`project.yml`、`Tests/InfoPlistKeysTests.swift`

**介面：**
- 用到：`NearbyLink`（任務 5）、`FaceToFace` 的 UUID 和 `FaceToFaceFraming`、`FaceToFaceReassembler`（任務 1–2）、`FaceToFaceMessage.busy`
- 提供：`@MainActor final class BluetoothNearbyLink: NSObject, NearbyLink`
- 規則（設計 5.3）：
  - **兩個 manager 都要等使用者按了按鈕才建立**：`host` 才建 `CBPeripheralManager`，`browse` 才建 `CBCentralManager`。App 一打開不能就跳藍牙權限。
  - **開房間（A）**：
    - 服務是 `FaceToFace.serviceUUID`，裡面兩個特徵：`toHostUUID` 的屬性是 `.write`，`toGuestUUID` 的屬性是 `.notify`。
    - 廣播 `CBAdvertisementDataServiceUUIDsKey` 加上 `CBAdvertisementDataLocalNameKey = roomCode`。
    - 第一個訂閱的 central 才是對手；之後再訂閱的，只對它送一則 `busy`。
    - 送資料用 `updateValue(_:for:onSubscribedCentrals:)`。回傳 false 時，等 `peripheralManagerIsReady(toUpdateSubscribers:)` 再送下一塊。
    - 每塊的大小用 `central.maximumUpdateValueLength`。
  - **加入（B）**：
    - 只搜尋 `serviceUUID`。廣播名稱是 4 位數的才列出來（用 `FaceToFace.roomCode`），依 RSSI 由強到弱排。
    - 連上後找到兩個特徵，對 `toGuestUUID` 開通知。通知開好了才送 `.connected`。
    - 送資料用 `.withResponse`，一塊一塊等 `didWriteValueFor` 再送下一塊；大小用 `peripheral.maximumWriteValueLength(for: .withResponse)`。
    - 收到 `busy` 時，由 session 結束並 `close()`。
  - **藍牙狀態**對應到 `NearbyRadio`：`.poweredOn` → `on`、`.poweredOff` → `off`、`.unauthorized` → `unauthorized`、`.unsupported` → `unsupported`。
  - **不能開房間**：`startAdvertising` 失敗時送 `.cannotHost`。`FaceToFaceSession` 收到後把 `canHost` 設為 false。
  - `close()`：停止廣播或搜尋、取消連線，把兩個 manager 設成 nil。
- `project.yml`：在 App target 的 `settings.base`（`INFOPLIST_KEY_NSSpeechRecognitionUsageDescription` 下面）加這一行，附一行英文註解說明用途：
  `INFOPLIST_KEY_NSBluetoothAlwaysUsageDescription: 面對面對戰時，用藍牙找到旁邊朋友的手機，直接交換暱稱和出戰的卡；不會用來定位。`

- [ ] **步驟 1：寫失敗的測試**
```swift
// InfoPlistKeysTests
func testFaceToFaceCanAskForBluetooth()   // info("NSBluetoothAlwaysUsageDescription") 不是 nil，而且包含「面對面對戰」
```

- [ ] **步驟 2：實作 `BluetoothNearbyLink`，把 `FaceToFaceSession.link(for:arguments:)` 的正式分支接上，修改 `project.yml`**

  CI 只能驗證這段編得過；行為要等真機實測（設計第 8 節）。

- [ ] **步驟 3：Commit**
```bash
git commit -m "feat(battle): Bluetooth LE link for face-to-face battles"
```

### 任務 9：文件與送審準備

**檔案：**
- 修改：`docs/2026-12-07-battle-guide.md`
- 新增：`docs/2026-12-08-face-to-face-review-notes.md`

- [ ] **步驟 1：對戰說明加「十三、面對面對戰」**

  照設計 5.1 和 5.9 寫，格式跟現有各節一樣（「・」條列、全形標點）。同時把第 148 行「還沒做的」拿掉「面對面藍牙對戰」。

- [ ] **步驟 2：寫送審說明草稿 `docs/2026-12-08-face-to-face-review-notes.md`**

  內容：設計第 11 節要寫的內容，分 App Store（英文版加中文版）和 Google Play 兩段，並標明附練習賽影片（CI 產出的 `ETFToGo-practice-video`，模擬器畫面）。
  只是草稿，送出前要問使用者。

- [ ] **步驟 3：把隱私權政策要加的句子給使用者看**

  句子照設計第 6 節。這份程式庫裡沒有隱私權政策的原始檔（網址是 `sonia6891.github.io/etftogo/privacy`），所以只在交付報告裡列出這句，等使用者同意後再處理，不在這裡發布。

- [ ] **步驟 4：Commit**
```bash
git commit -m "docs(battle): face-to-face guide and review notes draft"
```

### 任務 10：推送一次，跑 CI，修到全綠

- [ ] **步驟 1：推送**
  `git push -u origin claude/face-to-face-battle-design`（這是整個功能唯一的一次推送）。

- [ ] **步驟 2：手動觸發 CI**
  `gh workflow run native-ui.yml --ref claude/face-to-face-battle-design`
  預期：Linux 的 `swift test` 和 macOS 的建置、單元測試、UI 測試全部通過；產出檔裡有 `ETFToGo-practice-video`，以及每款外觀主題的面對面截圖。

- [ ] **步驟 3：檢查結果並修正**
  - 有失敗就讀 log，修正後在本機 commit。
  - 把一次 CI 抓到的錯誤全部修完，再推送一次、跑一次 CI，不要一個錯誤推一次。
  - 截圖要逐張看過：文字不被切掉、外觀主題的顏色和字型都對。

- [ ] **步驟 4：交付**
  - 開合併請求到 `claude/complete-app`。內文列出：
    - 第 9 節（交給實作者決定）裡實際採用的做法
    - 隱私權政策要加的句子（等使用者同意）
    - 練習賽影片的位置
    - 真機實測要等 Android 對戰做好，由使用者用 iPhone 和 Android 測
  - 不合併、不送審。
