import XCTest
@testable import ETFToGo

/// 本月任務's 試試○○ (nav redesign 2026-12-13) on the app's side: where each feature's chip goes, and which screens
/// count as having opened it (`TriedFeatureNote` in `appRoutes()`).
final class TryQuestPlaceTests: XCTestCase {
    /// The screen a quest place ends on.
    private func screen(_ place: QuestPlace) -> AppRoute {
        switch place {
        case .feature(let feature): return .feature(feature)
        case .screen(_, let route): return route
        case .lobbyScreen(let route): return route
        }
    }

    /// Every 試試 feature's chip opens a screen that counts as that feature, so the quest can always be finished from
    /// its own chip.
    func testEveryChipOpensAScreenThatFinishesItsQuest() {
        for feature in TryFeature.allCases {
            XCTAssertEqual(TryFeature.of(screen(QuestPlace.of(feature))), feature, "\(feature)")
        }
    }

    /// No 怪獸會員 or 會員＋AI screen is one of them: the slot never sends anyone to a lock.
    func testNoMemberOrAIScreenCounts() {
        let paid: [AppRoute] = [.goalPlanner, .backtest, .activeTracking, .priceAlerts, .report, .industry, .stockLookup,
                                .valueAnalysis, .askPocket, .checkup, .prospectus, .voiceEntry, .member, .memberAI, .skins]
        for route in paid { XCTAssertNil(TryFeature.of(route), "\(route)") }
    }

    /// The places the three regular quests open are theirs, not the 試試 slot's.
    func testTheRegularQuestsPlacesAreLeftOut() {
        let regular: [AppRoute] = [.feature(.dividends), .feature(.find), .reminders, .broker, .feature(.tools), .feature(.pocket)]
        for route in regular { XCTAssertNil(TryFeature.of(route), "\(route)") }
    }

    func testTheChipNamesTheFeature() {
        XCTAssertNil(QuestPlace.of(.featureTried), "the 試試 quest opens its own feature")
        XCTAssertEqual(QuestChip.title(Quests.trying(.battle)), "試試對戰")
        XCTAssertEqual(QuestPlace.of(.battle), .lobbyScreen(.battleHome))
        XCTAssertEqual(QuestPlace.of(.achievements), .feature(.achievements))
        XCTAssertEqual(QuestPlace.of(.dividendCalendar), .screen(.dividends, .dividendCalendar))
    }
}
