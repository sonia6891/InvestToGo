import SwiftUI

// 對戰 (contract 2026-12-06 §C.5): the pieces every battle screen shares. A card's battle numbers are game rules only
// (its code's move, its series and its training): no screen here shows a fund's price, fee, size or yield, and nothing
// says one fund is better than another.

/// The battle screens' shared words, in one place so the screens and the tests say the same thing.
enum BattleText {
    static let offline = "連不上網路，請稍後再試。"
    static let expired = "登入已過期，請重新登入。"
    static let signedOut = "對戰要先登入帳號，才能和朋友互相挑戰。"
    /// The platform's 404 when the Edge Function is not deployed yet.
    static let notOpen = "對戰服務還沒開放，敬請期待！"
    static let unreadable = "對戰伺服器的回應讀不懂，請更新 App 後再試。"
    static let unknown = "出了點問題，請稍後再試。"
    static let nicknameRequired = "先取一個暱稱才能對戰。"
    static let codeNotFound = "找不到這個挑戰碼，可能打錯或已經失效。"
    static let ownChallenge = "這是你自己發出的挑戰，傳給朋友吧！"
    static let codeUsed = "這個挑戰已經有人應戰了。"
    static let deckShape = "牌組要剛好 5 張不同的卡，排好 1 到 5 的順序。"
    static let battleNotFound = "找不到這場對戰。"
    static let privacy = "對手只看得到你的暱稱和出戰的卡，看不到持股、金額和電子郵件。"
    static let wheel = "剋到對方傷害 ×1.5，被剋 ×0.75，對角不加不減。這只是遊戲規則，跟市場上誰好誰壞沒有關係。"

    // 面對面對戰 (design 2026-12-08 §5.8, word for word; f2fBroken from §5.4, f2fCannotHost from §5.3).
    static let f2fBluetoothOff = "藍牙沒開。從控制中心打開藍牙，再試一次。"
    static let f2fUnauthorized = "存股獸沒有藍牙權限。到『設定 › 存股獸』打開藍牙，就能面對面對戰。"
    static let f2fUnsupported = "這支手機不能用藍牙對戰。"
    static let f2fNoRooms = "附近還沒有房間。請朋友按『開房間』，兩支手機靠近一點。"
    static let f2fBusy = "這個房間已經有人了。"
    static let f2fVersion = "版本不同，請兩支手機都更新到最新版。"
    static let f2fDisconnected = "連線中斷了，這場不算。"
    static let f2fDeckMismatch = "對方的牌組對不上，這場不算。"
    static let f2fResultMismatch = "雙方算出的結果不同，請兩支手機都更新到最新版。"
    static let f2fOpponentLeft = "對方離開了。"
    /// A message that can not be read or comes out of order.
    static let f2fBroken = "連線出了問題，這場不算。"
    /// The 開房間 button's note on a phone that can not host.
    static let f2fCannotHost = "這支手機只能加入房間，請朋友開房間"
    /// The replay's endings after a face-to-face or practice battle.
    static let f2fAgain = "再打一場"
    static let f2fPracticeAgain = "再練一場"
    static let f2fLeave = "離開"
    static let f2fPracticeNote = "練習賽不會得到獎勵"
    /// 面對面對戰's own screens (design 2026-12-08 §5.1 and §5.9; their words where the design has them).
    static let f2fTitle = "面對面對戰"
    static let f2fHost = "開房間"
    static let f2fJoin = "加入"
    static let f2fPractice = "跟小存練習"
    static let f2fFriendTitle = "和旁邊的朋友對戰"
    static let f2fFriendSubtitle = "一人開房間、一人加入，用藍牙連線，不用登入、不用連網"
    static let f2fPracticeTitle = "練習"
    static let f2fPracticeSubtitle = "跟小存打一場，不用藍牙；練習賽不會得到獎勵"
    static let f2fRoomNumber = "房號"
    static let f2fWaitingFriend = "等朋友加入…"
    /// 跟小存練習 before 小存 is in: no room number, 小存 is on its way.
    static let f2fPracticeJoining = "小存加入中…"
    static let f2fRoomsTitle = "附近的房間"
    static let f2fRoomsSubtitle = "訊號強的排前面，點一個就開始連線"
    static let f2fConnecting = "連線中…"
    static let f2fStart = "開打"
    static let f2fWaitStart = "等對方按「開打」…"
    static let f2fReady = "準備好了"
    static let f2fYouReady = "你準備好了"
    static let f2fOpponentPicking = "對方挑牌中…"
    static let f2fOpponentReady = "對方準備好了"
    static let f2fSettings = "打開設定"

    static func serverDown(_ status: Int) -> String { "對戰伺服器暫時無法使用（\(status)），請稍後再試。" }
    static func collectMore(_ count: Int) -> String { "收集 5 張圖鑑卡才能組牌組（目前 \(count) 張）" }
    static func daysLeft(_ days: Int) -> String { "還有 \(days) 天" }
    static func f2fRoom(_ code: String) -> String { "房號 \(code)" }
    static func f2fJoined(_ name: String) -> String { "『\(name)』加入了" }
    static func f2fConfirm(_ name: String) -> String { "要和『\(name)』對戰嗎？" }
    static func f2fNickname(_ name: String) -> String { "暱稱：\(name)" }
    static func f2fOpponent(_ name: String) -> String { "對手：\(name)" }
}

/// One line at the foot of every battle screen: the numbers are a game.
struct BattleDisclaimer: View {
    @Environment(\.skin) private var skin

    init() {}

    var body: some View {
        Text(Battle.disclaimer)
            .skinFont(.body(11))
            .foregroundStyle(skin.color(\.sub))
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("battle-disclaimer")
    }
}

/// A failed call's message on the skin's card (identifier `battle-error`).
struct BattleErrorCard: View {
    private let message: String

    init(_ message: String) { self.message = message }

    var body: some View {
        SkinCard {
            Text(message).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("battle-error")
    }
}

/// A card's picture: its character, or its series' object while it has none. Decorative: the name says who it is.
struct BattleCharacterArt: View {
    @Environment(\.skin) private var skin
    private let code: String
    private let series: DexSeries

    init(code: String, series: DexSeries) { self.code = code; self.series = series }

    var body: some View {
        Color(rgb: 0x1E1D22)
            .overlay {
                if DexCharacters.asset(code) != nil {
                    CharacterArt(code: code, interpolation: .medium)
                } else {
                    SkinImage(DexCard.art(series)).padding(10)
                }
            }
            .clipShape(skin.cardShape(cornerRadius: 8, seed: SkinSeed.of(code)))
            .accessibilityHidden(true)
    }
}

/// A battle card: its picture, code, name, series, moves and, when its training is known, its level and 攻守體速.
/// `card` nil is a card seen in a challenge before accepting it (no level or stats: those stay hidden until the battle).
struct BattleCardTile: View {
    @Environment(\.skin) private var skin
    private let code: String
    private let series: DexSeries
    private let card: DeckCard?
    private let name: String?
    private let compact: Bool

    init(code: String, series: DexSeries, card: DeckCard? = nil, name: String? = nil, compact: Bool = false) {
        self.code = code; self.series = series; self.card = card; self.name = name; self.compact = compact
    }

    /// The moves the card brings: its own, plus the second one at level 10 when it learnt it.
    private var moves: [BattleMove] { card.map { BattleMoves.moves(for: $0) } ?? [BattleMoves.primary(for: code)] }

    var body: some View {
        VStack(alignment: .leading, spacing: compact ? 4 : 8) {
            BattleCharacterArt(code: code, series: series)
                .frame(height: compact ? 66 : 132)
                .frame(maxWidth: .infinity)
            heading
            Text(moves.map(\.name).joined(separator: "・"))
                .skinFont(.body(compact ? 10 : 13))
                .foregroundStyle(skin.color(\.sub))
                .lineLimit(1).minimumScaleFactor(0.7)
            if let card { stats(card) }
        }
        .padding(compact ? 6 : 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .skinSlotFrame(filled: true, rim: Color(rgb: series.hue), cornerRadius: 12, lineWidth: 2, seed: SkinSeed.of(code))
        .accessibilityElement(children: .combine)
    }

    private var heading: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(code).skinFont(.mono(compact ? 12 : 16)).foregroundStyle(skin.color(\.ink))
                Spacer(minLength: 2)
                if let card {
                    Text("Lv\(card.level)").skinFont(.mono(compact ? 10 : 13)).foregroundStyle(skin.color(\.accent))
                }
            }
            if let name {
                // The characters' names are in the system font: their rare characters are left out of the skin fonts.
                Text(name).font(.system(size: compact ? 10 : 14, weight: .bold))
                    .foregroundStyle(skin.color(\.ink))
                    .lineLimit(1).minimumScaleFactor(0.6)
            }
            if !compact { SkinTag(series.rawValue) }
        }
    }

    private func stats(_ card: DeckCard) -> some View {
        HStack(spacing: compact ? 3 : 10) {
            ForEach(BattleStat.allCases, id: \.self) { stat in
                Text("\(stat.label)\(card.alloc.value(stat))")
                    .skinFont(.mono(compact ? 9 : 12))
                    .foregroundStyle(skin.color(\.ink))
                    .lineLimit(1).minimumScaleFactor(0.6)
            }
        }
    }
}

/// 「拿去對戰」 and 「訓練」 under a collected card on its 圖鑑卡; nothing for a card not collected yet.
struct DexBattleButtons: View {
    @EnvironmentObject private var store: PortfolioStore
    private let code: String

    init(code: String) { self.code = code }

    /// Nonisolated, like `DexFoilGlint.phase`, so the unit tests can ask it off the main actor.
    nonisolated static func shows(collected: [String: Date], code: String) -> Bool { collected[code] != nil }

    var body: some View {
        if Self.shows(collected: (store.data.game ?? GameState()).collected, code: code) {
            HStack(spacing: 12) {
                NavigationLink(value: AppRoute.deckBuilder(preselect: code, challenge: nil)) { Text("拿去對戰") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 20, seed: SkinSeed.of("拿去對戰")))
                    .accessibilityIdentifier("dex-battle")
                NavigationLink(value: AppRoute.cardTraining(code: code)) { Text("訓練") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 24, seed: SkinSeed.of("訓練")))
                    .accessibilityIdentifier("dex-train")
            }
            .frame(maxWidth: .infinity)
        }
    }
}

/// What 「傳給朋友」 sends with a challenge code.
enum BattleShare {
    static func text(code: String) -> String {
        "我在存股獸向你發出卡牌挑戰！挑戰碼 \(code)，7 天內有效。打開存股獸 › 對戰 › 輸入挑戰碼就能應戰：\(AppURL.battle(code: code).absoluteString)"
    }
}

/// Building a deck: which cards can go in, the deck the builder opens with, and the last deck played.
enum BattleDeck {
    static let lastKey = "battle.lastDeck"

    /// The collected cards that can fight: in the catalogue (a code it no longer lists has no series to fight with),
    /// with a valid code, each once, in code order.
    static func candidates(collected: [String: Date], funds: [Fund]) -> [Fund] {
        var seen = Set<String>()
        let usable: [Fund] = funds.filter { (fund: Fund) -> Bool in
            collected[fund.id] != nil && DataChecks.code(fund.id) && seen.insert(fund.id).inserted
        }
        return usable.sorted { (a: Fund, b: Fund) -> Bool in a.id < b.id }
    }

    /// The deck the builder opens with: the card brought from its 圖鑑卡 alone in slot 1, otherwise the last deck's
    /// cards that can still fight, in their order. Never more than five, each once.
    static func prefill(preselect: String?, last: [String], available: [String]) -> [String] {
        let usable = Set(available)
        if let preselect { return usable.contains(preselect) ? [preselect] : [] }
        var codes: [String] = []
        for code in last where usable.contains(code) && !codes.contains(code) && codes.count < Battle.deckSize {
            codes.append(code)
        }
        return codes
    }

    /// The five cards in slot order with each card's own training, or nil unless they make a valid deck.
    static func deck(_ codes: [String], game: GameState, series: (String) -> DexSeries) -> [DeckCard]? {
        guard codes.count == Battle.deckSize else { return nil }
        let deck = codes.enumerated().map { game.deckCard(code: $0.element, order: $0.offset + 1, series: series($0.element)) }
        return Battle.isValid(deck) ? deck : nil
    }

    /// Only the ASCII digits typed, at most six: a challenge code.
    static func codeDigits(_ text: String) -> String {
        var digits = ""
        for scalar in text.unicodeScalars where (48...57).contains(scalar.value) && digits.unicodeScalars.count < 6 {
            digits.unicodeScalars.append(scalar)
        }
        return digits
    }

    static func isCode(_ text: String) -> Bool {
        text.unicodeScalars.count == 6 && text.unicodeScalars.allSatisfy { (48...57).contains($0.value) }
    }

    /// Whole days left until `date`, rounded up, never below 0: 「還有 N 天」.
    static func daysLeft(until date: Date, now: Date) -> Int {
        let seconds = date.timeIntervalSince(now)
        guard seconds > 0 else { return 0 }
        return Int((seconds / 86_400).rounded(.up))
    }

    /// A battle's date in Taipei time: 「2026/12/06 12:00」.
    static func dateText(_ date: Date) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.calendar = Calendar(identifier: .gregorian)
        format.timeZone = GameRules.taipei.timeZone
        format.dateFormat = "yyyy/MM/dd HH:mm"
        return format.string(from: date)
    }

    /// The score from this player's side: 「3:1」.
    static func score(_ record: BattleRecord) -> String {
        let mine = record.mySide == .a ? record.winsA : record.winsB
        let theirs = record.mySide == .a ? record.winsB : record.winsA
        return "\(mine):\(theirs)"
    }

    /// A history row's result: 「贏 3:1」 or 「輸 1:3」.
    static func outcome(_ record: BattleRecord) -> String { (record.won ? "贏 " : "輸 ") + score(record) }

    /// The codes of the last deck sent, in slot order.
    static func last(_ defaults: UserDefaults = .standard) -> [String] {
        resetForUITests()
        return defaults.stringArray(forKey: lastKey) ?? []
    }

    static func save(_ codes: [String], _ defaults: UserDefaults = .standard) {
        resetForUITests()
        defaults.set(codes, forKey: lastKey)
    }

    /// `--ui-testing --reset` starts without a last deck, as the app's other per-feature settings do (cleared once a
    /// launch, the first time the deck is read or written).
    private static func resetForUITests() { _ = clearedOnce }

    private static let clearedOnce: Bool = {
        let arguments = ProcessInfo.processInfo.arguments
        guard arguments.contains("--ui-testing"), arguments.contains("--reset") else { return false }
        UserDefaults.standard.removeObject(forKey: lastKey)
        return true
    }()
}
