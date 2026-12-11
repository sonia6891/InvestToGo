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
        tap(app, "lobby-battle")
        tap(app, "battle-issue")
        let field = reveal(app, "nickname-field")
        field.tap()
        field.typeText("Tester")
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
        tap(app, "lobby-battle")
        let field = reveal(app, "battle-code-field")
        field.tap()
        field.typeText("123456")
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

    /// 訓練: one level for 5 points, its stat point on 攻 (10 → 12).
    func testTrainACard() {
        let app = launch(["--demo-cards", "--demo-training", "20", "--open", "training", "--symbol", "0050"])
        tap(app, "training-levelup", timeout: 20)
        tap(app, "training-stat-atk")
        let attack = reveal(app, "training-value-atk")
        XCTAssertTrue(attack.label.contains("攻 12"), attack.label)
    }

    /// 每日一題 from the lobby's 每日 card.
    func testDailyQuiz() {
        let app = launch([])
        tap(app, "daily-quiz-open", timeout: 20)
        tap(app, "quiz-choice-0")
        XCTAssertTrue(element(app, "quiz-result").waitForExistence(timeout: 10), "Right or wrong, the answer is explained")
        tap(app, "quiz-close")
        XCTAssertTrue(element(app, "daily-quiz-done").waitForExistence(timeout: 10), "The card says today's question is done")
    }

    /// A challenge link opens the challenge.
    func testChallengeLinkOpensTheChallenge() {
        let app = launch(["--demo-cards", "--demo-nickname"])
        XCTAssertTrue(element(app, "lobby-battle").waitForExistence(timeout: 20), "The lobby is up")
        app.open(URL(string: "etftogo://battle?code=123456")!)
        XCTAssertTrue(element(app, "challenge-pick").waitForExistence(timeout: 20), "The challenge opens from its link")
    }

    /// Every battle screen in every skin: the lobby's 每日 card, 對戰首頁, 挑牌組, the replay's result and 訓練.
    func testBattleScreensInEverySkin() {
        continueAfterFailure = true
        let demo = ["--demo-cards", "--demo-battle", "--demo-training", "20", "--demo-nickname"]
        for id in skins {
            var app = launch(demo + ["--skin", id])
            if element(app, "daily-card").waitForExistence(timeout: 20) {
                sleep(1)
                capture(app, "daily-\(id)")
            }
            tap(app, "lobby-battle")
            if element(app, "battle-training").waitForExistence(timeout: 10) {
                sleep(1)
                capture(app, "battle-home-\(id)")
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

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
