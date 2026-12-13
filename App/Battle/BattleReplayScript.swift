import Foundation

/// What the replay's stage shows after one event of the battle (`BattleEvent`), and how long it stays.
struct ReplayFrame: Equatable {
    struct Popup: Equatable {
        /// The card that took the damage or got the 體力 back.
        let side: BattleSide
        /// 「-12」 or 「+3」.
        let text: String
    }

    /// The event's place in the battle; a new popup per event.
    var index = 0
    var round = 0
    var a: BattleFighter?
    var b: BattleFighter?
    var hpA = 0
    var hpB = 0
    var winsA = 0
    var winsB = 0
    /// The card that just hit (it steps forward).
    var attacker: BattleSide?
    var popup: Popup?
    /// 「剋！」 or 「被剋」: the type bonus of this hit.
    var hint: String?
    /// The moves that did something on this event, each once.
    var moves: [String] = []
    var knockedOut: BattleSide?
    var finished = false
    /// One line saying what happened, for the caption and the text log.
    var caption = ""
    /// Seconds before the next event.
    var duration: Double = 0

    func fighter(_ side: BattleSide) -> BattleFighter? { side == .a ? a : b }
    func hp(_ side: BattleSide) -> Int { side == .a ? hpA : hpB }
    func wins(_ side: BattleSide) -> Int { side == .a ? winsA : winsB }
}

/// The replay of a recorded battle, computed again from its two decks and its seed (`Battle.simulate`): one frame
/// per event, told from this player's side.
struct BattleReplayScript: Equatable {
    let mySide: BattleSide
    let result: BattleResult
    let frames: [ReplayFrame]

    init?(record: BattleRecord) {
        guard let seed = Battle.seed(hex: record.seed),
              let result = Battle.simulate(deckA: record.deckA, deckB: record.deckB, seed: seed) else { return nil }
        self.init(result: result, mySide: record.mySide)
    }

    init?(result: BattleResult, mySide: BattleSide) {
        let frames = Self.makeFrames(result.events, mySide: mySide)
        guard !frames.isEmpty else { return nil }
        self.mySide = mySide
        self.result = result
        self.frames = frames
    }

    /// Seconds each kind of event stays on the stage: about 0.45 s a hit (contract §C.5).
    static func duration(_ event: BattleEvent) -> Double {
        switch event {
        case .roundStart: return 1.0
        case .hit: return 0.45
        case .reflect: return 0.35
        case .heal: return 0.45
        case .knockout: return 0.6
        case .roundEnd: return 0.9
        case .battleEnd: return 0
        }
    }

    /// 150 / 170 「剋！」, 75 「被剋」, anything else nothing.
    static func hint(_ typePercent: Int) -> String? {
        switch typePercent {
        case 150, 170: return "剋！"
        case 75: return "被剋"
        default: return nil
        }
    }

    static func makeFrames(_ events: [BattleEvent], mySide: BattleSide) -> [ReplayFrame] {
        var frames: [ReplayFrame] = []
        var state = ReplayFrame()
        for (index, event) in events.enumerated() {
            state.index = index
            state.attacker = nil
            state.popup = nil
            state.hint = nil
            state.moves = []
            state.duration = duration(event)
            apply(event, to: &state, mySide: mySide)
            frames.append(state)
        }
        return frames
    }

    private static func apply(_ event: BattleEvent, to state: inout ReplayFrame, mySide: BattleSide) {
        switch event {
        case let .roundStart(round, a, b, first, bySeed):
            state.round = round
            state.a = a
            state.b = b
            state.hpA = a.maxHP
            state.hpB = b.maxHP
            state.knockedOut = nil
            let mine = mySide == .a ? a : b, theirs = mySide == .a ? b : a
            let starter = first == .a ? a : b
            state.caption = "第 \(round) 回合：你的 \(mine.card.code) 對上對手的 \(theirs.card.code)，\(starter.card.code) 先出手"
                + (bySeed ? "（速度一樣，看運氣）" : "")
        case let .hit(_, attacker, number, damage, typePercent, _, attackerMoves, defenderMoves, hpA, hpB):
            state.hpA = hpA
            state.hpB = hpB
            state.attacker = attacker
            state.popup = ReplayFrame.Popup(side: attacker.other, text: "-\(damage)")
            state.hint = hint(typePercent)
            var names: [String] = []
            for move in attackerMoves + defenderMoves where !names.contains(move.name) { names.append(move.name) }
            state.moves = names
            var line = "\(code(state, attacker)) 第 \(number) 擊，造成 \(damage) 點傷害"
            if let hint = state.hint { line += "，\(hint)" }
            if !names.isEmpty { line += "（\(names.joined(separator: "、"))）" }
            state.caption = line
        case let .reflect(_, by, damage, hpA, hpB):
            state.hpA = hpA
            state.hpB = hpB
            state.popup = ReplayFrame.Popup(side: by.other, text: "-\(damage)")
            state.moves = [BattleMove.counter.name]
            state.caption = "\(code(state, by)) 反擊，造成 \(damage) 點傷害"
        case let .heal(_, side, amount, hpA, hpB):
            state.hpA = hpA
            state.hpB = hpB
            state.popup = ReplayFrame.Popup(side: side, text: "+\(amount)")
            state.moves = [BattleMove.recover.name]
            state.caption = "\(code(state, side)) 回氣，體力回復 \(amount)"
        case let .knockout(_, side):
            state.knockedOut = side
            state.caption = "\(code(state, side)) 倒下了！"
        case let .roundEnd(round, winner, hpA, hpB, winsA, winsB, bySeed):
            state.hpA = hpA
            state.hpB = hpB
            state.winsA = winsA
            state.winsB = winsB
            let mine = mySide == .a ? winsA : winsB, theirs = mySide == .a ? winsB : winsA
            state.caption = "第 \(round) 回合\(winner == mySide ? "你" : "對手")拿下，比數 \(mine):\(theirs)"
                + (bySeed ? "（體力一樣，看運氣）" : "")
        case let .battleEnd(winner, winsA, winsB):
            state.winsA = winsA
            state.winsB = winsB
            state.finished = true
            state.caption = winner == mySide ? "對戰結束：你贏了！" : "對戰結束：這次輸了，再接再厲"
        }
    }

    private static func code(_ state: ReplayFrame, _ side: BattleSide) -> String {
        state.fighter(side)?.card.code ?? ""
    }
}
