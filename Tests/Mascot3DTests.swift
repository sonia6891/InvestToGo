import XCTest
@testable import ETFToGo

/// The lobby's 3D mascot (`Mascot3D`): its packed clips are in the app, match the geometry generated with them, decode,
/// and stand on the pedestal inside the stage; the reel starts on the home pose, plays every clip and loops.
final class Mascot3DTests: XCTestCase {
    private let store = MascotClipStore(bundle: Bundle(for: MascotClipStore.self))

    func testAllFourClipsAreInTheApp() {
        XCTAssertTrue(store.available)
    }

    func testPacksMatchTheGeneratedGeometry() throws {
        for clip in MascotClipName.allCases {
            let pack = try XCTUnwrap(store.pack(clip), clip.rawValue)
            XCTAssertEqual(pack.fps, MascotClipGeometry.fps, clip.rawValue)
            XCTAssertEqual(pack.count, MascotClipGeometry.frames[clip], clip.rawValue)
        }
    }

    func testFramesDecodeAtTheBoxSize() throws {
        let width = Int((MascotClipGeometry.size.width * MascotClipGeometry.scale).rounded())
        let height = Int((MascotClipGeometry.size.height * MascotClipGeometry.scale).rounded())
        for clip in MascotClipName.allCases {
            let pack = try XCTUnwrap(store.pack(clip))
            for index in [0, pack.count - 1] {
                let image = try XCTUnwrap(pack.image(index), "\(clip.rawValue) \(index)")
                XCTAssertEqual(image.width, width, accuracy: 1)
                XCTAssertEqual(image.height, height, accuracy: 1)
                XCTAssertNotEqual(image.alphaInfo, .none, "the stage shows through around the mascot")
            }
            XCTAssertNil(pack.image(pack.count))
        }
    }

    @MainActor
    func testPlayerShowsTheHomePoseFromTheStart() {
        let player = MascotFramePlayer(store: store)
        XCTAssertNotNil(player.image, "no empty pedestal while the first frame decodes")
        XCTAssertEqual(player.shown, .home)
    }

    func testRejectsABrokenPack() {
        XCTAssertNil(MascotClipPack(Data("MCL0".utf8) + Data(count: 8)))
        XCTAssertNil(MascotClipPack(Data("MCL1".utf8)))
        // Says one frame of 100 bytes, has 3.
        var short = Data("MCL1".utf8)
        short.append(contentsOf: [30, 0, 1, 0, 100, 0, 0, 0, 1, 2, 3])
        XCTAssertNil(MascotClipPack(short))
    }

    func testReadsASmallPack() throws {
        var data = Data("MCL1".utf8)
        data.append(contentsOf: [24, 0, 2, 0, 2, 0, 0, 0, 3, 0, 0, 0])
        data.append(contentsOf: [9, 9, 7, 7, 7])
        let pack = try XCTUnwrap(MascotClipPack(data))
        XCTAssertEqual(pack.fps, 24)
        XCTAssertEqual(pack.count, 2)
        XCTAssertEqual(Array(data[pack.ranges[0]]), [9, 9])
        XCTAssertEqual(Array(data[pack.ranges[1]]), [7, 7, 7])
    }

    func testReelStartsOnTheHomePose() {
        XCTAssertEqual(MascotReel.at(0), .home)
        XCTAssertEqual(MascotReel.at(-1), .home)
        XCTAssertEqual(MascotReel.at(.nan), .home)
        XCTAssertEqual(MascotReel.at(.infinity), .home)
        XCTAssertEqual(MascotReel.at(0.001), .home)
    }

    func testReelPlaysEveryClipInEveryFrameAndLoops() {
        let fps = Double(MascotClipGeometry.fps)
        var seen = Set<MascotSpot>()
        for n in 0..<MascotReel.length {
            let spot = MascotReel.at((Double(n) + 0.5) / fps)
            XCTAssertLessThan(spot.frame, MascotReel.frames(spot.clip))
            seen.insert(spot)
        }
        for clip in MascotClipName.allCases {
            XCTAssertEqual(seen.filter { $0.clip == clip }.count, MascotReel.frames(clip), clip.rawValue)
        }
        XCTAssertEqual(MascotReel.at(MascotReel.cycle + 0.5 / fps), .home)
        XCTAssertEqual(MascotReel.cycle, 22, accuracy: 2, "about 22 s a pass")
    }

    func testSolesStandOnThePedestalsMiddle() {
        XCTAssertEqual(LobbyStage.footing3D + MascotClipGeometry.soleLift, LobbyStage.topMiddle, accuracy: 0.001)
        XCTAssertGreaterThanOrEqual(LobbyStage.footing3D, 0)
    }

    func testTheBoxFitsInTheStage() {
        // The box holds every frame, the top of the hop included, so the horns never leave the stage.
        XCTAssertLessThanOrEqual(LobbyStage.footing3D + MascotClipGeometry.size.height, LobbyStage.height)
        XCTAssertLessThanOrEqual(MascotClipGeometry.size.width / 2 + abs(LobbyStage.shift3D), 170)
    }

    func testFeetOverThePedestalsMiddle() {
        let feet = MascotClipGeometry.size.width * (MascotClipGeometry.feetMiddle - 0.5) + LobbyStage.shift3D
        XCTAssertEqual(feet, 0, accuracy: 0.001)
    }
}
