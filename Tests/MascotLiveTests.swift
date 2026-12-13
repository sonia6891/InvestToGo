import XCTest
@testable import ETFToGo

/// The real-time 3D mascot (使用者 2026-12-13): where it stands, how its clips are cut, what plays next.
@MainActor final class MascotLiveTests: XCTestCase {
    func testTheViewFitsInTheStageWithItsSolesOnThePedestal() {
        // LobbyStage puts the view this far up; the whole view stays inside the stage.
        let lift = LobbyStage.topMiddle - MascotLive.soles
        XCTAssertGreaterThanOrEqual(lift, 0)
        XCTAssertLessThanOrEqual(lift + MascotLive.size.height, LobbyStage.height)
        XCTAssertLessThanOrEqual(MascotLive.size.width, 300)
    }

    func testTheStillPoseStandsWhereTheOldOneDid() {
        // The pre-rendered home pose inside the live view lands exactly where the lobby used to put it.
        let lift = LobbyStage.topMiddle - MascotLive.soles
        XCTAssertEqual(lift + MascotLive.stillLift, LobbyStage.footing3D, accuracy: 0.001)
        XCTAssertEqual(MascotLive.stillShift, LobbyStage.shift3D, accuracy: 0.001)
    }

    func testCameraDrawsTheFigureAtItsSize() {
        let place = MascotLive.camera()
        let half = place.distance * tan(MascotLive.fieldOfView / 2 * .pi / 180)
        // Units per point, from the visible height.
        let perPoint = 2 * half / Float(MascotLive.size.height)
        XCTAssertEqual(1 / perPoint, Float(MascotLive.figure), accuracy: 0.01, "one unit is the figure's height")
        let bottom = place.height - half
        XCTAssertEqual(-bottom / perPoint, Float(MascotLive.soles), accuracy: 0.01, "soles above the bottom edge")
        // Room above the head for a raised arm or a hop.
        XCTAssertGreaterThan(MascotLive.size.height - MascotLive.figure - MascotLive.soles, 30)
    }

    func testClipsLieEndToEndOnTheTimeline() {
        var next = 0
        for clip in MascotLiveClip.allCases {
            guard let range = MascotLiveClip.frames[clip] else { return XCTFail("\(clip) has no frames") }
            XCTAssertEqual(range.lowerBound, next, clip.rawValue)
            XCTAssertGreaterThan(clip.duration, 0.5, clip.rawValue)
            next = range.upperBound + 1
        }
    }

    func testTheNextActionIsNeverTheOneJustDone() {
        for last in MascotLiveClip.actions {
            for step in 0 ..< 20 {
                let next = MascotLiveSchedule.next(after: last, pick: Double(step) / 20)
                XCTAssertNotEqual(next, last)
                XCTAssertNotEqual(next, .idle)
            }
        }
        XCTAssertEqual(Set((0 ..< 60).map { MascotLiveSchedule.next(after: nil, pick: Double($0) / 60) }),
                       Set(MascotLiveClip.actions), "every action comes up")
        XCTAssertNotNil(MascotLiveClip.actions.firstIndex(of: MascotLiveSchedule.next(after: nil, pick: 1)))
    }

    func testTheModelIsInTheApp() {
        // The tests run inside the app, so its bundle is the main one.
        XCTAssertNotNil(Bundle.main.url(forResource: "mascot", withExtension: "usdz"))
    }
}
