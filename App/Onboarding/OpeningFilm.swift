import AVFoundation
import SwiftUI
import UIKit

/// 開場動畫片 (使用者 2026-12-13): the opening film the owner had made, played silent and full screen in place of the drawn
/// opening: App/Resources/Opening/opening-v1.mp4, 15 s, whole every time it plays (the first launch, then the first
/// launch of each day). The owner kept it whole rather than cut (使用者 2026-12-13: the whole film is good, no need to cut it); 略過 at the
/// top right skips it, as in 喵！別忘了！. The file has no sound track, so playing them never touches the audio session or stops the person's music.
/// The app lays 「存股獸」 and its line on the last seconds (`titleLead`), as 喵的又要上班了 does.
@MainActor final class OpeningFilm: ObservableObject {
    enum Cut: String {
        case full = "opening-v1"
    }

    /// The name and the line come in this long before the film ends.
    static let titleLead: Double = 2.4
    /// A film that has not started this long after `play()` gives way (as in 喵的又要上班了).
    static let startWait: Double = 4

    /// The film's file, or nil when it is missing from the bundle (the drawn opening plays instead).
    static func url(_ cut: Cut) -> URL? { Bundle.main.url(forResource: cut.rawValue, withExtension: "mp4") }

    let player: AVPlayer?
    /// The name and the line are on (the last `titleLead` seconds, or the film was skipped to its end).
    @Published private(set) var titled = false
    /// The film reached its end (or was skipped there): the last frame stays on screen.
    @Published private(set) var finished = false
    /// The film could not play: the drawn opening takes over.
    @Published private(set) var failed = false

    private var started = false
    private var observers: [NSObjectProtocol] = []
    private var boundary: Any?
    private var watchdog: Task<Void, Never>?

    /// `nil`: no film at this launch (the still final frame, or no opening at all).
    init(_ cut: Cut?) {
        guard let cut, let url = Self.url(cut) else {
            player = nil
            failed = true
            return
        }
        let item = AVPlayerItem(url: url)
        let player = AVPlayer(playerItem: item)
        player.isMuted = true
        player.preventsDisplaySleepDuringVideoPlayback = false
        player.actionAtItemEnd = .pause
        self.player = player
        let centre = NotificationCenter.default
        observers.append(centre.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.end() }
        })
        observers.append(centre.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.fail() }
        })
    }

    /// Starts the film (once). The name and the line are timed from the film's own clock, so a stall never shows them early.
    func play() {
        guard let player, !started, !failed else { return }
        started = true
        Task { [weak self] in
            guard let item = player.currentItem else { return }
            let duration = (try? await item.asset.load(.duration)).map(CMTimeGetSeconds) ?? 0
            guard let self, !self.finished else { return }
            if duration.isFinite, duration > Self.titleLead {
                let at = CMTime(seconds: duration - Self.titleLead, preferredTimescale: 600)
                self.boundary = player.addBoundaryTimeObserver(forTimes: [NSValue(time: at)], queue: .main) { [weak self] in
                    MainActor.assumeIsolated { self?.showTitle() }
                }
            } else {
                self.showTitle()
            }
            // Never longer than the film and a few seconds, whatever happens.
            let cap = (duration.isFinite && duration > 0 ? duration : 20) + 5
            self.watch(cap: cap)
        }
        player.play()
    }

    /// 略過 on the first launch, or the app sent away part-way: the last frame with the name and the line.
    func skipToEnd() {
        guard let player, !failed else { return }
        player.pause()
        if let item = player.currentItem {
            let duration = item.duration
            if duration.isNumeric {
                let last = CMTimeSubtract(duration, CMTime(seconds: 0.05, preferredTimescale: 600))
                player.seek(to: last, toleranceBefore: .zero, toleranceAfter: .zero)
            }
        }
        end()
    }

    func stop() {
        player?.pause()
        cleanUp()
    }

    /// Stops listening: the watch, the title's time and the item's notifications.
    private func cleanUp() {
        watchdog?.cancel()
        if let boundary, let player { player.removeTimeObserver(boundary) }
        boundary = nil
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
    }

    private func watch(cap: Double) {
        watchdog?.cancel()
        watchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.startWait))
            guard let self, !Task.isCancelled, !self.finished else { return }
            if let player = self.player, CMTimeGetSeconds(player.currentTime()) < 0.1 { self.fail(); return }
            try? await Task.sleep(for: .seconds(max(0, cap - Self.startWait)))
            guard !Task.isCancelled, !self.finished else { return }
            self.end()
        }
    }

    private func showTitle() {
        guard !titled else { return }
        withAnimation(.easeOut(duration: 0.6)) { titled = true }
    }

    private func end() {
        guard !finished, !failed else { return }
        cleanUp()
        showTitle()
        finished = true
    }

    private func fail() {
        guard !finished, !failed else { return }
        cleanUp()
        player?.pause()
        failed = true
    }
}

/// The film, filling the screen (the 9:16 film loses a little at the sides on taller phones). Decorative.
struct OpeningFilmLayer: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> FilmView {
        let view = FilmView()
        // The film only plays: taps go through to the SwiftUI page under it (tap anywhere, the sign-in buttons).
        view.isUserInteractionEnabled = false
        view.backgroundColor = .black
        view.playerLayer.videoGravity = .resizeAspectFill
        view.playerLayer.player = player
        view.isAccessibilityElement = false
        return view
    }

    func updateUIView(_ view: FilmView, context: Context) {
        if view.playerLayer.player !== player { view.playerLayer.player = player }
    }

    final class FilmView: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }
}
