import RealityKit
import SwiftUI

/// The lobby's real-time 3D mascot (使用者 2026-12-13: 「真的三 D 立體」, turned all the way round with a finger, doing
/// things on its own). RealityKit draws the rigged model from mascot.usdz; a USD file carries one animation, so every
/// clip sits end to end on one timeline (design/mascot/v2/blender/animate_render.py, usdz mode) and is trimmed back
/// out here by time. Drag turns it; five seconds after letting go it eases back to face the front. It breathes most
/// of the time, now and then does one of the other clips, and does one at once when tapped.
/// Only while motion is allowed (`AmbientMotion`); otherwise, and until the model has loaded or if it never does, the
/// lobby shows the pre-rendered `Mascot3D`, whose home pose is the same as this one's.
struct MascotLive: View {
    let active: Bool
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @ObservedObject private var power = PowerState.shared
    @State private var rig = MascotRig()
    @State private var dragStart: Float?

    var body: some View {
        let moving = (active || MascotLive.forcedByTest) && MascotLive.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower,
                                                   active: phase == .active)
        ZStack {
            if moving && !rig.failed {
                RealityView { content in
                    content.camera = .virtual
                    await rig.build(into: &content)
                }
                .background(Color.clear)
                .opacity(rig.ready ? 1 : 0)
                .gesture(
                    DragGesture(minimumDistance: 4)
                        .onChanged { value in
                            if dragStart == nil { dragStart = rig.yaw; rig.holdTurn() }
                            rig.turn(to: (dragStart ?? 0) + Float(value.translation.width) * MascotLive.turnPerPoint)
                        }
                        .onEnded { _ in dragStart = nil; rig.letGo() }
                )
                .simultaneousGesture(TapGesture().onEnded { rig.react() })
                // Read only by the one UI test that asks for the live mascot; VoiceOver hears the stage's bubble.
                .accessibilityElement(children: .ignore)
                .accessibilityIdentifier("mascot-live")
                .accessibilityHidden(!MascotLive.forcedByTest)
            }
            if !(moving && rig.ready && !rig.failed) {
                Mascot3D(active: false)
                    .frame(width: MascotClipGeometry.size.width, height: MascotClipGeometry.size.height)
                    .offset(x: MascotLive.stillShift)
                    .padding(.bottom, MascotLive.stillLift)
                    .frame(width: MascotLive.size.width, height: MascotLive.size.height, alignment: .bottom)
                    .allowsHitTesting(false)
            }
        }
        .frame(width: MascotLive.size.width, height: MascotLive.size.height)
        .onChange(of: moving, initial: true) { _, now in rig.setRunning(now) }
        .onDisappear { rig.setRunning(false) }
    }

    /// `--mascot-live` lets one UI test see the live mascot although UI tests otherwise keep everything still (and
    /// the lobby's own ambient switch is off in them).
    static let forcedByTest = ProcessInfo.processInfo.arguments.contains("--mascot-live")

    static func allowed(reduceMotion: Bool, lowPower: Bool, active: Bool) -> Bool {
        AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: lowPower,
                              uiTesting: AmbientMotion.uiTesting && !forcedByTest, onScreen: true, active: active)
    }

    /// The view: wider and taller than the pre-rendered box, so a raised arm or a hop is never cut off.
    static let size = CGSize(width: 300, height: 272)
    /// How tall the standing model is drawn, in points (the pre-rendered figure is about as tall), and how far its soles
    /// stand above the view's bottom.
    static let figure: CGFloat = 214
    static let soles: CGFloat = 18
    /// Where the pre-rendered box goes inside this view so its feet land where the live model's do: centred, the
    /// box's own sole lift brought to `soles`.
    static var stillShift: CGFloat { -MascotClipGeometry.size.width * (MascotClipGeometry.feetMiddle - 0.5) }
    static var stillLift: CGFloat { soles - MascotClipGeometry.soleLift }
    /// Radians the model turns for each point the finger moves.
    static let turnPerPoint: Float = 0.012
    /// The camera's vertical field of view.
    static let fieldOfView: Float = 24

    /// Where the camera stands for a model one unit tall with its soles at height 0, so that it is drawn `figure`
    /// points tall with its soles `soles` above the bottom of a view `size.height` tall. Pure, so it can be tested.
    static func camera() -> (distance: Float, height: Float) {
        let visible = Float(size.height / figure)  // units from the view's bottom edge to its top edge
        let distance = visible / (2 * tan(fieldOfView / 2 * .pi / 180))
        let bottom = -Float(soles / figure)
        return (distance, bottom + visible / 2)
    }
}

/// The clips on the one timeline, in frames at `fps` (design/mascot/v2/realtime/ios/mascot-clips.json).
enum MascotLiveClip: String, CaseIterable {
    case idle, wave, hop, turn, think, lookaround, cheer

    static let fps = 30.0
    /// First and last frame of each clip on the timeline.
    static let frames: [MascotLiveClip: ClosedRange<Int>] = MascotLiveClipFrames.frames

    var start: TimeInterval { Double(Self.frames[self]?.lowerBound ?? 0) / Self.fps }
    var end: TimeInterval { Double(Self.frames[self]?.upperBound ?? 0) / Self.fps }
    var duration: TimeInterval { end - start }

    /// The clips played now and then, and on a tap.
    static let actions: [MascotLiveClip] = [.wave, .hop, .turn, .think, .lookaround, .cheer]
}

/// What plays next. Pure apart from the random numbers it is handed, so it can be tested.
enum MascotLiveSchedule {
    /// Seconds of breathing between two actions.
    static let rest: ClosedRange<Double> = 6 ... 12
    /// Seconds after letting go before it turns back to face the front, and how long that turn takes.
    static let returnDelay = 5.0
    static let returnTime = 1.2

    /// The next action: any but the one just done.
    static func next(after last: MascotLiveClip?, pick: Double) -> MascotLiveClip {
        let choices = MascotLiveClip.actions.filter { $0 != last }
        let i = min(choices.count - 1, max(0, Int(pick * Double(choices.count))))
        return choices[i]
    }
}

/// Owns the loaded model and plays it.
@MainActor @Observable final class MascotRig {
    private(set) var ready = false
    private(set) var failed = false
    @ObservationIgnored private(set) var yaw: Float = 0
    @ObservationIgnored private var spin: Entity?
    /// The loaded model, stood one unit tall, never itself in a scene: every RealityView gets its own copy.
    @ObservationIgnored private var template: Entity?
    @ObservationIgnored private var player: Entity?
    /// The name of the template's entity that carries the animation, to find it again in each copy.
    @ObservationIgnored private var playerName = ""
    @ObservationIgnored private var timeline: AnimationResource?
    @ObservationIgnored private var resources: [MascotLiveClip: AnimationResource] = [:]
    @ObservationIgnored private var loop: Task<Void, Never>?
    @ObservationIgnored private var turnBack: Task<Void, Never>?
    @ObservationIgnored private var acting: Task<Void, Never>?
    @ObservationIgnored private var running = false
    @ObservationIgnored private var last: MascotLiveClip?

    func build(into content: inout RealityViewCameraContent) async {
        // Motion stopped and started again (back from the background, a screen over the lobby closed): a new
        // RealityView. It gets a fresh copy of the model, camera and lights. Handing it the entities of the view being
        // taken down left them to that view's teardown, which could take them out of the new one too: the mascot was
        // there one time and gone the next (tester, 2026-12-17).
        ready = false
        if template == nil {
            let model: Entity
            do {
                model = try await Entity(named: "mascot", in: .main)
            } catch {
                failed = true
                return
            }
            // Stand it one unit tall with its soles on height 0; its own origin (between the feet) stays at the middle.
            let bounds = model.visualBounds(relativeTo: nil)
            guard bounds.extents.y > 0 else { failed = true; return }
            let scale = 1 / bounds.extents.y
            model.scale = SIMD3(repeating: scale)
            model.position = [0, -bounds.min.y * scale, 0]
            guard let animated = Self.animated(model), let timeline = animated.availableAnimations.first else {
                failed = true
                return
            }
            for clip in MascotLiveClip.allCases {
                let view = AnimationView(source: timeline.definition, name: clip.rawValue, bindTarget: nil, blendLayer: 0,
                                         repeatMode: clip == .idle ? .repeat : .none, fillMode: .forwards,
                                         trimStart: clip.start, trimEnd: clip.end, trimDuration: nil,
                                         offset: 0, delay: 0, speed: 1)
                if let resource = try? AnimationResource.generate(with: view) { resources[clip] = resource }
            }
            guard resources[.idle] != nil else { failed = true; return }
            self.timeline = timeline
            playerName = animated.name
            template = model
        }
        guard let template else { failed = true; return }
        let model = template.clone(recursive: true)
        // A copy keeps its components, the animation library with them ("All component data is cloned automatically",
        // Entity.clone(recursive:)); its name finds the same entity if it ever did not.
        let named = playerName.isEmpty ? nil : (model.name == playerName ? model : model.findEntity(named: playerName))
        guard let player = Self.animated(model) ?? named else { failed = true; return }
        let spin = Entity()
        spin.addChild(model)
        content.add(spin)
        yaw = 0

        let camera = PerspectiveCamera()
        camera.camera.fieldOfViewInDegrees = MascotLive.fieldOfView
        let place = MascotLive.camera()
        camera.position = [0, place.height, place.distance]
        content.add(camera)

        let key = DirectionalLight()
        key.light.intensity = 2600
        key.light.color = UIColor(red: 1, green: 0.95, blue: 0.86, alpha: 1)
        key.look(at: [0, 0.5, 0], from: [0.9, 1.8, 1.6], relativeTo: nil)
        content.add(key)
        let rim = DirectionalLight()
        rim.light.intensity = 1400
        rim.look(at: [0, 0.6, 0], from: [-1.2, 1.2, -1.4], relativeTo: nil)
        content.add(rim)

        self.spin = spin
        self.player = player
        ready = true
        // Running already (the loop outlived the old view): the new copy starts breathing at once.
        if running { if loop == nil { start() } else { play(.idle) } }
    }

    /// The first entity, the model itself or under it, that carries the file's animation.
    private static func animated(_ entity: Entity) -> Entity? {
        if !entity.availableAnimations.isEmpty { return entity }
        for child in entity.children {
            if let found = animated(child) { return found }
        }
        return nil
    }

    func setRunning(_ on: Bool) {
        running = on
        if on { start() } else { stop() }
    }

    private func start() {
        guard ready, loop == nil else { return }
        play(.idle)
        loop = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(Double.random(in: MascotLiveSchedule.rest)))
                guard let self, !Task.isCancelled else { return }
                if self.acting == nil { self.act(MascotLiveSchedule.next(after: self.last, pick: .random(in: 0 ..< 1))) }
            }
        }
    }

    private func stop() {
        loop?.cancel(); loop = nil
        acting?.cancel(); acting = nil
        turnBack?.cancel(); turnBack = nil
        player?.stopAllAnimations()
    }

    private func play(_ clip: MascotLiveClip) {
        guard let player, let resource = resources[clip] else { return }
        player.playAnimation(resource, transitionDuration: 0.25, startsPaused: false)
    }

    /// One action, then back to breathing.
    private func act(_ clip: MascotLiveClip) {
        last = clip
        play(clip)
        acting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(clip.duration))
            guard let self, !Task.isCancelled else { return }
            self.acting = nil
            self.play(.idle)
        }
    }

    /// A tap: an action at once, unless one is already playing.
    func react() {
        guard ready, running, acting == nil else { return }
        act(MascotLiveSchedule.next(after: last, pick: .random(in: 0 ..< 1)))
    }

    func holdTurn() {
        turnBack?.cancel(); turnBack = nil
        if let spin { spin.stopAllAnimations(); yaw = Self.angle(of: spin) }
    }

    func turn(to angle: Float) {
        yaw = angle
        spin?.orientation = simd_quatf(angle: angle, axis: [0, 1, 0])
    }

    /// Five seconds after the finger lifts, ease back to the front the short way round.
    func letGo() {
        turnBack?.cancel()
        turnBack = Task { [weak self] in
            try? await Task.sleep(for: .seconds(MascotLiveSchedule.returnDelay))
            guard let self, !Task.isCancelled, let spin = self.spin else { return }
            let wrapped = remainder(self.yaw, 2 * .pi)
            spin.orientation = simd_quatf(angle: wrapped, axis: [0, 1, 0])
            var home = spin.transform
            home.rotation = simd_quatf(angle: 0, axis: [0, 1, 0])
            spin.move(to: home, relativeTo: spin.parent, duration: MascotLiveSchedule.returnTime, timingFunction: .easeInOut)
            self.yaw = 0
        }
    }

    private static func angle(of entity: Entity) -> Float {
        let q = entity.orientation
        return 2 * atan2(q.imag.y, q.real)
    }
}
