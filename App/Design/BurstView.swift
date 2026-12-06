import SwiftUI

/// Comic-style shards that fly out from a point and fade, drawn behind the 3D hero when a coin lands.
struct BurstView: View {
    /// Changing this starts a new burst.
    var trigger: Int
    var center: UnitPoint
    var colors: [Color]
    @Environment(\.motionReduced) private var reduceMotion
    @State private var start: Date?
    @State private var shards: [(angle: Double, spread: Double, inner: Double, reach: Double, color: Int)] = []

    var body: some View {
        TimelineView(.animation(paused: start == nil)) { timeline in
            Canvas { context, size in
                guard let start, !shards.isEmpty else { return }
                let p = timeline.date.timeIntervalSince(start) / 0.65
                guard p < 1 else { return }
                let eased = 1 - pow(1 - p, 3)
                context.opacity = p < 0.55 ? 1 : 1 - (p - 0.55) / 0.45
                let c = CGPoint(x: size.width * center.x, y: size.height * center.y), longest = max(size.width, size.height) * 0.8
                for s in shards {
                    let ri = s.inner + eased * 60, ro = s.inner + eased * s.reach * longest
                    var path = Path()
                    path.move(to: CGPoint(x: c.x + cos(s.angle) * ri, y: c.y + sin(s.angle) * ri))
                    path.addLine(to: CGPoint(x: c.x + cos(s.angle - s.spread) * ro, y: c.y + sin(s.angle - s.spread) * ro))
                    path.addLine(to: CGPoint(x: c.x + cos(s.angle + s.spread) * ro, y: c.y + sin(s.angle + s.spread) * ro))
                    path.closeSubpath()
                    context.fill(path, with: .color(colors.isEmpty ? .white : colors[s.color % colors.count]))
                }
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: trigger) { _, _ in
            // Reduce Motion: no shards at all (spec 3.5).
            guard !reduceMotion else { return }
            shards = (0..<18).map { i in (Double(i) / 18 * 2 * .pi + Double.random(in: -0.12...0.12), Double.random(in: 0.05...0.14), Double.random(in: 26...56), Double.random(in: 0.45...1), i) }
            start = Date()
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { start = nil }
        }
    }
}

/// One ring of light spreading out from the centre and fading (0.5 s), for a tap on a lobby object (spec 5.2). Give it
/// a frame about twice the object's size. The pixel skin steps it; Reduce Motion plays nothing. Changing `trigger`
/// plays it once; the first value plays nothing.
struct RingBurst: View {
    var trigger: Int
    var color: Color
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @State private var start: Date?
    private static let duration = 0.5

    var body: some View {
        let motion = SkinMotion.of(skin)
        TimelineView(.animation(paused: start == nil)) { timeline in
            Canvas { context, size in
                guard let start else { return }
                var p = timeline.date.timeIntervalSince(start) / Self.duration
                guard p >= 0, p < 1 else { return }
                if motion.stepped { p = (p * 6).rounded(.down) / 6 }
                let eased = 1 - pow(1 - p, 3)
                let r = min(size.width, size.height) / 2 * (0.5 + 0.48 * eased)
                context.opacity = 1 - p
                let ring = Path(ellipseIn: CGRect(x: size.width / 2 - r, y: size.height / 2 - r, width: 2 * r, height: 2 * r))
                context.stroke(ring, with: .color(color), lineWidth: 1 + 4 * (1 - p))
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: trigger) { _, _ in
            guard !reduceMotion else { return }
            let now = Date()
            start = now
            DispatchQueue.main.asyncAfter(deadline: .now() + Self.duration + 0.05) { if start == now { start = nil } }
        }
    }
}

/// How a skin plays the coin drop, from its art and button kinds and never its id (spec 7.1 投幣動畫): the 3D skins
/// drop a coin with shards; the paper skins (stitch, harvest) drop it into their pocket and sew the pocket shut
/// (「縫進口袋」); the pen skin adds a stroke to its tally (「正字多一筆」); any other flat skin pops its pocket picture
/// with 「+1」.
enum CoinDropStyle: Equatable {
    case coinAndShards, popPlusOne, sewIntoPocket, tallyStroke

    init(_ skin: Skin) {
        guard skin.art.kind == .vector else { self = .coinAndShards; return }
        switch skin.style.button {
        case .paperStitch: self = .sewIntoPocket
        case .sketchBox: self = .tallyStroke
        case .hex, .pixelBlock: self = .popPlusOne
        }
    }

    /// The tally around drop number `drop` (1, 2, …): the strokes shown before it and after it, 1…5, with a fresh
    /// tally after every fifth (its "before" is then 0: nothing yet).
    static func tally(after drop: Int) -> (from: Int, to: Int) {
        let to = (max(drop, 1) - 1) % 5 + 1
        return (to - 1, to)
    }
}

/// A coin falling from the root toast region (`RewardToast`, ruling R25) onto whatever page is showing (spec 3.5): it
/// drops from above while turning, lands with the skin's confirm sound and haptic and a burst of shards, then fades.
/// The flat skins play their own version (`CoinDropStyle`): a small coin drops into the pocket and a seam is sewn
/// across its mouth, or the next tally stroke is drawn in, or the pocket picture pops with 「+1」. With Reduce Motion it
/// only fades in and out where it ends: no fall, no turning, no sewing or drawing, no pop, no shards. Increasing
/// `trigger` plays it once; the first value plays nothing.
struct CoinDrop: View {
    var trigger: Int
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @State private var offset: CGFloat = 0
    @State private var turn: Double = 0
    @State private var scale: CGFloat = 1
    @State private var opacity: Double = 0
    @State private var bursts = 0
    /// While shards fly in a UI test (`--ui-testing`), an element named `burst` exists so the test can see them. Never in
    /// normal use and never with VoiceOver: the shards are decoration.
    @State private var bursting = false
    /// Sewing: the small coin's fall into the pocket, whether it still shows, and how much of the seam is sewn (0…1).
    @State private var coinFall: CGFloat = 0
    @State private var coinShown: Double = 0
    @State private var sewn: CGFloat = 0
    /// Tally: the strokes before and after this drop, and how far the new picture is drawn in (0…1).
    @State private var tallyFrom = 0
    @State private var tallyTo = 1
    @State private var drawn: CGFloat = 0
    /// The 「+1」 beside the pocket or the tally.
    @State private var plus: Double = 0
    private static let marksBursts = ProcessInfo.processInfo.arguments.contains("--ui-testing")

    var body: some View {
        let style = CoinDropStyle(skin)
        ZStack {
            if !reduceMotion && style == .coinAndShards {
                BurstView(trigger: bursts, center: .center, colors: skin.burst.map { Color(rgb: $0) })
            }
            picture(style)
                .scaleEffect(scale)
                .offset(y: offset)
                .opacity(opacity)
                .accessibilityHidden(true)
            if Self.marksBursts && bursting && !voiceOver {
                Text("碎片").font(.system(size: 2)).opacity(0.01)
                    .accessibilityIdentifier("burst")
            }
        }
        .allowsHitTesting(false)
        .onChange(of: trigger) { _, drop in play(style, drop: drop) }
    }

    @ViewBuilder private func picture(_ style: CoinDropStyle) -> some View {
        switch style {
        case .coinAndShards:
            coin(46).rotation3DEffect(.degrees(turn), axis: (x: 0, y: 1, z: 0))
        case .popPlusOne:
            VStack(spacing: 2) {
                Text("+1").skinFont(.big(28)).skinForeground(\.ink)
                SkinImage(.pocketIcon).frame(width: 64, height: 64)
            }
        case .sewIntoPocket:
            sewing
        case .tallyStroke:
            tallying
        }
    }

    private func coin(_ size: CGFloat) -> some View {
        ZStack {
            Circle().fill(skin.color(\.accent))
            Circle().strokeBorder(skin.color(\.ink).opacity(0.35), lineWidth: max(1.5, size / 15)).padding(size * 0.15)
        }
        .frame(width: size, height: size)
    }

    /// Stitch, harvest: a small coin drops into the pocket, then a running seam is sewn across the pocket's mouth.
    private var sewing: some View {
        HStack(spacing: 4) {
            ZStack {
                SkinImage(.pocketIcon).frame(width: 72, height: 72)
                HorizontalLineShape()
                    .trim(from: 0, to: sewn)
                    .stroke(skin.color(\.accent), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, dash: [5, 4]))
                    .frame(width: 38, height: 4)
                    .offset(y: -6)
                coin(22).offset(y: coinFall).opacity(coinShown)
            }
            Text("+1").skinFont(.big(24)).skinForeground(\.ink).opacity(plus)
        }
    }

    /// Sketch: the tally gains a stroke, drawn in from the top; a fresh tally starts after every fifth.
    private var tallying: some View {
        HStack(spacing: 6) {
            ZStack {
                if tallyFrom > 0 {
                    SkinImage(named: "tally_\(tallyFrom)").opacity(1 - Double(drawn))
                }
                SkinImage(named: "tally_\(tallyTo)")
                    .mask(alignment: .top) {
                        GeometryReader { g in Rectangle().frame(height: g.size.height * drawn) }
                    }
            }
            .frame(width: 44, height: 96)
            Text("+1").skinFont(.big(24)).skinForeground(\.ink).opacity(plus)
        }
    }

    private func play(_ style: CoinDropStyle, drop: Int) {
        var still = Transaction(); still.disablesAnimations = true
        if reduceMotion {
            // The picture as it ends, faded in and out where it stands.
            let tally = CoinDropStyle.tally(after: drop)
            withTransaction(still) {
                offset = 0; turn = 0; scale = 1; opacity = 0
                coinFall = 0; coinShown = 0; sewn = 1
                tallyFrom = tally.from; tallyTo = tally.to; drawn = 1; plus = 1
            }
            withAnimation(.easeOut(duration: 0.25)) { opacity = 1 } completion: {
                land()
                withAnimation(.easeIn(duration: 0.35).delay(0.4)) { opacity = 0 }
            }
            return
        }
        switch style {
        case .coinAndShards: fall(still)
        case .popPlusOne: pop(still)
        case .sewIntoPocket: sew(still)
        case .tallyStroke: drawTally(still, drop: drop)
        }
    }

    private func fall(_ still: Transaction) {
        withTransaction(still) { offset = -170; turn = 0; scale = 1; opacity = 1 }
        // The start position is set first, so the fall animates from above rather than from where the last coin was.
        DispatchQueue.main.async {
            withAnimation(.easeIn(duration: 0.5)) { offset = 0; turn = 540 } completion: {
                land()
                bursts += 1
                bursting = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 2) { bursting = false }
                withAnimation(.easeOut(duration: 0.3).delay(0.15)) { opacity = 0 }
            }
        }
    }

    private func pop(_ still: Transaction) {
        withTransaction(still) { offset = 0; turn = 0; scale = 0.4; opacity = 1 }
        DispatchQueue.main.async {
            withAnimation(.spring(response: 0.32, dampingFraction: 0.45)) { scale = 1 } completion: {
                withAnimation(.easeOut(duration: 0.3).delay(0.35)) { opacity = 0 }
            }
            land()
        }
    }

    private func sew(_ still: Transaction) {
        withTransaction(still) {
            offset = 0; turn = 0; scale = 1; opacity = 1
            coinFall = -70; coinShown = 1; sewn = 0; plus = 0
        }
        DispatchQueue.main.async {
            withAnimation(.easeIn(duration: 0.35)) { coinFall = 0 } completion: {
                withAnimation(.easeOut(duration: 0.12)) { coinShown = 0 }
                withAnimation(.linear(duration: 0.4)) { sewn = 1 } completion: {
                    land()
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.5)) { plus = 1 }
                    withAnimation(.easeOut(duration: 0.3).delay(0.6)) { opacity = 0 }
                }
            }
        }
    }

    private func drawTally(_ still: Transaction, drop: Int) {
        let tally = CoinDropStyle.tally(after: drop)
        withTransaction(still) {
            offset = 0; turn = 0; scale = 1; opacity = 1
            tallyFrom = tally.from; tallyTo = tally.to; drawn = 0; plus = 0
        }
        DispatchQueue.main.async {
            withAnimation(.easeInOut(duration: 0.45)) { drawn = 1 } completion: {
                land()
                withAnimation(.spring(response: 0.3, dampingFraction: 0.5)) { plus = 1 }
                withAnimation(.easeOut(duration: 0.3).delay(0.7)) { opacity = 0 }
            }
        }
    }

    private func land() { ConfirmFeedback.confirm(skin) }
}
