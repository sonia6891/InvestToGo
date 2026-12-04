import XCTest
@testable import ETFToGo

/// The mascot's loop (`MascotPose`): it stays on its feet, moves gently, hops once per loop and loops seamlessly.
final class MascotMotionTests: XCTestCase {
    private func poses(step: Double = 0.01) -> [MascotPose] {
        stride(from: 0.0, to: MascotPose.cycle, by: step).map { MascotPose.at($0) }
    }

    func testNeverSinksAndHopsAtMost22Points() {
        for pose in poses() {
            XCTAssertGreaterThanOrEqual(pose.lift, 0)
            XCTAssertLessThanOrEqual(pose.lift, 22.0001)
        }
        XCTAssertGreaterThan(poses().map(\.lift).max() ?? 0, 20, "a hop each loop")
    }

    func testOnlyTheHopLeavesTheGround() {
        let quiet = stride(from: 0.0, to: MascotPose.hopStart, by: 0.01).map { MascotPose.at($0) }
        XCTAssertTrue(quiet.allSatisfy { $0.lift == 0 })
        XCTAssertTrue(quiet.allSatisfy { abs($0.tilt) <= 2.5 && abs($0.scaleY - 1) <= 0.02 + 1e-9 })
    }

    func testStretchAndSquashStayGentle() {
        for pose in poses() {
            XCTAssertEqual(pose.scaleX, 1, accuracy: 0.09)
            XCTAssertEqual(pose.scaleY, 1, accuracy: 0.11)
        }
    }

    func testNoJumpFromOneMomentToTheNext() {
        let all = poses(step: 0.005)
        for (a, b) in zip(all, all.dropFirst()) {
            XCTAssertEqual(a.scaleY, b.scaleY, accuracy: 0.01)
            XCTAssertEqual(a.tilt, b.tilt, accuracy: 0.1)
            XCTAssertEqual(a.lift, b.lift, accuracy: 1)
        }
    }

    func testLoopsWithoutAJump() {
        let end = MascotPose.at(MascotPose.cycle - 0.001), start = MascotPose.at(0)
        XCTAssertEqual(end.scaleY, start.scaleY, accuracy: 0.002)
        XCTAssertEqual(end.tilt, start.tilt, accuracy: 0.02)
        XCTAssertEqual(end.lift, start.lift)
        XCTAssertEqual(MascotPose.at(MascotPose.cycle + 1), MascotPose.at(1))
    }

    func testStillIsTheIdentity() {
        XCTAssertEqual(MascotPose.still, MascotPose(scaleX: 1, scaleY: 1, tilt: 0, lift: 0))
    }
}
