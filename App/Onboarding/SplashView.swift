import SwiftUI

/// 開機 (spec 5.1) and the opening played on every cold launch (2026-11-21 design): the stage ring springs open, the
/// the mascot (存股獸) drops in and lands, the skin's rays sweep out, then 「存股獸」, the skin's tag and 「存 ETF，也存下好習慣。」.
/// `ending` says what follows: on the first launch 「→ 輕點開始 ←」 and a tap anywhere starts; on later launches it goes
/// on by itself. 略過 (or a tap anywhere) skips: to the final frame on the first launch, to the lobby on later ones.
/// Since 2026-12-13 the animated opening is the owner's film (`OpeningFilm`), whole on every launch that plays it, with 「存股獸」 and the line laid on its last seconds. The drawn opening stays for Reduce
/// Motion, the still final frame (UI tests, a launch from a notification) and a film that cannot play.
struct SplashView: View {
    enum Ending { case tapToStart, continues }

    let play: OpeningPlay
    let ending: Ending
    let onStart: () -> Void

    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @ObservedObject private var power = PowerState.shared
    @ObservedObject private var launch = OpeningLaunch.shared
    /// The film for this launch (none unless the opening is animated).
    @StateObject private var film: OpeningFilm
    /// Signed out, the film's last frame carries the sign-in buttons (使用者 2026-12-13).
    @ObservedObject private var account = AccountStore.shared
    /// When the timeline started: the first time the app is in front, so a launch in the background does not use it up.
    @State private var began: Date?
    /// The timeline is over: the final frame stays (and, on the first launch, 輕點開始 shows).
    @State private var ended: Bool
    /// `onStart` was called for a later launch: nothing more happens here.
    @State private var left = false
    /// The whole screen's opacity: 0 until the timeline starts; Reduce Motion fades it in.
    @State private var shown: Double

    init(play: OpeningPlay = .still, ending: Ending = .tapToStart, onStart: @escaping () -> Void) {
        self.play = play
        self.ending = ending
        self.onStart = onStart
        let animated = play == .animated
        _ended = State(initialValue: !animated)
        _shown = State(initialValue: animated ? 0 : 1)
        _film = StateObject(wrappedValue: OpeningFilm(animated ? .full : nil))
    }

    private var animated: Bool { play == .animated }
    private var motion: SkinMotion { SkinMotion.of(skin) }
    private var running: Bool { animated && began != nil && !ended && !reduceMotion && !usesFilm }
    /// The film plays (and, once over, its last frame stays) instead of the drawn opening.
    private var usesFilm: Bool { animated && !reduceMotion && !film.failed }
    /// Signed out: the film never goes on by itself; its end (or 略過) shows Apple and Google sign-in over the last frame.
    private var signingIn: Bool { usesFilm && account.phase == .signedOut }

    var body: some View {
        Group {
            if usesFilm {
                filmScreen
            } else {
                // At the display's rate; the stepped (pixel) skin redraws once a step.
                TimelineView(.animation(minimumInterval: motion.stepped ? motion.frameInterval : nil, paused: !running)) { timeline in
                    content(pose(at: timeline.date))
                }
                .padding(.horizontal, 20).padding(.bottom, 12)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .topTrailing) { if showsSkip { skipButton } }
        .opacity(shown)
        .contentShape(Rectangle())
        // Over the sign-in buttons the tap-anywhere gesture is switched off (`.subviews`), not just ignored in
        // `tapped`: a tap gesture on an ancestor swallows the system Sign in with Apple button's taps (App Review
        // 2026-12-16, iPad Air M3 on iPadOS 27.2.1: 「使用 Apple 登入」 did nothing), while SwiftUI buttons such as
        // Google's still worked.
        .gesture(TapGesture().onEnded { tapped() }, including: (ended && signingIn) ? .subviews : .all)
        .background(skin.color(\.page).ignoresSafeArea())
        .onAppear { if phase == .active { begin() } }
        .onChange(of: phase) { _, value in
            if value == .active { begin() }
            // Sent to the background part-way: it never replays on return, so it ends here.
            if value == .background, began != nil { finishNow(background: true) }
        }
        // A scene that never reports itself active (it should) still starts after a second.
        .task {
            guard animated else { return }
            try? await Task.sleep(for: .seconds(1))
            if !Task.isCancelled, began == nil, phase != .background { begin() }
        }
        .task(id: began) { if began != nil { await run() } }
        // A cold launch from a notification: iOS may say so only after the first frame.
        .onChange(of: launch.fromNotification) { _, value in if value { finishNow() } }
        .onChange(of: film.finished) { _, value in if value { filmFinished() } }
        .onChange(of: film.failed) { _, value in if value { filmFailed() } }
        // Signed in over the film's last frame: on to the first sync and the onboarding (or the lobby).
        .onChange(of: account.phase) { old, value in
            guard old == .signedOut, value != .signedOut, usesFilm, ended, !left else { return }
            switch ending {
            case .tapToStart: onStart()
            case .continues: leave()
            }
        }
    }

    // MARK: Film

    /// The film filling the screen, 「存股獸」 and the line at the top over its last seconds (above the cards, in the dark of
    /// the spotlight), and on the first launch 「→ 輕點開始 ←」 below the podium once it is over.
    private var filmScreen: some View {
        ZStack {
            if let player = film.player {
                OpeningFilmLayer(player: player).ignoresSafeArea().accessibilityHidden(true)
            }
            VStack(spacing: 0) {
                VStack(spacing: 6) {
                    Text("存股獸").skinFont(.title(34)).foregroundStyle(.white)
                        .accessibilityAddTraits(.isHeader)
                    Text("存 ETF，也存下好習慣。").skinFont(.body(15)).foregroundStyle(Color.white.opacity(0.85))
                }
                .shadow(color: .black.opacity(0.7), radius: 6, y: 2)
                .opacity(film.titled ? 1 : 0)
                .offset(y: film.titled ? 0 : 12)
                .padding(.top, 20)
                Spacer(minLength: 16)
                if ended && signingIn {
                    SignInPanel(onFilm: true)
                        .padding(.horizontal, 8)
                        .transition(.opacity)
                } else if ending == .tapToStart && ended {
                    startButton.transition(.opacity)
                } else {
                    Color.clear.frame(width: 200, height: 44).accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 20).padding(.bottom, 12)
            .background(alignment: .bottom) {
                // A shade under the sign-in buttons so they read over the podium.
                if ended && signingIn {
                    LinearGradient(colors: [.clear, .black.opacity(0.8)], startPoint: .top, endPoint: .bottom)
                        .frame(height: 360).ignoresSafeArea().allowsHitTesting(false).transition(.opacity)
                }
            }
        }
        .background(Color.black.ignoresSafeArea())
    }

    /// The film is over: on the first launch its last frame stays with 輕點開始; a later launch goes on to the lobby.
    private func filmFinished() {
        guard !left else { return }
        switch ending {
        case .tapToStart:
            if !ended { withAnimation(.easeOut(duration: 0.4)) { ended = true } }
        case .continues:
            if signingIn { withAnimation(.easeOut(duration: 0.4)) { ended = true } }
            else if Opening.holds(ProcessInfo.processInfo.arguments) { ended = true } else { leave() }
        }
    }

    /// The film could not play: the first launch shows the drawn final frame; a later launch goes on to the lobby.
    private func filmFailed() {
        guard animated, !left else { return }
        switch ending {
        case .tapToStart: withAnimation(.easeOut(duration: 0.25)) { ended = true }
        case .continues: leave()
        }
    }

    // MARK: Layout

    private func content(_ pose: OpeningPose) -> some View {
        VStack(spacing: 12) {
            Spacer(minLength: 16)
            stage(pose)
                .padding(.bottom, 22)
            Text("存股獸").skinFont(.title(34)).foregroundStyle(skin.color(\.ink))
                .offset(y: 24 * (1 - pose.titleRise))
                .opacity(pose.titleOpacity)
                .accessibilityAddTraits(.isHeader)
            SkinTag(skin.name)
                .scaleEffect(pose.tagScale)
                .opacity(pose.tagOpacity)
            Text("存 ETF，也存下好習慣。").skinFont(.body(15)).foregroundStyle(skin.color(\.sub)).padding(.top, 4)
                .opacity(pose.lineOpacity)
            Spacer(minLength: 16)
            if ending == .tapToStart && ended {
                startButton.transition(.opacity)
            } else {
                // Holds 輕點開始's place, so the frame does not move when it appears.
                Color.clear.frame(width: 200, height: 44).accessibilityHidden(true)
            }
        }
    }

    /// The rays, the stage ring and the mascot (存股獸), each moving on its own. Decorative.
    private func stage(_ pose: OpeningPose) -> some View {
        Color.clear.frame(width: 220, height: 220)
            .background {
                SkinDecor(page: .splash).frame(width: 390, height: 320)
                    .mask { OpeningSweep(progress: pose.raysSweep) }
                    .scaleEffect(pose.raysScale)
                    .rotationEffect(.degrees(pose.raysTurn))
                    .opacity(pose.raysOpacity)
            }
            .overlay {
                SkinStage(size: 220) { Color.clear }
                    .scaleEffect(pose.ringScale)
                    .opacity(pose.ringOpacity)
            }
            .overlay {
                // Still while it drops in and lands; alive (breathing, a hop now and then) once the opening is over.
                MascotMotion(active: ended).padding(14).frame(width: 220, height: 220)
                    .scaleEffect(x: 1 + pose.dollarSquash, y: 1 - pose.dollarSquash, anchor: .bottom)
                    .offset(y: -Opening.dropHeight * pose.dollarDrop)
                    .opacity(pose.dollarOpacity)
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    private var startButton: some View {
        Button(action: onStart) {
            StartLabel(tint: usesFilm ? Color.white.opacity(0.85) : nil, breathing: AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower,
                                                        uiTesting: AmbientMotion.uiTesting, onScreen: true, active: phase == .active))
                .frame(minWidth: 200, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("輕點開始")
        .accessibilityIdentifier("splash")
    }

    /// 略過 while the opening plays (on later launches until it has gone).
    private var showsSkip: Bool { animated && (ending == .continues || !ended) && !(ended && signingIn) }

    private var skipButton: some View {
        Button(action: skip) {
            Text("略過").skinFont(.title(15)).foregroundStyle(usesFilm ? Color.white.opacity(0.8) : skin.color(\.sub))
                .padding(.horizontal, 12)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("略過")
        .accessibilityIdentifier("opening-skip")
        .padding(.trailing, 8)
    }

    // MARK: Timeline

    private func pose(at date: Date) -> OpeningPose {
        if !animated || ended || reduceMotion { return .final }
        guard let began else { return .at(0, motion: motion) }
        return .at(motion.clock(date.timeIntervalSince(began)), motion: motion)
    }

    private func begin() {
        guard animated, began == nil, !ended else { return }
        // The notification may have been heard after the launch decided, before this first start.
        if launch.fromNotification { finishNow(); return }
        launch.markPlayed()
        Opening.markPlayed()
        began = Date()
        if reduceMotion {
            // No movement: everything fades in together; the first launch's 輕點開始 with it.
            withAnimation(.easeOut(duration: Opening.reducedFade)) {
                shown = 1
                if ending == .tapToStart { ended = true }
            }
        } else {
            shown = 1
            if usesFilm { film.play() }
        }
    }

    /// The landing haptic, then the end of the timeline: 輕點開始 on the first launch, the lobby on later ones.
    private func run() async {
        // The film says itself when it is over (`filmFinished`).
        if usesFilm { return }
        if reduceMotion {
            guard ending == .continues else { return }
            try? await Task.sleep(for: .seconds(Opening.reducedLength))
        } else {
            let landing = Opening.landing(motion)
            try? await Task.sleep(for: .seconds(landing))
            guard !Task.isCancelled else { return }
            if !ended { Haptics.confirm(.tap) }
            try? await Task.sleep(for: .seconds(Opening.length - landing))
        }
        guard !Task.isCancelled, !left else { return }
        switch ending {
        case .tapToStart:
            if !ended { withAnimation(.easeOut(duration: 0.4)) { ended = true } }
        case .continues:
            if Opening.holds(ProcessInfo.processInfo.arguments) { ended = true } else { leave() }
        }
    }

    /// 略過: the first launch jumps to the final frame with 輕點開始; later launches go straight to the lobby.
    private func skip() {
        switch ending {
        case .tapToStart:
            guard !ended else { return }
            if usesFilm { film.skipToEnd() }
            withAnimation(.easeOut(duration: 0.25)) { ended = true }
        case .continues:
            if signingIn {
                guard !ended else { return }
                film.skipToEnd()
                withAnimation(.easeOut(duration: 0.25)) { ended = true }
            } else {
                leave()
            }
        }
    }

    /// A tap anywhere: skips while the opening plays; on the first launch's final frame, starts.
    private func tapped() {
        // Over the sign-in buttons a stray tap does nothing: signing in is the way on.
        if ended && signingIn { return }
        if ending == .tapToStart && ended { onStart() } else { skip() }
    }

    /// Ends at once, without the fade (sent to the background, or a launch from a notification).
    private func finishNow(background: Bool = false) {
        guard animated else { return }
        shown = 1
        switch ending {
        case .tapToStart:
            if usesFilm { film.skipToEnd() }
            ended = true
        case .continues:
            if signingIn && !background { film.skipToEnd(); ended = true; return }
            leave()
            // The lobby is built already in the background and never hears it go there: the 到價提醒 background check
            // it would have asked for is asked for here (`RootView` does the same on going to the background).
            if background { PriceAlertMonitor.scheduleNext() }
        }
    }

    private func leave() {
        guard !left else { return }
        left = true
        ended = true
        film.stop()
        onStart()
    }
}

/// 「→ 輕點開始 ←」, its arrows breathing toward the centre while ambient motion is allowed (in the skin's steps).
private struct StartLabel: View {
    /// Over the film: a light colour of its own instead of the skin's.
    var tint: Color? = nil
    var breathing: Bool
    @Environment(\.skin) private var skin

    var body: some View {
        let motion = SkinMotion.of(skin)
        TimelineView(.animation(minimumInterval: motion.frameInterval, paused: !breathing)) { timeline in
            let t = motion.clock(timeline.date.timeIntervalSinceReferenceDate)
            let inward = breathing ? 4 * CGFloat(1 - cos(2 * .pi * t / 1.6)) / 2 : 0
            HStack(spacing: 0) {
                Text("→ ").offset(x: inward)
                Text("輕點開始")
                Text(" ←").offset(x: -inward)
            }
            .skinFont(.mono(13)).foregroundStyle(tint ?? skin.color(\.dim))
        }
    }
}

/// The share of a turn revealed from 12 o'clock: sketch's rays drawn on like strokes. A full rectangle at 1.
private struct OpeningSweep: Shape {
    var progress: Double

    func path(in rect: CGRect) -> Path {
        guard progress < 1 else { return Path(rect) }
        var path = Path()
        guard progress > 0 else { return path }
        let centre = CGPoint(x: rect.midX, y: rect.midY), radius = hypot(rect.width, rect.height)
        path.move(to: centre)
        path.addArc(center: centre, radius: radius, startAngle: .degrees(-90), endAngle: .degrees(-90 + 360 * progress), clockwise: false)
        path.closeSubpath()
        return path
    }
}
