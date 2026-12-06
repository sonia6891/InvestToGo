import XCTest

/// GAME-SKIN-SHAPES: the game screens in every skin, for the CI screenshots. For each skin: the wall of achievements
/// (unlocked and locked badges on the skin's stage), one badge's sheet (ACH-DETAILS), then the 收藏冊 from the wall's
/// 「我的圖鑑」 link, searched (DEX-SEARCH) down to a match and to none. Twelve demo months unlock 定期定額打卡.
final class SkinSweepUITests: XCTestCase {
    private let skins = ["blackgold", "voxel", "stitch", "sketch", "harvest"]

    func testGameScreensInEverySkin() {
        for id in skins {
            let app = launch(["--quiet-toasts", "--demo-streak", "12", "--skin", id, "--open", "achievements"])
            sweep(app, skin: id)
            app.terminate()
        }
    }

    private func sweep(_ app: XCUIApplication, skin id: String) {
        // Should the unlock moment be up (the root view shows it over whatever is open), it is captured and closed.
        let accept = app.buttons["ach-unlock-accept"]
        if accept.waitForExistence(timeout: 2) {
            sleep(1); capture(app, "achievement-unlock-\(id)")
            accept.tap()
        }

        let punch = app.descendants(matching: .any)["achievement-dcaPunchCard"]
        guard punch.waitForExistence(timeout: 10) else { return XCTFail("\(id): 定期定額打卡 is on the wall") }
        sleep(1); capture(app, "achievements-\(id)")

        // The badge's sheet: its title, how it is earned, and the day it was reached.
        punch.tap()
        let close = app.buttons["ach-detail-close"]
        guard close.waitForExistence(timeout: 5) else { return XCTFail("\(id): the badge opens its sheet") }
        XCTAssertEqual(app.staticTexts["ach-detail-title"].label, "定期定額打卡", id)
        XCTAssertTrue(app.descendants(matching: .any)["ach-detail-date"].exists, "\(id): an unlocked badge shows its date")
        sleep(1); capture(app, "achievement-detail-\(id)")
        close.tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: close)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 5), .completed, "\(id): × closes the sheet")

        // The 收藏冊 from the wall's link.
        let link = app.buttons["dex-book-link"]
        guard link.waitForExistence(timeout: 5) else { return XCTFail("\(id): the wall links to the 收藏冊") }
        link.tap()
        let count = app.staticTexts["dex-book-count"]
        guard count.waitForExistence(timeout: 5) else { return XCTFail("\(id): the 收藏冊 opens") }
        XCTAssertTrue(count.label.hasPrefix("已收集 "), count.label)
        sleep(1); capture(app, "dex-book-\(id)")

        // A search by code keeps that card and drops the others; one more letter matches nothing.
        let search = app.textFields["dex-book-search"]
        guard search.waitForExistence(timeout: 5) else { return XCTFail("\(id): the 收藏冊 has a search box") }
        search.tap()
        search.typeText("0050")
        XCTAssertTrue(app.buttons["dex-slot-0050"].waitForExistence(timeout: 5), "\(id): 0050 answers its code")
        XCTAssertFalse(app.buttons["dex-slot-0056"].exists, "\(id): 0056 is not a match")
        capture(app, "dex-book-search-\(id)")
        search.typeText("zz")
        XCTAssertTrue(app.descendants(matching: .any)["dex-book-no-match"].waitForExistence(timeout: 5), "\(id): no match says so")
    }

    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding"] + arguments
        app.launch()
        return app
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
