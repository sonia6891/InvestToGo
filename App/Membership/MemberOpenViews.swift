import SwiftUI

// 前 3 天全開 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md), as the lobby shows it, after the
// meow-work app's assets/meow-v4-proopen.js:
//   · the lobby: one line 「怪獸會員全開中・11/25（三）14:30 結束・還剩 N 天」 on every day of the 3, which opens 會員;
//   · day 1: one note that the 3 days have started, when they end, that no card is bound and nothing is charged, that
//     a plan is needed afterwards and that every record stays;
//   · the last day: one note that from its end a plan is needed to go on, with 「看看方案」.
// After the 3 days there is no note: a non-member sees the paywall instead of the lobby (`PaywallView`).
// The notes come up only over the lobby, once nothing else is over it: never over the opening, onboarding or the lock
// screen (the lobby is built after them, and the lock is checked again here), LEVEL×UP, a sheet, a purchase or a
// keyboard (all of which live on other screens), nor while 記一筆 is up or asked for (`QuickDCARoute.busy`; the note
// comes later in this launch if the prompt is still free), and 記一筆 waits for a note in turn
// (`AppRouter.memberNoteShowing`). Each takes this launch's one big prompt (`LaunchPrompt`) and is
// marked seen once it is on screen (`MembershipStore.memberOpenNoteWaiting` holds the rating prompt back meanwhile).

/// To 會員 the way `--open member` stacks it: above 工具, so the bottom bar's 「大廳」 leads back.
enum MemberOpenRoute {
    static func toMember(_ navigation: LobbyNavigation) {
        navigation.open(.tools)
        navigation.push(.member)
    }
}

/// UI tests: StoreKit's answer is not waited for (the simulator may never give one).
private let memberOpenTesting = ProcessInfo.processInfo.arguments.contains("--ui-testing")

/// The lobby's line on every day of the 3.
struct MemberOpenBanner: View {
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation

    var body: some View {
        if membership.openNow, !membership.isMember, !membership.demoMember, membership.answered || memberOpenTesting,
           let text = MemberOpenCopy.banner(membership.open) {
            Button { MemberOpenRoute.toMember(navigation) } label: {
                SkinCard {
                    HStack(spacing: 10) {
                        MemberCrown().frame(width: 22, height: 22)
                        lines(text).skinFont(.title(13))
                        Spacer(minLength: 4)
                        Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
                    }
                    .frame(minHeight: 28)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(text)
            .accessibilityHint("打開怪獸會員")
            .accessibilityIdentifier("member-open-banner")
        }
    }

    /// The line breaks only at a 「・」, so no piece of it (「結」/「束」) is split over two lines on a narrow phone.
    private func lines(_ text: String) -> some View {
        ViewThatFits(in: .horizontal) {
            Text(text).lineLimit(1)
            VStack(alignment: .leading, spacing: 1) { ForEach(MemberView.detailLines(text, count: 2), id: \.self) { Text($0).lineLimit(1) } }
            VStack(alignment: .leading, spacing: 1) {
                ForEach(MemberView.detailLines(text, count: 3), id: \.self) { Text($0).fixedSize(horizontal: false, vertical: true) }
            }
        }
    }
}

/// The two notes, over the lobby. `ready`: the lobby is on screen with nothing over it (no LEVEL×UP up or due, no
/// replay playing, the records read).
struct MemberOpenNotes: ViewModifier {
    let ready: Bool
    @ObservedObject private var membership = MembershipStore.shared
    /// 記一筆 up or asked for keeps the notes away (read live, so a sheet asked for during the wait below wins), and a
    /// note up keeps 記一筆 away (`memberNoteShowing`).
    @ObservedObject private var router = AppRouter.shared
    @ObservedObject private var lock = AppLock.shared
    @ObservedObject private var skins = SkinStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.scenePhase) private var phase
    @State private var note: MemberOpenNote?
    /// The note's sheet came on screen (`SheetWatchdog`: a presentation UIKit dropped is let go).
    @State private var presented = false
    /// The note's button went to 會員: it opens once the sheet has gone.
    @State private var toMember = false

    /// Nothing stands in the way of a note, and none is up.
    private var clear: Bool {
        ready && note == nil && phase == .active && !lock.locked && !lock.covered && (membership.answered || memberOpenTesting)
            && !QuickDCARoute.busy(showing: router.quickDCAShowing, requested: router.quickDCARequested)
    }

    private struct Moment: Equatable {
        var clear: Bool, day: Int, ended: Bool, member: Bool
    }

    func body(content: Content) -> some View {
        content
            // On every return to the front LaunchGate and RootView read the 3 days again, wherever the app is.
            .onAppear {
                membership.refreshOpen()
                // A lobby that comes up without a note (rebuilt for a new skin, say) has none over it.
                if note == nil { router.memberNoteClosed() }
            }
            // Asked again whenever the way clears or the days move on; a short wait first, so the lobby has settled
            // (its entrance, a replay that is about to start) and the note never pops up in the middle of something.
            .task(id: Moment(clear: clear, day: membership.open.day, ended: membership.open.ended, member: membership.isMember)) {
                guard clear else { return }
                try? await Task.sleep(for: .seconds(1.2))
                guard !Task.isCancelled, clear, !LaunchPrompt.taken,
                      let due = membership.memberOpen.due(member: membership.isMember || membership.demoMember) else { return }
                // From here until the sheet has gone, 記一筆 waits for it.
                router.memberNoteOpened()
                presented = false
                note = due
            }
            // Chosen but never on screen: let go (not seen, so it comes again), so 記一筆 is not stuck behind it.
            .task(id: note) {
                guard note != nil else { return }
                try? await Task.sleep(for: SheetWatchdog.grace)
                guard !Task.isCancelled, SheetWatchdog.dropped(asked: note != nil, appeared: presented) else { return }
                note = nil
                router.memberNoteClosed()
            }
            .onDisappear {
                guard SheetWatchdog.dropped(asked: note != nil, appeared: presented) else { return }
                note = nil
                router.memberNoteClosed()
            }
            .sheet(item: $note, onDismiss: {
                presented = false
                // Its button went to 會員: a 記一筆 request that waited for the note is dropped (the person chose to go
                // elsewhere); otherwise it opens now. Cleared before the flag, which is what opens it.
                if !QuickDCARoute.keepsRequest(afterNoteToMember: toMember) { router.quickDCARequested = false }
                router.memberNoteClosed()
                guard toMember else { return }
                toMember = false
                MemberOpenRoute.toMember(navigation)
            }) { item in
                MemberOpenNoteSheet(note: item) { goes in
                    toMember = goes
                    note = nil
                }
                .environment(\.skin, skins.skin)
                .preferredColorScheme(skins.colorScheme)
                .onAppear { presented = true }
            }
    }
}

/// One note. `done(true)`: its button goes to 會員.
struct MemberOpenNoteSheet: View {
    let note: MemberOpenNote
    let done: (Bool) -> Void
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.skin) private var skin
    /// `onAppear` has run once (it can run again, at a detent change).
    @State private var appeared = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Spacer()
                    Button { done(false) } label: {
                        Text("×").skinFont(.title(22)).skinForeground(\.sub).frame(width: 44, height: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(MemberOpenCopy.close)
                }
                MemberCrown().frame(width: 44, height: 44).frame(maxWidth: .infinity)
                Text(title).skinFont(.title(22)).skinForeground(\.ink)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity)
                    .accessibilityAddTraits(.isHeader)
                content(for: note)
            }
            .padding(.horizontal, 20).padding(.bottom, 16)
        }
        .background(skin.color(\.page).ignoresSafeArea())
        // The buttons stay at the bottom however long the note is; the note scrolls.
        .safeAreaInset(edge: .bottom, spacing: 0) { buttons }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("member-open-note")
        // The launch's prompt is taken and the note seen once it is on screen, not when it was chosen: a sheet that
        // never came up is shown at a later launch. Another prompt got there first: away again, not seen.
        .onAppear {
            guard !appeared else { return }
            appeared = true
            if LaunchPrompt.take() { membership.memberOpen.markSeen(note) } else { done(false) }
        }
    }

    private var title: String {
        switch note {
        case .day1: return MemberOpenCopy.day1Title
        case .lastDay: return MemberOpenCopy.lastDayTitle
        }
    }

    @ViewBuilder private func content(for note: MemberOpenNote) -> some View {
        switch note {
        case .day1:
            if let end = membership.open.end {
                heading(MemberOpenCopy.day1Ends(MemberOpenCopy.endText(end)))
            }
            lead(MemberOpenCopy.noPayment)
            lead(MemberOpenCopy.day1Lead)
            lead(MemberOpenCopy.day1After)
        case .lastDay:
            if let end = membership.open.end {
                heading(MemberOpenCopy.lastDayEnds(MemberOpenCopy.endText(end)))
            }
            lead(MemberOpenCopy.lastDayKept)
        }
    }

    private func heading(_ text: String) -> some View {
        Text(text).skinFont(.title(16)).skinForeground(\.ink)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func lead(_ text: String) -> some View {
        Text(text).skinFont(.body(14)).skinForeground(\.sub)
            .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var buttons: some View {
        let (main, mainGoes, other, otherGoes): (String, Bool, String, Bool) = {
            switch note {
            case .day1: return (MemberOpenCopy.start, false, MemberOpenCopy.look, true)
            case .lastDay: return (MemberOpenCopy.plans, true, MemberOpenCopy.gotIt, false)
            }
        }()
        return VStack(spacing: 8) {
            Button { done(mainGoes) } label: { Text(main).frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 7))
            Button { done(otherGoes) } label: { Text(other).frame(maxWidth: .infinity) }
                .buttonStyle(SkinButtonStyle(primary: false, seed: 3))
        }
        .padding(.horizontal, 20).padding(.top, 10).padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .background(skin.color(\.page))
    }
}
