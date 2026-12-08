import SwiftUI

/// How a replay ends: the cloud battle as always, or a face-to-face or practice battle with its own buttons.
enum ReplayEnding {
    case cloud
    case faceToFace(again: () -> Void, leave: () -> Void)
    case practice(again: () -> Void, leave: () -> Void)
}

/// 對戰回放 (contract 2026-12-06 §C.5): the battle played again from its decks and seed, the two cards face to face with
/// the mascot refereeing between them. Each hit steps the attacker forward, pops the damage over the card it hit and
/// names the type bonus (「剋！」/「被剋」) and the moves that worked; the 體力 bars follow. With Reduce Motion (and in
/// UI tests) nothing moves: frames fade, and under Reduce Motion a text log follows the battle.
struct BattleReplayView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var service = BattleService.shared
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.lobbyNavigation) private var navigation
    /// Where the record comes from: the phone's history by id, or one handed in (a face-to-face battle, which its session stores itself).
    private enum Source {
        case stored(String)
        case given(BattleRecord)
    }

    private let source: Source
    private let ending: ReplayEnding
    @State private var script: BattleReplayScript?
    @State private var unreadable = false
    @State private var step = 0
    @State private var finished = false
    /// Changing it restarts the playback task (略過 and 重播).
    @State private var run = 0
    @State private var skipping = false
    @State private var marked = false

    init(id: String) {
        source = .stored(id)
        ending = .cloud
    }

    init(record: BattleRecord, ending: ReplayEnding) {
        source = .given(record)
        self.ending = ending
    }

    private var record: BattleRecord? {
        switch source {
        case .stored(let id): return (store.data.game ?? GameState()).battleHistory.first { $0.id == id }
        case .given(let given): return given
        }
    }
    /// No steps or pops: Reduce Motion, and UI tests (a screenshot must not catch a card mid-step).
    private var still: Bool { reduceMotion || AmbientMotion.uiTesting }
    private var animation: Animation { still ? .easeInOut(duration: 0.2) : .snappy(duration: 0.28) }

    var body: some View {
        Page {
            if let current = record {
                if let script {
                    stage(script)
                    controls
                    if finished {
                        result(current)
                        endingButtons
                    }
                    if reduceMotion { log(script) }
                } else if unreadable {
                    BattleErrorCard("這場對戰的資料讀不出來，請更新 App 後再試。")
                }
            } else {
                missing
            }
            BattleDisclaimer()
        }
        .navigationTitle("對戰回放").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task(id: run) { await play() }
        .onAppear(perform: markSeen)
    }

    // MARK: Stage

    private func frame(_ script: BattleReplayScript) -> ReplayFrame {
        script.frames[min(max(step, 0), script.frames.count - 1)]
    }

    private func stage(_ script: BattleReplayScript) -> some View {
        let shown = frame(script)
        let mine = script.mySide
        return VStack(spacing: 10) {
            header(shown, mine: mine)
            HStack(alignment: .top, spacing: 6) {
                fighter(shown, side: mine, mirrored: false)
                referee(shown)
                fighter(shown, side: mine.other, mirrored: true)
            }
            Text(shown.caption)
                .skinFont(.body(13))
                .foregroundStyle(skin.color(\.ink))
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, minHeight: 36, alignment: .leading)
                .id(shown.index)
                .transition(.opacity)
                .accessibilityIdentifier("replay-caption")
        }
        .padding(12)
        .skinCardSurface()
    }

    private func header(_ shown: ReplayFrame, mine: BattleSide) -> some View {
        let title: String = shown.round > 0 ? "第 \(shown.round) 回合" : "準備"
        let score = "你 \(shown.wins(mine)) : \(shown.wins(mine.other)) 對手"
        return HStack {
            Text(title).skinFont(.title(15)).foregroundStyle(skin.color(\.ink))
            Spacer(minLength: 8)
            Text(score).skinFont(.mono(14)).foregroundStyle(skin.color(\.ink)).accessibilityIdentifier("replay-score")
        }
    }

    /// One side of the stage: the card (the opponent's faces left), its name, 體力 and moves.
    private func fighter(_ shown: ReplayFrame, side: BattleSide, mirrored: Bool) -> some View {
        let who = shown.fighter(side)
        let hp = shown.hp(side)
        let maxHP = max(1, who?.maxHP ?? 1)
        let lunge: CGFloat = !still && shown.attacker == side ? (mirrored ? -16 : 16) : 0
        let down = shown.knockedOut == side
        let name: String = who.map { DexCharacters.name($0.card.code) ?? $0.card.code } ?? " "
        let moves: String = who.map { $0.moves.map(\.name).joined(separator: "・") } ?? " "
        let tint = Color(rgb: (who?.card.series ?? .marketCap).hue)
        return VStack(spacing: 5) {
            ZStack(alignment: .top) {
                if let who {
                    BattleCharacterArt(code: who.card.code, series: who.card.series)
                        .scaleEffect(x: mirrored ? -1 : 1, y: 1)
                        .opacity(down ? 0.35 : 1)
                        .offset(x: lunge)
                        .id(who.card.code)
                        .transition(.opacity)
                }
                popup(shown, side: side)
            }
            .frame(width: 96, height: 96)
            Text(name)
                .font(.system(size: 12, weight: .bold))
                .foregroundStyle(skin.color(\.ink))
                .lineLimit(1).minimumScaleFactor(0.6)
            Text(who?.card.code ?? " ").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
            SkinBar(value: Double(hp) / Double(maxHP), tint: tint, height: 9, label: "體力")
            Text("體 \(hp)/\(who?.maxHP ?? 0)").skinFont(.mono(11)).foregroundStyle(skin.color(\.ink))
            Text(moves)
                .skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                .lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private func popup(_ shown: ReplayFrame, side: BattleSide) -> some View {
        if let pop = shown.popup, pop.side == side {
            Text(pop.text)
                .font(.system(size: 22, weight: .heavy))
                .foregroundStyle(Color.white)
                .padding(.horizontal, 8).padding(.vertical, 2)
                .background(Capsule().fill(Color.black.opacity(0.6)))
                .offset(y: still ? 0 : -6)
                .id(shown.index)
                .transition(popTransition)
                .accessibilityHidden(true)
        }
    }

    private var popTransition: AnyTransition {
        still ? AnyTransition.opacity : AnyTransition.opacity.combined(with: AnyTransition.scale(scale: 0.6))
    }

    /// The mascot between the cards, with the hit's type bonus and the moves that worked.
    private func referee(_ shown: ReplayFrame) -> some View {
        VStack(spacing: 6) {
            Image("Mascot").resizable().interpolation(.high).scaledToFit()
                .frame(width: 46, height: 46)
                .rotationEffect(.degrees(!still && shown.hint != nil ? -8 : 0))
            Text("VS").skinFont(.title(13)).foregroundStyle(skin.color(\.sub))
            if let hint = shown.hint {
                SkinTag(hint).id("hint-\(shown.index)").transition(.opacity)
            }
            ForEach(shown.moves, id: \.self) { name in
                Text(name).skinFont(.body(11)).foregroundStyle(skin.color(\.accent))
            }
        }
        .frame(width: 66)
        .padding(.top, 18)
        .accessibilityHidden(true)
    }

    private var controls: some View {
        HStack(spacing: 12) {
            Button {
                skipping = true
                run += 1
            } label: { Text("略過") }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 20, seed: SkinSeed.of("略過")))
                .disabled(finished)
                .opacity(finished ? 0.4 : 1)
                .accessibilityIdentifier("replay-skip")
            Button {
                skipping = false
                finished = false
                run += 1
            } label: { Text("重播") }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 20, seed: SkinSeed.of("重播")))
                .accessibilityIdentifier("replay-again")
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: Result and log

    private func result(_ record: BattleRecord) -> some View {
        let reward = service.rewards[record.id]
        return SkinCard {
            VStack(spacing: 8) {
                Text(record.won ? "你贏了！" : "這次輸了，再接再厲").skinFont(.title(22))
                Text(BattleDeck.score(record)).skinFont(.big(40))
                if let reward, reward.coins > 0 {
                    Text("+\(reward.coins) 金幣").skinFont(.title(15)).foregroundStyle(skin.color(\.accent))
                }
                if let reward, reward.training > 0 {
                    Text("+\(reward.training) 訓練點").skinFont(.title(15)).foregroundStyle(skin.color(\.accent))
                }
                Text("對手：\(record.opponent)").skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
            }
            .frame(maxWidth: .infinity)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("replay-result")
        .transition(.opacity)
    }

    /// The buttons after a face-to-face or practice battle; a cloud replay has none.
    @ViewBuilder private var endingButtons: some View {
        switch ending {
        case .cloud:
            EmptyView()
        case .faceToFace(let again, let leave):
            endingRow(again: again, leave: leave, againTitle: BattleText.f2fAgain)
        case .practice(let again, let leave):
            Text(BattleText.f2fPracticeNote)
                .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("f2f-practice-note")
            endingRow(again: again, leave: leave, againTitle: BattleText.f2fPracticeAgain)
        }
    }

    private func endingRow(again: @escaping () -> Void, leave: @escaping () -> Void, againTitle: String) -> some View {
        VStack(spacing: 10) {
            Button(action: again) { Text(againTitle) }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(againTitle), stretch: true))
                .accessibilityIdentifier("f2f-again")
            Button(action: leave) { Text(BattleText.f2fLeave) }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(BattleText.f2fLeave), stretch: true))
                .accessibilityIdentifier("f2f-leave")
        }
    }

    /// Reduce Motion's text log: every line so far.
    private func log(_ script: BattleReplayScript) -> some View {
        let last = min(max(step, 0), script.frames.count - 1)
        return SkinSection("文字紀錄") {
            VStack(alignment: .leading, spacing: 6) {
                ForEach(0..<(last + 1), id: \.self) { index in
                    Text(script.frames[index].caption)
                        .skinFont(.body(12))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.vertical, 6)
        }
    }

    private var missing: some View {
        VStack(alignment: .leading, spacing: 12) {
            SkinCard {
                Text("找不到這場對戰").skinFont(.title(17)).accessibilityIdentifier("replay-missing")
            }
            Button { navigation.openIn(.find, .battleHome) } label: { Text("回對戰首頁") }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("回對戰首頁"), stretch: true))
                .accessibilityIdentifier("battle-back-home")
        }
    }

    // MARK: Playback

    private func play() async {
        let current: BattleReplayScript
        if let script {
            current = script
        } else {
            guard let record else { return }
            guard let made = BattleReplayScript(record: record) else {
                unreadable = true
                return
            }
            current = made
            script = made
        }
        let last = current.frames.count - 1
        if skipping {
            withAnimation(animation) {
                step = last
                finished = true
            }
            return
        }
        finished = false
        step = 0
        for index in current.frames.indices {
            if Task.isCancelled { return }
            withAnimation(animation) { step = index }
            let pause = current.frames[index].duration
            if pause > 0 { try? await Task.sleep(for: .seconds(pause)) }
        }
        if Task.isCancelled { return }
        withAnimation(animation) { finished = true }
    }

    /// Opening a stored replay is what clears its red dot; a given record writes nothing (its session already stored it).
    private func markSeen() {
        guard case .stored = source else { return }
        guard !marked, let current = record, !current.seen else { return }
        marked = true
        try? store.updateGame { $0.markBattleSeen(current.id) }
    }
}
