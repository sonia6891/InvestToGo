# 實作合約：卡牌對戰、訓練點、每日簽到與每日一題

設計：`docs/superpowers/specs/2026-12-04-card-battle-and-rebrand-design.md` §4–5（數字一律照它；這份合約把它定成可以分頭寫的介面）
分支：`claude/complete-app`
日期：2026-12-06
驗證：本機沒有 Swift 編譯器。PocketCore 由 CI 的 Linux 工作跑 `swift test --package-path PocketCore`，App 由 macOS 工作編譯與 UI 測試。程式碼要一次就編得過：照這份合約的宣告逐字寫，不要自創名字。

四個包同時動工：

| 包 | 內容 | 只改這些檔案 |
|---|---|---|
| **A** | PocketCore 規則：對戰、招式、訓練點、簽到、每日一題、成就、大廳重播 | §A.1 列的檔案 |
| **B** | Supabase：資料表、RPC、Edge Function `etftogo-battle` | §B.1 列的檔案 |
| **C** | 對戰畫面、暱稱、後台用戶端、每日卡片 | `App/Battle/**`（新資料夾）＋ §C.1 列的測試 |
| **D** | 接線：路由、大廳、深層連結、圖鑑卡入口、示範參數、隱私說明、UI 測試、字型 | §D 列的檔案 |

別處的包（不在這四個裡，只寫下這裡需要它們做的事）：**H**（GAME-MERGE，擁有 `PocketCore/Sources/PocketCore/Sync/SyncPayload.swift`）、**E**（成就牆圖示與分組，擁有 `App/Game/AchievementsView.swift`）。

## 0. 共通規則

- 只改自己包的檔案；別的既有檔案一律不碰。需要別包的東西，照本合約的宣告直接用（合併後才會一起編譯）。
- 不改 git 狀態（不 add／commit／checkout／stash／reset／restore／clean／switch），不推送。不碰正式環境：不套用 SQL、不部署函式、不碰 App Store Connect。不下載、不安裝。
- PocketCore 只能 `import Foundation`，要能在 Linux 編譯。**不准用 `hashValue`**（每次執行都不同）；所有「抽籤」都用 §A.5 的 FNV-1a 和 §A.6 的 SplitMix64。
- App 端的程式碼不寫 `import PocketCore`（原始碼直接編進 App）；App 測試用 `@testable import ETFToGo`，PocketCore 測試用 `@testable import PocketCore`。
- 文字用台灣繁體中文，短、口語、友善。App 名稱「存股獸」。
- 每個新畫面都穿皮膚（`Page`、`SkinCard`、`SkinButtonStyle`、`SkinTag`、`.skinFont`、`SkinImage`／`Artwork`），跟圖鑑畫面同一套寫法。
- **絕不暗示哪一支 ETF 比較好。** 對戰數值是純遊戲規則，跟 ETF 的任何數據（費用、規模、殖利率、波動、上市時間）無關；對戰畫面不顯示任何 ETF 的財務數據。
- 名詞：**a 方** = 發出挑戰的人（challenger），**b 方** = 應戰的人。
- 時間一律台北時間（`GameRules.taipei`）：
  - 「天」= `GameState.day(_:)` →「2026-12-06」；
  - 「月」= `YearMonth(now).key` →「2026-12」；
  - 「週」= ISO 週 `Training.weekKey(_:)` →「2026-W49」（§A.10）。

---

## A. PocketCore 規則

### A.1 檔案

新檔（A 擁有）：

- `PocketCore/Sources/PocketCore/Game/Battle.swift`：基本型別、`Battle`、`BattleRecord`、戰鬥紀錄與獎勵
- `PocketCore/Sources/PocketCore/Game/BattleMoves.swift`：`BattleMove`、`BattleMoves`、`SplitMix64`
- `PocketCore/Sources/PocketCore/Game/Training.swift`：`Training`、`CardTraining`、`TrainingError`、訓練點帳本、簽到
- `PocketCore/Sources/PocketCore/Game/DailyQuiz.swift`：題庫、每日一題
- `PocketCore/Sources/PocketCore/Resources/quiz-bank.json`：90 題
- `PocketCore/Tests/PocketCoreTests/BattleTests.swift`
- `PocketCore/Tests/PocketCoreTests/TrainingTests.swift`
- `PocketCore/Tests/PocketCoreTests/DailyQuizTests.swift`

改既有檔（只動下面說的地方）：

- `Game/GameState.swift`：新欄位、解碼、`checkedForAdoption`
- `Game/GameRules.swift`：`CounterKey` 加兩個 case；`recordDCA` 掛訓練點
- `Game/GameTriggers.swift`：`logDividend`、`reconcile` 掛訓練點
- `Game/Quests.swift`：`complete` 掛訓練點
- `Game/Dex.swift`：`collect` 掛訓練點
- `Game/Achievements.swift`：對戰成就
- `Game/LobbyReplay.swift`：訓練點重播
- `PocketCore/Tests/PocketCoreTests/QuestAchievementTests.swift`：`Achievements.all.count` 由 15 改為 19
- `PocketCore/Tests/PocketCoreTests/LobbyReplayTests.swift`：加訓練點的案例

`quiz-bank.json` 由 SwiftPM 的 `.process("Resources")` 自動帶上，App 由 `project.yml` 的 `PocketCore/Sources/PocketCore` 帶上；讀法跟 `dex-characters.json` 一樣用 `CoreBundle.bundle`。小工具不需要它，由 D 加進小工具的 excludes（§D.13）。

### A.2 基本型別（`Battle.swift`）

```swift
import Foundation

/// a = 發出挑戰的人，b = 應戰的人。
enum BattleSide: String, Codable, Hashable {
    case a, b
    var other: BattleSide { self == .a ? .b : .a }
}

/// 卡牌的四項素質。基礎值與每個素質點的效果照設計 4.2、4.3。
enum BattleStat: String, Codable, CaseIterable, Hashable {
    case atk, def, hp, spd
    var label: String {
        switch self {
        case .atk: return "攻"
        case .def: return "守"
        case .hp: return "體"
        case .spd: return "速"
        }
    }
    var base: Int { self == .hp ? 30 : 10 }
    var perPoint: Int { self == .hp ? 6 : 2 }
}

/// 一張卡分配出去的素質點。JSON 鍵：atk、def、hp、spd，四個都一定寫出。
struct StatAllocation: Codable, Equatable, Hashable {
    var atk = 0, def = 0, hp = 0, spd = 0
    var total: Int { atk + def + hp + spd }
    subscript(stat: BattleStat) -> Int {
        get {
            switch stat {
            case .atk: return atk
            case .def: return def
            case .hp: return hp
            case .spd: return spd
            }
        }
        set {
            switch stat {
            case .atk: atk = newValue
            case .def: def = newValue
            case .hp: hp = newValue
            case .spd: spd = newValue
            }
        }
    }
    /// 這項素質的數值：基礎 + 每點效果 × 點數。
    func value(_ stat: BattleStat) -> Int { stat.base + stat.perPoint * self[stat] }
}
// 解碼放在 extension（保留成員初始化器），缺的鍵當 0：
// extension StatAllocation { init(from decoder: Decoder) throws { ...decodeIfPresent(Int.self, forKey: .atk) ?? 0 ... } }

/// 10 級的二選一：學第二招，或相剋倍率由 ×1.5 提高到 ×1.7。
enum Lv10Choice: String, Codable, Hashable { case move, boost }

/// 四個系列的英文鍵（傳輸格式與同步用），與相剋輪。
extension DexSeries {
    var key: String {
        switch self {
        case .marketCap: return "marketCap"
        case .highDividend: return "highDividend"
        case .bond: return "bond"
        case .theme: return "theme"
        }
    }
    init?(key: String) {
        guard let found = DexSeries.allCases.first(where: { $0.key == key }) else { return nil }
        self = found
    }
    /// 這個系列剋的系列：市值型 → 主題 → 高股息 → 債券 → 市值型。
    var counters: DexSeries {
        switch self {
        case .marketCap: return .theme
        case .theme: return .highDividend
        case .highDividend: return .bond
        case .bond: return .marketCap
        }
    }
}

/// 牌組裡的一張卡，也是傳給後台的格式（§A.17）。
struct DeckCard: Equatable, Hashable {
    var code: String
    /// 出場順序 1–5。
    var order: Int
    var series: DexSeries
    var level: Int
    var alloc: StatAllocation
    /// 只有 level == 10 時可以不是 nil。
    var lv10: Lv10Choice?

    init(code: String, order: Int, series: DexSeries, level: Int = 1, alloc: StatAllocation = StatAllocation(), lv10: Lv10Choice? = nil) {
        self.code = code; self.order = order; self.series = series; self.level = level; self.alloc = alloc; self.lv10 = lv10
    }
}
// extension DeckCard: Codable，鍵 code、order、series、level、alloc、lv10：
//   - series 寫成 `series.key`，讀回用 `DexSeries(key:)`，不認得就丟 DecodingError；
//   - lv10 為 nil 時不寫出（encodeIfPresent），讀時缺鍵或 null 都當 nil，其他未知值丟 DecodingError；
//   - level、alloc 缺鍵時丟錯（傳輸格式裡它們一定在）。
```

### A.3 數值

對一張卡 `card` 與它這回合「生效中的招式」`moves`：

| 數值 | 算法 |
|---|---|
| 攻 `atk` | `10 + 2 × alloc.atk` |
| 守 `def` | `10 + 2 × alloc.def` |
| 體上限 `maxHP` | `30 + 6 × alloc.hp`，有「厚實」再加 4（強化 10） |
| 速 `spd` | `10 + 2 × alloc.spd` |
| 強化 `enhanced` | `card.level >= 5` |
| 加乘 `boost` | `card.level == 10 && card.lv10 == .boost` |

有效的牌組：`alloc` 四項都 ≥ 0，且 `alloc.total <= level − 1`。`level` 在 1…10。

```swift
/// 一回合裡的一方，看破已經算過。
struct BattleFighter: Equatable {
    let side: BattleSide
    let card: DeckCard
    /// 這回合生效的招式（被看破的已拿掉）。
    let moves: [BattleMove]
    /// 這張卡本來有、這回合被對手看破拿掉的招式。
    let cancelled: [BattleMove]
    let enhanced: Bool
    let boost: Bool
    let atk: Int
    let def: Int
    let maxHP: Int
    let spd: Int
    func has(_ move: BattleMove) -> Bool { moves.contains(move) }

    /// `opponent` 是同一回合對手的卡：對手原本的招式（看破前）有「看破」時，自己除了看破以外的招式都失效。
    /// 先算看破，再算數值，所以被看破的「厚實」不加體。
    static func make(_ card: DeckCard, side: BattleSide, opponent: DeckCard) -> BattleFighter
}
```

### A.4 屬性相剋

```swift
extension Battle {
    /// 這一擊的相剋百分比：剋到 150（10 級選「相剋 ×1.7」時 170），被剋 75，對角 100。
    /// 攻擊方有生效中的「看破」且已強化時，75 改成 100。
    static func typePercent(attacker: BattleFighter, defender: BattleFighter) -> Int
}
```

- `attacker.card.series.counters == defender.card.series` → 150（`attacker.boost` 時 170）。
- `defender.card.series.counters == attacker.card.series` → 75。
- 其他（對角：市值型對高股息、主題對債券）→ 100。
- 75 且 `attacker.has(.insight) && attacker.enhanced` → 100。

### A.5 招式與分配

`BattleMove.allCases` 的順序就是 FNV 取餘數的索引，**永遠不准改順序或插入**。

| # | id | 名稱 | 效果（1–4 級） | 強化（5 級起） |
|---|---|---|---|---|
| 0 | `first` | 先制 | 這回合一定先出手（雙方都有時比速）；自己第 1 擊 ×1.6 | 第 1、2 擊 ×1.6 |
| 1 | `ironWall` | 鐵壁 | 這回合第一次受到的攻擊 ×0.5 | 前兩次受到的攻擊 ×0.5 |
| 2 | `recover` | 回氣 | 回合結束時體 > 0 就回 3（不超過上限） | 回 8 |
| 3 | `charge` | 蓄力 | 自己第 3 擊 ×1.6 | 第 3、5 擊 ×1.6 |
| 4 | `counter` | 反擊 | 被打中後還站著，回敬攻擊方固定 1 點，每回合最多 3 次；不吃招式、相剋、亂數，可以把對手打倒 | 回敬 2 點 |
| 5 | `pierce` | 穿透 | 攻擊時對手的守少算 1（最低 0） | 少算 3 |
| 6 | `combo` | 連擊 | 多打第 6 擊，第 6 擊 ×0.6 | 第 6 擊 ×1.5 |
| 7 | `sturdy` | 厚實 | 體上限 +4 | +10 |
| 8 | `lastStand` | 背水 | 出手時體 × 2 ≤ 體上限，自己的攻擊 ×1.25 | ×1.6 |
| 9 | `intimidate` | 威嚇 | 受到的攻擊 ×0.9 | ×0.8 |
| 10 | `insight` | 看破 | 這回合對手的招式全部失效（對手的看破除外） | 另外，自己被剋時相剋改成 100 |
| 11 | `steady` | 穩定 | 自己第 1–3 擊的亂數固定 110 | 自己每一擊亂數固定 110；對手打自己時亂數固定 90（對手自己的穩定生效時除外） |

```swift
enum BattleMove: String, CaseIterable, Codable, Hashable {
    case first, ironWall, recover, charge, counter, pierce, combo, sturdy, lastStand, intimidate, insight, steady
    var name: String            // 上表「名稱」
    var summary: String         // 1–4 級的完整說明，見下
    var enhancedSummary: String // 5 級起的完整說明（不是差異），見下
}
```

`summary` / `enhancedSummary` 逐字：

| id | summary | enhancedSummary |
|---|---|---|
| first | 這回合一定先出手（雙方都有就比速）；第 1 擊傷害 ×1.6。 | 這回合一定先出手（雙方都有就比速）；第 1、2 擊傷害 ×1.6。 |
| ironWall | 這回合第一次受到的攻擊，傷害減半。 | 這回合前兩次受到的攻擊，傷害減半。 |
| recover | 回合結束時還站著，回 3 體。 | 回合結束時還站著，回 8 體。 |
| charge | 第 3 擊傷害 ×1.6。 | 第 3、5 擊傷害 ×1.6。 |
| counter | 被打中還站著，就回敬對手 1 點傷害（每回合最多 3 次）。 | 被打中還站著，就回敬對手 2 點傷害（每回合最多 3 次）。 |
| pierce | 攻擊時對手的守少算 1。 | 攻擊時對手的守少算 3。 |
| combo | 多打第 6 擊，傷害 ×0.6。 | 多打第 6 擊，傷害 ×1.5。 |
| sturdy | 體 +4。 | 體 +10。 |
| lastStand | 體剩一半以下時，攻擊傷害 ×1.25。 | 體剩一半以下時，攻擊傷害 ×1.6。 |
| intimidate | 受到的攻擊傷害 ×0.9。 | 受到的攻擊傷害 ×0.8。 |
| insight | 這回合對手的招式全部失效（對手的看破除外）。 | 這回合對手的招式全部失效（對手的看破除外）；被剋時傷害不打折。 |
| steady | 前 3 擊的亂數固定 1.1。 | 每一擊的亂數固定 1.1；對手打你時亂數固定 0.9。 |

```swift
enum BattleMoves {
    /// FNV-1a 64 位元，逐位元組讀 UTF-8。
    static func fnv1a64(_ text: String) -> UInt64 {
        var hash: UInt64 = 0xcbf29ce484222325
        for byte in text.utf8 {
            hash ^= UInt64(byte)
            hash = hash &* 0x100000001b3
        }
        return hash
    }
    /// 第一招：allCases[fnv1a64(code) % 12]。
    static func primary(for code: String) -> BattleMove {
        BattleMove.allCases[Int(fnv1a64(code) % UInt64(BattleMove.allCases.count))]
    }
    /// 第二招（10 級選「學第二招」才生效）：拿掉第一招後的 11 招（照 allCases 順序）裡的 fnv1a64(code + "#2") % 11。
    static func second(for code: String) -> BattleMove {
        let first = primary(for: code)
        let rest = BattleMove.allCases.filter { $0 != first }
        return rest[Int(fnv1a64(code + "#2") % UInt64(rest.count))]
    }
    /// 這張卡帶進對戰的招式：[第一招]，10 級且 lv10 == .move 時再加第二招。
    static func moves(for card: DeckCard) -> [BattleMove] {
        var moves = [primary(for: card.code)]
        if card.level == 10, card.lv10 == .move { moves.append(second(for: card.code)) }
        return moves
    }
}
```

### A.6 亂數：SplitMix64

```swift
struct SplitMix64 {
    private(set) var state: UInt64
    init(seed: UInt64) { state = seed }
    mutating func next() -> UInt64 {
        state = state &+ 0x9E3779B97F4A7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
        z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
        return z ^ (z >> 31)
    }
}
```

種子是 16 個小寫十六進位字元（伺服器產生，§B.4）：`Battle.seed(hex:)` 只接受剛好 16 個 `0-9a-f`，否則 nil；`Battle.hex(_:)` 反向，左補 0 到 16 字元（用 `String(seed, radix: 16)` 補零，不要用 `String(format:)`）。

**取亂數的順序（規範，兩支手機必須一模一樣）**，每回合：

1. 決定先手時，只有「兩邊都沒有／都有先制」且「速相同」才抽一次：`next() % 2 == 0` → a 先。
2. 每一擊（真的打出去的才算）抽一次亂數：`roll = 90 + Int(next() % 21)`，**就算穩定會蓋掉它也照抽**。因為次數上限被跳過的那一擊不抽。
3. 回合判定平手（比例與體力都一樣）才抽一次：`next() % 2 == 0` → a 贏。

一場只用一個 `SplitMix64(seed:)`，從第 1 回合連續用到最後。

### A.7 一場對戰怎麼算（規範）

```swift
enum Battle {
    static let disclaimer = "對戰數值是遊戲規則，跟 ETF 的表現無關，不是評分或推薦。"
    static let deckSize = 5
    static let winsNeeded = 3
    static let historyLimit = 50
    static let winCoins = 10
    static let paidWinsPerDay = 5
    static let trainedBattlesPerDay = 3

    /// 5 張、代號不重複且合乎 DataChecks.code、order 剛好是 1…5、level 1…10、alloc 每項 ≥ 0 且總和 ≤ level − 1、
    /// lv10 只有 level == 10 才能不是 nil。
    static func isValid(_ deck: [DeckCard]) -> Bool
    static func seed(hex: String) -> UInt64?
    static func hex(_ seed: UInt64) -> String
    /// 任一方牌組無效就回 nil。結果只由兩副牌和種子決定（不讀任何 ETF 資料、不讀時間、不讀裝置）。
    static func simulate(deckA: [DeckCard], deckB: [DeckCard], seed: UInt64) -> BattleResult?
}
```

演算法（整數運算，`Int` 是 64 位元；最大中間值約 1.2×10¹⁴，不會溢位）：

```
A = deckA 依 order 排序；B = deckB 依 order 排序；rng = SplitMix64(seed)；winsA = winsB = 0
for round in 1...5:
    fa = BattleFighter.make(A[round-1], side: .a, opponent: B[round-1])
    fb = BattleFighter.make(B[round-1], side: .b, opponent: A[round-1])
    hp[a] = fa.maxHP；hp[b] = fb.maxHP；taken[a] = taken[b] = 0；reflects[a] = reflects[b] = 0
    先手：
        fa.has(.first) != fb.has(.first) → 有先制的一方先；
        否則 fa.spd != fb.spd → 速高的一方先；
        否則 rng 抽（§A.6-1），bySeed = true
    事件 roundStart(round, a: fa, b: fb, first, bySeed)
    limit[s] = F[s].has(.combo) ? 6 : 5
    for t in 0 ..< 2 * max(limit[a], limit[b]):
        att = (t 是偶數) ? first : first.other；def = att.other；n = t / 2 + 1
        if n > limit[att] { continue }                      // 不抽亂數
        X = F[att]；Y = F[def]
        roll = 90 + Int(rng.next() % 21)                    // 一定抽
        if X.has(.steady) && (X.enhanced || n <= 3) { roll = 110 }
        else if Y.has(.steady) && Y.enhanced { roll = 90 }
        defense = Y.def；if X.has(.pierce) { defense = max(0, defense - (X.enhanced ? 3 : 1)) }
        base2 = max(0, 2 * X.atk - defense)                 // = (攻 − 守 ÷ 2) × 2
        type = Battle.typePercent(attacker: X, defender: Y)
        num = base2 * type * roll；den = 20_000
        每個成立的加乘 m：num *= m；den *= 100
            X 先制：n == 1，或 X.enhanced 且 n == 2 → 160
            X 蓄力：n == 3，或 X.enhanced 且 n == 5 → 160
            X 連擊：n == 6 → X.enhanced ? 150 : 60
            X 背水：hp[att] * 2 <= X.maxHP → X.enhanced ? 160 : 125
            Y 鐵壁：taken[def] < (Y.enhanced ? 2 : 1) → 50
            Y 威嚇：→ Y.enhanced ? 80 : 90
        damage = max(1, (num + den / 2) / den)              // 四捨五入（.5 進位），至少 1
        hp[def] = max(0, hp[def] - damage)；taken[def] += 1
        事件 hit(...)
        if hp[def] == 0 { 事件 knockout(round, side: def)；結束這回合的出手 }
        if Y.has(.counter) && reflects[def] < 3:
            r = Y.enhanced ? 2 : 1
            hp[att] = max(0, hp[att] - r)；reflects[def] += 1
            事件 reflect(round, by: def, damage: r, ...)
            if hp[att] == 0 { 事件 knockout(round, side: att)；結束這回合的出手 }
    回合結束，先 a 後 b：F[s].has(.recover) 且 hp[s] > 0 →
        amount = min(F[s].enhanced ? 8 : 3, F[s].maxHP - hp[s])；amount > 0 才加並發事件 heal
    判定：left = hp[a] * fb.maxHP；right = hp[b] * fa.maxHP
        left != right → 大的贏；否則 hp[a] != hp[b] → 大的贏；否則 rng 抽（§A.6-3），bySeed = true
    贏的一方 wins += 1；事件 roundEnd(...)
    if 任一方 wins == 3 { break }
winner = winsA == 3 ? .a : .b；事件 battleEnd(winner, winsA, winsB)
```

說明：

- 加乘全部先乘進分子分母、最後才除一次，順序不影響結果。
- 反擊不算「受到攻擊」（不影響鐵壁的計數）。
- 被打倒的一方不能回氣。
- 兩邊不可能同時是 0。

平衡（Python 參考模型、隨機系列與隨機分配跑過）：1、5、10 級時，每一招在各種對手下的回合勝率都在約 0.42–0.60。基礎數值時一擊大多是 5 點（亂數 110 時 6 點），這是刻意的。

### A.8 事件與結果

```swift
enum BattleEvent: Equatable {
    case roundStart(round: Int, a: BattleFighter, b: BattleFighter, first: BattleSide, bySeed: Bool)
    /// attackerMoves / defenderMoves：這一擊真的有作用的招式，照 BattleMove.allCases 順序。
    ///   攻擊方：先制、蓄力、連擊（n == 6）、背水（條件成立時）、穿透（有就算）、
    ///           穩定（是攻擊方的穩定把亂數改成 110 時）、看破（強化看破把 75 改成 100 時）；
    ///   防守方：鐵壁（這一擊有減半時）、威嚇（有就算）、穩定（是防守方的穩定把亂數改成 90 時）。
    /// typePercent、roll 是最後實際用的值。hpA / hpB 是這一擊之後雙方的體。
    case hit(round: Int, attacker: BattleSide, number: Int, damage: Int, typePercent: Int, roll: Int,
             attackerMoves: [BattleMove], defenderMoves: [BattleMove], hpA: Int, hpB: Int)
    case reflect(round: Int, by: BattleSide, damage: Int, hpA: Int, hpB: Int)
    case heal(round: Int, side: BattleSide, amount: Int, hpA: Int, hpB: Int)
    case knockout(round: Int, side: BattleSide)
    case roundEnd(round: Int, winner: BattleSide, hpA: Int, hpB: Int, winsA: Int, winsB: Int, bySeed: Bool)
    case battleEnd(winner: BattleSide, winsA: Int, winsB: Int)
}

struct BattleResult: Equatable {
    let winner: BattleSide
    /// 每回合的贏家，依回合順序（3–5 個）。
    let rounds: [BattleSide]
    let winsA: Int
    let winsB: Int
    let events: [BattleEvent]
}
```

### A.9 黃金向量（規範，A 的測試要逐條斷言）

SplitMix64：

- 種子 0 的前三個值：`0xe220a8397b1dcdaf`、`0x6e789e6aa1b965f4`、`0x06c45d188009454f`
- 種子 `0x0123456789abcdef` 的前三個值：`0x157a3807a48faa9d`、`0xd573529b34a1d093`、`0x2f90b72e996dccbe`

FNV-1a：`fnv1a64("") = 0xcbf29ce484222325`，`fnv1a64("a") = 0xaf63dc4c8601ec8c`

| 代號 | fnv1a64 | 第一招 | 第二招 |
|---|---|---|---|
| 0050 | 0xc29bd7f9ebb60f68 | lastStand（8） | insight |
| 00878 | 0x49f1d2ab76d77550 | counter（4） | combo |
| 006208 | 0x8b4edc8d219ddd39 | pierce（5） | ironWall |
| 00679B | 0xa4901d8d2fb69479 | ironWall（1） | intimidate |
| 00713 | 0x755c32ab8f762a7a | combo（6） | first |
| 0056 | 0xc29bddf9ebb6199a | recover（2） | sturdy |
| 00919 | 0x40f6b6ab71aa0dea | recover（2） | combo |
| 00720B | 0xc841be84b76c236a | recover（2） | pierce |
| 00881 | — | first | lastStand |
| 00692 | — | recover | first |

**參考戰 1**（全部 1 級、素質 0，種子 `0123456789abcdef`）：

- a 方：0050 市值型、00878 高股息、006208 市值型、00679B 債券、00713 高股息（order 1–5）
- b 方：0056 高股息、00919 高股息、00720B 債券、00881 主題、00692 市值型
- 結果：贏家 a，回合 `[a, b, b, a, a]`，3–2。

這兩副牌就是 `Battle.demoDeckA` / `Battle.demoDeckB`，種子是 `Battle.demoSeed = "0123456789abcdef"`。

**參考戰 2**（種子 0；素質 `(攻,守,體,速)`）：

| order | a 方 | b 方 |
|---|---|---|
| 1 | 0050 市值型 Lv10 (3,2,2,2) lv10=move | 0056 高股息 Lv7 (2,2,2,0) |
| 2 | 00878 高股息 Lv5 (2,1,1,0) | 00919 高股息 Lv10 (4,0,3,2) lv10=move |
| 3 | 006208 市值型 Lv10 (2,2,3,2) lv10=boost | 00720B 債券 Lv5 (1,1,1,1) |
| 4 | 00679B 債券 Lv6 (0,3,2,0) | 00881 主題 Lv2 (0,0,0,1) |
| 5 | 00713 高股息 Lv3 (1,0,1,0) | 00692 市值型 Lv4 (1,1,1,0) |

結果：贏家 a，回合 `[a, b, a, a]`，3–1。

兩場的完整事件紀錄在附錄 1。測試至少比對每個 hit 的 `(round, attacker, number, damage, roll, hpA, hpB)`，以及每個 reflect、heal、knockout、roundEnd、battleEnd。附錄 2 是產生它們的 Python 參考模型；Swift 跟它有任何不同，以 Python 為準。

### A.10 訓練（`Training.swift`）

```swift
/// 一張卡的訓練。JSON 鍵：level、alloc、lv10、respecMonth。
struct CardTraining: Codable, Equatable {
    var level = 1
    var alloc = StatAllocation()
    var lv10: Lv10Choice? = nil
    /// 最近一次重新分配的台北月份（YearMonth.key），每張卡每月一次。
    var respecMonth: String? = nil
}
// extension CardTraining { init(from:) }：level 預設 1 並夾在 1…10；alloc 預設 StatAllocation()；
//   lv10 = (try? c.decodeIfPresent(Lv10Choice.self, forKey: .lv10)) ?? nil；respecMonth 用 decodeIfPresent。

enum Training {
    static let maxLevel = 10
    static let enhanceLevel = 5
    /// 從 level 升到 level + 1 的花費：5 × level（1→2 要 5，9→10 要 45）。
    static func cost(level: Int) -> Int { 5 * level }
    /// 從 1 級練到 level 的總花費：5 × L × (L − 1) / 2（10 級 = 225）。level 先夾在 1…10。
    static func totalCost(toReach level: Int) -> Int
    /// ISO 週，台北時間：「2026-W49」。
    static func weekKey(_ date: Date) -> String
    /// 帳本的鍵：「train|<source>|<period>」，有 extra 時再接「|<extra>」。
    static func key(_ source: Source, _ period: String, _ extra: String? = nil) -> String
    /// 帳本鍵的來源；「train|demo」或認不得的鍵回 nil。
    static func source(ofKey key: String) -> Source?
    /// 大廳每日卡片的 7 顆點：streak == 0 → 0，否則 (streak − 1) % 7 + 1。
    static func streakDots(_ streak: Int) -> Int

    enum Source: String, CaseIterable {
        case checkin, quiz, battle, streak7, newcard, dca, quest, dividend, reconcile
        var points: Int    // 1, 1, 1, 5, 2, 10, 3, 3, 3
        var label: String  // 每日簽到、每日一題、對戰、連續簽到 7 天、這週收集新卡、當月定期定額、完成每月任務、記錄配息、對帳
        var cadence: String // 每天、每天、每天、每週、每週、每月、每月、每月、每月
    }
}

extension GameRules {
    /// ISO 週曆：週一開始、第一週至少 4 天，台北時間。（不用 Calendar(identifier: .iso8601)，Linux 上行為不一定相同。）
    static let taipeiWeeks: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Taipei") ?? .current
        c.firstWeekday = 2
        c.minimumDaysInFirstWeek = 4
        return c
    }()
}
// weekKey：components [.yearForWeekOfYear, .weekOfYear]，String(format: "%04d-W%02d", ...)
```

週的向量：2026-12-06 →「2026-W49」，2026-12-07 →「2026-W50」，2026-12-31 →「2026-W53」，2027-01-01 →「2026-W53」，2027-01-04 →「2027-W01」。

```swift
enum TrainingError: Error, Equatable {
    case notCollected, maxLevel, notEnoughPoints(need: Int, have: Int), noFreePoint, respecUsed, notLevel10, lv10Chosen
    var message: String
}
```

| case | message |
|---|---|
| notCollected | 這張卡還沒收集，先在圖鑑收集它。 |
| maxLevel | 已經練到最高的 10 級了。 |
| notEnoughPoints(need, have) | 訓練點不夠：要 \(need) 點，現在有 \(have) 點。 |
| noFreePoint | 沒有可以分配的素質點了，升一級就多 1 點。 |
| respecUsed | 這張卡這個月已經重新分配過了，下個月可以再用。 |
| notLevel10 | 練到 10 級才能選。 |
| lv10Chosen | 已經選好了；重新分配素質時可以重選。 |

```swift
extension GameState {
    var trainingEarned: Int     // trainingLedger 所有值的總和
    var trainingSpent: Int      // 每張卡 Training.totalCost(toReach: level) 的總和
    var trainingBalance: Int    // max(0, earned − spent)
    func training(_ code: String) -> CardTraining          // cardTraining[code] ?? CardTraining()
    func freePoints(_ code: String) -> Int                  // max(0, level − 1 − alloc.total)
    func canRespec(code: String, now: Date) -> Bool         // respecMonth != YearMonth(now).key
    /// 鍵第一次出現才記下 points（> 0），回傳記下的點數；鍵已存在回 0。帳本的鍵從不刪除，所以刪掉紀錄再加回來不會再給。
    @discardableResult mutating func earnTraining(_ key: String, _ points: Int) -> Int
    /// 卡要已收集（collected[code] != nil）、level < 10、trainingBalance ≥ Training.cost(level: level)。成功 level += 1。
    @discardableResult mutating func levelUp(code: String) -> TrainingError?
    /// freePoints(code) > 0 才能加 1 點到 stat。
    @discardableResult mutating func allocate(code: String, stat: BattleStat) -> TrainingError?
    /// 每張卡每個台北月一次：alloc 歸零、lv10 = nil、respecMonth = 這個月。等級不變、不退點。
    @discardableResult mutating func respec(code: String, now: Date) -> TrainingError?
    /// level == 10 且 lv10 == nil 才能選。
    @discardableResult mutating func chooseLv10(code: String, choice: Lv10Choice) -> TrainingError?
    /// 出戰用的卡，一定有效：level 夾在 1…10；alloc 不合法（有負數或總和 > level − 1）就用 StatAllocation()；
    /// level < 10 時 lv10 = nil。
    func deckCard(code: String, order: Int, series: DexSeries) -> DeckCard
}
```

錯誤檢查順序：

- levelUp：notCollected → maxLevel → notEnoughPoints
- allocate：noFreePoint
- respec：respecUsed
- chooseLv10：notLevel10 → lv10Chosen

成功回 nil。因為 `PortfolioStore.updateGame` 的閉包不能丟錯，這些方法都用回傳值報錯，不用 `throws`。

### A.11 訓練點帳本（來源、鍵、上限）

訓練點記在 `GameState.trainingLedger: [String: Int]`：鍵 → 點數。**不放進 `rewardKeys`**，所以 `isFresh` 不受影響：新手機先簽到、再登入時，雲端那份照樣可以整份取代。

| 來源 | 點數 | 鍵 | 上限與時機 | 掛在哪裡 |
|---|---|---|---|---|
| 每日簽到 | 1 | `train|checkin|2026-12-06` | 每天 1 | `checkIn(now:)` |
| 每日一題 | 1 | `train|quiz|2026-12-06` | 每天 1，答對答錯都給 | `answerQuiz(id:choice:now:)` |
| 對戰 | 1 | `train|battle|2026-12-06|<battleId>` | 每天前 3 場（以 `train|battle|<day>|` 開頭的鍵 < 3 才給），輸贏都給 | `recordBattle(_:now:)` |
| 連續簽到 7 天 | 5 | `train|streak7|2026-12-06` | 簽到後連續天數是 7 的倍數那天給 | `checkIn(now:)` |
| 這週收集新卡 | 2 | `train|newcard|2026-W49` | 每 ISO 週 1；就算這張卡沒有經驗值（月上限）也給 | `collect(_:now:)` |
| 當月定期定額 | 10 | `train|dca|2026-12` | 每月 1；月份是扣款日的月 `YearMonth(date)` | `recordDCA(on:now:)` |
| 完成每月任務 | 3 | `train|quest|2026-12|<questID>` | 每個任務每月 1 | `complete(_:now:)` |
| 記錄配息 | 3 | `train|dividend|2026-12` | 每月 1；月份是現在的月 | `logDividend(...)` |
| 對帳 | 3 | `train|reconcile|2026-12` | 每月 1 | `reconcile(now:)` |
| （示範） | n | `train|demo` | 只有 UI 測試的 `--demo-training n` | D 的 DemoArguments |

掛法（A 改既有函式，回傳值與經驗值都不變，只多記帳本）：

- `recordDCA(on:now:)`：`insertMonth` 成功、`award` 之後，`earnTraining(Training.key(.dca, YearMonth(date).key), 10)`。
  - `backfillDCA`、`migrate`、`logBuy` 裡較舊月份走的 `insertMonth` 都**不**給。
- `complete(_:now:)`：回傳 `[.questDone]` 的那條路上，`earnTraining(Training.key(.quest, m.key, quest.id), 3)`。
- `logDividend(...)`：`events` 非空時，`earnTraining(Training.key(.dividend, current.key), 3)`。
- `reconcile(now:)`：`awardOnce` 回傳非空時，`earnTraining(Training.key(.reconcile, YearMonth(now).key), 3)`。
  - 它裡面的 `complete(.reconciled, …)` 另外照任務規則給。
- `collect(_:now:)`：在 `collected[symbol] = now` 的下一行、月上限的 `guard` 之前，`earnTraining(Training.key(.newcard, Training.weekKey(now)), 2)`。

跟金額無關：上面沒有任何一條讀金額。

### A.12 每日簽到

```swift
extension GameState {
    func checkedIn(on day: String) -> Bool                 // trainingLedger["train|checkin|\(day)"] != nil
    /// 連續簽到天數：從今天往回數；今天還沒簽到就從昨天開始（還沒簽到不算斷）。都沒有 → 0。
    func checkInStreak(now: Date) -> Int
    /// 今天第一次：+1，簽到後 checkInStreak(now:) 是 7 的倍數再 +5。回傳這次得到的點數；今天已簽到回 0、狀態不變。
    @discardableResult mutating func checkIn(now: Date) -> Int
}
```

- 往回數用 `GameRules.taipei.date(byAdding: .day, value: -1, to:)`，從 `startOfDay` 開始；迴圈最多 10,000 次。
- 誰呼叫：D 在大廳出現時自動簽到（§D.7），「打開 App」就算。

### A.13 每日一題（`DailyQuiz.swift`、`quiz-bank.json`）

```swift
struct QuizQuestion: Codable, Equatable, Identifiable {
    let id: String        // "q001" … "q090"
    let topic: String     // 見下表的 key
    let question: String
    let choices: [String] // 剛好 4 個
    let answer: Int       // 0…3
    let explain: String
}
struct QuizBank: Codable { let version: Int; let questions: [QuizQuestion] }
/// 今天答過的那一題。JSON 鍵：day、id、choice、correct。
struct QuizAnswer: Codable, Equatable { var day: String; var id: String; var choice: Int; var correct: Bool }
struct QuizResult: Equatable { let correct: Bool; let points: Int; let question: QuizQuestion }

enum DailyQuiz {
    /// 從 CoreBundle.bundle 的 quiz-bank.json 讀（讀法同 DexCharacters.names）；讀不到是 []。
    static let bank: [QuizQuestion]
    /// 2026-01-01（台北）起算的第幾天：2026-01-01 = 0，2026-12-06 = 339。
    static func dayNumber(_ now: Date) -> Int
    /// bank[((n % c) + c) % c]，n = dayNumber(now)，c = bank.count；bank 空的回 nil。90 題剛好 90 天輪一次，不會重複。
    static func question(for now: Date, bank: [QuizQuestion] = DailyQuiz.bank) -> QuizQuestion?
    static func topicLabel(_ topic: String) -> String
}

extension GameState {
    /// lastQuiz?.day == 今天才回傳。
    func quizAnswer(now: Date) -> QuizAnswer?
    /// 今天的題目 id 要對、choice 在 0…3、今天還沒答。
    /// 成功：寫 lastQuiz、earnTraining("train|quiz|<day>", 1)，回傳結果。否則 nil。
    mutating func answerQuiz(id: String, choice: Int, now: Date) -> QuizResult?
}
```

`dayNumber`：

```swift
let cal = GameRules.taipei
let epoch = cal.date(from: DateComponents(year: 2026, month: 1, day: 1))!   // 用 guard，失敗回 0
return cal.dateComponents([.day], from: epoch, to: cal.startOfDay(for: now)).day ?? 0
```

向量（索引從 0 起算，題庫依 id 排序）：

| 日期 | dayNumber | 索引 | 題目 |
|---|---|---|---|
| 2026-12-06 | 339 | 69 | `q070` |
| 2026-12-07 | 340 | 70 | `q071` |
| 2027-01-01 | 365 | 5 | `q006` |
| 2025-12-31 | −1 | 89 | `q090` |

題庫檔：

```json
{"version":1,"questions":[{"id":"q001","topic":"dividend","question":"…","choices":["…","…","…","…"],"answer":2,"explain":"…"}]}
```

- 90 題，id 依序 q001–q090。
- 9 個主題各 10 題：

  | key | 主題 |
  |---|---|
  | dividend | 配息與除息 |
  | fees | 費用 |
  | price | 淨值與市價 |
  | index | 指數與成分股 |
  | dca | 定期定額 |
  | risk | 風險與分散 |
  | bond | 債券 ETF |
  | trading | 交易規則 |
  | special | 槓桿與反向 |

- 只考觀念與名詞（除息、填息、內扣費用、折溢價、追蹤誤差、再平衡……）：
  - 不出現任何 ETF 代號、名稱或發行公司；
  - 不出「哪一支比較好」或任何建議；
  - 不寫會隨法規改變的確切數字（稅率、門檻）。
- 字數上限：題目 ≤ 60 字，每個選項 ≤ 20 字，解說 ≤ 80 字。四個選項彼此不同、不空白。
- 每個 answer 索引出現 15–30 次，不能全猜同一個。

A 的測試要檢查上面每一條，並用正規表示式 `[0-9]{4,6}[A-Z]?` 確認題庫裡沒有代號；也確認沒有「推薦」「比較好」「最好」「必買」。

### A.14 戰鬥紀錄與獎勵

```swift
/// 一場打完的對戰，存在 GameState.battleHistory（新的在前，最多 50 場）。JSON 鍵就是屬性名稱。
struct BattleRecord: Codable, Equatable, Identifiable {
    var id: String            // 伺服器的 uuid（小寫）；示範戰是 "demo-battle"
    var playedAt: Date        // accepted_at
    var mySide: BattleSide
    var opponent: String      // 對手暱稱
    var deckA: [DeckCard]
    var deckB: [DeckCard]
    var seed: String          // 16 個小寫十六進位字元
    var winner: BattleSide
    var winsA: Int
    var winsB: Int
    var seen = false
    var won: Bool { winner == mySide }
    var myDeck: [DeckCard] { mySide == .a ? deckA : deckB }
}
// extension BattleRecord { init(from:) }：seen 用 decodeIfPresent ?? false，其餘必填。

struct BattleReward: Equatable { var new: Bool; var coins: Int; var training: Int }

extension Battle {
    static let demoSeed = "0123456789abcdef"
    static let demoDeckA: [DeckCard]   // §A.9 參考戰 1 的 a 方
    static let demoDeckB: [DeckCard]   // §A.9 參考戰 1 的 b 方
    /// id "demo-battle"，對手「小存」，mySide .a，playedAt now，seen false，結果由 simulate 算出。
    static func demoRecord(now: Date) -> BattleRecord
}

extension GameState {
    @discardableResult mutating func recordBattle(_ record: BattleRecord, now: Date) -> BattleReward
    mutating func markBattleSeen(_ id: String)
    var unseenBattles: Int            // battleHistory 裡 seen == false 的數量
}
```

`recordBattle` 的規則，依序：

1. `rewardKeys.insert("battle|\(record.id)").inserted` 為 false，就回 `BattleReward(new: false, coins: 0, training: 0)`，什麼都不改。
2. 插進 `battleHistory`，依 `playedAt` 新到舊排序，超過 `Battle.historyLimit`（50）就刪最舊的。
3. `count(.battlePlayed)`。
4. 訓練點：`day = Self.day(now)`；以 `train|battle|\(day)|` 開頭的帳本鍵少於 3 個，才 `earnTraining("train|battle|\(day)|\(record.id)", 1)`。
5. 贏了：
   - `count(.battleWon)`；
   - 以 `battleWin|\(day)|` 開頭的 `rewardKeys` 少於 5 個，就插入 `battleWin|\(day)|\(record.id)`，並且 `coins += 10`。直接加金幣，**不呼叫 `award`、不給經驗值、不動 `xpByMonth`**；
   - `myDeck` 裡同一系列有 3 張以上，就把那個系列的 `key` 加進 `battleWonSeries`。
6. 回傳 `BattleReward(new: true, coins: 10 或 0, training: 1 或 0)`。

「天」是記錄這場的那一天（`now`），不是對戰發生的那天。

### A.15 GameState 新欄位與 Codable 鍵

在 `GameState` 本體加（鍵就是屬性名稱，編碼維持自動合成）：

```swift
    /// 訓練點帳本：鍵 → 點數（§A.11）。
    var trainingLedger: [String: Int] = [:]
    /// 每張卡的訓練，鍵是代號。
    var cardTraining: [String: CardTraining] = [:]
    /// 打完的對戰，新的在前，最多 50 場。
    var battleHistory: [BattleRecord] = []
    /// 贏過的系列（DexSeries.key），給「四個系列都贏過」。
    var battleWonSeries: Set<String> = []
    /// 最近一次答的每日一題。
    var lastQuiz: QuizAnswer? = nil
```

在 `init(from:)` 最後加：

```swift
        trainingLedger = try c.decodeIfPresent([String: Int].self, forKey: .trainingLedger) ?? [:]
        cardTraining = try c.decodeIfPresent([String: CardTraining].self, forKey: .cardTraining) ?? [:]
        // 一筆讀不了的紀錄不該讓整份進度讀不了。
        battleHistory = (try? c.decodeIfPresent([BattleRecord].self, forKey: .battleHistory)) ?? []
        battleWonSeries = try c.decodeIfPresent(Set<String>.self, forKey: .battleWonSeries) ?? []
        lastQuiz = (try? c.decodeIfPresent(QuizAnswer.self, forKey: .lastQuiz)) ?? nil
```

其他規定：

- `isFresh`、`afterImport` 不改。
- `checkedForAdoption()` 另外做這些清理：
  - 帳本裡 ≤ 0 的值刪掉；
  - `cardTraining` 的 level 夾在 1…10；
  - alloc 有負數或總和 > level − 1 就歸零；
  - level < 10 的 lv10 設 nil；
  - `battleHistory` 截到 50 筆。
- `CounterKey` 加 `case battlePlayed, battleWon`。`counts` 的 JSON 鍵就是 `"battlePlayed"`、`"battleWon"`。

### A.16 成就（系列「對戰」）

```swift
    // Achievements
    static let all: [Achievement] = base + DexSeries.allCases.map(seriesComplete) + battle
    private static let battle: [Achievement] = [
        Achievement(id: "battleFirst", title: "第一場對戰", goal: 1) { g, _, _ in g.counter(.battlePlayed) },
        Achievement(id: "battleFirstWin", title: "第一次獲勝", goal: 1) { g, _, _ in g.counter(.battleWon) },
        Achievement(id: "battleAllSeries", title: "四個系列都贏過", goal: 4) { g, _, _ in
            g.battleWonSeries.filter { DexSeries(key: $0) != nil }.count
        },
        Achievement(id: "battleWins10", title: "贏 10 場", goal: 10) { g, _, _ in g.counter(.battleWon) },
    ]
    /// E 用來分組（成就牆的「對戰」系列）。
    static var battleIDs: [String] { battle.map(\.id) }
```

`Achievements.all.count` 變成 19。都不是 `comingSoon`，所以 `shown(upcoming: false).count == all.count − 2` 仍然成立。圖示在 E 補；補之前用預設的 `.badge`。

### A.17 傳輸格式：牌組（App ↔ Edge Function ↔ SQL）

一副牌是 5 個物件的 JSON 陣列，依 order 排序：

```json
[{"code":"0050","order":1,"series":"marketCap","level":10,"alloc":{"atk":3,"def":2,"hp":2,"spd":2},"lv10":"move"},
 {"code":"00878","order":2,"series":"highDividend","level":1,"alloc":{"atk":0,"def":0,"hp":0,"spd":0}}]
```

- `series` 只能是 `marketCap`、`highDividend`、`bond`、`theme`。
- `lv10` 為 nil 時不寫出。伺服器收到 `null` 也接受，但存回去時一樣不寫出（標準形）。
- 雙方手機都用**存在對戰裡的 series** 模擬，不用自己目錄重算，這樣兩邊結果才一定相同。

### A.18 同步

`GameState` 在同步資料裡的位置：`payload.records.game`（SQL 讀 `payload->'records'->'game'`）。新欄位的 JSON 名稱：

- `trainingLedger`：物件，鍵 → 整數
- `cardTraining`：物件，代號 → `{level, alloc:{atk,def,hp,spd}, lv10?, respecMonth?}`
- `battleHistory`：陣列；日期是預設 `JSONEncoder` 的 2001 年起算秒數
- `battleWonSeries`：字串陣列
- `lastQuiz`：`{day,id,choice,correct}`

伺服器只讀這三個（§B.5）：`collected` 的鍵、`cardTraining.<code>.level`、`trainingLedger` 的值。

**給 H（GAME-MERGE，`SyncMerge.game`）的合併規則：**

- `trainingLedger`：聯集，同一鍵取大的值。
- `cardTraining`：每個代號取 level 高的那份整筆；level 一樣取 `respecMonth` 較晚的那份。
- `battleHistory`：依 id 聯集，依 playedAt 新到舊，留 50 筆；同 id 時 `seen` 取 `true`。
- `battleWonSeries`：聯集。
- `lastQuiz`：取 day 較晚的。

### A.19 大廳重播（`LobbyReplay.swift`）

```swift
struct LobbySnapshot: Codable, Equatable {
    var xp: Int
    var coins: Int
    var month: String
    var quests: Set<String>
    /// trainingEarned；舊版存的快照沒有這個值（nil），那次不重播訓練點。
    var training: Int? = nil
}
// of(...)：最後加 training: game.trainingEarned

struct LobbyReplay: Equatable {
    // ……既有欄位不動，最後加：
    var trainingFrom = 0
    var trainingTo = 0
    var trainingGained: Int { max(0, trainingTo - trainingFrom) }
}
```

`between`：

```
from = shown.training ?? now.training ?? 0
to   = now.training ?? from
to < from → nil（跟 xp、coins 變少一樣：還原了舊備份）
「有成長」多一個條件：to > from
回傳值帶上 trainingFrom: from、trainingTo: to
```

`arrival` 自己組出來的重播，`trainingFrom` / `trainingTo` 用預設 0。既有呼叫點都不用改。

### A.20 A 的測試（最少要有）

規則：

- 黃金向量（§A.9）與兩場參考戰的完整事件。
- 同樣輸入跑兩次，結果完全相同。
- 交換 a、b 牌組後，結果不必對稱，但每次都一樣。

相剋與招式：

- 四組剋、四組被剋、兩組對角；boost 是 170；強化看破把 75 改成 100。
- 每一招各一個最小案例：
  - 先制：搶先、×1.6；
  - 鐵壁：第一下減半，強化後前兩下；
  - 回氣：回 3／8，體 0 不回、不超過上限；
  - 蓄力：第 3（與第 5）擊；
  - 反擊：每回合最多 3 次，打倒對手的情況；
  - 穿透：守最低 0；
  - 連擊：第 6 擊；
  - 厚實：被看破時不加體；
  - 背水：門檻是 `hp × 2 ≤ maxHP`；
  - 威嚇；
  - 看破：雙方都有看破；
  - 穩定：照樣抽亂數，所以後面的亂數不變。
- 五戰三勝：拿到 3 勝就停（3–0 只有 3 回合）。
- 無效牌組回 nil：4 張、代號重複、order 重複、alloc 超過、lv10 卻不是 10 級。

脫鉤：

- 改掉一支基金的所有官方數字（費用、規模、殖利率、上市日、波動），`GameState.deckCard` 與 `simulate` 的結果不變。
- `simulate` 的參數裡沒有任何基金資料。

訓練點：

- 每種來源各自的上限與不重複，刪掉紀錄再加回來不會再給。
- 7 天連續簽到第 7、14 天各 +5；中斷後重算。
- 跨週收新卡；同一週收兩張只給一次。
- 金額不同的定期定額得到相同的點數（`logBuy` 兩種金額的交易）。
- 花在沒持有、但已收集的卡上可以；沒收集的不行。
- 5×N 花費與 225 總價。
- 素質分配、每月一次重新分配（同月第二次失敗，下個月可以）。
- 5 級強化、10 級二選一。

每日一題：

- 題庫檢查（§A.13）、dayNumber 向量、同一天只能答一次、答錯也給 1 點。

其他：

- `recordBattle`：去重、50 筆上限、每天 3 場給訓練點、每天 5 場贏給金幣、經驗值不變、系列。
- 舊檔案（沒有新欄位）讀得進來。
- 成就數 19。
- LobbyReplay 只有訓練點成長時也會重播；training 是 nil 時不算。

---

## B. 後台（Supabase）

### B.1 檔案

B 只新增兩個檔案，不改任何既有檔案：

- `Backend/supabase/20261207_etftogo_battles.sql`
- `Backend/supabase/functions/etftogo-battle/index.ts`

既有的 `etftogo-delete-account/index.ts` 不用改：它本來就以使用者身分呼叫 `etftogo_delete_account()`，B 的 SQL 用 `create or replace` 擴充這個函式。

SQL 檔頭照 `20261204_etftogo_cloud_sync.sql` 的格式，標明「NOT APPLIED YET：使用者同意後才能套用（會改動共用的正式專案）」。

### B.2 資料表

```sql
create table if not exists etftogo.players (
    user_id    uuid primary key references auth.users (id) on delete cascade,
    nickname   text not null check (char_length(nickname) between 2 and 10),
    updated_at timestamptz not null default now()
);

create table if not exists etftogo.battles (
    id              uuid primary key default gen_random_uuid(),
    code            text not null check (code ~ '^[0-9]{6}$'),
    challenger      uuid not null references auth.users (id) on delete cascade,
    opponent        uuid references auth.users (id) on delete cascade,
    challenger_name text not null,
    opponent_name   text,
    -- {"a":[5 張]}，應戰後 {"a":[…],"b":[…]}，都是 §A.17 的標準形。
    decks           jsonb not null,
    seed            text check (seed is null or seed ~ '^[0-9a-f]{16}$'),
    status          text not null default 'waiting' check (status in ('waiting', 'done', 'expired')),
    created_at      timestamptz not null default now(),
    expires_at      timestamptz not null default now() + interval '7 days',
    accepted_at     timestamptz,
    constraint decks_size check (pg_column_size(decks) <= 8000),
    constraint done_is_complete check (status <> 'done' or (opponent is not null and opponent_name is not null
        and seed is not null and accepted_at is not null and decks ? 'b'))
);
create unique index if not exists battles_waiting_code on etftogo.battles (code) where status = 'waiting';
create index if not exists battles_challenger on etftogo.battles (challenger);
create index if not exists battles_opponent on etftogo.battles (opponent);
create index if not exists battles_waiting_expiry on etftogo.battles (expires_at) where status = 'waiting';

-- 查不到的挑戰碼，每個帳號一小時最多 20 次。
create table if not exists etftogo.code_tries (
    user_id  uuid not null references auth.users (id) on delete cascade,
    tried_at timestamptz not null default now()
);
create index if not exists code_tries_user on etftogo.code_tries (user_id, tried_at);

-- 暱稱過濾字詞；字已經是 nickname_key 的形式（§C.2）。
create table if not exists etftogo.nickname_words (
    word  text primary key,
    exact boolean not null default false
);
```

權限：

- 四張表都 `enable row level security`，並且 `revoke all ... from public, anon, authenticated`。
- 另外加兩條只讀政策，雙重保險（schema 沒有開放給 API，平常走不到）：
  - `battles`：`for select to authenticated using ((select auth.uid()) in (challenger, opponent))`
  - `players`：`for select to authenticated using (user_id = (select auth.uid()))`
- `nickname_words` 用 `insert ... on conflict do nothing` 灌入 §C.2 的初始字詞，兩邊清單必須一致。

### B.3 輔助函式（`etftogo` schema）

輔助函式一律 `set search_path = ''`、全部名稱寫完整，並且 `revoke all on function ... from public`。

| 函式 | 做什麼 |
|---|---|
| `etftogo.nickname_fold(text) returns text` | 照 §C.2 正規化 |
| `etftogo.nickname_key(text) returns text` | 照 §C.2 算比對鍵 |
| `etftogo.nickname_problem(text) returns text` | 正規化後的錯誤：null 或 `nickname_chars`／`nickname_length`／`nickname_blocked`，檢查順序同 §C.2 |
| `etftogo.deck_cost(level int) returns int` | `5 * level * (level - 1) / 2` |
| `etftogo.check_deck(uid uuid, deck jsonb) returns jsonb` | §B.5，有問題 raise，沒問題回標準形 |
| `etftogo.battle_json(b etftogo.battles, viewer uuid) returns jsonb` | §B.6 |
| `etftogo.iso(ts timestamptz) returns text` | `to_char(ts at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')` |
| `etftogo.cleanup_battles() returns void` | §B.7 |

### B.4 對外的 RPC（`public` schema）

共通規則：

- 都是 `language plpgsql`、`security definer`、`set search_path = ''`、`returns jsonb`。
- `revoke all ... from public, anon`，`grant execute ... to authenticated`。
- `auth.uid()` 是 null 時 `raise exception 'not_signed_in' using errcode = '28000'`。
- 其他錯誤 `raise exception '<token>'`（errcode 預設 P0001），訊息**只有** token 本身，token 見 §B.9。

| 函式 | 參數 | 回傳 |
|---|---|---|
| `public.etftogo_battle_nickname(new_nickname text default null)` | null：查詢；否則設定 | `{"nickname": text 或 null}` |
| `public.etftogo_battle_issue(deck jsonb)` | 我的牌組 | battle 物件 |
| `public.etftogo_battle_peek(battle_code text)` | 6 位數 | challenge 物件 |
| `public.etftogo_battle_accept(battle_code text, deck jsonb)` | 6 位數、我的牌組 | battle 物件 |
| `public.etftogo_battle_list()` | — | battle 物件陣列（沒有就 `[]`） |
| `public.etftogo_battle_get(battle_id uuid)` | uuid | battle 物件 |

**nickname**

- 參數非 null 時：
  1. `etftogo.nickname_fold` 正規化，再用 `nickname_problem` 檢查，有錯就 raise 那個 token；
  2. upsert 到 `players`；
  3. `update battles set challenger_name = 新暱稱 where challenger = uid and status = 'waiting'`。
- 回傳現在的暱稱（正規化後）。

**issue**

1. 先呼叫 `cleanup_battles()`。
2. 沒有暱稱 → `nickname_required`。
3. `deck := check_deck(uid, deck)`。
4. 我的 waiting 已經 ≥ 10 → `too_many_waiting`。
5. 產生挑戰碼，最多試 20 次：
   - `code := lpad(((get_byte(b,0) << 16 | get_byte(b,1) << 8 | get_byte(b,2)) % 1000000)::text, 6, '0')`，其中 `b := extensions.gen_random_bytes(3)`；
   - `insert ... on conflict (code) where status = 'waiting' do nothing returning *`，有插進去就停。
6. 回傳 `battle_json(row, uid)`。

**peek**

1. 碼不合 `^[0-9]{6}$` → `bad_request`。
2. 我在 `code_tries` 最近一小時已有 ≥ 20 筆 → `too_many_tries`。
3. 找 `status = 'waiting'` 且碼相同的那筆。找不到時：
   - 30 天內有同碼、`done` 的 → `code_used`；
   - 30 天內有同碼、`expired` 的 → `code_expired`；
   - 都沒有 → 插入一筆 `code_tries`，raise `code_not_found`。
4. `expires_at <= now()` → 改成 `expired`，raise `code_expired`。
5. `challenger = uid` → `own_challenge`。
6. 回傳 challenge 物件：

```json
{"code":"123456","challenger":"小存","cards":[{"code":"0056","series":"highDividend"}],"expires_at":"2026-12-13T04:00:00Z"}
```

`cards` 只有代號與系列，依 code 排序（藏住出場順序和等級）。

**accept**

1. 碼不合 `^[0-9]{6}$` → `bad_request`。
2. 沒有暱稱 → `nickname_required`。
3. 最近一小時 `code_tries` ≥ 20 → `too_many_tries`。
4. 用 `select ... for update` 找 waiting 的那筆。找不到時的處理跟 peek 第 3 步相同（`code_used`／`code_expired`／記一筆後 `code_not_found`）。
5. 過期 → 改成 `expired`，raise `code_expired`。
6. `challenger = uid` → `own_challenge`。
7. `deck := check_deck(uid, deck)`。
8. `seed := encode(extensions.gen_random_bytes(8), 'hex')`。種子在應戰當下由伺服器產生，雙方都挑不了。
9. 更新那一筆：
   - `opponent = uid`、`opponent_name = 我的暱稱`；
   - `decks = decks || jsonb_build_object('b', deck)`、`seed`；
   - `status = 'done'`、`accepted_at = now()`。
10. 回傳 `battle_json(row, uid)`。

**list**

1. 先呼叫 `cleanup_battles()`。
2. 我是 challenger 或 opponent 的全部對戰，依 `coalesce(accepted_at, created_at) desc` 排序，最多 50 筆。

**get**

- 我是其中一方才回傳，否則 `battle_not_found`（不分「不存在」和「不是你的」）。

### B.5 牌組檢查 `check_deck(uid, deck)`

**1. 形狀。** 任一條不合就 `deck_shape`；先用 `jsonb_typeof` 和正規表示式檢查，再轉型。

- 是陣列、剛好 5 個元素，每個都是物件，鍵只能是 code、order、series、level、alloc、lv10。
- code 是字串，合 `^[0-9]{4,6}[A-Z]?$`；5 個 code 不重複。
- order 是整數 1–5，5 個不重複。
- series 是 `marketCap`、`highDividend`、`bond`、`theme` 之一。
- level 是整數 1–10。
- alloc 是物件，鍵剛好 atk、def、hp、spd，各是整數 0–9，總和 ≤ level − 1。
- lv10 不存在、是 null、`"move"` 或 `"boost"`；不是 null 時 level 必須是 10。

**2. 對照雲端資料。** 先 `game := (select payload->'records'->'game' from etftogo.user_data where user_id = uid)`，沒有就 `no_cloud_copy`。

- 每張卡：`game->'collected' ? code` 不成立 → `card_not_collected`。
- 每張卡：level ≤ 雲端等級，否則 `level_too_high`。
  - 雲端等級：`game->'cardTraining'->code->'level'` 是數字就用它，否則當 1。
- 5 張的 `deck_cost(level)` 總和 ≤ `game->'trainingLedger'` 裡所有數字值的總和，否則 `not_enough_points`。

**3. 回傳。** 依 order 排序的標準形陣列：`alloc` 四鍵都寫出；lv10 是 null 時不寫出。

### B.6 battle 物件

```json
{
  "id": "4f0c…-uuid",
  "code": "123456",
  "status": "waiting | done | expired",
  "side": "a | b",
  "challenger": "小存",
  "opponent": "阿股",
  "deck_a": [ … ],
  "deck_b": [ … ],
  "seed": "0123456789abcdef",
  "created_at": "2026-12-06T04:00:00Z",
  "expires_at": "2026-12-13T04:00:00Z",
  "accepted_at": "2026-12-07T09:30:00Z"
}
```

- `side`：viewer 是 challenger 就是 `"a"`，否則 `"b"`。
- 還沒完成（不是 done）時，`opponent`、`deck_b`、`seed`、`accepted_at` 都是 JSON `null`。
- 絕不回傳任何帳號 uuid、電子郵件或持股。

### B.7 清理與保存

`etftogo.cleanup_battles()`：

1. `update ... set status = 'expired' where status = 'waiting' and expires_at <= now()`
2. 刪掉 `status = 'expired' and expires_at < now() - interval '30 days'`
3. 刪掉 `created_at < now() - interval '365 days'`：完成的對戰保留 1 年
4. 刪掉 `code_tries where tried_at < now() - interval '1 day'`

issue 與 list 開頭各呼叫一次。SQL 檔尾留一行註解掉的 pg_cron（要用時由使用者決定）：

`-- select cron.schedule('etftogo-battles-cleanup', '17 3 * * *', $$select etftogo.cleanup_battles()$$);`

### B.8 刪除帳號

`create or replace function public.etftogo_delete_account() returns void`：簽名、權限、28000 檢查都跟現在一樣。在既有的刪 `user_data` 之後加：

```sql
    delete from etftogo.battles where challenger = uid or opponent = uid;
    delete from etftogo.players where user_id = uid;
    delete from etftogo.code_tries where user_id = uid;
```

grant 與 revoke 照原檔重寫一次。對手手機上已經存下的紀錄留在對手手機（那是對手的資料），伺服器上那一場會刪掉。

### B.9 Edge Function `etftogo-battle`

- 網址：`https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-battle`（App 端是 `CloudConfig.base.appendingPathComponent("functions/v1/etftogo-battle")`）。
- 部署時 **verify_jwt 開著**（預設值，不加 `--no-verify-jwt`）；不需要額外 secrets。
- 用執行環境自帶的 `SUPABASE_URL`、`SUPABASE_ANON_KEY`。**絕不使用 service role。**

請求：

- 只接受 `POST`，否則 405 `{error:"只接受 POST。"}`。
- 標頭：`Content-Type: application/json`、`apikey: <anon>`、`Authorization: Bearer <使用者的 access token>`。
- 驗證身分：
  1. `Authorization` 不是 `Bearer ` 開頭 → 401。
  2. `GET ${SUPABASE_URL}/auth/v1/user`，帶 `apikey: anon` 與轉送的 `Authorization`；不是 200 → 401。
- 本文 ≤ 16,384 位元組，是 JSON 物件，否則 400 `bad_request`。

依 `action` 檢查形狀（不合 → 400 `bad_request`），再以使用者身分呼叫 RPC：`POST ${SUPABASE_URL}/rest/v1/rpc/<函式>`，標頭帶 `apikey: anon`、轉送的 `Authorization`、`Content-Type: application/json`。

| action | 請求本文 | RPC 參數 | 成功回應（200） |
|---|---|---|---|
| `nickname`（查） | `{"action":"nickname"}` | `{}` | `{"ok":true,"nickname":"小存"}`（沒有是 `null`） |
| `nickname`（設） | `{"action":"nickname","nickname":"小存"}`（字串，≤ 40 字） | `{"new_nickname":"小存"}` | `{"ok":true,"nickname":"小存"}` |
| `issue` | `{"action":"issue","deck":[5 張]}` | `{"deck":[…]}` | `{"ok":true,"battle":{…}}` |
| `peek` | `{"action":"peek","code":"123456"}` | `{"battle_code":"123456"}` | `{"ok":true,"challenge":{…}}` |
| `accept` | `{"action":"accept","code":"123456","deck":[5 張]}` | `{"battle_code":…,"deck":[…]}` | `{"ok":true,"battle":{…}}` |
| `list` | `{"action":"list"}` | `{}` | `{"ok":true,"battles":[…]}` |
| `get` | `{"action":"get","id":"<uuid>"}` | `{"battle_id":"<uuid>"}` | `{"ok":true,"battle":{…}}` |

Edge Function 端的形狀檢查：

- code 合 `^[0-9]{6}$`，id 是 uuid 格式。
- deck 是 5 個物件的陣列，各欄位型別與範圍照 §B.5-1（SQL 會再檢查一次，以 SQL 為準）。

錯誤：

- 回應一律 `{"error":"中文"}`，`Content-Type: application/json; charset=utf-8`。
- PostgREST 錯誤本文的 `message` 是下表的 token 時照表回；`code` 是 `28000` 時當 `not_signed_in`；其餘都當 `unknown`。

| token | HTTP | error |
|---|---|---|
| not_signed_in | 401 | 登入已過期，請重新登入。 |
| bad_request | 400 | 資料格式不對，請更新 App 後再試。 |
| nickname_required | 400 | 先取一個暱稱才能對戰。 |
| nickname_length | 400 | 暱稱要 2–10 個字。 |
| nickname_chars | 400 | 暱稱裡有不能用的符號。 |
| nickname_blocked | 400 | 這個暱稱不能用，換一個吧。 |
| deck_shape | 400 | 牌組要剛好 5 張不同的卡，排好 1 到 5 的順序。 |
| card_not_collected | 400 | 牌組裡有還沒收集的卡。 |
| level_too_high | 400 | 訓練等級跟雲端備份對不上，請稍等同步完成再試。 |
| not_enough_points | 400 | 牌組的訓練等級超過賺到的訓練點。 |
| no_cloud_copy | 400 | 找不到雲端備份，請稍等同步完成再試。 |
| too_many_waiting | 429 | 同時最多 10 個等待應戰的挑戰。 |
| code_not_found | 404 | 找不到這個挑戰碼，可能打錯或已經失效。 |
| code_expired | 410 | 這個挑戰碼已經過期了（7 天有效）。 |
| code_used | 409 | 這個挑戰已經有人應戰了。 |
| own_challenge | 400 | 這是你自己發出的挑戰，傳給朋友吧！ |
| too_many_tries | 429 | 試太多次了，請一小時後再試。 |
| battle_not_found | 404 | 找不到這場對戰。 |
| unknown | 502 | 對戰伺服器暫時無法使用（{上游 HTTP 狀態碼}），請稍後再試。 |

隱私：記錄檔只寫 action 與狀態碼，不寫本文、暱稱、token。

### B.10 套用前（交給使用者，不是 B 做）

1. 給使用者看 SQL，同意後再套用。
2. 套用後跑 `get_advisors`。
3. 部署 `etftogo-battle`（verify_jwt 開）。
4. 隱私權政策補上 §D.11 那段。

---

## C. App 端（對戰畫面）

### C.1 檔案

全部新增在 `App/Battle/`：

| 檔案 | 內容 |
|---|---|
| `BattleBackend.swift` | `BattleBackend`、`BattleTransportError`、`ServerBattle`、`ChallengePreview`、`PreviewCard`、`SupabaseBattleBackend`、`MemoryBattleBackend` |
| `BattleService.swift` | `@MainActor final class BattleService` |
| `NicknameRules.swift` | `enum NicknameRules` |
| `nickname-blocklist.json` | 暱稱過濾字詞 |
| `BattleHomeView.swift` | 對戰首頁 |
| `DeckBuilderView.swift` | 挑牌組（含發出挑戰後的挑戰碼面板） |
| `ChallengeAcceptView.swift` | 輸入挑戰碼後的預覽 |
| `BattleReplayView.swift` | 回放 |
| `CardTrainingView.swift` | 卡牌訓練 |
| `DailyCard.swift` | 大廳的每日卡片與 `DailyQuizSheet` |
| `BattleParts.swift` | `BattleDisclaimer`、`BattleCardTile`、`TypeWheelView`、`NicknameSheet`、`DexBattleButtons`、`BattleShare` |

C 的測試：`Tests/BattleClientTests.swift`、`Tests/NicknameRulesTests.swift`。App 目錄下的 `.json` 會自動打包進 App；讀法用 `Bundle.main`。

### C.2 暱稱規則（`NicknameRules.swift`，與 SQL 一字不差）

```swift
enum NicknameRules {
    enum Problem: String, Equatable { case nickname_chars, nickname_length, nickname_blocked }
    static func fold(_ raw: String) -> String
    static func key(_ text: String) -> String
    /// 先 fold，再依序檢查：不能用的字元 → 長度 → 過濾字詞。沒問題回 nil。
    static func problem(_ raw: String) -> Problem?
    static func message(_ problem: Problem) -> String
    static let words: (contains: [String], exact: [String])   // 讀 nickname-blocklist.json
}
```

**正規化 `fold`**，逐個 Unicode scalar 處理：

1. U+3000、U+00A0、U+2000–U+200A 換成空白 U+0020。
2. U+FF01–U+FF5E 減 0xFEE0，變成對應的半形 ASCII。
3. 去掉頭尾的 U+0020，連續的 U+0020 縮成一個。
4. 其他字元都不動，不做 Unicode NFC。

**不能用的字元**：U+0000–001F、U+007F–009F、U+00AD、U+200B–200F、U+2028–202F、U+205F–206F、U+FEFF、U+FFF0–FFFF。

**長度**：fold 之後 2–10 個 Unicode scalar（`unicodeScalars.count`，等同 Postgres 的 `char_length`）。

**比對鍵 `key`**：

1. 只把 A–Z 轉小寫（不靠語系）。
2. 刪掉其他 ASCII 非英數字元（U+0020–002F、003A–0040、005B–0060、007B–007E）和 U+00B7。

**過濾**：

- `contains` 的字詞出現在 key 裡任何位置 → `nickname_blocked`。
- `exact` 的字詞等於整個 key → `nickname_blocked`。

**訊息**：

- nickname_length：「暱稱要 2–10 個字。」
- nickname_chars：「暱稱裡有不能用的符號。」
- nickname_blocked：「這個暱稱不能用，換一個吧。」

`nickname-blocklist.json` 的格式是 `{"version":1,"contains":[...],"exact":[...]}`，字詞都已經是 key 的形式。初始清單：

- **contains**：幹你、幹妳、幹他、幹她、幹林、幹拎、幹恁、靠北、靠杯、靠背、靠夭、機掰、雞掰、機八、雞八、雞巴、機巴、懶叫、卵叫、王八、白癡、白痴、智障、腦殘、低能、他媽、你媽、妳媽、媽的、三小、操你、肏、屌、賤人、賤貨、婊、妓女、去死、屁眼、屄、北七、垃圾、廢物、畜生、畜牲、死全家、傻逼、草泥馬、尼瑪、你娘、恁娘、支那、官方、客服、管理員、admin、official、moderator、fuck、fuk、fck、shit、bitch、cunt、dick、pussy、asshole、bastard、nigger、nigga、faggot、retard、whore、slut、porn、rape、nazi、hitler、wtf、stfu、kys
- **exact**：幹、靠、操、87、存股獸、系統、system

測試向量（C 的測試與 B 的手動驗證共用）：

| 輸入 | 結果 |
|---|---|
| `小存` | 通過，存成「小存」 |
| `　ＡＢ　` | 通過，存成「AB」 |
| `A  B` | 通過，存成「A B」 |
| `🐉存股` | 通過 |
| `存股獸迷` | 通過（存股獸只擋完全相同） |
| `8787` | 通過 |
| `a` | nickname_length |
| `12345678901` | nickname_length |
| `  ` | nickname_length |
| `小\u{200B}存` | nickname_chars |
| `\tAB` | nickname_chars |
| `Ａｄｍｉｎ` | nickname_blocked |
| `a d m i n` | nickname_blocked |
| `幹你娘` | nickname_blocked |
| `存股獸` | nickname_blocked |
| `87` | nickname_blocked |

C 的測試另外要檢查：清單裡每個字詞 `key(word) == word`，而且不重複。

### C.3 後台用戶端（`BattleBackend.swift`）

```swift
enum BattleTransportError: Error, Equatable { case unauthorized, offline, server(String) }

protocol BattleBackend: AnyObject {
    func nickname(token: String) async throws -> String?
    func setNickname(_ nickname: String, token: String) async throws -> String
    func issue(deck: [DeckCard], token: String) async throws -> ServerBattle
    func peek(code: String, token: String) async throws -> ChallengePreview
    func accept(code: String, deck: [DeckCard], token: String) async throws -> ServerBattle
    func list(token: String) async throws -> [ServerBattle]
    func get(id: String, token: String) async throws -> ServerBattle
}

struct ServerBattle: Decodable, Equatable, Identifiable {
    enum Status: String, Decodable { case waiting, done, expired }
    let id: String
    let code: String
    let status: Status
    let side: BattleSide
    let challenger: String
    let opponent: String?
    let deckA: [DeckCard]
    let deckB: [DeckCard]?
    let seed: String?
    let createdAt: Date
    let expiresAt: Date
    let acceptedAt: Date?
    enum CodingKeys: String, CodingKey {
        case id, code, status, side, challenger, opponent, seed
        case deckA = "deck_a", deckB = "deck_b", createdAt = "created_at", expiresAt = "expires_at", acceptedAt = "accepted_at"
    }
    /// 已完成且種子有效、Battle.simulate 不是 nil 時，轉成 BattleRecord：
    /// mySide = side、opponent = side == .a ? (opponent ?? "") : challenger、playedAt = acceptedAt ?? createdAt、seen = false。
    func record() -> BattleRecord?
}

struct PreviewCard: Decodable, Equatable, Hashable {
    let code: String
    let series: String
    var dexSeries: DexSeries? { DexSeries(key: series) }
}

struct ChallengePreview: Decodable, Equatable {
    let code: String
    let challenger: String
    let cards: [PreviewCard]
    let expiresAt: Date
    enum CodingKeys: String, CodingKey { case code, challenger, cards; case expiresAt = "expires_at" }
}
```

**`SupabaseBattleBackend`**

- 照 `SupabaseSyncBackend.post` 的寫法：
  - `URLSession(configuration: .ephemeral)`、逾時 20 秒、`.reloadIgnoringLocalCacheData`；
  - POST 到 `CloudConfig.base.appendingPathComponent("functions/v1/etftogo-battle")`；
  - 標頭帶 `Content-Type: application/json`、`apikey: CloudConfig.anonKey`、`Authorization: Bearer <token>`。
- 本文用 `JSONSerialization`；deck 先 `JSONEncoder().encode(deck)` 再轉成物件放進去。
- 回應：
  - 網路錯 → `.offline`；
  - 401 → `.unauthorized`；
  - 其他非 2xx → `.server(本文的 error，沒有就「對戰伺服器暫時無法使用（\(status)），請稍後再試。」)`。
- 2xx 用 `JSONDecoder`（`dateDecodingStrategy = .iso8601`）解碼外層 `{ok, battle | battles | challenge | nickname}`。

**`MemoryBattleBackend`**（`AccountStore.simulatedLaunch()` 時用；UI 測試與單元測試）

- 暱稱：一開始是 nil；啟動參數有 `--demo-nickname` 就是「測試玩家」。
- 示範挑戰碼 `123456`：發起人「小存」，`deck_a = Battle.demoDeckB`，7 天後到期。應戰時種子是 `Battle.demoSeed`。
- `issue`：
  - 回傳碼 `654321` 的 waiting；
  - 下一次 `list` 時，由「小存」用 `Battle.demoDeckB` 自動應戰（種子 `Battle.demoSeed`），變成 done。
- 錯誤：
  - 碼 `000000` → `.server("找不到這個挑戰碼，可能打錯或已經失效。")`；
  - 自己發的碼 → `.server("這是你自己發出的挑戰，傳給朋友吧！")`；
  - 沒暱稱就 issue／accept → `.server("先取一個暱稱才能對戰。")`。
- id 用固定字串，例如 `memory-1`、`memory-2`，方便 UI 測試。

### C.4 `BattleService`

```swift
@MainActor final class BattleService: ObservableObject {
    static let shared = BattleService()
    init(backend: BattleBackend? = nil, account: AccountStore = .shared)   // nil → simulatedLaunch ? Memory : Supabase
    @Published private(set) var nickname: String?
    @Published private(set) var waiting: [ServerBattle] = []
    /// 這次開 App 拿到的獎勵，回放結尾顯示用。
    @Published private(set) var rewards: [String: BattleReward] = [:]
    func loadNickname() async throws
    func setNickname(_ text: String) async throws
    /// 先 await CloudSync.shared.sync()（讓伺服器核對的是最新的訓練與收藏），再發出。
    func issue(deck: [DeckCard]) async throws -> ServerBattle
    func peek(code: String) async throws -> ChallengePreview
    /// 先 sync，再應戰；成功就記進 GameState，回傳那場的 id。
    func accept(code: String, deck: [DeckCard], store: PortfolioStore) async throws -> String
    /// list：done 的記進 GameState，waiting 放進 waiting。
    func refresh(store: PortfolioStore) async throws
    /// 距上次 refresh 超過 300 秒、而且已登入才做；錯誤吞掉（大廳用）。
    func refreshIfStale(store: PortfolioStore) async
}
```

- token 用 `account.accessToken()`；收到 `.unauthorized` 就 `accessToken(refresh: true)` 再試一次（同 `CloudSync.authorized`）。
- 記錄一場：

  ```swift
  var reward = BattleReward(new: false, coins: 0, training: 0)
  try? store.updateGame { reward = $0.recordBattle(record, now: Date()) }
  ```

  然後 `try? store.updateGame { _ = $0.refreshAchievements(store.data, now: Date()) }`，`reward.new` 時放進 `rewards[id]`。
- 錯誤訊息給畫面用：
  - `.server(text)` → text；
  - `.offline` →「連不上網路，請稍後再試。」；
  - 再試仍 `.unauthorized` →「登入已過期，請重新登入。」。
- 沒登入（`AccountStore.shared.session == nil`）時不呼叫後台。

### C.5 畫面

共通：

- 每個畫面底部都放 `BattleDisclaimer()`：一行 `Battle.disclaimer`，識別碼 `battle-disclaimer`。
- 都穿皮膚。
- 卡片一律用 `BattleCardTile`：角色圖（`DexCharacters.asset`，沒有就用系列物件）、代號、名稱、系列 `SkinTag`、招式名稱、Lv、攻守體速。
- 不顯示任何 ETF 財務數字。

| 畫面 | 初始化 | 標題 | 內容與識別碼 |
|---|---|---|---|
| 對戰首頁 | `BattleHomeView()` | 對戰 | 見下 |
| 挑牌組 | `DeckBuilderView(preselect: String?, challenge: String?)` | 挑牌組（應戰時「挑牌組應戰」） | 見下 |
| 應戰預覽 | `ChallengeAcceptView(code: String)` | 應戰 | 見下 |
| 回放 | `BattleReplayView(id: String)` | 對戰回放 | 見下 |
| 訓練 | `CardTrainingView(code: String)` | 訓練 | 見下 |
| 每日卡片 | `DailyCard()` | （大廳卡片） | 見下 |

**對戰首頁**

- 識別碼：
  - 暱稱列 `battle-nickname`（「暱稱：小存　修改」；沒有暱稱時顯示「還沒有暱稱」）；
  - 「發出挑戰」 `battle-issue`；
  - 挑戰碼輸入框 `battle-code-field`（數字鍵盤，6 位）；
  - 「應戰」 `battle-code-go`；
  - 「相剋輪」 `battle-wheel`；
  - 訓練點 `battle-training`（「訓練點 N」）。
- 「等待應戰」列出我的 waiting：碼、「還有 N 天」、分享按鈕。
- 「對戰紀錄」列出 `game.battleHistory`：
  - 每列是「對手暱稱　贏 3:1／輸 1:3」和日期，沒看過的有紅點；
  - 列的識別碼 `battle-row-<id>`；
  - 點了開 `.battleReplay(id:)`。
- 收集不到 5 張時，發出與應戰停用，顯示「收集 5 張圖鑑卡才能組牌組（目前 N 張）」和去圖鑑的連結。
- 沒登入時顯示「對戰要先登入帳號，才能和朋友互相挑戰。」和去 `.account` 的連結。
- 出現時 `refresh`。

**挑牌組**

- 已收集的卡排成格子，點一下加入／移出，識別碼 `deck-card-<code>`。
- 上方 5 個槽，識別碼 `deck-slot-1`…`deck-slot-5`。每槽有上下移的按鈕 `deck-up-<code>` / `deck-down-<code>`；可另加拖曳。
- 預填：
  - preselect 的卡放第 1 槽；
  - 沒有 preselect 時預填上次的牌組（UserDefaults `battle.lastDeck`，代號陣列，依順序；只留還收集著的）。
- 送出鈕 `deck-submit`：
  - 「發出挑戰」：沒暱稱先開 `NicknameSheet`。成功後同畫面換成挑戰碼面板：
    - 大字碼 `battle-code-label`；
    - 「7 天內有效」；
    - `ShareLink`（`battle-share`），內容是 `BattleShare.text(code:)`；
    - 「回對戰首頁」。
  - 「應戰」：成功後 push `.battleReplay(id:)`。
- 錯誤顯示在送出鈕上方的 `SkinCard`，識別碼 `battle-error`。
- 卡用 `store.data.game?.deckCard(code:order:series:)` 組，series 用 `DexSeries.of(fund)`。目錄裡找不到基金的代號不列。

**應戰預覽**

- peek 之後顯示「{暱稱} 向你挑戰」、5 張卡（不顯示順序與等級）、「還有 N 天」。
- 按鈕「挑牌組應戰」 `challenge-pick` → push `.deckBuilder(preselect: nil, challenge: code)`。
- 錯誤時顯示訊息 `battle-error`，加「回對戰首頁」。

**回放**

- 從 `game.battleHistory` 找 id，用 `Battle.seed(hex:)` 與 `Battle.simulate` 重算事件。
- 雙方角色面對面，依事件播：
  - 出手、扣血數字；
  - 相剋提示：150／170 顯示「剋！」，75 顯示「被剋」；
  - 觸發的招式名稱、體力條、每回合結果。
- 每一擊約 0.45 秒。
- 「減少動態效果」（`@Environment(\.motionReduced)`）時改成淡入淡出加文字紀錄。
- 識別碼：略過 `replay-skip`、重播 `replay-again`、結果 `replay-result`。
- 結果文字：
  - 「你贏了！」或「這次輸了，再接再厲」；
  - 比分「3:1」；
  - `BattleService.rewards[id]` 有值時加「+10 金幣」「+1 訓練點」。
- 出現時 `markBattleSeen(id)`。
- 找不到紀錄就顯示「找不到這場對戰」。

**訓練**

- 顯示：
  - 卡（`BattleCardTile`）；
  - 「訓練點 N」 `training-balance`；
  - 「升到 Lv{L+1} 要 {cost} 點」與「升級」 `training-levelup`。
- 四項素質各一列：「攻 14（2 點）　＋1」，按鈕識別碼 `training-stat-atk`、`-def`、`-hp`、`-spd`，可分配點數 > 0 才能按。
- 「重新分配」 `training-respec`：本月用過就停用，顯示「下個月可以再用」。
- 5 級起顯示「招式強化」與 `enhancedSummary`。
- 10 級且還沒選時，顯示兩個按鈕：
  - 「學第二招：{名稱}」 `training-lv10-move`；
  - 「相剋 ×1.7」 `training-lv10-boost`。
- 錯誤用 `TrainingError.message`，識別碼 `training-error`。
- 另有說明區「訓練點怎麼來」：列出 `Training.Source` 的 label、cadence、points。

**每日卡片**（大廳）

- 標題「每日」。
- 簽到：
  - 今天已簽到顯示「今天已簽到 +1」 `daily-checkin`；
  - 7 顆點用 `Training.streakDots`；
  - 「連續 N 天」。
- 每日一題：
  - 還沒答時是「每日一題」按鈕 `daily-quiz-open`；
  - 答過顯示「今天答對了」或「今天答過了」。
- 「訓練點 N」。
- 識別碼 `daily-card`。

`DailyQuizSheet`：

- 主題標籤、題目、四個選項 `quiz-choice-0`…`3`。
- 選了之後顯示對錯、解說、「+1 訓練點」，識別碼 `quiz-result`。
- 「關閉」 `quiz-close`。
- 用 `answerQuiz` 存進遊戲狀態。

**其他元件**

- `NicknameSheet`：
  - 輸入框 `nickname-field`，打字時就用 `NicknameRules.problem` 檢查；
  - 「儲存」 `nickname-save`；
  - 錯誤 `nickname-error`；
  - 說明「對手只看得到你的暱稱和出戰的卡，看不到持股、金額和電子郵件。」
- `TypeWheelView`：
  - 四個系列圍成一圈，箭頭依序是市值型 → 主題 → 高股息 → 債券 → 市值型；
  - 文字：「剋到對方傷害 ×1.5，被剋 ×0.75，對角不加不減。這只是遊戲規則，跟市場上誰好誰壞沒有關係。」；
  - 加上 `BattleDisclaimer`。
- `DexBattleButtons(code: String)`：
  - 卡已收集時，顯示「拿去對戰」 `dex-battle`（NavigationLink `.deckBuilder(preselect: code, challenge: nil)`）與「訓練」 `dex-train`（NavigationLink `.cardTraining(code: code)`）；
  - 沒收集時是空的；
  - 樣式用 `SkinButtonStyle`，`seed: SkinSeed.of("拿去對戰")` 和 `SkinSeed.of("訓練")`。
- `BattleShare.text(code:)` 逐字：

  `我在存股獸向你發出卡牌挑戰！挑戰碼 {code}，7 天內有效。打開存股獸 › 對戰 › 輸入挑戰碼就能應戰：etftogo://battle?code={code}`

  其中的連結用 `AppURL.battle(code:).absoluteString`。

### C.6 C 的測試

- `ServerBattle` 解碼（waiting 與 done 各一份範例 JSON，日期格式同 §B.6）。
- `record()`：用參考戰 1 的牌組與種子，winner 為 a、比分 3–2。
- `MemoryBattleBackend` 的流程：
  - 發出 → list 之後變 done；
  - 應戰 `123456`；
  - 錯誤碼。
- `NicknameRules`：§C.2 的向量與清單檢查。
- `BattleShare.text` 逐字比對。

---

## D. 接線（既有檔案）

D 擁有下列既有檔案的修改，以及 UI 測試與字型：

- `App/HomeScreens.swift`
- `App/Lobby/LobbyShortcuts.swift`
- `App/Lobby/LobbyView.swift`
- `App/Lobby/LobbyReplayPlayer.swift`
- `App/Lobby/Feature.swift`
- `App/Lobby/AppRouter.swift`
- `App/Lobby/DemoArguments.swift`
- `App/ETFToGoApp.swift`
- `App/Widget/AppURL.swift`
- `App/Dex/DexCardView.swift`
- `App/PrivacyInfo.xcprivacy`
- `project.yml`
- `Scripts/subset_fonts.py`
- `App/Resources/Fonts/*`（重新子集化）
- `Tests/LobbyShortcutTests.swift`
- `Tests/LobbyReplayPlayerTests.swift`
- 新檔 `Tests/AppURLBattleTests.swift`
- `UITests/*`

要接的點（完整清單）：

### D.1 路由

在 `enum AppRoute` 的 `case combo …` 之前加：

```swift
    /// 對戰（設計 5.3）：首頁、挑牌組（preselect：圖鑑卡「拿去對戰」帶來的代號；challenge：要應戰的挑戰碼）、回放、
    /// 卡牌訓練、輸入挑戰碼後的預覽。
    case battleHome, deckBuilder(preselect: String?, challenge: String?), battleReplay(id: String), cardTraining(code: String), challenge(code: String)
```

`RouteView` 加：

```swift
        case .battleHome: BattleHomeView()
        case .deckBuilder(let preselect, let challenge): DeckBuilderView(preselect: preselect, challenge: challenge)
        case .battleReplay(let id): BattleReplayView(id: id)
        case .cardTraining(let code): CardTrainingView(code: code)
        case .challenge(let code): ChallengeAcceptView(code: code)
```

### D.2 大廳入口 `LobbyShortcut.battle`

- `case dex, battle, reminders, notices, report, member`
- `left = [.dex, .battle, .reminders]`，`right` 不變。註解改成「成就在左欄最上面，所以左欄 4 個、右欄 3 個」。
- `spacing` 由 12 改成 6：4 × 70 + 3 × 6 + 8 = 306 ≤ `LobbyStage.height` 310。`objectHeight` 與 `column` 不變。
- `.battle` 的各屬性：

  | 屬性 | 值 |
  |---|---|
  | title | 對戰 |
  | label | 卡牌對戰 |
  | icon | `.art("tool-compare")` |
  | route | `.battleHome` |

- `parent`：`self == .dex || self == .battle ? .find : .tools`

### D.3 大廳的紅點與每日卡片

- `LobbyView` 的 `shortcut(_:unreadNotices:)`：`.battle` 的 badge 是 `LobbyShortcut.badgeText(game.unseenBattles)`，`game = store.data.game ?? GameState()`。
- `DailyCard()` 放在 `questCard(...)` 的正下方，同一個 VStack 裡。

### D.4 大廳重播

`LobbyReplayPlayer`：`replay.trainingGained > 0` 時，在「+N XP」之後浮出「+N 訓練點」。D 自己在 `LobbyReplayPlan` 加 `trainingAt: Double?` 和它的時間，並更新 `LobbyReplayPlayerTests`。

### D.5 深層連結（`AppURL.swift`，只能用 Foundation：小工具也編它）

```swift
    /// 對戰挑戰的連結：etftogo://battle?code=123456。
    static func battle(code: String) -> URL { URL(string: "etftogo://battle?code=\(code)")! }
    /// scheme 是 etftogo、host 是 battle、query 的 code 剛好 6 個 ASCII 數字才回傳，否則 nil。
    static func battleCode(from url: URL) -> String?
```

`battleCode` 用 `URLComponents(url:resolvingAgainstBaseURL:)?.queryItems`，scheme 與 host 不分大小寫，數字用 `unicodeScalars` 檢查 48…57。測試寫在 `Tests/AppURLBattleTests.swift`：

| 輸入 | 結果 |
|---|---|
| `etftogo://battle?code=123456` | "123456" |
| `ETFTOGO://Battle?code=123456` | "123456" |
| `etftogo://battle?code=12345` | nil |
| `etftogo://battle?code=１２３４５６`（全形） | nil |
| `etftogo://lobby` | nil |
| `etftogo://auth-callback?code=123456` | nil |

`opensLobby` 不變。

### D.6 路由器與開啟網址

- `AppRouter` 加 `@Published var challengeCode: String?`。
- `ETFToGoApp.swift` 有兩個 `.onOpenURL`，兩個都設，所以不管哪一個收到都一樣：
  - `LaunchGate` 上的（App 鎖著或還沒登入時也收得到）；
  - 既有 `RootView` 的。
  - 內容：`if let code = AppURL.battleCode(from: url) { AppRouter.shared.challengeCode = code }`。
- `RootView` 加：

  ```swift
  .onChange(of: router.challengeCode, initial: true) { _, code in
      guard let code else { return }
      router.challengeCode = nil
      navigation.openIn(.find, .challenge(code: code))
  }
  ```

### D.7 自動簽到與對戰刷新（`RootView`）

`checkIn()`：

```swift
guard !store.recordsLocked else { return }
let game = store.data.game ?? GameState()
guard !game.checkedIn(on: GameState.day(Date())) else { return }
try? store.updateGame { _ = $0.checkIn(now: Date()) }
```

在這三個時機呼叫：

- `.task`
- `scenePhase` 變成 `.active` 時
- `store.recordsLocked` 變成 false 時

同一組時機也呼叫 `Task { await BattleService.shared.refreshIfStale(store: store) }`（它自己會檢查有沒有登入）。

### D.8 測試用的直達路徑

`Feature.launchStack`，都加 `where testing`：

| `--open` | 路徑 |
|---|---|
| `battle` | `[.feature(.find), .battleHome]` |
| `deckBuilder` | `[.feature(.find), .battleHome, .deckBuilder(preselect: symbol, challenge: nil)]` |
| `battleReplay` | `[.feature(.find), .battleHome, .battleReplay(id: "demo-battle")]` |
| `training` | `[.feature(.find), .dexCard(symbol), .cardTraining(code: symbol)]` |
| `challenge` | `[.feature(.find), .battleHome, .challenge(code: "123456")]` |

### D.9 示範參數（`DemoArguments`，只在 `--ui-testing` 下）

| 參數 | 效果 |
|---|---|
| `--demo-cards` | `collected[code] = now`，代號是 0050、00878、006208、00679B、00713、0056、00919；直接設，不給獎勵 |
| `--demo-training <n>` | `trainingLedger["train|demo"] = n` |
| `--demo-battle` | 收集 `Battle.demoDeckA` 的 5 張，`battleHistory = [Battle.demoRecord(now: now)]`；直接設，不走 `recordBattle`，所以不給獎勵，大廳紅點是 1 |
| `--demo-nickname` | C 的 `MemoryBattleBackend` 自己讀，D 只補註解 |

檔頭註解要補上這幾個參數。

### D.10 圖鑑卡

`DexCardView` 在「PK 比一比／加入口袋」那個 `HStack` 的下一行放 `DexBattleButtons(code: current)`。

### D.11 隱私

`PrivacyView` 在「資料存放」那張卡之後加一張卡：標題「對戰與暱稱」，內文逐字：

> 發出或接受挑戰時，你的暱稱和出戰的 5 張卡（含訓練等級）會存在雲端，只有對戰雙方看得到；對手看不到你的持股、金額和電子郵件。等待中的挑戰 7 天後失效，完成的對戰保留 1 年；刪除帳號時會一併刪除。

對外的隱私權政策用同一段（由使用者發布）。

`App/PrivacyInfo.xcprivacy` 加兩種收集的資料型別：

- `NSPrivacyCollectedDataTypeUserID`（暱稱）
- `NSPrivacyCollectedDataTypeGameplayContent`（出戰的牌組與對戰紀錄）

兩種都是 Linked = true、Tracking = false、用途 AppFunctionality。App Store Connect 的隱私標籤由使用者更新。

### D.12 字型

- `Scripts/subset_fonts.py` 的 `SYSTEM_FONT_FILES` 加 `"nickname-blocklist.json"`：這個檔永遠不畫在畫面上。
- 所有包合併之後最後做：
  1. `python Scripts/subset_fonts.py`（從 git 歷史讀完整字型、只讀不改 git 狀態）；
  2. 再跑 `python Scripts/subset_fonts.py --check`，要全綠。

### D.13 `project.yml`

小工具的 excludes 加 `- Resources/quiz-bank.json`。App 目標不用改：`App` 與 `PocketCore/Sources/PocketCore` 已經整個帶上。

### D.14 既有測試

`Tests/LobbyShortcutTests.swift`：

- `left.count + 1 == right.count` 改成 `left.count == right.count`，並註明成就站在左欄上面。
- 欄高改成 `4 * objectHeight + 3 * spacing + 8 <= LobbyStage.height`。
- `.dex` 與 `.battle` 在 `.find` 底下，其餘在 `.tools` 底下。
- 標題與圖示不重複的測試照舊（「對戰」兩個字、`tool-compare` 沒人用過）。

### D.15 UI 測試

用 `MemoryBattleBackend`；共同參數 `--ui-testing --skip-onboarding --quiet-toasts`。

1. **發出挑戰**：加 `--demo-cards --demo-training 50`。
   1. 點 `lobby-side-battle` → `battle-issue`；
   2. 暱稱面板輸入「Tester」→ `nickname-save`；
   3. 選 5 張 → `deck-submit`；
   4. `battle-code-label` 是 654321，`battle-share` 存在。
2. **應戰**：加 `--demo-cards --demo-nickname`。
   1. 在首頁輸入 123456 → `battle-code-go`；
   2. `challenge-pick` → 選 5 張 → `deck-submit`；
   3. 回放 `replay-skip` → `replay-result` 存在。
3. **回放示範**：`--demo-battle --open battleReplay`。`replay-skip` 之後，`replay-result` 含「你贏了！」。
4. **訓練**：`--demo-cards --demo-training 20 --open training --symbol 0050`。點 `training-levelup` → `training-stat-atk`，攻變成 12。
5. **每日一題**：在大廳點 `daily-quiz-open` → `quiz-choice-0`，`quiz-result` 存在。
6. **深層連結**：`XCUIApplication().open(URL(string: "etftogo://battle?code=123456")!)` 之後，`challenge-pick` 存在。
7. **每款皮膚截圖**：對戰首頁、挑牌組、回放（略過後）、訓練、每日卡片，比照既有的皮膚截圖矩陣。

---

## E、H（只寫需要它們做的事）

- **H**：照 §A.18 合併五個新欄位，並在 SyncPayload 的測試加對應案例。
- **E**：
  - 成就牆依 `Achievements.battleIDs` 分出「對戰」組；
  - 四個成就的圖示（沒補之前是 `.badge`）；
  - 對戰入口若要換專屬美術，同時改 `LobbyShortcut.battle.icon`，而且要跟其他入口的圖示都不同。

---

## 給使用者的待決事項（不擋開發）

1. 設計 4.3 的表與平衡說明不一致：
   - 表列出的每天來源最多 5 點／天（簽到 1 + 一題 1 + 對戰 3），一個月約 150 點；
   - 說明卻寫「每天的來源一個月最多約 30 點」。
   - 本合約照表的數字。要降的話，改 `Training.Source.points` 或 `Battle.trainedBattlesPerDay` 即可。
2. `etftogo://` 自訂網址在 LINE 等 App 裡不一定能點，主要的路徑是輸入挑戰碼。要讓連結在哪裡都能點，需要網域（universal link），之後再談。
3. 系列由手機送上去，伺服器沒有目錄，無法核對。兩支手機都用存下的系列計算，結果一定相同；改過的 App 可以謊報系列。目前是朋友間的對戰，獎勵每天最多 50 金幣，先接受；之後可以在伺服器放一份代號對系列的表。
4. SQL 與 Edge Function 尚未套用與部署，需要使用者看過 SQL 並同意（§B.10）。
5. 招式名稱與設計的舉例一致：先制、鐵壁減半、回氣 3。另外為了平衡多加了數值：先制第一擊 ×1.6，以及其餘 9 招。

---

## 附錄 1：參考戰的完整事件（規範）

格式是 Python 參考模型的輸出：

- `hit`：`(回合, 攻擊方, 第幾擊, 傷害, 亂數, hpA, hpB)`
- `reflect`：`(回合, 回敬方, 傷害, hpA, hpB)`
- `heal`：`(回合, 回復方, 量, hpA, hpB)`
- `ko`：`(回合, 倒下方)`
- `roundStart`：`(回合, 先手, 是否抽籤, a 方生效招式, b 方生效招式)`
- `roundEnd`：`(回合, 贏家, hpA, hpB, winsA, winsB, 是否抽籤)`

**參考戰 1**（種子 `0x0123456789abcdef`）→ `a ['a','b','b','a','a'] {'a':3,'b':2}`

```
('roundStart', 1, 'b', True, ['lastStand'], ['recover'])
('hit', 1, 'b', 1, 5, 107, 25, 30)
('hit', 1, 'a', 1, 5, 95, 25, 25)
('hit', 1, 'b', 2, 5, 101, 20, 25)
('hit', 1, 'a', 2, 5, 95, 20, 20)
('hit', 1, 'b', 3, 5, 94, 15, 20)
('hit', 1, 'a', 3, 6, 95, 15, 14)
('hit', 1, 'b', 4, 5, 93, 10, 14)
('hit', 1, 'a', 4, 7, 104, 10, 7)
('hit', 1, 'b', 5, 5, 96, 5, 7)
('hit', 1, 'a', 5, 6, 95, 5, 1)
('heal', 1, 'b', 3, 5, 4)
('roundEnd', 1, 'a', 5, 4, 1, 0, False)
('roundStart', 2, 'a', True, ['counter'], ['recover'])
('hit', 2, 'a', 1, 5, 92, 30, 25)
('hit', 2, 'b', 1, 5, 97, 25, 25)
('reflect', 2, 'a', 1, 25, 24)
('hit', 2, 'a', 2, 5, 98, 25, 19)
('hit', 2, 'b', 2, 5, 93, 20, 19)
('reflect', 2, 'a', 1, 20, 18)
('hit', 2, 'a', 3, 5, 95, 20, 13)
('hit', 2, 'b', 3, 6, 110, 14, 13)
('reflect', 2, 'a', 1, 14, 12)
('hit', 2, 'a', 4, 5, 102, 14, 7)
('hit', 2, 'b', 4, 5, 96, 9, 7)
('hit', 2, 'a', 5, 5, 108, 9, 2)
('hit', 2, 'b', 5, 5, 100, 4, 2)
('heal', 2, 'b', 3, 4, 5)
('roundEnd', 2, 'b', 4, 5, 1, 1, False)
('roundStart', 3, 'a', True, ['pierce'], ['recover'])
('hit', 3, 'a', 1, 4, 91, 30, 26)
('hit', 3, 'b', 1, 8, 100, 22, 26)
('hit', 3, 'a', 2, 4, 99, 22, 22)
('hit', 3, 'b', 2, 8, 100, 14, 22)
('hit', 3, 'a', 3, 4, 98, 14, 18)
('hit', 3, 'b', 3, 7, 97, 7, 18)
('hit', 3, 'a', 4, 4, 98, 7, 14)
('hit', 3, 'b', 4, 7, 91, 0, 14)
('ko', 3, 'a')
('heal', 3, 'b', 3, 0, 17)
('roundEnd', 3, 'b', 0, 17, 1, 2, False)
('roundStart', 4, 'b', False, ['ironWall'], ['first'])
('hit', 4, 'b', 1, 4, 110, 26, 30)
('hit', 4, 'a', 1, 5, 95, 26, 25)
('hit', 4, 'b', 2, 5, 92, 21, 25)
('hit', 4, 'a', 2, 5, 95, 21, 20)
('hit', 4, 'b', 3, 5, 103, 16, 20)
('hit', 4, 'a', 3, 5, 94, 16, 15)
('hit', 4, 'b', 4, 5, 105, 11, 15)
('hit', 4, 'a', 4, 5, 104, 11, 10)
('hit', 4, 'b', 5, 5, 105, 6, 10)
('hit', 4, 'a', 5, 5, 105, 6, 5)
('roundEnd', 4, 'a', 6, 5, 2, 2, False)
('roundStart', 5, 'a', True, ['combo'], ['recover'])
('hit', 5, 'a', 1, 5, 90, 30, 25)
('hit', 5, 'b', 1, 5, 91, 25, 25)
('hit', 5, 'a', 2, 5, 104, 25, 20)
('hit', 5, 'b', 2, 5, 105, 20, 20)
('hit', 5, 'a', 3, 5, 109, 20, 15)
('hit', 5, 'b', 3, 5, 103, 15, 15)
('hit', 5, 'a', 4, 5, 101, 15, 10)
('hit', 5, 'b', 4, 5, 95, 10, 10)
('hit', 5, 'a', 5, 6, 110, 10, 4)
('hit', 5, 'b', 5, 5, 104, 5, 4)
('hit', 5, 'a', 6, 3, 99, 5, 1)
('heal', 5, 'b', 3, 5, 4)
('roundEnd', 5, 'a', 5, 4, 3, 2, False)
('battleEnd', 'a', 3, 2)
```

**參考戰 2**（種子 0）→ `a ['a','b','a','a'] {'a':3,'b':1}`

```
('roundStart', 1, 'a', False, ['lastStand', 'insight'], [])
('hit', 1, 'a', 1, 10, 106, 42, 32)
('hit', 1, 'b', 1, 7, 105, 35, 32)
('hit', 1, 'a', 2, 10, 106, 35, 22)
('hit', 1, 'b', 2, 7, 94, 28, 22)
('hit', 1, 'a', 3, 10, 106, 28, 12)
('hit', 1, 'b', 3, 7, 99, 21, 12)
('hit', 1, 'a', 4, 14, 98, 21, 0)
('ko', 1, 'b')
('roundEnd', 1, 'a', 21, 0, 1, 0, False)
('roundStart', 2, 'b', False, ['counter'], ['recover', 'combo'])
('hit', 2, 'b', 1, 11, 92, 25, 48)
('reflect', 2, 'a', 2, 25, 46)
('hit', 2, 'a', 1, 9, 98, 25, 37)
('hit', 2, 'b', 2, 11, 95, 14, 37)
('reflect', 2, 'a', 2, 14, 35)
('hit', 2, 'a', 2, 10, 109, 14, 25)
('hit', 2, 'b', 3, 11, 94, 3, 25)
('reflect', 2, 'a', 2, 3, 23)
('hit', 2, 'a', 3, 9, 105, 3, 14)
('hit', 2, 'b', 4, 13, 105, 0, 14)
('ko', 2, 'a')
('heal', 2, 'b', 8, 0, 22)
('roundEnd', 2, 'b', 0, 22, 1, 1, False)
('roundStart', 3, 'a', False, ['pierce'], ['recover'])
('hit', 3, 'a', 1, 7, 92, 48, 29)
('hit', 3, 'b', 1, 8, 103, 40, 29)
('hit', 3, 'a', 2, 8, 108, 40, 21)
('hit', 3, 'b', 2, 8, 110, 32, 21)
('hit', 3, 'a', 3, 7, 96, 32, 14)
('hit', 3, 'b', 3, 8, 103, 24, 14)
('hit', 3, 'a', 4, 7, 102, 24, 7)
('hit', 3, 'b', 4, 7, 93, 17, 7)
('hit', 3, 'a', 5, 7, 96, 17, 0)
('ko', 3, 'b')
('roundEnd', 3, 'a', 17, 0, 2, 1, False)
('roundStart', 4, 'b', False, ['ironWall'], ['first'])
('hit', 4, 'b', 1, 2, 97, 40, 30)
('hit', 4, 'a', 1, 5, 96, 40, 25)
('hit', 4, 'b', 2, 1, 104, 39, 25)
('hit', 4, 'a', 2, 6, 110, 39, 19)
('hit', 4, 'b', 3, 2, 106, 37, 19)
('hit', 4, 'a', 3, 5, 91, 37, 14)
('hit', 4, 'b', 4, 2, 91, 35, 14)
('hit', 4, 'a', 4, 5, 94, 35, 9)
('hit', 4, 'b', 5, 2, 110, 33, 9)
('hit', 4, 'a', 5, 5, 108, 33, 4)
('roundEnd', 4, 'a', 33, 4, 3, 1, False)
('battleEnd', 'a', 3, 1)
```

## 附錄 2：Python 參考模型（規範的計算依據）

```python
M = (1 << 64) - 1
def fnv1a64(s):
    h = 0xcbf29ce484222325
    for b in s.encode('utf-8'):
        h ^= b
        h = (h * 0x100000001b3) & M
    return h

class SplitMix64:
    def __init__(self, seed): self.s = seed & M
    def next(self):
        self.s = (self.s + 0x9E3779B97F4A7C15) & M
        z = self.s
        z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & M
        z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & M
        return z ^ (z >> 31)

MOVES = ["first","ironWall","recover","charge","counter","pierce","combo","sturdy","lastStand","intimidate","insight","steady"]
def primary(code): return MOVES[fnv1a64(code) % 12]
def second(code):
    p = primary(code)
    rest = [m for m in MOVES if m != p]
    return rest[fnv1a64(code + "#2") % 11]

WHEEL = {"marketCap": "theme", "theme": "highDividend", "highDividend": "bond", "bond": "marketCap"}
ENH = 5
def moves_of(card):
    m = [primary(card["code"])]
    if card["level"] == 10 and card.get("lv10") == "move": m.append(second(card["code"]))
    return m
def fighter(card, moves):
    a = card["alloc"]; enh = card["level"] >= ENH
    f = dict(series=card["series"], moves=moves, enhanced=enh, boost=card["level"] == 10 and card.get("lv10") == "boost",
             atk=10 + 2*a["atk"], df=10 + 2*a["def"], maxhp=30 + 6*a["hp"], spd=10 + 2*a["spd"])
    if "sturdy" in moves: f["maxhp"] += 10 if enh else 4
    return f
def has(f, m): return m in f["moves"]
def type_pct(X, Y):
    if WHEEL[X["series"]] == Y["series"]: p = 170 if X["boost"] else 150
    elif WHEEL[Y["series"]] == X["series"]: p = 75
    else: p = 100
    if p == 75 and has(X, "insight") and X["enhanced"]: p = 100
    return p
def simulate(deckA, deckB, seed):
    rng = SplitMix64(seed)
    A = sorted(deckA, key=lambda c: c["order"]); B = sorted(deckB, key=lambda c: c["order"])
    wins = {"a": 0, "b": 0}; events = []; rounds = []
    for r in range(5):
        ma, mb = moves_of(A[r]), moves_of(B[r])
        ca, cb = "insight" in mb, "insight" in ma   # cancelled
        if ca: ma = [m for m in ma if m == "insight"]
        if cb: mb = [m for m in mb if m == "insight"]
        F = {"a": fighter(A[r], ma), "b": fighter(B[r], mb)}
        hp = {s: F[s]["maxhp"] for s in "ab"}
        pa, pb = has(F["a"], "first"), has(F["b"], "first")
        byseed = False
        if pa != pb: first = "a" if pa else "b"
        elif F["a"]["spd"] != F["b"]["spd"]: first = "a" if F["a"]["spd"] > F["b"]["spd"] else "b"
        else: first = "a" if rng.next() % 2 == 0 else "b"; byseed = True
        sec = "b" if first == "a" else "a"
        events.append(("roundStart", r+1, first, byseed, ma, mb))
        limit = {s: (6 if has(F[s], "combo") else 5) for s in "ab"}
        taken = {"a": 0, "b": 0}; refl = {"a": 0, "b": 0}
        for t in range(2 * max(limit.values())):
            att = first if t % 2 == 0 else sec; de = "b" if att == "a" else "a"; n = t // 2 + 1
            if n > limit[att]: continue
            X, Y = F[att], F[de]
            roll = 90 + rng.next() % 21
            if has(X, "steady") and (X["enhanced"] or n <= 3): roll = 110
            elif has(Y, "steady") and Y["enhanced"]: roll = 90
            df = Y["df"]
            if has(X, "pierce"): df = max(0, df - (3 if X["enhanced"] else 1))
            base2 = max(0, 2*X["atk"] - df)
            num = base2 * type_pct(X, Y) * roll; den = 20000
            mods = []
            if has(X, "first") and (n == 1 or (X["enhanced"] and n == 2)): mods.append(160)
            if has(X, "charge") and (n == 3 or (X["enhanced"] and n == 5)): mods.append(160)
            if has(X, "combo") and n == 6: mods.append(150 if X["enhanced"] else 60)
            if has(X, "lastStand") and hp[att] * 2 <= X["maxhp"]: mods.append(160 if X["enhanced"] else 125)
            if has(Y, "ironWall") and taken[de] < (2 if Y["enhanced"] else 1): mods.append(50)
            if has(Y, "intimidate"): mods.append(80 if Y["enhanced"] else 90)
            for m in mods: num *= m; den *= 100
            dmg = max(1, (num + den // 2) // den)
            hp[de] = max(0, hp[de] - dmg); taken[de] += 1
            events.append(("hit", r+1, att, n, dmg, roll, hp["a"], hp["b"]))
            if hp[de] == 0: events.append(("ko", r+1, de)); break
            if has(Y, "counter") and refl[de] < 3:
                rd = 2 if Y["enhanced"] else 1
                hp[att] = max(0, hp[att] - rd); refl[de] += 1
                events.append(("reflect", r+1, de, rd, hp["a"], hp["b"]))
                if hp[att] == 0: events.append(("ko", r+1, att)); break
        for s in ("a", "b"):
            if has(F[s], "recover") and hp[s] > 0:
                amt = min(8 if F[s]["enhanced"] else 3, F[s]["maxhp"] - hp[s])
                if amt > 0: hp[s] += amt; events.append(("heal", r+1, s, amt, hp["a"], hp["b"]))
        l, rr = hp["a"] * F["b"]["maxhp"], hp["b"] * F["a"]["maxhp"]; bys = False
        if l != rr: w = "a" if l > rr else "b"
        elif hp["a"] != hp["b"]: w = "a" if hp["a"] > hp["b"] else "b"
        else: w = "a" if rng.next() % 2 == 0 else "b"; bys = True
        wins[w] += 1; rounds.append(w)
        events.append(("roundEnd", r+1, w, hp["a"], hp["b"], wins["a"], wins["b"], bys))
        if wins[w] == 3: break
    winner = "a" if wins["a"] == 3 else "b"
    events.append(("battleEnd", winner, wins["a"], wins["b"]))
    return winner, rounds, wins, events
```
