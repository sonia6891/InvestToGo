import XCTest
@testable import ETFToGo

/// 前 7 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md) through
/// `MembershipStore`: every member feature opens with the 7 days through the one gate, and after them a non-member is
/// behind the paywall (`paywalled`), by an injected clock and an in-memory vault.
@MainActor final class MemberOpenStoreTests: XCTestCase {
    private final class Clock {
        var now: Date
        init(_ now: Date) { self.now = now }
    }

    /// A Keychain that cannot be written: the start is refused.
    private final class RefusingVault: MemberOpenVault {
        struct Refused: Error {}
        func read() -> MemberOpenRead { .missing }
        func save(_ record: MemberOpenRecord) throws { throw Refused() }
    }

    /// 2026-11-22 14:30 in Taipei.
    private let start = Date(timeIntervalSince1970: 1_795_329_000)
    private let day: TimeInterval = 86_400

    /// A non-member's store a minute into `day` of the 7 days (8 and later: after them), StoreKit having answered.
    private func store(day n: Int, clock: Clock, vault: MemoryMemberOpenVault = MemoryMemberOpenVault()) -> MembershipStore {
        vault.record = vault.record ?? MemberOpenRecord(start: start)
        clock.now = start.addingTimeInterval(Double(n - 1) * day + 60)
        let store = MembershipStore(memberOpen: MemberOpenDays(vault: vault, now: { clock.now }))
        store.demoMember = false
        store.paywallSkipsAnswer = false
        store.apply([])
        return store
    }

    func testTheSevenDaysOpenEveryMemberFeature() {
        let clock = Clock(start)
        for n in 1...7 {
            let store = store(day: n, clock: clock)
            for feature in MemberFeature.allCases { XCTAssertTrue(store.has(feature), "\(feature) is open on day \(n)") }
            XCTAssertTrue(store.wearsMemberSkins, "全部外觀主題 on day \(n)")
            XCTAssertEqual(store.open.day, n)
            XCTAssertFalse(store.paywalled, "no paywall on day \(n)")
        }
    }

    func testDayEightPutsTheAppBehindThePaywall() {
        let store = store(day: 8, clock: Clock(start))
        for feature in MemberFeature.allCases { XCTAssertFalse(store.has(feature), "\(feature) is locked on day 8") }
        XCTAssertFalse(store.wearsMemberSkins)
        XCTAssertTrue(store.open.ended)
        XCTAssertTrue(store.paywalled, "day 8 without a plan: the paywall")
    }

    /// Read between two refreshes, the gate is closed and the paywall up the moment the 7 days end.
    func testTheGateClosesAndThePaywallComesAtTheEndBeforeAnyRefresh() {
        let clock = Clock(start)
        let store = store(day: 7, clock: clock)
        XCTAssertTrue(store.has(.backtest))
        XCTAssertFalse(store.paywalled)
        clock.now = start.addingTimeInterval(7 * day + 1)
        XCTAssertFalse(store.has(.backtest), "closed at the end")
        XCTAssertFalse(store.open.ended, "not refreshed yet")
        XCTAssertTrue(store.paywalled, "and the paywall up without a refresh")
        store.refreshOpen()
        XCTAssertFalse(store.open.active)
        XCTAssertTrue(store.paywalled)
    }

    // MARK: Who is never behind the paywall

    /// A purchase takes the paywall away; a subscription that lapses (退訂, a refund) puts it back.
    func testAMemberIsNeverBehindThePaywallAndALapsedOneIs() {
        let store = store(day: 8, clock: Clock(start))
        XCTAssertTrue(store.paywalled)
        store.apply([MembershipProducts.pocketYearly])
        XCTAssertFalse(store.paywalled, "bought: the lobby comes back")
        store.apply([MembershipProducts.aiMonthly])
        XCTAssertFalse(store.paywalled, "會員＋AI too")
        store.apply([])
        XCTAssertTrue(store.paywalled, "the subscription lapsed: locked again")
    }

    func testTheDemoMemberIsNeverBehindThePaywall() {
        let store = store(day: 8, clock: Clock(start))
        store.demoMember = true
        XCTAssertFalse(store.paywalled)
    }

    /// 開發者帳號 (`DeveloperAccess`): with its switch on, as a member; off, as anyone else.
    func testADeveloperIsNeverBehindThePaywallUnlessSwitchedOff() {
        let store = store(day: 8, clock: Clock(start))
        XCTAssertTrue(store.paywalled)
        store.developer = true
        XCTAssertFalse(store.paywalled)
        for feature in MemberFeature.allCases { XCTAssertTrue(store.has(feature), "\(feature) is open for a developer") }
        XCTAssertTrue(store.wearsMemberSkins)
        XCTAssertTrue(store.seesAsMember, "no 7 days' notes or banner")
        XCTAssertTrue(store.hasAI, "the AI tools open too, so the developer can test them")
        store.developer = false
        XCTAssertTrue(store.paywalled, "switched off: the paywall, to test it")
    }

    /// No start, no paywall: the member tools stay closed and the rest of the app works.
    func testNoPaywallWithoutAStart() {
        let clock = Clock(start.addingTimeInterval(10 * day))
        let unreadable = MemoryMemberOpenVault()
        unreadable.unreadable = true
        let days: [MemberOpenDays] = [
            MemberOpenDays(vault: unreadable, now: { clock.now }),
            MemberOpenDays(vault: RefusingVault(), now: { clock.now }),
            MemberOpenDays(vault: MemoryMemberOpenVault(), now: { clock.now }, starts: false),
        ]
        for (i, memberOpen) in days.enumerated() {
            let store = MembershipStore(memberOpen: memberOpen)
            store.demoMember = false
            store.paywallSkipsAnswer = false
            store.apply([])
            XCTAssertEqual(store.open, .off, "case \(i)")
            XCTAssertFalse(store.paywalled, "case \(i): the days are off, not over")
            XCTAssertFalse(store.has(.backtest), "case \(i): the member tools stay closed")
        }
    }

    /// The phone's clock more than a day behind the kept start: nothing is open and nothing is locked until it is right.
    func testNoPaywallWithTheClockBehind() {
        let clock = Clock(start.addingTimeInterval(-3 * day))
        let store = MembershipStore(memberOpen: MemberOpenDays(vault: MemoryMemberOpenVault(MemberOpenRecord(start: start)),
                                                               now: { clock.now }))
        store.demoMember = false
        store.paywallSkipsAnswer = false
        store.apply([])
        XCTAssertTrue(store.open.clockBehind)
        XCTAssertFalse(store.paywalled)
        XCTAssertFalse(store.has(.backtest))
    }

    /// Until StoreKit has answered a member looks like anyone else: the paywall waits (UI tests do not).
    func testThePaywallWaitsForStoreKitsAnswer() {
        let clock = Clock(start.addingTimeInterval(7 * day + 60))
        let store = MembershipStore(memberOpen: MemberOpenDays(vault: MemoryMemberOpenVault(MemberOpenRecord(start: start)),
                                                               now: { clock.now }))
        store.demoMember = false
        store.paywallSkipsAnswer = false
        XCTAssertTrue(store.open.ended)
        XCTAssertFalse(store.paywalled, "StoreKit has not answered")
        store.paywallSkipsAnswer = true
        XCTAssertTrue(store.paywalled, "UI tests do not wait")
        store.paywallSkipsAnswer = false
        store.apply([])
        XCTAssertTrue(store.paywalled, "answered: no plan")
    }

    // MARK: Notes and use

    func testAMemberStaysAMemberWithNoNotes() {
        let clock = Clock(start), vault = MemoryMemberOpenVault()
        let store = store(day: 3, clock: clock, vault: vault)
        store.apply([MembershipProducts.pocketMonthly])
        XCTAssertTrue(store.has(.report))
        XCTAssertNil(store.memberOpen.due(member: true))
        XCTAssertFalse(store.memberOpenNoteWaiting, "no note for a member")
        // The subscription lapses months later: no note, the paywall.
        clock.now = start.addingTimeInterval(120 * day)
        store.apply([])
        XCTAssertFalse(store.has(.report))
        XCTAssertNil(store.memberOpen.due(member: false))
        XCTAssertTrue(store.paywalled)
    }

    func testOnlyANonMembersUseIsCounted() {
        let clock = Clock(start)
        let store = store(day: 2, clock: clock)
        store.noteUse(.backtest)
        store.noteUse(.priceAlerts)
        XCTAssertEqual(store.memberOpen.usedFeatures(), [.backtest, .priceAlerts])

        let member = self.store(day: 2, clock: clock)
        member.apply([MembershipProducts.pocketMonthly])
        member.noteUse(.report)
        XCTAssertEqual(member.memberOpen.usedFeatures(), [], "a member's use is not the 7 days'")
    }

    /// After the 7 days there is no note (no summary, no 「再考慮」): the paywall says it.
    func testNoNoteAfterTheDays() {
        let store = store(day: 8, clock: Clock(start))
        XCTAssertNil(store.memberOpen.due(member: store.isMember))
        XCTAssertFalse(store.memberOpenNoteWaiting)
    }

    // MARK: The worn 外觀主題 at the end

    /// A member skin worn after the 7 days by someone who was never a member: taken off with the 7 days' own notice.
    /// Someone whose membership lapsed hears the lapse notice instead.
    func testTheSkinNoticeAtTheEndIsTheSevenDaysOwn() {
        let savedSkin = UserDefaults.standard.string(forKey: SkinStore.skinKey)
        defer {
            if let savedSkin { UserDefaults.standard.set(savedSkin, forKey: SkinStore.skinKey) } else { UserDefaults.standard.removeObject(forKey: SkinStore.skinKey) }
            SkinStore.current = SkinStore.shared.skin
        }
        for wasMember in [false, true] {
            let clock = Clock(start), vault = MemoryMemberOpenVault(MemberOpenRecord(start: start, wasMember: wasMember ? true : nil))
            clock.now = start.addingTimeInterval(7 * day + 60)
            let store = MembershipStore(memberOpen: MemberOpenDays(vault: vault, now: { clock.now }))
            store.demoMember = false
            let skins = SkinStore()
            store.skins = skins
            store.checksWornSkin = true
            var notices: [String] = []
            store.onLapse = { notices.append($0) }
            skins.select("stitch")
            store.apply([])
            XCTAssertEqual(skins.skin.id, "blackgold", "taken off at the end")
            if wasMember {
                XCTAssertEqual(notices, [MembershipStore.lapseNotice], "a lapsed member's notice")
            } else {
                XCTAssertEqual(notices, [MemberOpenCopy.skinNotice], "the 7 days' own notice")
                // A later take-off is not the end's: the usual wording.
                skins.select("stitch")
                store.apply([])
                XCTAssertEqual(notices, [MemberOpenCopy.skinNotice, MembershipStore.lapseNotice])
            }
        }
    }

    // MARK: One big prompt per launch

    /// Day 1's note is waiting until it is seen; nothing due, nothing waiting.
    func testDayOnesNoteWaits() {
        let first = store(day: 1, clock: Clock(start))
        XCTAssertEqual(first.memberOpen.due(member: false), .day1)
        XCTAssertTrue(first.memberOpenNoteWaiting)
        first.memberOpen.markSeen(.day1)
        XCTAssertFalse(first.memberOpenNoteWaiting, "nothing due")
    }

    /// The last day's note needs no App Store price either: it is waiting even offline.
    func testTheLastDaysNoteWaits() {
        let last = store(day: 7, clock: Clock(start))
        XCTAssertEqual(last.memberOpen.due(member: false), .lastDay)
        XCTAssertTrue(last.memberOpenNoteWaiting)
        last.memberOpen.markSeen(.lastDay)
        XCTAssertFalse(last.memberOpenNoteWaiting, "seen once")
    }

    func testOnlyOnePromptIsTakenPerLaunch() {
        LaunchPrompt.taken = false
        defer { LaunchPrompt.taken = false }
        XCTAssertTrue(LaunchPrompt.take(), "the first prompt of the launch")
        XCTAssertTrue(LaunchPrompt.taken)
        XCTAssertFalse(LaunchPrompt.take(), "nothing after it")
    }

    // MARK: Launches

    /// UI tests have the 7 days off unless `--member-open <day>` says which day it is; existing tests that check a
    /// locked member tool keep working unchanged. Each note shows only on its own day.
    func testUITestsHaveTheDaysOffUnlessAsked() {
        XCTAssertEqual(MemberOpenDays.forLaunch(arguments: ["--ui-testing"], environment: [:]).info(), .off)
        let second = MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "2"], environment: [:]).info()
        XCTAssertTrue(second.active)
        XCTAssertEqual(second.day, 2)
        XCTAssertEqual(second.daysLeft, 6)
        let eighth = MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "8"], environment: [:])
        XCTAssertTrue(eighth.info().ended)
        XCTAssertNil(eighth.due(member: false), "no note after the days: the paywall")
        XCTAssertNil(MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "2"], environment: [:]).due(member: false),
                     "no note on a day that has none, so it never sits over a test")
        XCTAssertEqual(MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "1"], environment: [:]).due(member: false),
                       .day1)
        XCTAssertNil(MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "3"], environment: [:]).due(member: false),
                     "day 3 is not the last day any more")
        XCTAssertEqual(MemberOpenDays.forLaunch(arguments: ["--ui-testing", "--member-open", "7"], environment: [:]).due(member: false),
                       .lastDay)
    }

    /// UI tests reach the paywall only with `--member-open 8` or later; without the flag (most of them) never.
    func testUITestsArePaywalledOnlyPastTheDays() {
        func paywalled(_ arguments: [String]) -> Bool {
            let store = MembershipStore(memberOpen: MemberOpenDays.forLaunch(arguments: ["--ui-testing"] + arguments, environment: [:]))
            store.demoMember = false
            store.paywallSkipsAnswer = true
            return store.paywalled
        }
        XCTAssertFalse(paywalled([]))
        XCTAssertFalse(paywalled(["--member-open", "1"]))
        XCTAssertFalse(paywalled(["--member-open", "4"]))
        XCTAssertFalse(paywalled(["--member-open", "7"]))
        XCTAssertTrue(paywalled(["--member-open", "8"]))
        XCTAssertTrue(paywalled(["--member-open", "10"]))
    }

    func testTheUnitTestHostHasTheDaysOff() {
        let days = MemberOpenDays.forLaunch(arguments: [], environment: ["XCTestConfigurationFilePath": "/tmp/x"])
        XCTAssertEqual(days.info(), .off)
        let store = MembershipStore()
        store.demoMember = false
        store.apply([])
        XCTAssertFalse(store.has(.backtest), "the shared gate stays closed in the unit-test host")
        XCTAssertFalse(store.paywalled, "and the unit-test host is never behind the paywall")
    }

    func testTheMemberPageSaysTheDays() {
        XCTAssertEqual(MemberView.tag(member: true, open: nil), "你是會員・全部外觀主題已解鎖")
        XCTAssertEqual(MemberView.tag(member: false, open: nil), "看懂・規劃・回顧")
        let open = MemberOpenInfo.of(start: start, now: start.addingTimeInterval(60))
        XCTAssertTrue(MemberView.tag(member: false, open: open).hasPrefix("全開中・"))
        XCTAssertTrue(MemberView.tag(member: false, open: open).hasSuffix(" 結束"))
    }
}
