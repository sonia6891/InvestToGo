import XCTest
@testable import ETFToGo

/// 「打開我的券商」 (使用者 2026-12-07): the broker list, the page each one opens, the remembered choice, and THE RULE in
/// App/Lobby/BrokerLink.swift — it only opens the person's own broker app, never ranks one, never says 「推薦」.
final class BrokerLinkTests: XCTestCase {
    private func suite() throws -> UserDefaults {
        let name = "BrokerLinkTests-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }

    func testEveryAppStoreIDIsDigitsOnly() {
        XCTAssertFalse(BrokerApps.all.isEmpty)
        for broker in BrokerApps.all {
            XCTAssertFalse(broker.appStoreID.isEmpty, broker.name)
            XCTAssertTrue(broker.appStoreID.allSatisfy { $0.isASCII && $0.isNumber }, "\(broker.name): \(broker.appStoreID)")
        }
        XCTAssertEqual(Set(BrokerApps.all.map(\.appStoreID)).count, BrokerApps.all.count, "no app is listed twice")
    }

    /// Each opens its Taiwan App Store page and nothing else: no fund, no amount, no query, no fragment.
    func testEveryURLIsTheAppsTaiwanStorePageAndCarriesNothing() throws {
        for broker in BrokerApps.all {
            let url = try XCTUnwrap(broker.url, broker.name)
            XCTAssertEqual(url.scheme, "https", broker.name)
            XCTAssertEqual(url.host, "apps.apple.com", broker.name)
            XCTAssertEqual(url.path, "/tw/app/id\(broker.appStoreID)", broker.name)
            XCTAssertNil(url.query, broker.name)
            XCTAssertNil(url.fragment, broker.name)
            XCTAssertEqual(url.absoluteString, "https://apps.apple.com/tw/app/id\(broker.appStoreID)")
        }
    }

    func testNamesAndKeysAreUnique() {
        let all = BrokerApps.all
        XCTAssertEqual(Set(all.map(\.name)).count, all.count, "names are unique")
        XCTAssertEqual(Set(all.map(\.key)).count, all.count, "keys are unique")
        XCTAssertEqual(Set(all.map(\.pinyin)).count, all.count, "the order never depends on ties")
        for broker in all {
            // The key goes into UserDefaults and into `broker-pick-<key>`.
            XCTAssertTrue(broker.key.allSatisfy { $0.isASCII && ($0.isLowercase || $0.isNumber || $0 == "-") }, broker.key)
            XCTAssertFalse(broker.name.isEmpty); XCTAssertFalse(broker.app.isEmpty)
        }
    }

    /// Alphabetical by the name's Hanyu Pinyin, so no broker (口袋證券 included) comes first on purpose.
    func testTheListIsInPinyinOrderAndNotLedByAnyChoice() {
        let keys = BrokerApps.all.map(\.pinyin)
        XCTAssertEqual(keys, keys.sorted())
        for key in keys { XCTAssertTrue(key.allSatisfy { $0.isASCII && $0.isLowercase }, key) }
        XCTAssertEqual(BrokerApps.all.first?.name, "第一金證券")
        XCTAssertNotEqual(BrokerApps.all.first?.key, "pocket", "口袋證券 is not put first")
        XCTAssertNotNil(BrokerApps.broker("pocket"), "口袋證券 is listed, in its alphabetical place")
    }

    func testTheRememberedChoiceRoundTrips() throws {
        let defaults = try suite()
        XCTAssertNil(BrokerApps.chosen(in: defaults), "nothing remembered on a fresh install")
        for broker in BrokerApps.all {
            BrokerApps.remember(broker, in: defaults)
            XCTAssertEqual(defaults.string(forKey: BrokerApps.chosenKey), broker.key)
            XCTAssertEqual(BrokerApps.chosen(in: defaults), broker)
        }
    }

    /// A picked broker is remembered; 「其他（不記住）」 only closes: it remembers nothing on a first tap and leaves a
    /// remembered broker as it was after 換一家券商.
    func testOtherOnlyClosesAndKeepsWhatWasRemembered() throws {
        let defaults = try suite()
        BrokerApps.picked(nil, in: defaults)
        XCTAssertNil(defaults.object(forKey: BrokerApps.chosenKey), "其他 on a first tap remembers nothing")
        let cathay = try XCTUnwrap(BrokerApps.broker("cathay"))
        BrokerApps.picked(cathay, in: defaults)
        XCTAssertEqual(BrokerApps.chosen(in: defaults), cathay)
        BrokerApps.picked(nil, in: defaults)
        XCTAssertEqual(BrokerApps.chosen(in: defaults), cathay, "其他 leaves the remembered broker as it was")
    }

    /// The first tap asks; later taps open the remembered broker; a key this build does not know asks again.
    func testATapAsksFirstThenOpensTheRememberedBroker() throws {
        XCTAssertEqual(BrokerApps.tap(chosen: ""), .pick)
        XCTAssertEqual(BrokerApps.tap(chosen: "no-such-broker"), .pick)
        let cathay = try XCTUnwrap(BrokerApps.broker("cathay")?.url)
        XCTAssertEqual(BrokerApps.tap(chosen: "cathay"), .open(cathay))
        let pocket = try XCTUnwrap(URL(string: "https://apps.apple.com/tw/app/id1606477393"))
        XCTAssertEqual(BrokerApps.tap(chosen: "pocket"), .open(pocket))
    }

    /// THE RULE: nothing the feature shows recommends, and nothing it shows speaks of placing an order for the person.
    func testNoWordNearTheButtonRecommends() {
        for words in BrokerApps.shownWords {
            for word in ["推薦", "建議", "必買", "最好", "首選", "適合"] { XCTAssertFalse(words.contains(word), "\(words): \(word)") }
        }
        XCTAssertEqual(BrokerApps.buttonTitle, "打開我的券商")
        XCTAssertEqual(BrokerApps.pickerTitle, "你用哪一家券商？")
        XCTAssertEqual(BrokerApps.otherTitle, "其他（不記住）")
        XCTAssertTrue(BrokerApps.pickerNote.contains("不會幫你下單"), "the picker says it never orders")
    }

    /// `--ui-testing --reset` starts with no broker remembered; without both arguments nothing is touched.
    func testResetForgetsOnlyInUITests() throws {
        let defaults = try suite()
        defaults.set("cathay", forKey: BrokerApps.chosenKey)
        BrokerApps.reset(["--reset"], defaults: defaults)
        XCTAssertEqual(defaults.string(forKey: BrokerApps.chosenKey), "cathay")
        BrokerApps.reset(["--ui-testing", "--reset"], defaults: defaults)
        XCTAssertNil(defaults.object(forKey: BrokerApps.chosenKey))
    }

    /// The choice travels with the account like the other settings the person makes (`SyncSettings.all`), and
    /// 帳號與同步's 會同步的資料 says so (AccountView).
    func testTheChoiceIsASyncedSetting() {
        XCTAssertTrue(SyncSettings.all.contains { $0.key == BrokerApps.chosenKey })
        XCTAssertFalse(SyncSettings.neverSynced.contains(BrokerApps.chosenKey))
    }
}
