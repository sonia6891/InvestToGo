import XCTest

/// 面對面對戰 (design 2026-12-08 §5.1, §5.9, §8): the simulator has no second phone, so `--demo-nearby` puts 「小存」
/// on the other end of an in-memory link: it joins the room this phone opens about a second later, or opens room 4821
/// when this phone looks for rooms. 跟小存練習 needs no flag. Nothing here uses Bluetooth or the network. The last test
/// takes the room, picking and practice result screens in every 外觀主題 for the CI screenshots.
final class FaceToFaceUITests: XCTestCase {
    private let skins = ["blackgold", "voxel", "stitch", "sketch", "harvest"]
    /// The cards `--demo-cards` collects that make reference battle 1's deck a (as in `BattleUITests`).
    private let deck = ["0050", "00878", "006208", "00679B", "00713"]
    private let nearby = ["--demo-cards", "--demo-nickname", "--demo-nearby"]

    override func setUp() {
        continueAfterFailure = false
    }

    /// 開房間 → 小存 joins → 開打 → five cards → 準備好了 → replay → result → 再打一場 (back to picking, the connection
    /// kept) → 離開.
    func testHostAgainstXiaoCun() {
        let app = launch(nearby)
        openFaceToFace(app)
        tap(app, "f2f-host", bringing: "f2f-room-code")
        XCTAssertEqual(element(app, "f2f-room-code").label, "4821", "A simulated launch hosts room 4821")
        tap(app, "f2f-start", bringing: "f2f-ready", timeout: 15)
        play(app)
        tap(app, "f2f-again", bringing: "f2f-ready")
        XCTAssertTrue(element(app, "f2f-status").exists, "Picking again shows the opponent's state")
        tap(app, "f2f-leave", bringing: "f2f-host")
    }

    /// 加入 → room 4821 (小存's) → 開打 → five cards → 準備好了 → replay → result.
    func testJoinXiaoCunsRoom() {
        let app = launch(nearby)
        openFaceToFace(app)
        tap(app, "f2f-join", bringing: "f2f-room-4821")
        tap(app, "f2f-room-4821", bringing: "f2f-start", timeout: 15)
        tap(app, "f2f-start", bringing: "f2f-ready")
        play(app)
    }

    /// 跟小存練習 the whole way: the result says 「練習賽不會得到獎勵」, pays nothing, and 對戰紀錄 stays without it. Recorded on
    /// CI as the practice video (native-ui.yml), so the replay plays out instead of being skipped.
    func testPracticeGivesNoReward() {
        let app = launch(["--demo-cards", "--demo-nickname"])
        openFaceToFace(app)
        sleep(1)
        tap(app, "f2f-practice", bringing: "f2f-start")
        sleep(1)
        tap(app, "f2f-start", bringing: "f2f-ready")
        for code in deck { tap(app, "deck-card-\(code)") }
        sleep(1)
        tap(app, "f2f-ready")
        let result = element(app, "replay-result")
        if !result.waitForExistence(timeout: 60) { tap(app, "replay-skip") }
        XCTAssertTrue(result.waitForExistence(timeout: 10), "The result shows")
        XCTAssertFalse(result.label.contains("金幣"), "No coins: \(result.label)")
        XCTAssertFalse(result.label.contains("訓練點"), "No training points: \(result.label)")
        let note = reveal(app, "f2f-practice-note")
        XCTAssertTrue(note.exists, "The result says practice pays nothing")
        sleep(2)
        tap(app, "f2f-leave", bringing: "f2f-practice")
        back(app, bringing: "battle-training")
        // --reset starts with no battles, so any row at all would be the practice match.
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'battle-row-'"))
        XCTAssertEqual(rows.count, 0, "A practice battle is not in 對戰紀錄")
    }

    /// A face-to-face battle is in 對戰紀錄 with the 「面對面」 tag.
    func testHistoryShowsTheFaceToFaceTag() {
        let app = launch(nearby)
        hostAndPlay(app)
        tap(app, "f2f-leave", bringing: "f2f-host")
        back(app, bringing: "battle-training")
        let tag = reveal(app, "battle-row-tag-f2f")
        XCTAssertTrue(tag.exists, "The battle just played is tagged 面對面")
    }

    /// Fewer than five cards: none of the three can be pressed, and the page says why (審查重點 5).
    func testNeedsFiveCards() {
        let app = launch(["--demo-nickname"])
        openFaceToFace(app)
        let host = element(app, "f2f-host")
        XCTAssertTrue(host.waitForExistence(timeout: 10))
        XCTAssertFalse(host.isEnabled, "開房間 waits for five cards")
        XCTAssertFalse(element(app, "f2f-join").isEnabled, "加入 waits for five cards")
        XCTAssertFalse(element(app, "f2f-practice").isEnabled, "跟小存練習 waits for five cards")
        XCTAssertTrue(element(app, "f2f-collect").exists, "The page says how many cards are missing")
    }

    /// Signed out (先不登入) and with no nickname: 開房間 asks for one, kept on this phone, then the room opens.
    func testLocalNicknameWithoutSignIn() {
        let app = launch(["--signed-out", "--allow-skip-sign-in", "--demo-cards", "--demo-nearby"])
        // As AccountFlowUITests.testSkippingSignInWhenAllowed: past the sign-in screen with 先不登入.
        let later = app.buttons["login-later"]
        XCTAssertTrue(later.waitForExistence(timeout: 10), "The sign-in screen offers 先不登入")
        later.tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "先不登入 opens the lobby")
        openFaceToFace(app)
        tap(app, "f2f-host", bringing: "nickname-field")
        let field = reveal(app, "nickname-field")
        field.tap()
        field.typeText("Amin")
        XCTAssertEqual(field.value as? String, "Amin", "The nickname was typed")
        tap(app, "nickname-save")
        XCTAssertTrue(element(app, "f2f-room-code").waitForExistence(timeout: 15), "The room opens once the nickname is saved")
    }

    /// Every 外觀主題: 面對面對戰's first page, the room list, picking while 小存 picks, the host's room with 小存 in,
    /// and the practice result.
    func testFaceToFaceScreensInEverySkin() {
        continueAfterFailure = true
        for id in skins {
            var app = launch(nearby + ["--skin", id, "--open", "faceToFace"])
            if element(app, "f2f-host").waitForExistence(timeout: 20) {
                sleep(1)
                capture(app, "f2f-home-\(id)")
            }
            tap(app, "f2f-join", bringing: "f2f-room-4821")
            if element(app, "f2f-room-4821").exists {
                sleep(1)
                capture(app, "f2f-rooms-\(id)")
            }
            tap(app, "f2f-room-4821", bringing: "f2f-start")
            tap(app, "f2f-start", bringing: "f2f-status", timeout: 15)
            if element(app, "f2f-status").exists {
                sleep(1)
                capture(app, "f2f-picking-\(id)")
            }
            app.terminate()

            // The host's room once 小存 is in: room 4821 (fixed in a simulated launch), 『小存』加入了 and 開打. The
            // room's 「等朋友加入…」 lasts only the second before 小存 joins, so it is not the picture.
            app = launch(nearby + ["--skin", id, "--open", "faceToFace"])
            tap(app, "f2f-host", bringing: "f2f-room-code", timeout: 20)
            if element(app, "f2f-start").waitForExistence(timeout: 15) {
                sleep(1)
                capture(app, "f2f-room-\(id)")
            }
            app.terminate()

            app = launch(["--demo-cards", "--demo-nickname", "--skin", id, "--open", "faceToFace"])
            tap(app, "f2f-practice", bringing: "f2f-start", timeout: 20)
            tap(app, "f2f-start", bringing: "f2f-ready", timeout: 15)
            for code in deck { tap(app, "deck-card-\(code)") }
            tap(app, "f2f-ready")
            tap(app, "replay-skip", timeout: 20)
            if element(app, "f2f-practice-note").waitForExistence(timeout: 10) {
                sleep(1)
                capture(app, "f2f-practice-\(id)")
            }
            app.terminate()
        }
    }

    // MARK: Flows

    private func openFaceToFace(_ app: XCUIApplication) {
        openBattle(app)
        tap(app, "battle-f2f", bringing: "f2f-host")
    }

    /// 對戰 from the lobby's bottom bar (使用者 2026-12-13, the nav redesign: the 每日 card and its 對戰 button left the
    /// lobby), as `BattleUITests.openBattle` does: › until 對戰's middle is clear of the ‹ › arrows, then a tap.
    private func openBattle(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.buttons["dock-battle"], next = app.buttons["dock-next"]
        XCTAssertTrue(next.waitForExistence(timeout: 20), "The lobby's bottom bar is up", file: file, line: line)
        for _ in 0..<6 where !inView(app, button) {
            next.tap(); sleep(1)
        }
        guard inView(app, button) else {
            capture(app, "missing-dock-battle")
            XCTFail("對戰 never came into view in the bottom bar", file: file, line: line)
            return
        }
        button.tap()
        let page = element(app, "battle-f2f")
        if !page.waitForExistence(timeout: 4), inView(app, button) {
            XCTContext.runActivity(named: "Tap 對戰 again: the first tap brought nothing") { _ in button.tap() }
        }
        XCTAssertTrue(page.waitForExistence(timeout: 10), "對戰 opens its page", file: file, line: line)
    }

    /// A bar item there and hittable, its middle clear of the ‹ › arrows over both edges (`LobbyDockBar.arrow`).
    private func inView(_ app: XCUIApplication, _ item: XCUIElement) -> Bool {
        guard item.exists, item.isHittable else { return false }
        let window = app.windows.firstMatch.frame
        return item.frame.midX >= window.minX + 28 && item.frame.midX <= window.maxX - 28
    }

    /// From the lobby to a finished battle in a room this phone opened, 小存 joining.
    private func hostAndPlay(_ app: XCUIApplication) {
        openFaceToFace(app)
        tap(app, "f2f-host", bringing: "f2f-room-code")
        tap(app, "f2f-start", bringing: "f2f-ready", timeout: 15)
        play(app)
    }

    /// Five cards, 準備好了, then the replay skipped to its result.
    private func play(_ app: XCUIApplication) {
        for code in deck { tap(app, "deck-card-\(code)") }
        tap(app, "f2f-ready")
        tap(app, "replay-skip", timeout: 20)
        XCTAssertTrue(element(app, "replay-result").waitForExistence(timeout: 10), "The result shows after 略過")
    }

    // MARK: Helpers

    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding", "--quiet-toasts"] + arguments
        app.launch()
        return app
    }

    /// Any element with this accessibility identifier (a text, a button or a group alike).
    private func element(_ app: XCUIApplication, _ identifier: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    /// Waits for the element, then scrolls until it can be tapped (a lazy grid's card exists only once scrolled to).
    @discardableResult
    private func reveal(_ app: XCUIApplication, _ identifier: String, timeout: TimeInterval = 10) -> XCUIElement {
        let target = element(app, identifier)
        _ = target.waitForExistence(timeout: timeout)
        for _ in 0..<6 where !(target.exists && target.isHittable) { app.swipeUp() }
        for _ in 0..<8 where !(target.exists && target.isHittable) { app.swipeDown() }
        // On the lobby the dock (找 ETF … 工具) is a bottom inset the page scrolls under: a button half behind it counts
        // as hittable while its middle is on the dock (run 48010288611 tapped 對戰 there and opened 工具). The same
        // clearance as `BattleUITests.reveal`.
        let dock = app.buttons["lobby-find"]
        for _ in 0..<4 where target.exists && dock.exists && dock.isHittable && target.frame.maxY > dock.frame.minY - 4 { app.swipeUp() }
        return target
    }

    private func tap(_ app: XCUIApplication, _ identifier: String, timeout: TimeInterval = 10,
                     file: StaticString = #filePath, line: UInt = #line) {
        let target = reveal(app, identifier, timeout: timeout)
        guard target.exists, target.isHittable else {
            capture(app, "missing-\(identifier)")
            XCTFail("\(identifier) could not be tapped", file: file, line: line)
            return
        }
        target.tap()
    }

    /// Taps and asserts that `next` comes. On CI a synthesized tap is now and then lost (run 47908872164, see
    /// `ETFToGoUITests.tap(_:bringing:_:)`): only when nothing came and the button is still there, hittable and
    /// unchanged is it tapped once more, and that is logged, so a button that never works still fails.
    private func tap(_ app: XCUIApplication, _ identifier: String, bringing next: String, timeout: TimeInterval = 10,
                     file: StaticString = #filePath, line: UInt = #line) {
        let target = reveal(app, identifier, timeout: timeout)
        guard target.exists, target.isHittable else {
            capture(app, "missing-\(identifier)")
            XCTFail("\(identifier) could not be tapped", file: file, line: line)
            return
        }
        let label = target.label
        target.tap()
        let coming = element(app, next)
        if !coming.waitForExistence(timeout: 4), target.exists, target.isHittable, target.label == label {
            XCTContext.runActivity(named: "Tap '\(identifier)' again: the first tap brought nothing") { _ in target.tap() }
        }
        guard coming.waitForExistence(timeout: 10) else {
            capture(app, "missing-\(next)")
            XCTFail("\(identifier) did not bring \(next)", file: file, line: line)
            return
        }
    }

    /// The navigation bar's back button, once more if CI lost the first tap.
    private func back(_ app: XCUIApplication, bringing next: String, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.navigationBars.buttons.element(boundBy: 0)
        XCTAssertTrue(button.waitForExistence(timeout: 10), "A way back", file: file, line: line)
        button.tap()
        let coming = element(app, next)
        if !coming.waitForExistence(timeout: 4), button.exists, button.isHittable {
            XCTContext.runActivity(named: "Tap back again: the first tap brought nothing") { _ in button.tap() }
        }
        XCTAssertTrue(coming.waitForExistence(timeout: 10), "Back brings \(next)", file: file, line: line)
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
