import XCTest
import UIKit

final class ETFToGoUITests: XCTestCase {
    func testOTCCatalogAndRestoredResearchNavigation() {
        let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding", "--open", "find"]; app.launch()
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10)); search.tap(); search.typeText("00679B\n")
        let fund = app.staticTexts["元大美債20年"]; XCTAssertTrue(fund.waitForExistence(timeout: 5)); fund.tap()
        acceptDexReveal(app)
        XCTAssertTrue(app.buttons["持股"].waitForExistence(timeout: 5))
        app.buttons["持股"].tap()
        XCTAssertTrue(app.buttons["更新成分股"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["尚無成分資料"].exists)
        let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = "restored-components"; attachment.lifetime = .keepAlways; add(attachment)
        quickPick(app, "tools")
        XCTAssertTrue(app.buttons["tool-broker"].waitForExistence(timeout: 5))
        app.buttons["tool-broker"].tap()
        XCTAssertTrue(app.textFields["broker-import-name"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["選擇庫存 CSV"].exists)
    }
    /// A fund's first 詳情 plays the card reveal over the page; 「收下」 returns to the 詳情.
    private func acceptDexReveal(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let accept = app.buttons["dex-reveal-accept"]
        XCTAssertTrue(accept.waitForExistence(timeout: 5), "The first visit plays the card reveal", file: file, line: line)
        accept.tap()
    }
    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = name; attachment.lifetime = .keepAlways; add(attachment)
    }
    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding"] + arguments; app.launch(); return app
    }
    /// Switches feature with the bottom bar's quick pick (the page name on the right).
    private func quickPick(_ app: XCUIApplication, _ feature: String, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.buttons["bar-title"]
        XCTAssertTrue(button.waitForExistence(timeout: 5), "The bottom bar has the page name that opens the quick pick", file: file, line: line)
        button.tap()
        let disc = app.buttons["quick-\(feature)"]
        XCTAssertTrue(disc.waitForExistence(timeout: 5), "quick-\(feature) pops out", file: file, line: line)
        disc.tap()
    }
    /// Scrolls until a control further down a page is clear of the bottom bar, then taps it.
    private func reveal(_ app: XCUIApplication, _ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        for _ in 0..<6 where !(element.exists && element.isHittable) { app.swipeUp() }
        XCTAssertTrue(element.exists && element.isHittable, "\(element) can be reached", file: file, line: line)
        element.tap()
    }
    /// A lobby bottom-bar item there and hittable, its middle (where a tap lands) clear of the ‹ › arrows over the bar's
    /// edges (26 points wide, `LobbyDockBar.arrow`): an item at the edge can sit half under one.
    private func barItemInView(_ app: XCUIApplication, _ item: XCUIElement) -> Bool {
        guard item.exists, item.isHittable else { return false }
        let window = app.windows.firstMatch.frame
        return item.frame.midX >= window.minX + 28 && item.frame.midX <= window.maxX - 28
    }
    private func waitForLabel(_ element: XCUIElement, _ label: String, file: StaticString = #filePath, line: UInt = #line) {
        let found = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", label), object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [found], timeout: 5), .completed, "Expected \(label), got \(element.exists ? element.label : "nothing")", file: file, line: line)
    }
    func testAnnualFeesAndHistoryNavigation() {
        let app=XCUIApplication(); app.launchArguments=["--ui-testing","--reset","--skip-onboarding","--open","find"]; app.launch()
        let search=app.textFields["fund-search"]; XCTAssertTrue(search.waitForExistence(timeout:10))
        search.tap(); search.typeText("0050\n"); app.staticTexts["元大台灣50"].tap()
        acceptDexReveal(app)
        XCTAssertTrue(app.buttons["資訊"].waitForExistence(timeout:5))
        app.buttons["資訊"].tap()
        XCTAssertTrue(app.staticTexts["annual-fee-heading"].waitForExistence(timeout:5))
        let totalFee = app.descendants(matching: .any).matching(identifier: "annual-fee-total").firstMatch
        XCTAssertTrue(totalFee.waitForExistence(timeout: 5))
        XCTAssertEqual(totalFee.label, "2025 年總費用率")
        XCTAssertEqual(totalFee.value as? String, "0.22%")
        capture(app,"annual-fees-0050")
        app.buttons["走勢"].tap()
        XCTAssertTrue(app.buttons["更新歷史績效"].waitForExistence(timeout:5))
        XCTAssertTrue(app.staticTexts["尚無歷史資料"].exists); capture(app,"history-empty-state")
    }
    func testAllFeaturesAndSearch() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]
        // The screen fades in after launch: wait until it is fully there, or the picture comes out black.
        XCTAssertTrue(search.waitForExistence(timeout: 10)); Thread.sleep(forTimeInterval: 1); capture(app,"screen-find")
        search.tap(); search.typeText("0050\n")
        XCTAssertTrue(app.staticTexts["元大台灣50"].exists)
        XCTAssertFalse(app.staticTexts["國泰永續高股息"].exists)
        quickPick(app, "pocket")
        XCTAssertTrue(app.buttons["pocket-add"].waitForExistence(timeout: 5)); capture(app,"screen-pocket")
        quickPick(app, "dividends")
        XCTAssertTrue(app.buttons["dividends-log"].waitForExistence(timeout: 5)); capture(app,"screen-dividends")
        quickPick(app, "tools")
        XCTAssertTrue(app.buttons["tool-backup"].waitForExistence(timeout: 5)); capture(app,"screen-tools")
    }
    func testDiscoverIsETFOnlyAndComboRuns() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]; XCTAssertTrue(search.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["個股"].exists, "ETF only: no stock segment in 找 ETF")
        search.tap(); search.typeText("2317\n")
        XCTAssertFalse(app.staticTexts["鴻海"].waitForExistence(timeout: 3), "Stocks are not searchable"); capture(app, "etf-only-search")
        quickPick(app, "tools")
        XCTAssertTrue(app.buttons["tool-combo"].waitForExistence(timeout: 5)); reveal(app, app.buttons["tool-combo"])
        XCTAssertTrue(app.buttons["combo-settings"].waitForExistence(timeout: 5)); capture(app, "combo")
        reveal(app, app.buttons["combo-settings"])
        XCTAssertTrue(app.textFields["combo-monthly"].waitForExistence(timeout: 5)); capture(app, "combo-settings")
        // 開始試算 sits at the end of the page: it must scroll clear of the bottom bar and run.
        reveal(app, app.buttons["combo-run"])
        XCTAssertTrue(app.navigationBars["試算結果"].waitForExistence(timeout: 5)); capture(app, "combo-result")
    }
    /// The pocket's own search opens 找 ETF with the field focused, the watchlist is a tap away, and once there is a
    /// holding the combined simulation opens from the pocket.
    func testPocketSearchWatchlistAndCombo() {
        let app = launch(["--open", "pocket"])
        XCTAssertTrue(app.buttons["home-search"].waitForExistence(timeout: 10)); capture(app, "home-empty")
        app.buttons["home-search"].tap()
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 5), "The pocket's search opens 找 ETF")
        waitForLabel(app.buttons["bar-title"], "找 ETF")
        let done = app.buttons["完成搜尋"]
        XCTAssertTrue(done.waitForExistence(timeout: 5), "The search focuses the field")
        done.tap()
        quickPick(app, "pocket")
        XCTAssertTrue(app.buttons["home-watchlist"].waitForExistence(timeout: 5))
        app.buttons["home-watchlist"].tap()
        XCTAssertTrue(app.navigationBars["我的自選"].waitForExistence(timeout: 5), "The watchlist opens from the pocket")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        addHolding(app)
        reveal(app, app.buttons["home-combo"])
        XCTAssertTrue(app.buttons["combo-settings"].waitForExistence(timeout: 5), "The combined simulation opens from the pocket")
    }
    /// 「＋ 加一檔」 on the pocket page, filled in and saved; back on the pocket page afterwards.
    private func addHolding(_ app: XCUIApplication, broker: String? = nil, file: StaticString = #filePath, line: UInt = #line) {
        let add = app.buttons["pocket-add"]
        XCTAssertTrue(add.waitForExistence(timeout: 10), "The pocket has 「＋ 加一檔」", file: file, line: line)
        reveal(app, add, file: file, line: line)
        let symbol = app.textFields["holding-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5), "「＋ 加一檔」 opens the holding form", file: file, line: line)
        symbol.tap(); symbol.typeText("0050")
        let name = app.textFields["holding-name"]
        if (name.value as? String) == "名稱（清單沒有時填寫）" { name.tap(); name.typeText("Test ETF") }
        app.textFields["holding-shares"].tap(); app.textFields["holding-shares"].typeText("1000")
        app.textFields["holding-cost"].tap(); app.textFields["holding-cost"].typeText("50")
        if let broker {
            // The skin field's 「完成」 bar over the number pad lies across 券商 (y 518 against the field's 510–532):
            // a tap there lands on the bar, so close the keyboard first, then reach the field.
            closeKeyboard(app)
            let field = app.textFields["holding-broker"]
            reveal(app, field, file: file, line: line)
            field.typeText(broker)
            closeKeyboard(app)
        }
        app.buttons["save-holding"].tap()
        XCTAssertTrue(app.buttons["save-holding"].waitForNonExistence(timeout: 5), "The form closes after saving", file: file, line: line)
    }
    /// Ends editing with the skin's keyboard 「完成」 (`keyboard-done`) when it is up, and waits for the keyboard to go.
    private func closeKeyboard(_ app: XCUIApplication) {
        let done = app.buttons["keyboard-done"].firstMatch
        guard done.exists else { return }
        done.tap()
        _ = app.keyboards.firstMatch.waitForNonExistence(timeout: 3)
    }
    func testHoldingSurvivesRelaunch() {
        let app = launch(["--open", "pocket"])
        addHolding(app, broker: "Test Broker")
        let total = app.staticTexts["portfolio-value"]
        XCTAssertTrue(total.waitForExistence(timeout: 5), "The pocket shows its total once it holds an ETF")
        XCTAssertTrue(total.label.hasPrefix("NT$ "), "The total is the saved holding's value: \(total.label)")
        XCTAssertNotEqual(total.label, "NT$ —", "The holding is priced")
        app.terminate(); app.launchArguments = ["--ui-testing", "--skip-onboarding", "--open", "pocket"]; app.launch()
        XCTAssertTrue(app.staticTexts["portfolio-value"].waitForExistence(timeout: 10), "The holding is still in the pocket after a relaunch")
        XCTAssertTrue(app.staticTexts["0050"].exists, "The pocket lists the holding")
        reveal(app, app.buttons["holdings-trades"])
        XCTAssertTrue(app.staticTexts["買進"].waitForExistence(timeout: 5), "Saving a new holding is recorded in the trade log")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        reveal(app, app.buttons["holdings-allocation"])
        XCTAssertTrue(app.staticTexts["券商帳戶"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Test Broker"].exists)
    }
    /// The skin kit's component sheet in each skin, to compare with the five-skin canvas.
    func testSkinKitSheet() {
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding", "--skin", id, "--open", "skinKit"]; app.launch()
            XCTAssertTrue(app.descendants(matching: .any)["skinkit-root"].waitForExistence(timeout: 10), "\(id): the skin kit sheet opens")
            sleep(1)
            capture(app, "skinkit-\(id)")
            app.terminate()
        }
    }

    /// The skin kit's form controls (toggles, fields, date rows, segments) in each skin, for the CI screenshots.
    func testSkinControlsSheet() {
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding", "--skin", id, "--open", "skinControls"]; app.launch()
            let page = app.descendants(matching: .any)["skincontrols-root"]
            XCTAssertTrue(page.waitForExistence(timeout: 10) || app.descendants(matching: .any)["skinkit-root"].waitForExistence(timeout: 2),
                          "\(id): the form controls page opens")
            sleep(1)
            capture(app, "skincontrols-\(id)")
            app.terminate()
        }
    }

    /// LOBBY-BAR-TITLE in every skin: 通知 and 設定 in the top bar's corner, 圖鑑 in 「我的常用」, 會員 and 對戰 further
    /// along the bottom bar (使用者 2026-12-13 nav redesign; the 每日 card and its 對戰 button left the lobby) open their
    /// own screen on their own; the bar names that screen (never 「找 ETF」 or 「工具」), and 大廳 comes straight back.
    /// Top to bottom, so the page only ever scrolls further down; the bottom bar is paged with its › arrow.
    func testLobbyObjectsNameTheirScreensInEverySkin() {
        let objects: [(String, String)] = [("lobby-notices", "通知中心"), ("lobby-settings", "設定"), ("favorite-dex", "圖鑑"),
                       ("lobby-member", "會員"), ("dock-battle", "對戰")]
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = launch(["--demo-streak", "3", "--quiet-toasts", "--skin", id])
            XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "\(id): the lobby is up")
            for (entry, title) in objects {
                let button = app.buttons[entry]
                // A button further down the page: the dock (找 ETF … 工具) is a bottom inset the page scrolls under, so a
                // button half behind it still counts as hittable while its middle is on the dock (run 48010288611
                // tapped the old 對戰 button there and opened 工具). Scrolled until it clears the dock.
                // 會員 and 對戰 are on a later page of the bottom bar: › until the item's middle is clear of the ‹ ›
                // arrows over the bar's edges (the page itself does not scroll for them).
                let inBar = entry == "lobby-member" || entry == "dock-battle"
                for _ in 0..<5 where inBar && !barItemInView(app, button) {
                    app.buttons["dock-next"].tap(); sleep(1)
                }
                _ = button.waitForExistence(timeout: 10)
                let dock = app.buttons["lobby-find"]
                for _ in 0..<4 where !inBar && (!(button.exists && button.isHittable)
                    || (dock.exists && dock.isHittable && button.frame.maxY > dock.frame.minY - 4)) { app.swipeUp() }
                let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: button)
                XCTAssertEqual(XCTWaiter().wait(for: [ready], timeout: 10), .completed, "\(id): \(entry) can be tapped")
                button.tap()
                waitForLabel(app.buttons["bar-title"], title)
                if entry == "favorite-dex" { capture(app, "lobby-dex-\(id)") }
                app.buttons["bar-lobby"].tap()
                XCTAssertTrue(app.buttons["bar-lobby"].waitForNonExistence(timeout: 5), "\(id) \(entry): 大廳 returns to the lobby")
            }
            sleep(1); capture(app, "lobby-objects-\(id)")
            app.terminate()
        }
    }

    /// LOBBY-PLATES: the level medal and the coins explain themselves in a sheet, and 完成 closes it.
    func testLobbyPlatesExplainThemselves() {
        let app = launch(["--demo-streak", "3", "--demo-xp", "160", "--quiet-toasts"])
        for (plate, sheet) in [("lobby-level", "lobby-level-sheet"), ("lobby-coins", "lobby-coins-sheet")] {
            let button = app.buttons[plate]
            let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: button)
            XCTAssertEqual(XCTWaiter().wait(for: [ready], timeout: 10), .completed, "\(plate) can be tapped")
            button.tap()
            let done = app.buttons["lobby-info-done"]
            XCTAssertTrue(done.waitForExistence(timeout: 5), "\(plate) opens its explanation")
            XCTAssertTrue(app.descendants(matching: .any)[sheet].exists || app.staticTexts[plate == "lobby-level" ? "怎麼得到經驗" : "怎麼得到金幣"].exists)
            capture(app, sheet)
            done.tap()
            XCTAssertTrue(done.waitForNonExistence(timeout: 5), "完成 closes it")
        }
    }

    /// 「打開我的券商」 (使用者 2026-12-07): with no broker remembered it asks 「你用哪一家券商？」 first; 「其他（不記住）」 only
    /// closes, so the next tap asks again. Picking a broker would leave the app for the App Store, so no test taps one.
    func testOpenBrokerAsksWhichBrokerFirst() {
        let app = launch(["--demo-streak", "3", "--quiet-toasts"])
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "The lobby is up")
        let open = app.buttons["lobby-open-broker"]
        for _ in 0..<2 {
            _ = open.waitForExistence(timeout: 5)
            for _ in 0..<4 where !(open.exists && open.isHittable) { app.swipeUp() }
            let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: open)
            XCTAssertEqual(XCTWaiter().wait(for: [ready], timeout: 10), .completed, "打開我的券商 can be tapped")
            open.tap()
            let other = app.buttons["broker-pick-other"]
            XCTAssertTrue(app.buttons["broker-pick-pocket"].waitForExistence(timeout: 5), "The picker lists the brokers")
            XCTAssertTrue(app.buttons["broker-pick-cathay"].exists)
            capture(app, "broker-picker")
            for _ in 0..<6 where !(other.exists && other.isHittable) { app.swipeUp() }
            other.tap()
            XCTAssertTrue(other.waitForNonExistence(timeout: 5), "其他（不記住） closes the picker")
        }
    }

    /// The 連續定投 widget's tiles in the app (the unsigned build may have no App Group container): running, broken and newbie.
    func testWidgetPreviewStates() {
        let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset", "--skip-onboarding", "--open", "widgetPreview"]; app.launch()
        XCTAssertTrue(app.descendants(matching: .any)["widget-preview-small-running"].firstMatch.waitForExistence(timeout: 5), "The running tile is drawn")
        for id in ["widget-preview-medium-running", "widget-preview-small-broken", "widget-preview-medium-broken", "widget-preview-small-newbie"] {
            XCTAssertTrue(app.descendants(matching: .any)[id].firstMatch.exists, "\(id) is drawn")
        }
        // The broken and newbie 1 has the lobby's unit under it (「第 1 個月」); the medium broken tile adds the best run.
        for text in ["連續定投", "12", "個月", "本月任務 2/3", "第 1 個月", "最長紀錄 5 個月", "今天開始"] {
            XCTAssertTrue(app.staticTexts[text].firstMatch.exists, "\(text) is on a tile")
        }
        capture(app, "widget-preview")
    }

    // MARK: Lobby and quick pick (spec 4.2, 4.3)

    func testLobbyEntriesAndBack() {
        // --demo-unlogged: the 12 months end at last month. The lobby counts this month only once a buy is on record
        // (ruling §10.4, `GameState.standingMonths`) and the demo seeds no trades, so a run that ends this month reads 11.
        let app = launch(["--demo-streak", "12", "--demo-unlogged"])
        XCTAssertTrue(app.descendants(matching: .any)["連續定投 12 個月"].waitForExistence(timeout: 10), "The hero shows the streak")
        XCTAssertEqual(app.descendants(matching: .any)["lobby-xp"].value as? String, "0 經驗")
        sleep(1); capture(app, "lobby-streak-12")
        let pages: [(String, XCUIElement, String)] = [
            ("lobby-find", app.textFields["fund-search"], "找 ETF"),
            ("lobby-dividends", app.buttons["dividends-log"], "配息"),
            ("lobby-pocket", app.buttons["pocket-add"], "怪獸"),
            ("lobby-tools", app.buttons["tool-backup"], "工具"),
            // 成就 is in 「我的常用」 from the start (and on the bottom bar's third page).
            ("favorite-achievements", app.buttons["bar-title"], "成就"),
        ]
        for (entry, marker, title) in pages {
            let button = app.buttons[entry]
            XCTAssertTrue(button.waitForExistence(timeout: 5), "\(entry) is in the lobby")
            button.tap()
            XCTAssertTrue(marker.waitForExistence(timeout: 5), "\(entry) opens its page")
            waitForLabel(app.buttons["bar-title"], title)
            app.buttons["bar-lobby"].tap()
            XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "\(entry): 大廳 returns to the lobby")
            XCTAssertTrue(app.buttons["bar-lobby"].waitForNonExistence(timeout: 5), "\(entry): the lobby has no bottom bar")
        }
        app.descendants(matching: .any)["連續定投 12 個月"].tap()
        XCTAssertTrue(app.staticTexts["最長紀錄 12 個月"].waitForExistence(timeout: 5), "The number opens the DCA history")
        capture(app, "dca-history")
    }

    func testQuickPickSwitchesEveryFeature() {
        let app = launch(["--demo-streak", "12", "--open", "find"])
        XCTAssertTrue(app.textFields["fund-search"].waitForExistence(timeout: 10))
        waitForLabel(app.buttons["bar-title"], "找 ETF")
        let titles = ["dividends": "配息", "pocket": "怪獸", "tools": "工具", "achievements": "成就", "find": "找 ETF"]
        for feature in ["dividends", "pocket", "tools", "achievements", "find"] {
            app.buttons["bar-title"].tap()
            let disc = app.buttons["quick-\(feature)"]
            XCTAssertTrue(disc.waitForExistence(timeout: 5), "quick-\(feature) pops out")
            if feature == "dividends" { sleep(1); capture(app, "quick-pick-open") }
            disc.tap()
            waitForLabel(app.buttons["bar-title"], titles[feature]!)
        }
        app.buttons["bar-title"].tap()
        for feature in titles.keys { XCTAssertTrue(app.buttons["quick-\(feature)"].waitForExistence(timeout: 5), "quick-\(feature) is shown") }
        app.buttons["bar-title"].tap()
        for feature in titles.keys { XCTAssertTrue(app.buttons["quick-\(feature)"].waitForNonExistence(timeout: 5), "quick-\(feature) folds away") }
    }

    /// The bottom bar (使用者 2026-12-07): no 「上一頁」 on a feature's first page; one level down it goes back one screen,
    /// and the middle button, with its house and 「大廳」, goes home.
    func testBottomBarBackAndHome() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["bar-back"].exists, "No 上一頁 on 找 ETF's first page")
        search.tap(); search.typeText("0050\n")
        let row = app.staticTexts["元大台灣50"]
        XCTAssertTrue(row.waitForExistence(timeout: 5), "0050 is listed"); row.tap()
        acceptDexReveal(app)
        let back = app.buttons["bar-back"]
        XCTAssertTrue(back.waitForExistence(timeout: 5), "上一頁 on the detail"); back.tap()
        XCTAssertTrue(search.waitForExistence(timeout: 5), "上一頁 returns to 找 ETF")
        waitForLabel(app.buttons["bar-title"], "找 ETF")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "大廳 goes home")
    }

    func testNewbieLobby() {
        let app = launch([])
        // The streak plate reads 「今天開始」 (使用者 2026-12-07 lobby redesign); its VoiceOver label says it in full.
        XCTAssertTrue(app.descendants(matching: .any)["第 1 個月，今天開始"].waitForExistence(timeout: 10), "A newbie starts today")
        XCTAssertTrue(app.descendants(matching: .any)["lobby-quest-firstPlanSet"].exists, "The newbie quest is listed")
        XCTAssertFalse(app.descendants(matching: .any)["連續定投 0 個月"].exists, "Never a bare 0")
        // 年底限定 (使用者 2026-12-13): never in a plain launch (no StoreKit products in the simulator, no `--demo-xmas`).
        XCTAssertFalse(app.buttons["lobby-xmas"].exists, "No 年底限定 card without an offer this person can take")
        sleep(1); capture(app, "lobby-newbie")
    }

    /// 年底限定｜新訂戶首月半價 (使用者 2026-12-13): with the store pictures' offer (`--demo-store --demo-intro
    /// --demo-xmas`) the card is in the lobby in every skin, over the quests, with the App Store's two prices in one
    /// line; it opens 會員, and its ✕ hides it.
    func testXmasIntroCardInLobby() {
        for skin in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = launch(["--quiet-toasts", "--demo-store", "--demo-intro", "--demo-xmas", "--skin", skin])
            let card = app.buttons["lobby-xmas"]
            XCTAssertTrue(card.waitForExistence(timeout: 10), "\(skin): the card is in the lobby")
            XCTAssertTrue(card.label.hasPrefix("年底限定｜新訂戶首月半價"), "\(skin): \(card.label)")
            XCTAssertTrue(card.label.contains("怪獸會員第一個月 NT$75，之後每月 NT$150"), "\(skin): \(card.label)")
            // Below the stage: scrolled until it is clear of the bottom bar, for the picture.
            let dock = app.buttons["lobby-find"]
            for _ in 0..<4 where !card.isHittable || (dock.exists && dock.isHittable && card.frame.maxY > dock.frame.minY - 4) {
                app.swipeUp()
            }
            sleep(1); capture(app, "lobby-xmas-\(skin)")
            if skin == "blackgold" {
                card.tap()
                XCTAssertTrue(app.buttons["member-buy"].waitForExistence(timeout: 5), "The card opens 會員")
                app.buttons["bar-lobby"].tap()
                let close = app.buttons["lobby-xmas-close"]
                XCTAssertTrue(close.waitForExistence(timeout: 5), "Back in the lobby, the card is still there")
                for _ in 0..<4 where !close.isHittable || (dock.exists && dock.isHittable && close.frame.maxY > dock.frame.minY - 4) {
                    app.swipeUp()
                }
                close.tap()
                XCTAssertTrue(card.waitForNonExistence(timeout: 5), "The ✕ hides the card")
            }
            app.terminate()
        }
    }

    /// The live 3D mascot (使用者 2026-12-13): --mascot-live lets it move although UI tests keep everything else still.
    /// Pictures of it facing the front, mid-action after a tap, and turned by a drag, in the black-gold skin.
    func testLiveMascotTurnsAndActs() {
        let app = launch(["--mascot-live", "--skin", "blackgold"])
        let mascot = app.descendants(matching: .any)["mascot-live"]
        XCTAssertTrue(mascot.waitForExistence(timeout: 20), "The live mascot is on the stage")
        sleep(4); capture(app, "mascot-live-front")
        mascot.tap()
        sleep(1); capture(app, "mascot-live-tapped")
        let middle = mascot.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        middle.press(forDuration: 0.05, thenDragTo: middle.withOffset(CGVector(dx: 130, dy: 0)))
        capture(app, "mascot-live-turned")
        sleep(7); capture(app, "mascot-live-back")
    }

    func testHugeStreakFits() {
        for skin in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            // --demo-unlogged: the run ends at last month, as in testLobbyEntriesAndBack (no buy on record this month).
            let app = launch(["--demo-streak", "120", "--demo-unlogged", "--skin", skin])
            let hero = app.descendants(matching: .any)["連續定投 120 個月"]
            XCTAssertTrue(hero.waitForExistence(timeout: 10), "\(skin): the hero shows 120")
            let window = app.windows.firstMatch.frame
            XCTAssertLessThanOrEqual(hero.frame.width, window.width, "\(skin): 120 fits the width")
            XCTAssertGreaterThanOrEqual(hero.frame.minX, window.minX, "\(skin): 120 starts on screen")
            XCTAssertLessThanOrEqual(hero.frame.maxX, window.maxX, "\(skin): 120 ends on screen")
            capture(app, "lobby-120-\(skin)")
            app.terminate()
        }
    }

    func testNoTabBar() {
        let lobby = launch([])
        XCTAssertTrue(lobby.buttons["lobby-find"].waitForExistence(timeout: 10))
        XCTAssertEqual(lobby.tabBars.count, 0, "No tab bar in the lobby")
        lobby.terminate()
        let app = launch(["--open", "find"])
        XCTAssertTrue(app.textFields["fund-search"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.tabBars.count, 0)
    }

    /// Ruling R21: scrolling a feature's list back up never leaves for the lobby; only a pull from the very top does.
    func testScrollUpDoesNotLeaveFeature() {
        let app = launch(["--open", "find"])
        XCTAssertTrue(app.textFields["fund-search"].waitForExistence(timeout: 10))
        for _ in 0..<4 { app.swipeUp() }
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.22))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: 220)))
        sleep(1)
        XCTAssertTrue(app.buttons["bar-lobby"].exists, "Still in 找 ETF: the bottom bar is there")
        XCTAssertFalse(app.buttons["lobby-find"].exists, "Scrolling up did not return to the lobby")
    }

    // MARK: 找 ETF, ETF detail and dex card (spec 5.4–5.6)

    func testFindDetailAndDex() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        waitForLabel(app.buttons["bar-title"], "找 ETF")

        // 高股息 leaves only high-dividend funds, and every row shows its move as an arrow plus a percentage.
        app.buttons["高股息"].tap()
        XCTAssertTrue(app.staticTexts["元大高股息"].waitForExistence(timeout: 5), "A high-dividend fund is listed")
        XCTAssertFalse(app.staticTexts["元大台灣50"].exists, "A market-cap fund is filtered out")
        let changes = app.staticTexts.matching(NSPredicate(format: "identifier BEGINSWITH 'fund-change-'")).allElementsBoundByIndex
        XCTAssertGreaterThan(changes.count, 3, "The filtered rows show their change")
        // A move is ▲ or ▼ plus its size; only an unchanged price reads "－ 0.00%" (there is no direction to show).
        let move = NSPredicate(format: "SELF MATCHES %@", "^[▲▼] [0-9]+\\.[0-9]{2}%$")
        // The shown text is the element's value; its label is the spoken 上漲 / 下跌 / 持平.
        let shown = changes.map { ($0.identifier, $0.value as? String ?? "", $0.label) }
        for (id, text, spoken) in shown {
            XCTAssertTrue(move.evaluate(with: text) || text == "－ 0.00%", "\(id) shows ▲ or ▼ and a percentage: \(text)")
            XCTAssertTrue(["上漲 ", "下跌 ", "持平 "].contains { spoken.hasPrefix($0) }, "\(id) is spoken as a direction: \(spoken)")
        }
        XCTAssertTrue(shown.contains { move.evaluate(with: $0.1) }, "At least one row moved")
        capture(app, "find-high-dividend")

        // Search 0050 and open it: the card reveal the first time, then the code and the four tabs.
        app.buttons["全部"].tap()
        search.tap(); search.typeText("0050\n")
        let row = app.staticTexts["元大台灣50"]
        XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
        XCTAssertTrue(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 5), "The first visit plays the reveal")
        XCTAssertTrue(app.descendants(matching: .any)["dex-reveal-reward"].label.contains("+30 經驗"), "The reveal names the experience")
        acceptDexReveal(app)
        XCTAssertTrue(app.staticTexts["detail-code"].exists)
        XCTAssertEqual(app.staticTexts["detail-code"].label, "0050")
        for tab in ["走勢", "持股", "配息", "資訊"] { XCTAssertTrue(app.buttons[tab].exists, "The detail has the \(tab) tab") }
        capture(app, "detail-0050")

        // The dex card: five block bars, the fee and history ones named as facts.
        app.buttons["圖鑑卡"].tap()
        for bar in ["fee", "size", "yield", "volatility", "history"] {
            XCTAssertTrue(app.descendants(matching: .any)["dex-bar-\(bar)"].waitForExistence(timeout: 5), "dex-bar-\(bar) is on the card")
        }
        XCTAssertTrue(app.descendants(matching: .any)["dex-bar-fee"].label.hasPrefix("低費用"))
        XCTAssertTrue(app.descendants(matching: .any)["dex-bar-history"].label.hasPrefix("上市時間"))
        XCTAssertTrue(app.buttons["PK 比一比"].exists)
        XCTAssertTrue(app.buttons["加入怪獸"].exists)
        // 0050's own game character tops the card.
        let character = app.descendants(matching: .any)["dex-character"]
        XCTAssertTrue(character.waitForExistence(timeout: 5), "The card shows the fund's character")
        // Nothing is held after --reset, so 0050 is still a shadow card: the outline, no name (DexCardStage.shadow).
        XCTAssertEqual(character.label, "還沒點亮的角色")
        XCTAssertEqual(app.staticTexts["dex-character-name"].label, "？？？")
        for bar in ["size", "yield", "volatility"] {
            XCTAssertNotEqual(app.descendants(matching: .any)["dex-bar-\(bar)"].value as? String, "—", "\(bar) comes from the bundled snapshot")
        }
        capture(app, "dex-0050")

        // Three tabs under the card, 特質 first, one panel at a time (使用者 2026-12-07).
        let story = app.descendants(matching: .any)["dex-story"]
        XCTAssertTrue(story.exists, "特質 is the first tab")
        app.buttons["dex-tab-skill"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["dex-skill"].waitForExistence(timeout: 5), "特技 shows the fund's skill")
        XCTAssertTrue(story.waitForNonExistence(timeout: 5), "One panel at a time")
        app.buttons["dex-tab-battle"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["dex-battle-level"].waitForExistence(timeout: 5), "對戰數值 shows the card's level")
        capture(app, "dex-0050-battle")
        app.buttons["dex-tab-story"].tap()
        XCTAssertTrue(story.waitForExistence(timeout: 5))

        // The 收藏冊 from the card: 0050 is collected and opens its card again.
        app.buttons["dex-open-book"].tap()
        let count = app.staticTexts["dex-book-count"]
        XCTAssertTrue(count.waitForExistence(timeout: 5))
        XCTAssertTrue(count.label.hasPrefix("已收集 "), count.label)
        let slot = app.buttons["dex-slot-0050"]
        XCTAssertTrue(slot.waitForExistence(timeout: 5))
        XCTAssertEqual(slot.label, "0050 元大台灣50，已收集")
        XCTAssertTrue(app.buttons["dex-slot-0051"].label.hasSuffix("尚未收集"), "Not opened yet: an outline")
        capture(app, "dex-book")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["PK 比一比"].waitForExistence(timeout: 5))

        // Back to the list and in again: already collected, so no reveal.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["圖鑑卡"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
        XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 3), "A collected card does not play the reveal again")
    }

    /// Searches a code in 找 ETF (replacing any earlier query) and opens its row.
    private func openFund(_ app: XCUIApplication, code: String, file: StaticString = #filePath, line: UInt = #line) {
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10), file: file, line: line)
        search.tap()
        if let current = search.value as? String, !current.isEmpty, current != search.placeholderValue {
            search.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: current.count))
        }
        search.typeText("\(code)\n")
        let row = app.staticTexts[code]
        XCTAssertTrue(row.waitForExistence(timeout: 5), "\(code) is listed", file: file, line: line); row.tap()
    }

    /// The reveal plays once per fund: the first 詳情 shows the card and the experience, 「收下」 returns to it.
    func testDexRevealOnFirstVisit() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10)); search.tap(); search.typeText("0050\n")
        let row = app.staticTexts["元大台灣50"]
        XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
        XCTAssertTrue(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 5), "The reveal plays")
        let reward = app.descendants(matching: .any)["dex-reveal-reward"]
        XCTAssertTrue(reward.waitForExistence(timeout: 5), "It shows the reward")
        XCTAssertTrue(reward.label.contains("+30 經驗"), "It names the experience: \(reward.label)")
        let accept = app.buttons["dex-reveal-accept"]
        XCTAssertTrue(accept.isHittable, "收下 can be tapped")
        accept.tap()
        XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["detail-code"].label, "0050")
        XCTAssertFalse(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 2), "The reveal is gone")
    }

    func testDexRevealOnlyOnFirstVisit() {
        let app = launch(["--open", "find"])
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10)); search.tap(); search.typeText("0050\n")
        let row = app.staticTexts["元大台灣50"]
        XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
        acceptDexReveal(app)
        XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
        XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 3), "A collected card does not play the reveal again")
    }

    /// One button, 收進圖鑑: the card goes into the book and the page it was opened on shows again (使用者 2026-12-09).
    func testDexRevealHasOneButton() {
        let app = launch(["--open", "detail", "--symbol", "0050"])
        let accept = app.buttons["dex-reveal-accept"]
        XCTAssertTrue(accept.waitForExistence(timeout: 5), "The reveal offers 收進圖鑑")
        XCTAssertEqual(accept.label, "收進圖鑑")
        XCTAssertFalse(app.buttons["dex-reveal-open"].exists, "看圖鑑 is gone")
        accept.tap()
        XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5), "The detail shows after the cover has gone")
        XCTAssertFalse(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 2), "The reveal has closed")
    }

    /// Past this month's three cards no experience is promised, and the reveal says so.
    func testFourthCardThisMonthSaysCollected() {
        let app = launch(["--open", "find"])
        for code in ["0050", "006208", "0056"] {
            openFund(app, code: code)
            acceptDexReveal(app)
            XCTAssertTrue(app.staticTexts["detail-code"].waitForExistence(timeout: 5))
            app.navigationBars.buttons.element(boundBy: 0).tap()
        }
        openFund(app, code: "00878")
        XCTAssertTrue(app.descendants(matching: .any)["dex-reveal"].waitForExistence(timeout: 5), "The fourth card still plays the reveal")
        let reward = app.descendants(matching: .any)["dex-reveal-reward"]
        XCTAssertTrue(reward.waitForExistence(timeout: 5), "It shows the reward line")
        XCTAssertTrue(reward.label.hasPrefix("收進圖鑑"), "It says the card is collected: \(reward.label)")
        XCTAssertFalse(reward.label.contains("經驗"), "No experience is promised: \(reward.label)")
    }

    /// 找 ETF, the detail and the dex card in each skin, to compare with the canvas.
    func testFindDetailAndDexInEverySkin() {
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = launch(["--skin", id, "--open", "find"])
            let search = app.textFields["fund-search"]
            XCTAssertTrue(search.waitForExistence(timeout: 10), "\(id): 找 ETF opens")
            sleep(1); capture(app, "find-\(id)")
            search.tap(); search.typeText("0050\n")
            let row = app.staticTexts["元大台灣50"]
            XCTAssertTrue(row.waitForExistence(timeout: 5)); row.tap()
            acceptDexReveal(app)
            XCTAssertTrue(app.buttons["圖鑑卡"].waitForExistence(timeout: 5), "\(id): the detail opens")
            sleep(3); capture(app, "detail-\(id)")
            app.buttons["圖鑑卡"].tap()
            XCTAssertTrue(app.descendants(matching: .any)["dex-bar-fee"].waitForExistence(timeout: 5), "\(id): the dex card opens")
            sleep(1); capture(app, "dex-\(id)")
            app.terminate()
        }
    }

    /// The lobby and the quick pick in each skin, to compare with the canvas.
    func testLobbyAndQuickPickInEverySkin() {
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = launch(["--demo-streak", "12", "--demo-level", "7", "--skin", id])
            XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "\(id): the lobby opens")
            sleep(2); capture(app, "lobby-\(id)")
            app.buttons["lobby-find"].tap()
            XCTAssertTrue(app.buttons["bar-title"].waitForExistence(timeout: 5)); app.buttons["bar-title"].tap()
            XCTAssertTrue(app.buttons["quick-pocket"].waitForExistence(timeout: 5)); sleep(1); capture(app, "quickpick-\(id)")
            app.terminate()
        }
    }

    // MARK: 怪獸 and 配息 (spec 5.7, 5.8)

    /// Ruling R15: a newbie's pocket and dividends show the object, one sentence and one button, never NT$ 0.
    func testNewbiePocketAndDividendsHaveNoZeroHero() {
        let zero = NSPredicate(format: "label CONTAINS 'NT$ 0'")
        let pocket = launch(["--open", "pocket"])
        XCTAssertTrue(pocket.buttons["＋ 加一檔"].waitForExistence(timeout: 10), "The empty pocket offers 「＋ 加一檔」")
        XCTAssertTrue(pocket.staticTexts["pocket-newbie"].exists, "The empty pocket explains itself in a sentence")
        XCTAssertFalse(pocket.staticTexts["portfolio-value"].exists, "No total before there is anything to add up")
        XCTAssertEqual(pocket.descendants(matching: .any).matching(zero).count, 0, "No NT$ 0 in the empty pocket")
        sleep(1); capture(pocket, "pocket-newbie")
        pocket.terminate()
        let dividends = launch(["--open", "dividends"])
        XCTAssertTrue(dividends.buttons["記一筆配息"].waitForExistence(timeout: 10), "Dividends offer 「記一筆配息」")
        XCTAssertTrue(dividends.staticTexts["dividends-newbie"].exists, "Empty dividends explain themselves in a sentence")
        XCTAssertFalse(dividends.staticTexts["dividends-total"].exists, "No total before anything was received")
        XCTAssertEqual(dividends.descendants(matching: .any).matching(zero).count, 0, "No NT$ 0 on the empty dividends page")
        sleep(1); capture(dividends, "dividends-newbie")
        // 2026-12-13 redesign: the four sections are there for a newcomer too, in this order, each with a next step.
        let ids = ["calendar", "recent", "month", "year"].map { "dividends-starter-\($0)" }
        for id in ids {
            XCTAssertTrue(dividends.staticTexts[id].exists, "Newcomer's 配息 shows \(id)")
            XCTAssertTrue(dividends.descendants(matching: .any)["\(id)-step"].exists, "\(id) offers a next step")
        }
        let sections = ids.map { dividends.staticTexts[$0] }
        XCTAssertEqual(sections.map { $0.label }, ["配息行事曆", "近期配息", "本月股息", "年度配息統計"])
        let tops = sections.map { $0.frame.minY }
        XCTAssertEqual(tops, tops.sorted(), "行事曆, 近期配息, 本月股息, 年度統計 from the top down")
        dividends.swipeUp(); sleep(1); capture(dividends, "dividends-newbie-lower")
    }

    /// Logging a dividend earns the flat 記一筆配息 experience (+20), whatever its amount, and plays the coin drop.
    func testLogDividendGivesXP() {
        // 0050 is held: only a held code's dividend pays (re-review N1).
        let app = launch(["--demo-held"])
        let xp = app.descendants(matching: .any)["lobby-xp"]
        XCTAssertTrue(xp.waitForExistence(timeout: 10))
        // A first visit settles any quest that viewing dividends finishes, so the difference below is the log alone.
        app.buttons["lobby-dividends"].tap()
        let log = app.buttons["dividends-log"]
        XCTAssertTrue(log.waitForExistence(timeout: 5))
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(xp.waitForExistence(timeout: 5))
        let before = Int((xp.value as? String ?? "").split(separator: " ").first ?? "") ?? -1
        XCTAssertGreaterThanOrEqual(before, 0, "The XP bar reads \(String(describing: xp.value))")
        app.buttons["lobby-dividends"].tap()
        XCTAssertTrue(log.waitForExistence(timeout: 5)); log.tap()
        let symbol = app.textFields["dividend-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5), "「記一筆配息」 opens the dividend form")
        symbol.tap(); symbol.typeText("0050")
        app.textFields["dividend-shares"].tap(); app.textFields["dividend-shares"].typeText("1000")
        app.textFields["dividend-per-share"].tap(); app.textFields["dividend-per-share"].typeText("1")
        capture(app, "dividend-form")
        app.buttons["save-dividend"].tap()
        // The toast stays a few seconds; look for it first, then check the form is gone.
        let toast = app.staticTexts["dividend-xp-toast"]
        XCTAssertTrue(toast.waitForExistence(timeout: 5), "Back on 配息, the reward is shown")
        XCTAssertFalse(app.buttons["save-dividend"].exists, "The form closes after saving")
        XCTAssertEqual(toast.label, "記一筆配息 +20 經驗")
        capture(app, "dividend-logged")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(xp.waitForExistence(timeout: 5))
        let after = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", "\(before + 20) 經驗"), object: xp)
        XCTAssertEqual(XCTWaiter().wait(for: [after], timeout: 5), .completed, "XP went from \(before) to \(String(describing: xp.value))")
    }

    /// 記一筆 on the lobby: the sheet comes prefilled, a double tap on 「記好了」 logs the month once, the streak grows and
    /// the button goes; the entry is one buy more in the trade log.
    func testQuickDCAFromLobby() {
        let app = launch(["--demo-streak", "3", "--demo-unlogged", "--demo-held", "-onboarding.monthly", "5000"])
        XCTAssertTrue(app.descendants(matching: .any)["連續定投 3 個月"].waitForExistence(timeout: 10), "This month is still to log")
        let open = app.buttons["lobby-quick-dca"]
        XCTAssertTrue(open.waitForExistence(timeout: 5), "The DCA quest offers 記一筆")
        open.tap()
        let symbol = app.textFields["quick-dca-symbol"], amount = app.textFields["quick-dca-amount"], shares = app.textFields["quick-dca-shares"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5), "The sheet opens")
        let prefilled = NSPredicate(format: "value == %@", "0050")
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: prefilled, object: symbol)], timeout: 5), .completed, "The held fund is prefilled: \(String(describing: symbol.value))")
        XCTAssertEqual(amount.value as? String, "5000")
        let whole = NSPredicate(format: "value MATCHES %@", "[1-9][0-9]*")
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: whole, object: shares)], timeout: 5), .completed, "Shares are estimated: \(String(describing: shares.value))")
        let debit = app.textFields["quick-dca-debit"]
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: whole, object: debit)], timeout: 5), .completed, "The debit, fee included, follows the estimate: \(String(describing: debit.value))")
        let note = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH '以 ' AND label ENDSWITH '收盤價估算，可改成實際成交股數'")).firstMatch
        XCTAssertTrue(note.exists, "The estimate says which close it used")
        capture(app, "quick-dca-sheet")
        app.buttons["quick-dca-save"].doubleTap()
        XCTAssertTrue(app.textFields["quick-dca-symbol"].waitForNonExistence(timeout: 5), "The sheet closes")
        XCTAssertTrue(open.waitForNonExistence(timeout: 5), "Once logged, 記一筆 is gone")
        XCTAssertTrue(app.descendants(matching: .any)["連續定投 4 個月"].waitForExistence(timeout: 5), "The streak grew")
        // The month's +100 XP may cross a level: LEVEL×UP covers the lobby until it is accepted.
        let accept = app.buttons["levelup-accept"]
        if accept.waitForExistence(timeout: 5) { accept.tap() }
        let pocket = app.buttons["lobby-pocket"]
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: pocket)], timeout: 10), .completed, "The lobby is clear")
        pocket.tap()
        reveal(app, app.buttons["holdings-trades"])
        XCTAssertTrue(app.staticTexts["買進"].firstMatch.waitForExistence(timeout: 5))
        // --demo-held seeds one buy; the quick entry is the second, so the double tap logged once.
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "label == '買進'")).count, 2)
    }

    /// A tapped reminder (`--open quickDCA`) opens 記一筆 over the lobby, saves nothing, and the sheet swipes away.
    func testReminderRouteOpensQuickDCAOverLobby() {
        let app = launch(["--demo-streak", "3", "--demo-unlogged", "--demo-held", "-onboarding.monthly", "5000", "--open", "quickDCA"])
        XCTAssertTrue(app.buttons["quick-dca-save"].waitForExistence(timeout: 10), "The reminder opens the sheet")
        // Dragged from the sheet's title, which is not a scroll view: the whole sheet follows the finger down.
        let title = app.staticTexts["記一筆定投"].firstMatch
        XCTAssertTrue(title.exists, "The sheet has its title")
        let start = title.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: 600)))
        let find = app.buttons["lobby-find"]
        XCTAssertEqual(XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: find)], timeout: 10), .completed, "The lobby is under the sheet")
        XCTAssertTrue(app.buttons["lobby-quick-dca"].exists, "Nothing was saved: 記一筆 is still offered")
    }

    /// A LEVEL×UP due at launch and a tapped reminder at once: 記一筆 comes up alone, and LEVEL×UP only once it has gone.
    func testQuickDCAAndLevelUpNeverTogether() {
        let app = launch(["--demo-streak", "3", "--demo-unlogged", "--demo-held", "--demo-level", "3", "-onboarding.monthly", "5000",
                          "--open", "levelup", "--open", "quickDCA"])
        let save = app.buttons["quick-dca-save"], level = app.staticTexts["levelup-level"]
        XCTAssertTrue(save.waitForExistence(timeout: 10), "The reminder opens the sheet")
        XCTAssertFalse(level.waitForExistence(timeout: 3), "LEVEL×UP waits while 記一筆 is up")
        let title = app.staticTexts["記一筆定投"].firstMatch
        XCTAssertTrue(title.exists, "The sheet has its title")
        let start = title.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: 600)))
        XCTAssertTrue(save.waitForNonExistence(timeout: 5), "The sheet is gone")
        XCTAssertTrue(level.waitForExistence(timeout: 10), "Then LEVEL×UP comes up")
        XCTAssertFalse(save.exists, "Never both at once")
        app.buttons["levelup-accept"].tap()
        XCTAssertTrue(level.waitForNonExistence(timeout: 5), "收下 closes it")
        XCTAssertTrue(app.buttons["lobby-quick-dca"].waitForExistence(timeout: 5), "Nothing was saved: 記一筆 is still offered")
    }

    func testQuickDCARefusesUnknownCode() {
        let app = launch(["--demo-streak", "3", "--demo-unlogged", "--demo-held", "-onboarding.monthly", "5000"])
        let open = app.buttons["lobby-quick-dca"]
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        open.tap()
        let symbol = app.textFields["quick-dca-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5))
        symbol.tap()
        symbol.press(forDuration: 1.0)
        if app.menuItems["全選"].waitForExistence(timeout: 2) { app.menuItems["全選"].tap() }
        symbol.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 12))
        symbol.typeText("9999")
        XCTAssertTrue(app.staticTexts["找不到這檔 ETF"].waitForExistence(timeout: 5), "An unknown code is refused")
        XCTAssertFalse(app.buttons["quick-dca-save"].isEnabled, "Nothing can be saved for it")
    }

    /// 怪獸 and 配息 with sample holdings in each skin, to compare with the canvas. A loss is shown honestly: ▼ and
    /// its size, spoken as 下跌.
    func testPocketAndDividendsInEverySkin() {
        for id in ["blackgold", "voxel", "stitch", "sketch", "harvest"] {
            let app = launch(["--demo-pocket", "--skin", id, "--open", "pocket"])
            let total = app.staticTexts["portfolio-value"]
            XCTAssertTrue(total.waitForExistence(timeout: 10), "\(id): the pocket shows its total")
            XCTAssertTrue(total.label.hasPrefix("NT$ "), "\(id): the total is in NT$: \(total.label)")
            XCTAssertNotEqual(total.label, "NT$ —", "\(id): the sample holdings are priced")
            XCTAssertTrue(app.staticTexts["我的怪獸 · 4 檔"].exists, "\(id): the pocket counts its ETFs")
            let loss = app.staticTexts["pocket-change-00679B"]
            XCTAssertTrue(loss.waitForExistence(timeout: 5), "\(id): the losing holding is listed")
            XCTAssertTrue((loss.value as? String ?? "").hasPrefix("▼ "), "\(id): a loss shows ▼: \(String(describing: loss.value))")
            XCTAssertTrue(loss.label.hasPrefix("下跌 "), "\(id): a loss is spoken as 下跌: \(loss.label)")
            sleep(1); capture(app, "pocket-\(id)")
            app.swipeUp(); sleep(1); capture(app, "pocket-lower-\(id)")
            quickPick(app, "dividends")
            let received = app.staticTexts["dividends-total"]
            XCTAssertTrue(received.waitForExistence(timeout: 5), "\(id): dividends show this year's total")
            XCTAssertTrue(received.label.hasPrefix("NT$ "), "\(id): \(received.label)")
            XCTAssertEqual(app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'dividend-month-'")).count, 12, "\(id): twelve month checks")
            sleep(1); capture(app, "dividends-\(id)")
            app.swipeUp(); sleep(1); capture(app, "dividends-lower-\(id)")
            app.terminate()
        }
    }

    // MARK: Tools, membership and skins (spec 5.9, 5.10, 5.13)

    /// 工具 → 會員・外觀主題 → 外觀主題.
    private func openSkins(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let member = app.buttons["tool-member"]
        XCTAssertTrue(member.waitForExistence(timeout: 10), "工具 has 會員・外觀主題", file: file, line: line)
        reveal(app, member, file: file, line: line)
        let skins = app.buttons["member-skins"]
        XCTAssertTrue(skins.waitForExistence(timeout: 5), "會員 opens with a way to 外觀主題", file: file, line: line)
        sleep(1); capture(app, "member")
        reveal(app, skins, file: file, line: line)
        XCTAssertTrue(app.buttons["skin-apply"].waitForExistence(timeout: 5), "外觀主題 opens the carousel", file: file, line: line)
    }
    private func waitForLabel(_ element: XCUIElement, containing text: String, file: StaticString = #filePath, line: UInt = #line) {
        let found = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", text), object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [found], timeout: 5), .completed, "Expected …\(text)…, got \(element.exists ? element.label : "nothing")", file: file, line: line)
    }
    /// Taps `button` and asserts that `next` comes. On CI a synthesized tap is now and then lost: the app stays where it
    /// was with the button untouched (run 47908872164: 開始 on onboarding page 4 and 換上這套 on 外觀主題, both of which
    /// worked in the same run's other tests). Only then, with the button still there, hittable and unchanged, is it
    /// tapped once more. A button that does nothing still fails: neither tap brings `next`.
    private func tap(_ button: XCUIElement, bringing next: XCUIElement, _ message: String, file: StaticString = #filePath, line: UInt = #line) {
        let label = button.label
        button.tap()
        if !next.waitForExistence(timeout: 4), button.exists, button.isHittable, button.label == label {
            // Named, so a first tap that is lost every time (a real bug the retry would hide) shows in the log.
            XCTContext.runActivity(named: "Tap '\(label)' again: the first tap brought nothing") { _ in button.tap() }
        }
        XCTAssertTrue(next.waitForExistence(timeout: 5), message, file: file, line: line)
    }
    /// The screenshot's colour at a point given as fractions of the screen, as 0xRRGGBB.
    private func pixel(_ app: XCUIApplication, _ at: CGVector) -> UInt32 {
        guard let image = app.screenshot().image.cgImage, let space = CGColorSpace(name: CGColorSpace.sRGB) else { return 0 }
        let x = min(image.width - 1, Int(CGFloat(image.width) * at.dx)), y = min(image.height - 1, Int(CGFloat(image.height) * at.dy))
        let bytes = UnsafeMutablePointer<UInt8>.allocate(capacity: 4)
        defer { bytes.deallocate() }
        bytes.initialize(repeating: 0, count: 4)
        guard let context = CGContext(data: bytes, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: space,
                                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return 0 }
        // Core Graphics counts y from the bottom: move the wanted pixel onto the 1×1 canvas.
        context.draw(image, in: CGRect(x: -x, y: -(image.height - 1 - y), width: image.width, height: image.height))
        return UInt32(bytes[0]) << 16 | UInt32(bytes[1]) << 8 | UInt32(bytes[2])
    }
    private func sameColour(_ a: UInt32, _ b: UInt32) -> Bool {
        for shift: UInt32 in [16, 8, 0] {
            let x = Int((a >> shift) & 0xFF), y = Int((b >> shift) & 0xFF)
            if abs(x - y) > 3 { return false }
        }
        return true
    }

    /// A label that is only a figure, such as 「12」 or 「1,280」; 「n / 5」 and 「LV.n」 are allowed.
    private func isBareNumber(_ label: String) -> Bool {
        let text = label.trimmingCharacters(in: .whitespaces)
        if text.isEmpty || text.contains("/") || text.hasPrefix("LV") { return false }
        let allowed = Set(",.+-−% ")
        for character in text where !character.isNumber && !allowed.contains(character) { return false }
        return true
    }

    func testSkinCarousel() {
        let app = launch(["--demo-level", "7", "--open", "tools"])
        sleep(1); capture(app, "tools")
        openSkins(app)
        let status = app.descendants(matching: .any)["skin-status"], apply = app.buttons["skin-apply"]
        let worn = app.descendants(matching: .any)["skin-card-blackgold"]
        XCTAssertTrue(worn.exists, "The carousel has the black-gold card")
        XCTAssertEqual(worn.frame.midX, app.windows.firstMatch.frame.midX, accuracy: 12, "The carousel opens centred on the skin being worn")
        waitForLabel(status, containing: "使用中")
        waitForLabel(apply, "← 滑動試穿 →")
        sleep(1); capture(app, "skins-blackgold")
        for id in ["voxel", "blackgold", "stitch", "sketch", "harvest"] { XCTAssertTrue(app.buttons["skin-badge-\(id)"].exists, "\(id) has a style badge") }
        app.buttons["skin-badge-stitch"].tap()
        waitForLabel(status, containing: "會員")
        waitForLabel(apply, "看會員")
        app.buttons["skin-badge-voxel"].tap()
        waitForLabel(status, containing: "LV.10")
        waitForLabel(apply, "去升級")
        app.buttons["skin-badge-sketch"].tap()
        waitForLabel(status, containing: "已解鎖")
        waitForLabel(apply, "換上這套")
        sleep(1); capture(app, "skins-sketch")
        tap(apply, bringing: app.buttons["lobby-find"], "換上這套 goes back to the lobby")
        sleep(2); capture(app, "lobby-after-sketch")
        // The page at its left edge: since the lobby redesign the middle column is the stage (the mascot's bubble, the
        // mascot and the light behind it), so only the edge is bare paper, as in testSkinSwitchLeavesNoOldColor.
        let points = [CGVector(dx: 0.015, dy: 0.3), CGVector(dx: 0.015, dy: 0.5), CGVector(dx: 0.015, dy: 0.7)]
        let colours = points.map { pixel(app, $0) }
        XCTAssertGreaterThanOrEqual(colours.filter { sameColour($0, 0xFAF8F3) }.count, 2,
                                    "The lobby is on sketch paper: \(colours.map { String(format: "%06X", $0) })")
    }

    /// 收成 before the season: its tag names the way in, the button goes to the wall, and nothing says 「即將推出」.
    func testHarvestLockedShowsTheSeason() {
        let app = launch(["--demo-level", "7", "--open", "skins"])
        XCTAssertTrue(app.buttons["skin-apply"].waitForExistence(timeout: 10), "外觀主題 opens")
        app.buttons["skin-badge-harvest"].tap()
        waitForLabel(app.descendants(matching: .any)["skin-status"], "7–9 月記一筆配息解鎖")
        waitForLabel(app.buttons["skin-apply"], "看成就")
        let promised = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS '即將推出' OR value CONTAINS '即將推出'"))
        XCTAssertEqual(promised.count, 0, "Never 「即將推出」")
        sleep(1); capture(app, "skins-harvest-locked")
        tap(app.buttons["skin-apply"], bringing: app.descendants(matching: .any)["achievement-exDividendSkin"], "看成就 opens the wall at 除息季")
    }

    /// The same locked page at the largest accessibility text: 「7–9 月記一筆配息解鎖」 wraps, nothing is cut off.
    func testHarvestLockedAtLargestText() {
        let app = launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "--demo-level", "7", "--open", "skins"])
        XCTAssertTrue(app.buttons["skin-apply"].waitForExistence(timeout: 10), "外觀主題 opens")
        app.buttons["skin-badge-harvest"].tap()
        waitForLabel(app.descendants(matching: .any)["skin-status"], "7–9 月記一筆配息解鎖")
        waitForLabel(app.buttons["skin-apply"], "看成就")
        sleep(1); capture(app, "skins-harvest-locked-ax")
    }

    /// --demo-pocket saves last year's July and August sample dividends, so 收成 is open and can be worn.
    func testHarvestOpenAfterASeasonDividend() {
        let app = launch(["--demo-level", "7", "--demo-pocket", "--open", "skins"])
        XCTAssertTrue(app.buttons["skin-apply"].waitForExistence(timeout: 10), "外觀主題 opens")
        app.buttons["skin-badge-harvest"].tap()
        waitForLabel(app.descendants(matching: .any)["skin-status"], containing: "除息季成就 · 已解鎖")
        waitForLabel(app.buttons["skin-apply"], "換上這套")
        tap(app.buttons["skin-apply"], bringing: app.buttons["lobby-find"], "換上這套 goes back to the lobby")
        sleep(2); capture(app, "lobby-after-harvest")
        // The page at its left edge; the middle column is the stage (see testSkinCarousel).
        let points = [CGVector(dx: 0.015, dy: 0.3), CGVector(dx: 0.015, dy: 0.5), CGVector(dx: 0.015, dy: 0.7)]
        let colours = points.map { pixel(app, $0) }
        XCTAssertGreaterThanOrEqual(colours.filter { sameColour($0, 0xF5EEDC) }.count, 2,
                                    "The lobby is on rice paper: \(colours.map { String(format: "%06X", $0) })")
    }

    /// The carousel cards show no figures (spec 5.13): no label on the page is a bare number.
    func testCarouselShowsNoNumbers() {
        let app = launch(["--demo-level", "7", "--demo-streak", "12", "--open", "tools"])
        openSkins(app)
        for id in ["voxel", "blackgold", "stitch", "sketch", "harvest"] {
            app.buttons["skin-badge-\(id)"].tap(); sleep(1)
            let labels: [String] = app.staticTexts.allElementsBoundByIndex.map { $0.label }
            let bare = labels.filter(isBareNumber)
            XCTAssertEqual(bare, [], "\(id): no bare numbers on the skin page")
            // Cards and style badges carry no figures at all; only 「LV.n」 and 「n / 5」 may hold digits.
            let tagged = app.descendants(matching: .any)
                .matching(NSPredicate(format: "identifier BEGINSWITH 'skin-card-' OR identifier BEGINSWITH 'skin-badge-'"))
                .allElementsBoundByIndex.map { $0.label }
            XCTAssertFalse(tagged.isEmpty, "\(id): cards and badges are on the page")
            let withDigits = tagged.filter(hasFiguresBesidesLevels)
            XCTAssertEqual(withDigits, [], "\(id): no figures on cards or badges")
        }
    }

    /// Digits left after removing 「LV.n」 and 「n / m」.
    private func hasFiguresBesidesLevels(_ label: String) -> Bool {
        let stripped = label
            .replacingOccurrences(of: "LV\\.\\d+", with: "", options: .regularExpression)
            .replacingOccurrences(of: "\\d+ / \\d+", with: "", options: .regularExpression)
        return stripped.contains { $0.isNumber }
    }

    private func isDark(_ colour: UInt32) -> Bool {
        let red = Int((colour >> 16) & 0xFF), green = Int((colour >> 8) & 0xFF), blue = Int(colour & 0xFF)
        return red < 0x50 && green < 0x50 && blue < 0x50
    }

    /// Holding a card only previews: the worn skin and the app stay as they were.
    func testTryOnChangesNothing() {
        let app = launch(["--demo-level", "7", "--open", "skins"])
        let status = app.descendants(matching: .any)["skin-status"]
        XCTAssertTrue(app.buttons["skin-apply"].waitForExistence(timeout: 10), "外觀主題 opens")
        waitForLabel(status, containing: "使用中")
        app.buttons["skin-badge-sketch"].tap()
        waitForLabel(status, containing: "已解鎖")
        let card = app.descendants(matching: .any)["skin-card-sketch"]
        XCTAssertTrue(card.waitForExistence(timeout: 5), "The sketch card is shown")
        card.press(forDuration: 1.0)
        sleep(1)
        XCTAssertTrue(app.buttons["skin-badge-blackgold"].label.contains("使用中"), "Black-gold is still worn: \(app.buttons["skin-badge-blackgold"].label)")
        app.buttons["skin-badge-blackgold"].tap()
        waitForLabel(status, containing: "使用中")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "Back in the lobby")
        sleep(2)
        let points = [CGVector(dx: 0.5, dy: 0.035), CGVector(dx: 0.5, dy: 0.15), CGVector(dx: 0.5, dy: 0.25)]
        let colours = points.map { pixel(app, $0) }
        let dark = colours.filter(isDark)
        XCTAssertGreaterThanOrEqual(dark.count, 2, "The lobby is still black-gold: \(colours.map { String(format: "%06X", $0) })")
    }

    // MARK: Splash, onboarding, achievements and level-up (spec 5.1, 5.2, 5.11, 5.12)

    /// A launch with the first-launch flow: a fresh install, no `--skip-onboarding`.
    private func launchFirstTime() -> XCUIApplication {
        let app = XCUIApplication(); app.launchArguments = ["--ui-testing", "--reset"]; app.launch(); return app
    }
    private func waitSelected(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        let selected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "selected == true"), object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [selected], timeout: 5), .completed, "\(element) is selected", file: file, line: line)
    }
    private func onboardingNext(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let next = app.buttons["onboarding-next"]
        XCTAssertTrue(next.waitForExistence(timeout: 5), "The page has 下一步", file: file, line: line)
        next.tap()
    }
    /// Splash → 定期定額 → 下一步 → 3,000 and 0050 → 下一步: on page 3.
    private func onboardToReminders(_ app: XCUIApplication, capturing: Bool = false, file: StaticString = #filePath, line: UInt = #line) {
        let splash = app.buttons["splash"]
        XCTAssertTrue(splash.waitForExistence(timeout: 10), "A first launch opens on the splash", file: file, line: line)
        if capturing {
            // The opening design (2026-11-21) took the code line off: the tag already names the 外觀主題.
            XCTAssertFalse(app.staticTexts["SKN×001"].exists, "The splash no longer shows the skin's code", file: file, line: line)
            XCTAssertTrue(app.staticTexts["存 ETF，也存下好習慣。"].exists, file: file, line: line)
            XCTAssertFalse(app.buttons["lobby-find"].exists, "Not the lobby yet", file: file, line: line)
            sleep(1); capture(app, "splash")
        }
        splash.tap()
        let dca = app.buttons["habit-dca"]
        XCTAssertTrue(dca.waitForExistence(timeout: 5), "Page 1 asks for a habit", file: file, line: line)
        dca.tap()
        waitSelected(dca, file: file, line: line)
        if capturing { sleep(1); capture(app, "onboarding-1") }
        onboardingNext(app, file: file, line: line)
        let amount = app.buttons["amount-3000"], etf = app.buttons["etf-0050"]
        XCTAssertTrue(amount.waitForExistence(timeout: 5), "Page 2 asks for an amount", file: file, line: line)
        amount.tap(); etf.tap()
        waitSelected(amount, file: file, line: line); waitSelected(etf, file: file, line: line)
        if capturing { sleep(1); capture(app, "onboarding-2") }
        onboardingNext(app, file: file, line: line)
        XCTAssertTrue(app.buttons["day-6"].waitForExistence(timeout: 5), "Page 3 asks for the debit day", file: file, line: line)
    }

    func testFirstLaunchOnboarding() {
        let app = launchFirstTime()
        onboardToReminders(app, capturing: true)
        let day = app.buttons["day-6"]
        day.tap()
        waitSelected(day)
        sleep(1); capture(app, "onboarding-3")
        onboardingNext(app)
        // Page 4: one 「開始」 and where the data lives. Signing in came before the pages (2026-12-04 design), so
        // there is nothing to skip and no sign-in button here.
        let start = app.buttons["onboarding-start"]
        XCTAssertTrue(start.waitForExistence(timeout: 5), "Page 4 offers 開始")
        XCTAssertEqual(start.label, "開始")
        for button in ["login-later", "login-apple", "login-google", "login-email"] { XCTAssertFalse(app.buttons[button].exists, "\(button) is gone") }
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '已登入，持股與紀錄會自動備份到雲端'")).firstMatch.exists, "Says where the data lives")
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '同意服務條款'")).firstMatch.exists, "No terms line")
        sleep(1); capture(app, "onboarding-4-start")
        tap(start, bringing: app.buttons["lobby-find"], "開始 goes to the lobby")
        XCTAssertFalse(app.buttons["splash"].exists)
        app.terminate(); app.launchArguments = ["--ui-testing"]; app.launch()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "The next launch goes straight to the lobby")
        XCTAssertFalse(app.buttons["splash"].exists, "No splash once onboarded")
        XCTAssertFalse(app.buttons["habit-dca"].exists, "No onboarding once onboarded")
    }

    /// 帳號登入 (2026-12-04 design): signed out, the app opens on the sign-in screen with no way past it but signing in.
    /// The simulated account signs in at once; the first sync with an empty phone and an empty (in-memory) cloud asks
    /// nothing; 設定 › 帳號與雲端備份 shows the account; 登出 (keeping the records) goes back to the sign-in screen.
    func testSignInGateAndAccountPage() {
        let app = launch(["--signed-out"])
        let apple = app.buttons["login-apple"]
        XCTAssertTrue(apple.waitForExistence(timeout: 10), "Signed out, the sign-in screen comes first")
        XCTAssertTrue(app.buttons["login-google"].exists)
        XCTAssertFalse(app.buttons["lobby-find"].exists, "No lobby before signing in")
        XCTAssertFalse(app.buttons["login-later"].exists, "Nothing to skip")
        sleep(1); capture(app, "sign-in")
        apple.tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "Signed in and synced: the lobby")

        app.terminate(); app.launchArguments = ["--ui-testing", "--skip-onboarding", "--open", "account"]; app.launch()
        let card = app.descendants(matching: .any)["account-card"]
        XCTAssertTrue(card.waitForExistence(timeout: 10), "設定 › 帳號與雲端備份 opens")
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Apple'")).firstMatch.exists, "Signed in with Apple")
        XCTAssertTrue(app.buttons["account-delete"].exists, "刪除帳號 is on the page")
        sleep(1); capture(app, "account")
        // 登出 now sits below the backup, data and subscription sections.
        reveal(app, app.buttons["account-sign-out"])
        let keep = app.buttons["保留資料並登出"]
        XCTAssertTrue(keep.waitForExistence(timeout: 5), "登出 asks whether to keep the records")
        keep.tap()
        XCTAssertTrue(app.buttons["login-apple"].waitForExistence(timeout: 10), "Signed out: back on the sign-in screen")
    }

    /// 開場動畫: a later launch forced to play it (`--opening`) offers 略過, which goes straight to the lobby.
    func testOpeningSkips() {
        let app = launch(["--opening"])
        let skip = app.buttons["opening-skip"]
        XCTAssertTrue(skip.waitForExistence(timeout: 10), "The opening offers 略過")
        skip.tap()
        let find = app.buttons["lobby-find"]
        // Checked as often as the simulator answers for 2 s, then once more: a predicate expectation polls about once a
        // second, and on a slow CI simulator one query can take that long, so it could time out without a single answer.
        let deadline = Date().addingTimeInterval(2)
        while Date() < deadline, !(find.exists && find.isHittable) { usleep(100_000) }
        XCTAssertTrue(find.exists && find.isHittable, "略過 goes straight to the lobby")
    }

    /// 開場動畫片, signed out (使用者 2026-12-13): 略過 lands on the film's last frame with Apple and Google sign-in, and a
    /// stray tap there does not go on.
    func testOpeningSkipSignedOutOffersSignIn() {
        let app = launch(["--opening", "--signed-out"])
        let skip = app.buttons["opening-skip"]
        XCTAssertTrue(skip.waitForExistence(timeout: 10), "The opening offers 略過")
        skip.tap()
        XCTAssertTrue(app.buttons["login-apple"].waitForExistence(timeout: 5), "Apple sign-in is offered")
        XCTAssertTrue(app.buttons["login-google"].exists, "Google sign-in is offered")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)).tap()
        XCTAssertTrue(app.buttons["login-apple"].exists, "A tap on the picture does not go on without signing in")
    }

    /// 工具 › 提醒 has the debit-day reminder chosen in onboarding: on or off, the day and the time (final review I5).
    func testReminderCenterHasTheDebitDayReminder() {
        // The reminder is on from the start (a launch default), so no notification permission prompt gets in the way.
        let app = launch(["-onboarding.remind", "YES", "--open", "reminders"])
        let toggle = app.switches["reminder-dca-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "提醒 lists 定期定額扣款日提醒")
        XCTAssertTrue(app.descendants(matching: .any)["reminder-dca-day"].exists, "with its day")
        XCTAssertTrue(app.descendants(matching: .any)["reminder-dca-time"].exists, "and its time")
        let amount = app.switches["reminder-dca-show-amount"]
        XCTAssertTrue(amount.exists, "and 通知顯示金額")
        XCTAssertEqual(toggle.value as? String, "1", "the reminder is on")
        let on = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '1'"), object: amount)
        XCTAssertEqual(XCTWaiter().wait(for: [on], timeout: 5), .completed, "通知顯示金額 is on once the reminder is: \(String(describing: amount.value))")
        sleep(1); capture(app, "reminders-dca")
    }

    func testBackInOnboarding() {
        let app = launchFirstTime()
        onboardToReminders(app)
        let back = app.buttons["onboarding-back"]
        XCTAssertTrue(back.exists, "Page 3 can go back")
        back.tap()
        let amount = app.buttons["amount-3000"]
        XCTAssertTrue(amount.waitForExistence(timeout: 5), "返回 goes back to page 2")
        XCTAssertFalse(app.buttons["day-6"].exists, "Page 3 is gone")
        waitSelected(amount)
        waitSelected(app.buttons["etf-0050"])
    }

    func testAchievementWall() {
        let app = launch(["--demo-streak", "12", "--open", "achievements"])
        let punch = app.descendants(matching: .any)["achievement-dcaPunchCard"]
        XCTAssertTrue(punch.waitForExistence(timeout: 10), "定期定額打卡 is on the wall")
        waitForLabel(app.buttons["bar-title"], "成就")
        let unlocked = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value BEGINSWITH '已解鎖 '"), object: punch)
        XCTAssertEqual(XCTWaiter().wait(for: [unlocked], timeout: 5), .completed, "Twelve months unlock 定期定額打卡: \(String(describing: punch.value))")
        let value = punch.value as? String ?? ""
        XCTAssertNotNil(value.range(of: "[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}", options: .regularExpression), "With its date: \(value)")
        let locked = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'achievement-' AND value MATCHES %@", "^[0-9]+ / [0-9]+$"))
        XCTAssertGreaterThan(locked.count, 0, "A locked achievement shows its progress as numbers")
        // Nothing on the wall says 「即將推出」 (App Review, guideline 2.1); 怪獸年報 and 體檢完成 (組合體檢 is in the app)
        // are on it, and so is 除息季限定外觀主題. The count is out of the nineteen that can be reached
        // (11 habits, 4 series, 4 battle).
        XCTAssertTrue(app.staticTexts["achievements-count"].label.hasSuffix(" / 19"), app.staticTexts["achievements-count"].label)
        let milestone = app.descendants(matching: .any)["achievement-dividendMilestone"]
        if !milestone.exists { app.swipeUp() }
        XCTAssertTrue(milestone.waitForExistence(timeout: 5))
        let season = app.descendants(matching: .any)["achievement-exDividendSkin"]
        XCTAssertTrue(season.exists, "除息季限定外觀主題 is on the wall")
        XCTAssertEqual(season.value as? String, "0 / 1")
        XCTAssertEqual(app.descendants(matching: .any).matching(NSPredicate(format: "value == %@ OR label CONTAINS %@", "即將推出", "即將推出")).count, 0)
        sleep(1); capture(app, "achievements")
        // 體檢完成 sits just above 除息季限定外觀主題 in the habits; the grid is lazy, so look one screen up if needed.
        let checkup = app.descendants(matching: .any)["achievement-checkupDone"]
        if !checkup.exists { app.swipeDown() }
        XCTAssertTrue(checkup.waitForExistence(timeout: 5), "體檢完成 is on the wall")
        // The 對戰 group closes the wall (Achievements.all order), after the four 系列收齊 badges.
        let last = app.descendants(matching: .any)["achievement-battleWins10"]
        for _ in 0..<6 where !last.exists { app.swipeUp() }
        XCTAssertTrue(last.waitForExistence(timeout: 5), "The last one on the wall is in view, so the whole wall has been drawn")
    }

    func testLevelUpShowsOnce() {
        let app = launch(["--demo-xp", "440", "--demo-held"])
        let xp = app.descendants(matching: .any)["lobby-xp"]
        XCTAssertTrue(xp.waitForExistence(timeout: 10))
        XCTAssertEqual(xp.value as? String, "440 經驗")
        let level = app.staticTexts["levelup-level"]
        XCTAssertFalse(level.exists, "No celebration at launch")
        app.buttons["lobby-dividends"].tap()
        let log = app.buttons["dividends-log"]
        XCTAssertTrue(log.waitForExistence(timeout: 5)); log.tap()
        let symbol = app.textFields["dividend-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5), "「記一筆配息」 opens the dividend form")
        symbol.tap(); symbol.typeText("0050")
        app.textFields["dividend-shares"].tap(); app.textFields["dividend-shares"].typeText("1000")
        app.textFields["dividend-per-share"].tap(); app.textFields["dividend-per-share"].typeText("1")
        app.buttons["save-dividend"].tap()
        // The +20 toast comes on 配息; LEVEL×UP waits for the lobby, where the experience bar fills (spec 5.4).
        XCTAssertTrue(app.staticTexts["dividend-xp-toast"].waitForExistence(timeout: 5), "The +20 toast is not lost")
        XCTAssertFalse(level.waitForExistence(timeout: 4), "Not over the dividends screen")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(level.waitForExistence(timeout: 10), "Crossing 450 experience celebrates level 4 in the lobby")
        XCTAssertEqual(level.label, "LV.4")
        XCTAssertTrue(app.staticTexts["LEVEL×UP"].exists)
        XCTAssertTrue(app.buttons["levelup-share"].exists, "分享這一刻")
        sleep(1); capture(app, "level-up")
        app.buttons["levelup-accept"].tap()
        XCTAssertTrue(level.waitForNonExistence(timeout: 5), "收下 closes it")
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "Back on the lobby underneath")
        XCTAssertEqual(xp.value as? String, "460 經驗")
        app.buttons["lobby-dividends"].tap()
        XCTAssertTrue(log.waitForExistence(timeout: 5))
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5))
        XCTAssertFalse(level.waitForExistence(timeout: 4), "Shown once: not again after going in and out")
        app.terminate(); app.launchArguments = ["--ui-testing", "--skip-onboarding"]; app.launch()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10))
        XCTAssertFalse(level.waitForExistence(timeout: 4), "Shown once: not again after a relaunch")
    }

    /// A level crossed on 配息 and never brought back to the lobby (the quick pick goes straight to 找 ETF): LEVEL×UP
    /// waits on every feature screen and comes up the next time the lobby is seen (spec 5.4).
    func testLevelUpWaitsForLobby() {
        let app = launch(["--demo-xp", "440", "--demo-held"])
        let level = app.staticTexts["levelup-level"]
        logDividendFromLobby(app)
        XCTAssertTrue(app.staticTexts["dividend-xp-toast"].waitForExistence(timeout: 5), "The +20 toast comes on 配息")
        quickPick(app, "find")
        XCTAssertTrue(app.textFields["fund-search"].waitForExistence(timeout: 5), "The quick pick opens 找 ETF")
        XCTAssertFalse(level.waitForExistence(timeout: 4), "Not over 找 ETF: the lobby has not been seen")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(level.waitForExistence(timeout: 10), "In the lobby, the level crossed on 配息 is celebrated")
        XCTAssertEqual(level.label, "LV.4")
        app.buttons["levelup-accept"].tap()
        XCTAssertTrue(level.waitForNonExistence(timeout: 5), "收下 closes it")
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "Back on the lobby")
    }

    // MARK: Feel, states and accessibility (spec 3.5, 7.1, 9; Task 12)

    /// 大廳 → 配息 → 記一筆 (saved). The form closes onto 配息.
    private func logDividendFromLobby(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(app.buttons["lobby-dividends"].waitForExistence(timeout: 10), "The lobby opens", file: file, line: line)
        app.buttons["lobby-dividends"].tap()
        let log = app.buttons["dividends-log"]
        XCTAssertTrue(log.waitForExistence(timeout: 5), "配息 opens", file: file, line: line); log.tap()
        let symbol = app.textFields["dividend-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 5), "「記一筆配息」 opens the dividend form", file: file, line: line)
        symbol.tap(); symbol.typeText("0050")
        app.textFields["dividend-shares"].tap(); app.textFields["dividend-shares"].typeText("1000")
        app.textFields["dividend-per-share"].tap(); app.textFields["dividend-per-share"].typeText("1")
        app.buttons["save-dividend"].tap()
    }

    /// With `--reduce-motion` the whole loop still works and no burst of shards is ever drawn. The same loop without
    /// it shows the burst first, so the check below can see one when it is there.
    func testReduceMotionStillWorks() {
        let burst = { (app: XCUIApplication) in app.descendants(matching: .any)["burst"] }
        let moving = launch(["--demo-held"])
        logDividendFromLobby(moving)
        XCTAssertTrue(burst(moving).waitForExistence(timeout: 5), "Without Reduce Motion the coin lands with a burst")
        moving.terminate()

        let app = launch(["--reduce-motion", "--demo-held"])
        logDividendFromLobby(app)
        let toast = app.staticTexts["dividend-xp-toast"]
        XCTAssertTrue(toast.waitForExistence(timeout: 5), "The reward still shows with Reduce Motion")
        XCTAssertFalse(burst(app).waitForExistence(timeout: 3), "Reduce Motion: no shards")
        capture(app, "reduce-motion-dividend")
        app.buttons["bar-lobby"].tap()
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 5), "Back in the lobby")
        XCTAssertFalse(burst(app).exists, "Reduce Motion: no shards in the lobby either")
    }

    /// Scrolls until the element is on screen and can be tapped, without tapping it.
    private func assertReachable(_ app: XCUIApplication, _ element: XCUIElement, _ name: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 5), "\(name) exists", file: file, line: line)
        for _ in 0..<6 where !(element.exists && element.isHittable) { app.swipeUp() }
        XCTAssertTrue(element.isHittable, "\(name) can be tapped at the largest text size", file: file, line: line)
    }

    /// At the largest accessibility text size the main buttons of 大廳 → 找 ETF → 詳情 can all be tapped.
    func testLargestTextMainFlow() {
        let app = launch(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        let find = app.buttons["lobby-find"]
        XCTAssertTrue(find.waitForExistence(timeout: 10), "The lobby opens")
        sleep(1); capture(app, "largest-text-lobby")
        for entry in ["lobby-find", "lobby-dividends", "lobby-pocket", "lobby-tools"] { XCTAssertTrue(app.buttons[entry].isHittable, "\(entry) can be tapped") }
        find.tap()
        let search = app.textFields["fund-search"]
        assertReachable(app, search, "The search field")
        XCTAssertTrue(app.buttons["bar-lobby"].isHittable, "大廳 can be tapped")
        XCTAssertTrue(app.buttons["bar-title"].isHittable, "The quick pick can be tapped")
        sleep(1); capture(app, "largest-text-find")
        search.tap(); search.typeText("0050\n")
        let row = app.staticTexts["元大台灣50"]
        XCTAssertTrue(row.waitForExistence(timeout: 5), "0050 is listed")
        XCTAssertTrue(row.isHittable, "The row can be tapped"); row.tap()
        acceptDexReveal(app)
        assertReachable(app, app.buttons["圖鑑卡"], "圖鑑卡")
        sleep(1); capture(app, "largest-text-detail")
        assertReachable(app, app.buttons["走勢"], "走勢")
        assertReachable(app, app.buttons["資訊"], "資訊")
        XCTAssertTrue(app.buttons["bar-lobby"].isHittable, "大廳 can be tapped on the detail")
    }

    /// Whether at least `minimum` pixels of the screenshot are within ±6 of the colour on every channel.
    private func screenshotContains(_ shot: XCUIScreenshot, _ colour: UInt32, atLeast minimum: Int = 1) -> Bool {
        guard let image = shot.image.cgImage, let space = CGColorSpace(name: CGColorSpace.sRGB) else { return false }
        let width = image.width, height = image.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let drawn: Bool = bytes.withUnsafeMutableBytes { buffer in
            guard let context = CGContext(data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                          space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height)); return true
        }
        guard drawn else { return false }
        let r = Int((colour >> 16) & 0xFF), g = Int((colour >> 8) & 0xFF), b = Int(colour & 0xFF)
        var i = 0, found = 0
        while i < bytes.count {
            if abs(Int(bytes[i]) - r) <= 6, abs(Int(bytes[i + 1]) - g) <= 6, abs(Int(bytes[i + 2]) - b) <= 6 {
                found += 1
                if found >= minimum { return true }
            }
            i += 4
        }
        return false
    }

    /// Black-gold → 手繪 in the carousel, then every main screen: on sketch paper, with no black-gold gold left anywhere.
    func testSkinSwitchLeavesNoOldColor() {
        let app = launch(["--skin", "blackgold", "--demo-level", "7", "--demo-streak", "12", "--open", "tools"])
        openSkins(app)
        app.buttons["skin-badge-sketch"].tap()
        waitForLabel(app.buttons["skin-apply"], "換上這套")
        tap(app.buttons["skin-apply"], bringing: app.buttons["lobby-find"], "換上這套 goes back to the lobby")
        let screens: [(String, XCUIElement)] = [
            ("lobby", app.buttons["lobby-find"]),
            ("find", app.textFields["fund-search"]),
            ("pocket", app.buttons["pocket-add"]),
            ("dividends", app.buttons["dividends-log"]),
            ("tools", app.buttons["tool-backup"]),
        ]
        for (name, marker) in screens {
            if name == "find" { app.buttons["lobby-find"].tap() } else if name != "lobby" { quickPick(app, name) }
            XCTAssertTrue(marker.waitForExistence(timeout: 5), "\(name) opens")
            sleep(2)
            let shot = app.screenshot()
            let attachment = XCTAttachment(screenshot: shot); attachment.name = "after-switch-\(name)"; attachment.lifetime = .keepAlways; add(attachment)
            let points = [CGVector(dx: 0.015, dy: 0.3), CGVector(dx: 0.015, dy: 0.5), CGVector(dx: 0.015, dy: 0.7)]
            let colours = points.map { pixel(app, $0) }
            XCTAssertGreaterThanOrEqual(colours.filter { sameColour($0, 0xFAF8F3) }.count, 2,
                                        "\(name) is on sketch paper: \(colours.map { String(format: "%06X", $0) })")
            // The lobby's 3D mascot is the same picture in every skin, and its amber iris has 6 pixels within ±6 of
            // black-gold's gold (the same 6 in the sketch and harvest lobbies). Any black-gold control or text left over
            // would cover far more than 40 pixels; every other screen still allows none.
            XCTAssertFalse(screenshotContains(shot, 0xF2B632, atLeast: name == "lobby" ? 40 : 1), "\(name) has no black-gold gold left")
        }
    }

    /// `--offline`: the thin bar at the top, and 找 ETF still lists the last data with 「再試一次」.
    func testOfflineBar() {
        let app = launch(["--offline", "--open", "find"])
        let bar = app.staticTexts["offline-bar"]
        XCTAssertTrue(bar.waitForExistence(timeout: 10), "The offline bar shows")
        XCTAssertTrue(bar.label.hasPrefix("離線中"), "It says 離線中: \(bar.label)")
        XCTAssertTrue(app.buttons["再試一次"].waitForExistence(timeout: 5), "找 ETF offers 「再試一次」")
        XCTAssertTrue(app.descendants(matching: .any)["load-failed-last"].exists, "The time of the last good data is shown")
        // 0050 is the 14th row of the catalog, below the 找 ETF / 反查股票 tabs and the offline card: a lazy list need not
        // have built it, so look it up in the last data.
        let search = app.textFields["fund-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 5), "找 ETF has its search field offline")
        search.tap(); search.typeText("0050\n")
        XCTAssertTrue(app.staticTexts["0050"].waitForExistence(timeout: 5), "The list still shows the last data")
        sleep(1); capture(app, "offline-find")
    }

    /// 重疊成分 is a member feature: a non-member sees the lock, a member (--demo-member) does not.
    func testNonMemberSeesOverlapLock() {
        let app = launch(["--open", "exposure"])
        let tab = app.buttons["重疊成分"]
        XCTAssertTrue(tab.waitForExistence(timeout: 10), "持股透視 opens")
        tab.tap()
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-overlap"].waitForExistence(timeout: 5), "A non-member sees the overlap lock")
        app.terminate()
        let member = launch(["--demo-member", "--open", "exposure"])
        XCTAssertTrue(member.buttons["重疊成分"].waitForExistence(timeout: 10))
        member.buttons["重疊成分"].tap()
        XCTAssertTrue(member.staticTexts["至少需要兩檔持有 ETF 的成分資料才能比較重疊。"].waitForExistence(timeout: 5), "A member sees the overlap list")
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-overlap"].exists, "A member sees no lock")
    }
    /// 存錢目標反推 is a member feature: a non-member sees the lock, a member sees the monthly amount.
    func testGoalPlannerLockAndMember() {
        let app = launch(["--open", "goalPlanner"])
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-goalPlanner"].waitForExistence(timeout: 10), "A non-member sees the lock")
        app.terminate()
        let member = launch(["--demo-member", "--open", "goalPlanner"])
        XCTAssertTrue(member.staticTexts["goal-planner-monthly"].waitForExistence(timeout: 10), "A member sees 每月需投入")
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-goalPlanner"].exists)
    }
    /// 回測 is a member feature: a non-member sees the lock, a member sees the form. Nothing is downloaded here.
    func testBacktestLockAndMember() {
        let app = launch(["--open", "backtest"])
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-backtest"].waitForExistence(timeout: 10), "A non-member sees the lock")
        app.terminate()
        let member = launch(["--demo-member", "--open", "backtest"])
        XCTAssertTrue(member.buttons["backtest-run"].waitForExistence(timeout: 10), "A member sees the form and 開始回測")
        XCTAssertTrue(member.textFields["backtest-monthly"].exists, "The form has 每月投入")
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-backtest"].exists)
    }
    /// 主動式追蹤 is a member feature: a non-member sees the lock; a member sees what changed between the two newest days
    /// of a favourite active ETF. The holdings are seeded (`--demo-active`): nothing is downloaded here.
    func testActiveTrackingLockAndMember() {
        let dates = "11/13 與 11/11 相比"
        let app = launch(["--demo-active", "--open", "activeTracking"])
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-activeTracking"].waitForExistence(timeout: 10), "A non-member sees the lock")
        XCTAssertFalse(app.buttons["active-tracking-refresh"].exists, "The list is not there for a non-member")
        app.terminate()
        let member = launch(["--demo-member", "--demo-active", "--open", "activeTracking"])
        XCTAssertTrue(member.buttons["active-tracking-refresh"].waitForExistence(timeout: 10), "A member sees the list and 更新")
        XCTAssertTrue(member.staticTexts[dates].exists, "The two days compared are said plainly")
        XCTAssertTrue(member.staticTexts["資料來自各投信官網公開的持股，更新時間依投信而定。"].exists)
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-activeTracking"].exists)
        sleep(1); capture(member, "active-tracking-member")
        member.terminate()
        // The fund's own 持股 tab: the holdings are free, 持股變化 is the member's.
        let detail = launch(["--demo-active", "--quiet-toasts", "--open", "detail", "--symbol", "00982A"])
        XCTAssertTrue(detail.buttons["持股"].waitForExistence(timeout: 10))
        detail.buttons["持股"].tap()
        XCTAssertTrue(detail.buttons["holding-changes-lock"].waitForExistence(timeout: 5), "A non-member sees one line that opens 會員")
        XCTAssertTrue(detail.buttons["更新成分股"].exists, "The holdings themselves stay free")
        XCTAssertFalse(detail.staticTexts[dates].exists, "The change is not shown to a non-member")
        detail.terminate()
        let memberDetail = launch(["--demo-member", "--demo-active", "--quiet-toasts", "--open", "detail", "--symbol", "00982A"])
        XCTAssertTrue(memberDetail.buttons["持股"].waitForExistence(timeout: 10))
        memberDetail.buttons["持股"].tap()
        XCTAssertTrue(memberDetail.staticTexts[dates].waitForExistence(timeout: 5), "A member sees the change on the fund's own page")
        XCTAssertFalse(memberDetail.buttons["holding-changes-lock"].exists)
    }
    /// 到價提醒 is a member feature: a non-member sees the lock; a member adds an alert through the form and sees it in
    /// the list. Under `--ui-testing` no price is asked for and no notification permission is requested.
    func testPriceAlertsLockAndMember() {
        let note = "沒有富果金鑰時，以每日收盤價判斷；iPhone 會在背景不定時檢查，不保證即時。"
        let app = launch(["--open", "priceAlerts"])
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-priceAlerts"].waitForExistence(timeout: 10), "A non-member sees the lock")
        XCTAssertFalse(app.buttons["price-alert-add"].exists, "The form is not there for a non-member")
        XCTAssertEqual(app.staticTexts["price-alerts-note"].label, note)
        app.terminate()

        let member = launch(["--demo-member", "--open", "priceAlerts"])
        let symbol = member.textFields["price-alert-symbol"]
        XCTAssertTrue(symbol.waitForExistence(timeout: 10), "A member sees the form")
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-priceAlerts"].exists)
        XCTAssertEqual(member.staticTexts["price-alerts-note"].label, note)
        waitForLabel(member.staticTexts["price-alert-count"], "我的提醒 0／20")
        symbol.tap(); symbol.typeText("0050")
        let price = member.textFields["price-alert-price"]
        price.tap(); price.typeText("200")
        reveal(member, member.buttons["price-alert-add"])
        let condition = member.staticTexts["price-alert-condition-0050"]
        XCTAssertTrue(condition.waitForExistence(timeout: 5), "The new alert is in the list")
        XCTAssertEqual(condition.label, "高於 200")
        XCTAssertTrue(member.staticTexts["監看中"].exists)
        waitForLabel(member.staticTexts["price-alert-count"], "我的提醒 1／20")
        XCTAssertFalse(member.staticTexts["price-alert-error"].exists)
        XCTAssertFalse(XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch.exists, "No permission prompt in UI tests")
        sleep(1); capture(member, "price-alerts-member")
        member.terminate()

        // 「設到價提醒」 on a fund's 詳情: a non-member lands on the lock, a member on the form with the code filled in.
        let detail = launch(["--quiet-toasts", "--open", "detail", "--symbol", "0050"])
        XCTAssertTrue(detail.buttons["detail-price-alert"].waitForExistence(timeout: 10), "詳情 has 「設到價提醒」")
        detail.buttons["detail-price-alert"].tap()
        XCTAssertTrue(detail.descendants(matching: .any)["member-lock-priceAlerts"].waitForExistence(timeout: 5), "A non-member lands on the lock")
        detail.terminate()
        let memberDetail = launch(["--demo-member", "--quiet-toasts", "--open", "detail", "--symbol", "0050"])
        XCTAssertTrue(memberDetail.buttons["detail-price-alert"].waitForExistence(timeout: 10))
        memberDetail.buttons["detail-price-alert"].tap()
        let filled = memberDetail.textFields["price-alert-symbol"]
        XCTAssertTrue(filled.waitForExistence(timeout: 5), "A member lands on the form")
        XCTAssertEqual(filled.value as? String, "0050", "The form starts with this fund's code")
    }
    /// 怪獸月報／年報 is a member feature: a non-member sees the lock; a member sees the three tabs and the card, with
    /// the dividend amount on it until 顯示領息金額 is switched off. Nothing is downloaded here.
    func testReportLockAndMember() {
        let app = launch(["--demo-pocket", "--open", "report"])
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-report"].waitForExistence(timeout: 10), "A non-member sees the lock")
        XCTAssertFalse(app.buttons["report-share"].exists, "The report is not there for a non-member")
        XCTAssertFalse(app.descendants(matching: .any)["report-card"].exists)
        app.terminate()

        let member = launch(["--demo-member", "--demo-pocket", "--demo-streak", "12", "--open", "report"])
        let card = member.descendants(matching: .any)["report-card"]
        XCTAssertTrue(card.waitForExistence(timeout: 10), "A member sees the card")
        XCTAssertFalse(member.descendants(matching: .any)["member-lock-report"].exists)
        for tab in ["月報", "年報", "今年到目前"] { XCTAssertTrue(member.buttons[tab].exists, "The \(tab) tab is there") }
        XCTAssertTrue(member.buttons["report-previous"].exists, "月報 steps back to earlier months")
        XCTAssertFalse(member.buttons["report-next"].isEnabled, "It opens on the last month that ended; there is none after it")
        let dividends = member.descendants(matching: .any)["report-dividends"]
        XCTAssertTrue(dividends.exists, "領息 is on the card to start with")
        XCTAssertTrue(member.descendants(matching: .any)["report-dca"].exists)
        XCTAssertTrue(member.descendants(matching: .any)["report-level"].exists)
        for word in ["市值", "損益", "報酬", "成本"] {
            XCTAssertFalse(card.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", word)).firstMatch.exists, "The card never mentions \(word)")
        }
        sleep(1); capture(member, "report-month")
        member.buttons["年報"].tap()
        XCTAssertTrue(member.descendants(matching: .any)["report-reconciles"].waitForExistence(timeout: 5), "年報 has a card too")
        member.buttons["今年到目前"].tap()
        waitForLabel(member.staticTexts["report-heading"], "今年到目前")
        XCTAssertFalse(member.buttons["report-previous"].exists, "今年到目前 is one period: nothing to step through")
        XCTAssertTrue(dividends.exists)
        sleep(1); capture(member, "report-year-to-date")
        let toggle = member.switches["report-show-dividends"]
        for _ in 0..<6 where !(toggle.exists && toggle.isHittable) { member.swipeUp() }
        XCTAssertEqual(toggle.value as? String, "1", "顯示領息金額 starts switched on")
        let dividendWords = card.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "領息"))
        XCTAssertTrue(dividendWords.firstMatch.exists, "Switched on, the card speaks of 領息")
        // The skin's switch (`.toggleStyle(.skin)`) is one button across the whole row; the system knob inside its
        // accessibility stand-in has a zero frame and cannot be tapped, so tap the row.
        let knob = toggle.switches.firstMatch
        if knob.exists && knob.isHittable { knob.tap() } else { toggle.tap() }
        waitForValue(toggle, "0")
        XCTAssertFalse(dividends.exists, "Switched off, the amount is gone from the card")
        XCTAssertFalse(dividendWords.firstMatch.exists, "and so is the line that counts the payments")
        XCTAssertTrue(member.buttons["report-share"].exists, "分享 is there")
    }
    /// Every member screen that has a route of its own, opened both ways: a member (`--demo-member`) sees the screen
    /// and no lock of any feature on it; a non-member sees that feature's lock and not the screen behind it.
    func testEveryMemberFeatureOpens() {
        memberScreen("goalPlanner", lock: "goalPlanner") { $0.staticTexts["goal-planner-monthly"] }
        memberScreen("backtest", lock: "backtest") { $0.buttons["backtest-run"] }
        memberScreen("priceAlerts", lock: "priceAlerts") { $0.textFields["price-alert-symbol"] }
        // Seeded (`--demo-active`), so the member's list has a fund on it.
        memberScreen("activeTracking", lock: "activeTracking", seed: ["--demo-active"]) { $0.buttons["active-tracking-refresh"] }
        memberScreen("report", lock: "report", seed: ["--demo-pocket"]) { $0.descendants(matching: .any)["report-card"] }
        // 持股透視 itself is free: the member's part is its 重疊成分 tab.
        memberScreen("exposure", lock: "overlap", tab: "重疊成分") { $0.staticTexts["至少需要兩檔持有 ETF 的成分資料才能比較重疊。"] }
    }
    /// One `--open` route as a member, then as a non-member. `shown` is something only the member's screen has.
    private func memberScreen(_ route: String, lock feature: String, seed: [String] = [], tab: String? = nil,
                              shows shown: (XCUIApplication) -> XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        let anyLock = NSPredicate(format: "identifier BEGINSWITH %@", "member-lock-")
        let member = launch(["--demo-member"] + seed + ["--open", route])
        if let tab {
            XCTAssertTrue(member.buttons[tab].waitForExistence(timeout: 10), "\(route) has the \(tab) tab", file: file, line: line)
            member.buttons[tab].tap()
        }
        XCTAssertTrue(shown(member).waitForExistence(timeout: 10), "A member sees \(route)", file: file, line: line)
        XCTAssertFalse(member.descendants(matching: .any).matching(anyLock).firstMatch.exists, "A member sees no lock on \(route)", file: file, line: line)
        member.terminate()

        let app = launch(seed + ["--open", route])
        if let tab {
            XCTAssertTrue(app.buttons[tab].waitForExistence(timeout: 10), "\(route) has the \(tab) tab", file: file, line: line)
            app.buttons[tab].tap()
        }
        XCTAssertTrue(app.descendants(matching: .any)["member-lock-\(feature)"].waitForExistence(timeout: 10), "A non-member sees the \(feature) lock on \(route)", file: file, line: line)
        XCTAssertTrue(app.buttons["看看怪獸會員"].exists, "The lock has 「看看怪獸會員」", file: file, line: line)
        XCTAssertTrue(app.staticTexts["示意畫面，非真實資料"].exists, "The lock card says the preview below it is a sample", file: file, line: line)
        XCTAssertFalse(shown(app).exists, "A non-member does not see \(route) itself", file: file, line: line)
        app.terminate()
    }
    // MARK: 前 7 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md)

    /// Day 2 of the 7 (`--member-open 2`): the lobby's line says when they end and how many days are left, opens 會員,
    /// and a member tool opens without its lock card. Day 2 has no note over the lobby.
    func testMemberOpenBanner() {
        let app = launch(["--member-open", "2"])
        let banner = app.buttons["member-open-banner"]
        XCTAssertTrue(banner.waitForExistence(timeout: 10), "The lobby has the 7 days' line")
        XCTAssertTrue(banner.label.hasPrefix("怪獸會員全開中・"), banner.label)
        XCTAssertTrue(banner.label.contains(" 結束・"), "The end is said with its time: \(banner.label)")
        XCTAssertTrue(banner.label.hasSuffix("還剩 6 天"), banner.label)
        XCTAssertFalse(app.descendants(matching: .any)["member-paywall"].exists, "No paywall during the 7 days")
        capture(app, "member-open-banner")
        XCTAssertFalse(app.descendants(matching: .any)["member-open-note"].firstMatch.exists, "No note on day 2")
        banner.tap()
        XCTAssertTrue(app.buttons["member-buy"].waitForExistence(timeout: 5), "The line opens 會員")
        app.terminate()

        let tool = launch(["--member-open", "2", "--open", "backtest"])
        XCTAssertTrue(tool.buttons["backtest-run"].waitForExistence(timeout: 10), "回測 opens during the 7 days")
        XCTAssertFalse(tool.descendants(matching: .any)["member-lock-backtest"].exists, "with no lock card")
    }

    /// Day 8 (`--member-open 8`): the 7 days are over and no plan is held, so the paywall stands in place of the lobby:
    /// its card, the plans with the buy button, and 帳號與資料 (刪除帳號 must stay within reach, guideline 5.1.1(v)). No
    /// lobby, no 7 days' line, no way to close it.
    func testMemberOpenEndsInThePaywall() {
        let app = launch(["--member-open", "8"])
        let paywall = app.descendants(matching: .any)["member-paywall"].firstMatch
        XCTAssertTrue(paywall.waitForExistence(timeout: 10), "The paywall comes up after day 7")
        XCTAssertTrue(app.descendants(matching: .any)["member-paywall-card"].firstMatch.exists, "with its card")
        XCTAssertTrue(app.buttons["member-buy"].exists, "and the buy button")
        XCTAssertFalse(app.buttons["lobby-find"].exists, "No lobby behind it")
        XCTAssertFalse(app.buttons["member-open-banner"].exists, "No 7 days' line after them")
        XCTAssertFalse(app.descendants(matching: .any)["member-open-note"].firstMatch.exists, "No note: the paywall says it")
        sleep(1); capture(app, "member-paywall")
        let account = app.descendants(matching: .any)["member-paywall-account"].firstMatch
        reveal(app, account)
        XCTAssertTrue(app.descendants(matching: .any)["account-card"].firstMatch.waitForExistence(timeout: 5),
                      "帳號 opens from the paywall (登出, 刪除帳號, 管理訂閱)")
        app.terminate()

        // A screen asked for at launch is not shown either: the paywall stands in place of the whole app.
        let tool = launch(["--member-open", "8", "--open", "backtest"])
        XCTAssertTrue(tool.descendants(matching: .any)["member-paywall"].firstMatch.waitForExistence(timeout: 10),
                      "The paywall, not 回測")
        XCTAssertTrue(tool.buttons["member-buy"].exists)
        XCTAssertFalse(tool.buttons["backtest-run"].exists, "回測's form is not shown")
        XCTAssertFalse(tool.descendants(matching: .any)["member-lock-backtest"].exists, "nor its lock card: the whole app is locked")
        XCTAssertFalse(tool.buttons["lobby-find"].exists, "No lobby")
    }
    /// 組合試算's 基準 is free; 保守, 樂觀 and 壓力測試 are the member's (`MemberFeature.scenarios`). A non-member who
    /// picks one of them sees the lock instead of its figures and can go back to 基準; a member sees every scenario.
    func testScenarioLockInCombo() {
        let lock = "member-lock-scenarios"
        let app = launch(["--open", "tools"])
        openComboResult(app)
        XCTAssertTrue(scenarioHeading(app, "基準情境").waitForExistence(timeout: 5), "A non-member's result opens on 基準")
        XCTAssertFalse(app.descendants(matching: .any)[lock].exists, "基準 is free: no lock on it")
        reveal(app, app.buttons["壓力測試"])
        XCTAssertTrue(app.descendants(matching: .any)[lock].waitForExistence(timeout: 5), "Another scenario shows the lock")
        XCTAssertFalse(scenarioHeading(app, "壓力測試").exists, "and not that scenario's figures")
        sleep(1); capture(app, "combo-scenario-locked")
        reveal(app, scenarioChip(app, "基準"))
        XCTAssertTrue(scenarioHeading(app, "基準情境").waitForExistence(timeout: 5), "基準 is still there to go back to")
        XCTAssertFalse(app.descendants(matching: .any)[lock].exists, "Back on 基準 the lock is gone")
        app.terminate()

        let member = launch(["--demo-member", "--open", "tools"])
        openComboResult(member)
        XCTAssertTrue(scenarioHeading(member, "基準情境").waitForExistence(timeout: 5), "A member's result opens on 基準 too")
        reveal(member, member.buttons["壓力測試"])
        XCTAssertTrue(scenarioHeading(member, "壓力測試").waitForExistence(timeout: 5), "A member sees 壓力測試's figures")
        XCTAssertFalse(member.descendants(matching: .any)[lock].exists, "A member sees no lock")
        reveal(member, scenarioChip(member, "保守"))
        XCTAssertTrue(scenarioHeading(member, "保守情境").waitForExistence(timeout: 5), "and 保守's")
        XCTAssertFalse(member.descendants(matching: .any)[lock].exists)
        sleep(1); capture(member, "combo-scenario-member")
    }
    /// A5. A scenario picked in 試算設定 is the one 試算結果 opens on. For a non-member 保守 and 樂觀 wear the crown
    /// there, and picking one leads to its lock card, never to 基準's figures passed off as the answer; a member gets
    /// the scenario's own figures and sees no crown.
    func testScenarioPickedInSettingsOpensOnIt() {
        let lock = "member-lock-scenarios", crown = "怪獸會員專屬"
        let app = launch(["--open", "tools"])
        openComboSettings(app)
        let picked = app.buttons["combo-scenario-conservative"]
        reveal(app, picked)
        XCTAssertEqual(picked.value as? String, crown, "保守 is marked as the member's in the settings")
        XCTAssertEqual(app.buttons["combo-scenario-optimistic"].value as? String, crown)
        XCTAssertNotEqual(app.buttons["combo-scenario-base"].value as? String, crown, "基準 is free")
        sleep(1); capture(app, "combo-settings-crowns")
        reveal(app, app.buttons["combo-run"])
        XCTAssertTrue(app.navigationBars["試算結果"].waitForExistence(timeout: 5), "試算結果 opens")
        XCTAssertTrue(app.descendants(matching: .any)[lock].waitForExistence(timeout: 5), "保守 was picked: its lock card is what opens")
        XCTAssertFalse(scenarioHeading(app, "保守情境").exists, "and not its figures")
        XCTAssertTrue(app.staticTexts["示意畫面，非真實資料"].exists, "The lock card says the preview is a sample")
        XCTAssertEqual(app.buttons["壓力測試"].value as? String, crown, "The result's chips are marked too")
        sleep(1); capture(app, "combo-scenario-picked-locked")
        reveal(app, scenarioChip(app, "基準"))
        XCTAssertTrue(scenarioHeading(app, "基準情境").waitForExistence(timeout: 5), "基準 is a tap away")
        XCTAssertFalse(app.descendants(matching: .any)[lock].exists)
        app.terminate()

        let member = launch(["--demo-member", "--open", "tools"])
        openComboSettings(member)
        let choice = member.buttons["combo-scenario-conservative"]
        reveal(member, choice)
        XCTAssertNotEqual(choice.value as? String, crown, "A member sees no crown")
        reveal(member, member.buttons["combo-run"])
        XCTAssertTrue(scenarioHeading(member, "保守情境").waitForExistence(timeout: 5), "A member lands on 保守's figures")
        XCTAssertFalse(member.descendants(matching: .any)[lock].exists)
        XCTAssertNotEqual(member.buttons["壓力測試"].value as? String, crown)
    }
    /// App Review's pictures of the plans (native-ui.yml: review-member-ai, review-member-ai-yearly, review-member-pocket
    /// for 怪獸會員（月繳）, and store-member, which is also 怪獸會員（年繳）'s) are a plain launch and a screenshot, with no
    /// scrolling: the plan cards being sold must be on screen there, above the main button's block
    /// (PRODUCTION_CHECKLIST.md §6 step 5.4, §I steps 5 and 5a).
    func testStorePicturesShowThePlanCards() {
        let launches: [(arguments: [String], cards: [String])] = [
            (["--demo-ai-plan", "--demo-monthly", "--open", "memberAI"], ["member-plan-pocket", "member-plan-ai"]),
            (["--demo-ai-plan", "--open", "memberAI"], ["member-plan-pocket", "member-plan-ai"]),
            (["--open", "member"], ["member-plan-pocket"]),
            (["--demo-monthly", "--open", "member"], ["member-plan-pocket"]),
            // 新訂戶第一個月 (使用者 2026-12-13): the monthly cards with the screenshots' offer (`--demo-intro`).
            (["--demo-intro", "--demo-ai-plan", "--demo-monthly", "--open", "memberAI"], ["member-plan-pocket", "member-plan-ai"]),
        ]
        for (arguments, cards) in launches {
            let app = launch(["--quiet-toasts", "--demo-store"] + arguments)
            let buy = app.buttons["member-buy"]
            XCTAssertTrue(buy.waitForExistence(timeout: 10), "\(arguments): 會員 opens")
            // The page moves the plans up a moment after it appears; the CI pictures wait six seconds.
            sleep(2)
            for id in cards {
                let card = app.buttons[id]
                XCTAssertTrue(card.exists, "\(arguments): \(id) is on the page")
                XCTAssertGreaterThan(card.frame.minY, 0, "\(arguments): \(id) is not above the screen")
                XCTAssertLessThanOrEqual(card.frame.maxY, buy.frame.minY, "\(arguments): \(id) is not under the main button's block")
                XCTAssertTrue(card.isHittable, "\(arguments): \(id) can be tapped where it is")
            }
            // The button says the offer only where one is shown; everywhere else exactly as before.
            if arguments.contains("--demo-intro") {
                XCTAssertTrue(buy.label.contains("第一個月 NT$195"), "\(arguments): the button names the first month (\(buy.label))")
                XCTAssertTrue(app.staticTexts["member-renews"].label.contains("之後每月 NT$390"), "\(arguments): the renewal price is beside it")
                XCTAssertTrue(app.buttons["member-period-monthly"].label.contains("首月半價"),
                              "\(arguments): 月繳 carries the hint (\(app.buttons["member-period-monthly"].label))")
            } else {
                XCTAssertFalse(buy.label.contains("第一個月"), "\(arguments): no offer without one (\(buy.label))")
                XCTAssertFalse(app.buttons["member-period-monthly"].label.contains("首月"), "\(arguments): 月繳 has no hint without an offer")
            }
            let name = (arguments.last ?? "") + (arguments.contains("--demo-monthly") ? "-monthly" : "")
                + (arguments.contains("--demo-intro") ? "-intro" : "")
            capture(app, "member-plans-\(name)")
            app.terminate()
        }
    }

    /// App Review readiness (guideline 2.1): nothing on screen only says that it is coming or under development, and
    /// no button is there that can never be pressed. The paywall lists the two plans there are.
    func testNoUpcomingContentIsShown() {
        let soon = NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@ OR label CONTAINS %@", "即將推出", "開發中", "待串接")
        let paywall = launch(["--open", "member"])
        XCTAssertTrue(paywall.buttons["member-plan-pocket"].waitForExistence(timeout: 10), "會員 opens")
        // 2026-12-08 (3 days, then the paywall): there is no free plan, neither a card, a column nor a line.
        XCTAssertTrue(paywall.descendants(matching: .any)["member-compare"].exists)
        XCTAssertFalse(paywall.buttons["member-plan-free"].exists)
        XCTAssertFalse(paywall.descendants(matching: .any)["member-free-line"].exists, "No line about a free version")
        XCTAssertFalse(paywall.descendants(matching: .any)["member-plan-ai"].exists, "會員＋AI is not offered and not shown")
        XCTAssertEqual(paywall.descendants(matching: .any).matching(soon).count, 0)
        XCTAssertEqual(paywall.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "會員＋AI", "AI 問答")).count, 0)
        XCTAssertTrue(paywall.buttons["member-buy"].exists, "The buy button is still there under the two plans")
        sleep(1); capture(paywall, "member-two-plans")
        paywall.terminate()

        let backup = launch(["--open", "backup"])
        XCTAssertTrue(backup.navigationBars["備份與雲端"].waitForExistence(timeout: 10), "備份 opens")
        XCTAssertTrue(backup.staticTexts["復原副本"].exists, "What works is still there")
        XCTAssertFalse(backup.staticTexts["券商連結設定"].exists, "Broker linking is not built: its section is not shown")
        XCTAssertFalse(backup.descendants(matching: .any)["backup-broker-link"].exists)
        XCTAssertEqual(backup.descendants(matching: .any).matching(soon).count, 0)
        let subtitle = backup.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "到價提醒", "成分股紀錄")).firstMatch
        XCTAssertTrue(subtitle.exists, "The backup's description names 到價提醒 and 成分股紀錄")
        sleep(1); capture(backup, "backup-no-broker-link")
        backup.terminate()

        let sources = launch(["--open", "sources"])
        XCTAssertTrue(sources.navigationBars["資料更新"].waitForExistence(timeout: 10), "資料更新 opens")
        XCTAssertTrue(sources.staticTexts["ETF 成分股"].exists)
        sources.swipeUp()
        XCTAssertFalse(sources.staticTexts["外部整合"].exists, "The row with a dead 連結帳戶 button is not shown")
        XCTAssertFalse(sources.buttons["連結帳戶"].exists)
        XCTAssertEqual(sources.descendants(matching: .any).matching(soon).count, 0)
        sleep(1); capture(sources, "sources-no-external")
    }
    /// 工具箱's 金幣商店 tile opens the shop (two taps from the lobby: 工具, then the tile), and 會員's 價值分析 opens
    /// its page to choose a fund (`--open valueAnalysis`).
    func testCoinShopTileAndValueAnalysisOpen() {
        let app = launch(["--open", "tools"])
        let tile = app.buttons["tool-coin-shop"]
        XCTAssertTrue(tile.waitForExistence(timeout: 10), "工具箱 has 金幣商店")
        reveal(app, tile)
        XCTAssertTrue(app.descendants(matching: .any)["shop-balance"].waitForExistence(timeout: 5), "金幣商店 opens with the balance")
        sleep(1); capture(app, "coin-shop")
        app.terminate()

        let value = launch(["--open", "valueAnalysis"])
        XCTAssertTrue(value.buttons["value-pick-other"].waitForExistence(timeout: 10), "價值分析 offers the whole ETF list")
        value.terminate()
    }
    /// 持有明細's 「查看全部」 opens the holding's 配息紀錄 through the shared route (`--open holdingDividends`).
    func testHoldingDividendsOpens() {
        let app = launch(["--demo-held", "--open", "holdingDividends"])
        XCTAssertTrue(app.navigationBars["配息紀錄"].waitForExistence(timeout: 10), "配息紀錄 opens over 持有明細")
        XCTAssertTrue(app.buttons["holding-dividends-add"].waitForExistence(timeout: 5), "The demo holding is found, with a way to add a record")
    }
    /// 工具 → ETF 組合試算 → 設定試算: on 試算設定.
    private func openComboSettings(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(app.buttons["tool-combo"].waitForExistence(timeout: 10), "工具 has ETF 組合試算", file: file, line: line)
        reveal(app, app.buttons["tool-combo"], file: file, line: line)
        XCTAssertTrue(app.buttons["combo-settings"].waitForExistence(timeout: 5), "組合試算 opens", file: file, line: line)
        reveal(app, app.buttons["combo-settings"], file: file, line: line)
        XCTAssertTrue(app.textFields["combo-monthly"].waitForExistence(timeout: 5), "試算設定 opens", file: file, line: line)
    }
    /// 工具 → ETF 組合試算 → 設定試算 → 開始試算: on 試算結果, as `testDiscoverIsETFOnlyAndComboRuns` gets there.
    private func openComboResult(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        openComboSettings(app, file: file, line: line)
        reveal(app, app.buttons["combo-run"], file: file, line: line)
        XCTAssertTrue(app.navigationBars["試算結果"].waitForExistence(timeout: 5), "試算結果 opens", file: file, line: line)
    }
    /// The line above the figures on 試算結果 that names the scenario they are for: 「基準情境・…」, 「壓力測試・…」.
    private func scenarioHeading(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", name + "・")).firstMatch
    }
    /// A chip of 情境切換. Its label is the scenario's name followed by its rate.
    private func scenarioChip(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }
    private func waitForValue(_ element: XCUIElement, _ value: String, file: StaticString = #filePath, line: UInt = #line) {
        let found = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", value), object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [found], timeout: 5), .completed, "Expected \(value), got \(element.exists ? String(describing: element.value) : "nothing")", file: file, line: line)
    }

    // MARK: App 上鎖 (docs/superpowers/specs/2026-11-22-app-lock-design.md)

    /// Types a passcode on the lock's number pad (the lock screen's, or the settings sheet's).
    private func typePasscode(_ app: XCUIApplication, _ code: String, file: StaticString = #filePath, line: UInt = #line) {
        for digit in code {
            let key = app.buttons["lock-key-\(digit)"]
            XCTAssertTrue(key.waitForExistence(timeout: 5), "lock-key-\(digit) is on the pad", file: file, line: line)
            key.tap()
        }
    }

    /// `--lock`: the lock is on with 123456 and no Face ID. A wrong code keeps it locked; 123456 opens the lobby.
    func testAppLockWithPasscode() {
        let app = launch(["--lock"])
        let screen = app.descendants(matching: .any)["lock-screen"]
        XCTAssertTrue(screen.waitForExistence(timeout: 10), "With the lock on, the app opens on the lock screen")
        XCTAssertFalse(app.buttons["lobby-find"].exists, "The lobby is not built behind it")
        XCTAssertTrue(app.buttons["lock-forgot"].exists, "忘記密碼 is offered")
        XCTAssertFalse(app.buttons["lock-faceid"].exists, "No Face ID in UI tests")
        sleep(1); capture(app, "lock-screen")
        typePasscode(app, "000000")
        XCTAssertTrue(app.staticTexts["密碼錯誤"].waitForExistence(timeout: 5), "A wrong code says so")
        XCTAssertTrue(screen.exists, "and stays locked")
        XCTAssertFalse(app.buttons["lobby-find"].exists)
        typePasscode(app, "123456")
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "123456 opens the lobby")
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: screen)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 5), .completed, "The lock screen has gone")
    }

    /// 設定 › 隱私與安全: 「App 上鎖」 is off; turning it on asks for a new code twice, and then it reads on.
    func testTurnOnLock() {
        let app = launch(["--open", "privacy"])
        let toggle = app.switches["lock-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "隱私與安全 has 「App 上鎖」")
        // The card is where 「目前未提供 App 內上鎖」 was, below the crash-report card: scrolled into view.
        for _ in 0..<6 where !(toggle.exists && toggle.isHittable) { app.swipeUp() }
        XCTAssertEqual(toggle.value as? String, "0", "Off by default")
        XCTAssertFalse(app.buttons["lock-change"].exists, "No 變更密碼 before a passcode is set")
        sleep(1); capture(app, "lock-settings-off")
        let knob = toggle.switches.firstMatch
        if knob.exists { knob.tap() } else { toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        let prompt = app.staticTexts["設定 6 位數的 App 密碼"]
        // A slow simulator sometimes drops the tap on the knob; the switch's right end turns it on as well.
        if !prompt.waitForExistence(timeout: 5) { toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap() }
        XCTAssertTrue(prompt.waitForExistence(timeout: 5), "Turning it on asks for a new code")
        typePasscode(app, "246810")
        XCTAssertTrue(app.staticTexts["再輸入一次"].waitForExistence(timeout: 5), "then for the same code again")
        typePasscode(app, "246810")
        waitForValue(toggle, "1")
        XCTAssertTrue(app.buttons["lock-change"].waitForExistence(timeout: 5), "變更密碼 shows once a passcode is set")
        XCTAssertFalse(app.switches["lock-faceid-toggle"].exists, "No Face ID toggle without Face ID")
        sleep(1); capture(app, "lock-settings-on")
    }

    /// `--lock --lock-pattern`: the lock screen asks for the 圖案密碼 (0-1-2-5-8) first. A line through three dots
    /// is not a try; 「改用密碼」 brings the number pad back, and 123456 opens the lobby.
    func testAppLockWithPattern() {
        let app = launch(["--lock", "--lock-pattern"])
        let pad = app.descendants(matching: .any)["lock-pattern-pad"]
        XCTAssertTrue(pad.waitForExistence(timeout: 10), "With a pattern set, the lock screen shows the dots")
        XCTAssertFalse(app.buttons["lock-key-1"].exists, "and not the number pad")
        sleep(1); capture(app, "lock-pattern")
        // The top row, left to right: three dots, the middle one taken in on the way.
        let start = pad.coordinate(withNormalizedOffset: CGVector(dx: 1.0 / 6, dy: 1.0 / 6))
        start.press(forDuration: 0.2, thenDragTo: pad.coordinate(withNormalizedOffset: CGVector(dx: 5.0 / 6, dy: 1.0 / 6)))
        XCTAssertTrue(app.staticTexts["至少要連 4 個點"].waitForExistence(timeout: 5), "Three dots are too few")
        let other = app.buttons["lock-switch-method"]
        XCTAssertTrue(other.exists, "「改用密碼」 is offered")
        other.tap()
        typePasscode(app, "123456")
        XCTAssertTrue(app.buttons["lobby-find"].waitForExistence(timeout: 10), "The passcode still opens the lobby")
    }

    /// 設定 › 快速登入: App 上鎖 first; once it is on, 圖案密碼 asks for the passcode and then for a pattern.
    func testQuickLoginSettings() {
        let app = launch(["--open", "quickLogin"])
        let toggle = app.switches["lock-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "設定 › 快速登入 opens with App 上鎖 on it")
        XCTAssertTrue(app.staticTexts["請先開啟「App 上鎖」並設定 6 位數密碼。"].exists, "It asks for App 上鎖 first")
        XCTAssertFalse(app.switches["lock-pattern-toggle"].exists)
        let knob = toggle.switches.firstMatch
        if knob.exists { knob.tap() } else { toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        let prompt = app.staticTexts["設定 6 位數的 App 密碼"]
        if !prompt.waitForExistence(timeout: 5) { toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap() }
        XCTAssertTrue(prompt.waitForExistence(timeout: 5))
        typePasscode(app, "246810")
        XCTAssertTrue(app.staticTexts["再輸入一次"].waitForExistence(timeout: 5))
        typePasscode(app, "246810")
        let pattern = app.switches["lock-pattern-toggle"]
        XCTAssertTrue(pattern.waitForExistence(timeout: 5), "圖案密碼 shows once the lock is on")
        for _ in 0..<6 where !pattern.isHittable { app.swipeUp() }
        sleep(1); capture(app, "quick-login-settings")
        let patternKnob = pattern.switches.firstMatch
        if patternKnob.exists { patternKnob.tap() } else { pattern.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        let current = app.staticTexts["輸入目前的 6 位數密碼"]
        if !current.waitForExistence(timeout: 5) { pattern.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap() }
        XCTAssertTrue(current.waitForExistence(timeout: 5), "Setting a pattern asks for the passcode first")
        typePasscode(app, "246810")
        XCTAssertTrue(app.staticTexts["畫出新的圖案密碼"].waitForExistence(timeout: 5), "then for the pattern")
        sleep(1); capture(app, "quick-login-pattern-setup")
    }

    /// 設定 › 隱私與安全: 「傳送匿名使用統計」 is on by default and says in one line what it sends. (Nothing is sent under
    /// --ui-testing; the events themselves are unit tested.)
    func testUsageStatsSwitch() {
        let app = launch(["--open", "privacy"])
        let toggle = app.switches["usage-stats-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "隱私與安全 has 「傳送匿名使用統計」")
        for _ in 0..<6 where !(toggle.exists && toggle.isHittable) { app.swipeUp() }
        XCTAssertEqual(toggle.value as? String, "1", "On by default")
        XCTAssertTrue(app.staticTexts["只傳匿名安裝碼、平台、App 版本、地區與開啟時間，每天最多一次；持股、金額與交易紀錄不會放進使用統計，也不會和你的帳號連結。"].exists, "It says what is sent")
        sleep(1); capture(app, "usage-stats-settings")
    }
}
