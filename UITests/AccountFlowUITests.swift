import XCTest

/// LOGIN-TESTS: the account from the sign-in screen to deletion, in the simulated account and the in-memory cloud
/// (`--ui-testing` never reaches Apple, Google or Supabase). A phone with records of its own (`--demo-pocket`) signing
/// in to an account whose cloud already has a copy (`--cloud-has-data`) is asked the first-sync question.
final class AccountFlowUITests: XCTestCase {
    private static let skins = ["blackgold", "voxel", "stitch", "sketch", "harvest"]

    override func setUp() {
        continueAfterFailure = false
    }

    /// Signing in on a phone with records, merging with the cloud copy, the account page in every skin, then 刪除帳號
    /// (keeping the phone's records) back to the sign-in screen.
    func testSignInMergeAccountPageAndDelete() {
        let app = launch(["--signed-out", "--demo-pocket", "--cloud-has-data"])
        let apple = app.buttons["login-apple"]
        XCTAssertTrue(apple.waitForExistence(timeout: 10), "Signed out, the sign-in screen comes first")
        XCTAssertFalse(app.buttons["login-retry"].exists, "Nothing to retry before a sign-in has failed")
        apple.tap()
        let merge = app.buttons["first-sync-merge"]
        XCTAssertTrue(merge.waitForExistence(timeout: 10), "Both the phone and the cloud have records: the first sync asks")
        capture(app, "account-first-sync")
        merge.tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "Merged: the lobby")

        for id in Self.skins {
            let page = launch(["--skin", id, "--open", "account"])
            XCTAssertTrue(page.descendants(matching: .any)["account-card"].waitForExistence(timeout: 10), "\(id): the account page opens")
            XCTAssertTrue(page.descendants(matching: .any)["account-sync-status"].exists, "\(id): the backup status is shown")
            XCTAssertTrue(page.buttons["account-manage-subscription"].exists || reach(page, page.buttons["account-manage-subscription"]),
                          "\(id): 管理訂閱 is on the page")
            sleep(1)
            capture(page, "account-\(id)")
        }

        let page = launch(["--open", "account"])
        XCTAssertTrue(page.descendants(matching: .any)["account-card"].waitForExistence(timeout: 10))
        let delete = page.buttons["account-delete"]
        XCTAssertTrue(reach(page, delete), "刪除帳號 can be reached")
        delete.tap()
        let keep = page.buttons["刪除，但保留這支手機的資料"]
        XCTAssertTrue(keep.waitForExistence(timeout: 5), "Deleting asks what to do with this phone's records")
        keep.tap()
        XCTAssertTrue(page.buttons["login-apple"].waitForExistence(timeout: 10), "Deleted: back on the sign-in screen")
    }

    /// SIGNIN-FALLBACK, as UI tests turn it on (`--allow-skip-sign-in`): 「先不登入」 opens the lobby without an
    /// account, the account page offers to sign in, and that goes back to the sign-in screen.
    func testSkippingSignInWhenAllowed() {
        let app = launch(["--signed-out", "--allow-skip-sign-in"])
        let later = app.buttons["login-later"]
        XCTAssertTrue(later.waitForExistence(timeout: 10), "Allowed, the sign-in screen offers 先不登入")
        later.tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "先不登入 opens the lobby")

        // The choice is kept: the next launch opens without asking, and the account page offers to sign in.
        app.terminate()
        app.launchArguments = ["--ui-testing", "--skip-onboarding", "--signed-out", "--allow-skip-sign-in", "--open", "account"]
        app.launch()
        let signIn = app.buttons["account-sign-in"]
        XCTAssertTrue(signIn.waitForExistence(timeout: 10), "Without an account the page offers 登入")
        XCTAssertFalse(app.buttons["account-sign-out"].exists, "Nothing to sign out of")
        capture(app, "account-signed-out")
        signIn.tap()
        XCTAssertTrue(app.buttons["login-apple"].waitForExistence(timeout: 10), "登入 goes back to the sign-in screen")
    }

    /// Without `--allow-skip-sign-in` there is no way past the sign-in screen but signing in.
    func testNoSkippingByDefault() {
        let app = launch(["--signed-out"])
        XCTAssertTrue(app.buttons["login-apple"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["login-later"].exists, "Nothing to skip")
        XCTAssertFalse(app.buttons["login-retry"].exists, "Nothing to retry")
    }

    // MARK: Helpers

    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding"] + arguments
        app.launch()
        return app
    }

    /// Scrolls until `element` is on screen and can be tapped.
    private func reach(_ app: XCUIApplication, _ element: XCUIElement) -> Bool {
        for _ in 0..<6 where !(element.exists && element.isHittable) { app.swipeUp() }
        return element.exists && element.isHittable
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
