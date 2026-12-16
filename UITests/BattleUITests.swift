import XCTest

/// 對戰、訓練、每日 (contract 2026-12-06 §D.15), against the in-memory battle server a `--ui-testing` launch uses
/// (`MemoryBattleBackend`): 123456 is 「小存」's challenge, and a challenge this phone issues gets 654321. Nothing here
/// reaches Supabase. The last test takes each battle screen in every skin for the CI screenshots.
final class BattleUITests: XCTestCase {
    private let skins = ["blackgold", "voxel", "stitch", "sketch", "harvest"]
    /// The cards `--demo-cards` collects that make reference battle 1's deck a.
    private let deck = ["0050", "00878", "006208", "00679B", "00713"]

    override func setUp() {
        continueAfterFailure = false
    }

    /// 發出挑戰: no nickname yet, so the nickname sheet comes first; then five cards and the code to send.
    func testIssueAChallenge() {
        let app = launch(["--demo-cards", "--demo-training", "50"])
        openBattle(app)
        tap(app, "battle-issue")
        enter(app, "Tester", into: "nickname-field")
        tap(app, "nickname-save")
        for code in deck { tap(app, "deck-card-\(code)") }
        tap(app, "deck-submit")
        let label = element(app, "battle-code-label")
        XCTAssertTrue(label.waitForExistence(timeout: 15), "The challenge code shows")
        XCTAssertEqual(label.label, "654321")
        XCTAssertTrue(element(app, "battle-share").exists, "The code can be sent to a friend")
        capture(app, "battle-issued")
    }

    /// 應戰: the demo challenge's code, its five cards, a deck, then the replay to its end.
    func testAcceptTheDemoChallenge() {
        let app = launch(["--demo-cards", "--demo-nickname"])
        openBattle(app)
        enter(app, "123456", into: "battle-code-field")
        // 應戰 turns on only once six digits are in (a disabled button still counts as hittable, and a tap on it is lost).
        let go = element(app, "battle-code-go")
        let enabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isEnabled == true"), object: go)
        XCTAssertEqual(XCTWaiter().wait(for: [enabled], timeout: 10), .completed, "應戰 takes the six-digit code")
        tap(app, "battle-code-go")
        tap(app, "challenge-pick", timeout: 20)
        for code in deck { tap(app, "deck-card-\(code)") }
        tap(app, "deck-submit")
        tap(app, "replay-skip", timeout: 20)
        XCTAssertTrue(element(app, "replay-result").waitForExistence(timeout: 10), "The result shows after 略過")
    }

    /// 回放示範: the demo battle (reference battle 1) is a win.
    func testDemoReplayIsAWin() {
        let app = launch(["--demo-battle", "--open", "battleReplay"])
        tap(app, "replay-skip", timeout: 20)
        let result = element(app, "replay-result")
        XCTAssertTrue(result.waitForExistence(timeout: 10))
        XCTAssertTrue(result.label.contains("你贏了！"), result.label)
    }

    /// 訓練 from 對戰's page (使用者 2026-12-13): 「訓練卡片」, a collected card, then the same 訓練 its 圖鑑卡 opens.
    func testTrainingFromTheBattlePage() {
        let app = launch(["--demo-cards", "--demo-training", "20"])
        openBattle(app)
        tap(app, "battle-train")
        XCTAssertTrue(element(app, "train-pick-balance").waitForExistence(timeout: 10), "The cards to train come up")
        tap(app, "train-pick-0050")
        XCTAssertTrue(element(app, "training-levelup").waitForExistence(timeout: 10), "0050's 訓練 opens")
    }

    /// 訓練: one level for 5 points, its stat point on 攻 (10 → 12).
    func testTrainACard() {
        let app = launch(["--demo-cards", "--demo-training", "20", "--open", "training", "--symbol", "0050"])
        tap(app, "training-levelup", timeout: 20)
        tap(app, "training-stat-atk")
        let attack = reveal(app, "training-value-atk")
        XCTAssertTrue(attack.label.contains("攻 12"), attack.label)
    }

    /// 每日一題 from the 每日 card at the top of 對戰's page (使用者 2026-12-13: it moved there from the lobby).
    func testDailyQuiz() {
        let app = launch([])
        openBattle(app)
        XCTAssertTrue(element(app, "daily-card").waitForExistence(timeout: 10), "The 每日 card is on 對戰's page")
        XCTAssertTrue(element(app, "daily-checkin").exists, "Today's check-in shows there")
        tap(app, "daily-quiz-open", timeout: 20)
        tap(app, "quiz-choice-0")
        XCTAssertTrue(element(app, "quiz-result").waitForExistence(timeout: 10), "Right or wrong, the answer is explained")
        tap(app, "quiz-close")
        XCTAssertTrue(element(app, "daily-quiz-done").waitForExistence(timeout: 10), "The card says today's question is done")
    }

    /// A challenge link opens the challenge.
    func testChallengeLinkOpensTheChallenge() {
        let app = launch(["--demo-cards", "--demo-nickname"])
        // Not dock-battle: the bottom bar is a lazy row and 對戰 is on its fourth page, so it does not exist until the
        // bar is paged to it (runs 49102107733 and 49107553156 waited 20 s for it and failed). › is always on screen.
        XCTAssertTrue(app.buttons["dock-next"].waitForExistence(timeout: 20), "The lobby is up")
        app.open(URL(string: "etftogo://battle?code=123456")!)
        XCTAssertTrue(element(app, "challenge-pick").waitForExistence(timeout: 20), "The challenge opens from its link")
    }

    /// Every battle screen in every skin: 對戰首頁 with the 每日 card on top, 訓練's cards to pick, 挑牌組, the replay's
    /// result and 訓練.
    func testBattleScreensInEverySkin() {
        continueAfterFailure = true
        let demo = ["--demo-cards", "--demo-battle", "--demo-training", "20", "--demo-nickname"]
        for id in skins {
            var app = launch(demo + ["--skin", id])
            openBattle(app)
            if element(app, "daily-card").waitForExistence(timeout: 10) {
                sleep(1)
                capture(app, "battle-home-\(id)")
            }
            app.terminate()

            app = launch(demo + ["--skin", id, "--open", "trainingPicker"])
            if element(app, "train-pick-0050").waitForExistence(timeout: 20) {
                sleep(1)
                capture(app, "training-picker-\(id)")
            }
            app.terminate()

            app = launch(demo + ["--skin", id, "--open", "deckBuilder", "--symbol", "0050"])
            if element(app, "deck-submit").waitForExistence(timeout: 20) { capture(app, "deck-builder-\(id)") }
            app.terminate()

            app = launch(demo + ["--skin", id, "--open", "battleReplay"])
            tap(app, "replay-skip", timeout: 20)
            if element(app, "replay-result").waitForExistence(timeout: 10) {
                sleep(1)
                capture(app, "battle-replay-\(id)")
            }
            app.terminate()

            app = launch(demo + ["--skin", id, "--open", "training", "--symbol", "0050"])
            if element(app, "training-levelup").waitForExistence(timeout: 20) { capture(app, "training-\(id)") }
            app.terminate()
        }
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
        // as hittable while its middle is on the dock (run 48010288611 tapped 對戰 there and opened 工具).
        let dock = app.buttons["lobby-find"]
        for _ in 0..<4 where target.exists && dock.exists && dock.isHittable && target.frame.maxY > dock.frame.minY - 4 { app.swipeUp() }
        return target
    }

    /// Taps a text field until it holds the keyboard focus, then types. On CI a tap can land and still leave no field
    /// focused (run 49107553156: the tap went in, the app took 14 s to settle, and three typeText attempts found
    /// 「Neither element nor any descendant has keyboard focus」), so focus is waited for and the tap repeated.
    private func enter(_ app: XCUIApplication, _ text: String, into identifier: String,
                       file: StaticString = #filePath, line: UInt = #line) {
        let focused = NSPredicate(format: "hasKeyboardFocus == true")
        for attempt in 1...3 {
            let field = reveal(app, identifier)
            guard field.exists, field.isHittable else { break }
            field.tap()
            let focus = XCTNSPredicateExpectation(predicate: focused, object: field)
            if XCTWaiter().wait(for: [focus], timeout: 10) == .completed {
                field.typeText(text)
                return
            }
            XCTContext.runActivity(named: "\(identifier) has no keyboard focus after tap \(attempt): tap again") { _ in }
        }
        capture(app, "unfocused-\(identifier)")
        XCTFail("\(identifier) never took the keyboard focus", file: file, line: line)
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

    /// 對戰 from the lobby's bottom bar (使用者 2026-12-13, the nav redesign: the 每日 card and its 對戰 button left the
    /// lobby). The bar scrolls sideways four at a time and 對戰 is on a later page, so › until its middle is clear of
    /// the ‹ › arrows (an item at the edge can sit half under one), then a tap; once more if CI lost the first tap.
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
        let page = element(app, "battle-training")
        if !page.waitForExistence(timeout: 4), inView(app, button) {
            XCTContext.runActivity(named: "Tap 對戰 again: the first tap brought nothing") { _ in button.tap() }
        }
        XCTAssertTrue(page.waitForExistence(timeout: 10), "對戰 opens its page", file: file, line: line)
    }

    /// A bar item there and hittable, its middle (where a tap lands) clear of the ‹ › arrows over both edges (26 points
    /// wide, `LobbyDockBar.arrow`).
    private func inView(_ app: XCUIApplication, _ item: XCUIElement) -> Bool {
        guard item.exists, item.isHittable else { return false }
        let window = app.windows.firstMatch.frame
        return item.frame.midX >= window.minX + 28 && item.frame.midX <= window.maxX - 28
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
