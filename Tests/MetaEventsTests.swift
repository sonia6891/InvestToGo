import XCTest
@testable import ETFToGo

/// Meta App Events: `Subscribe` is sent by hand from `MembershipStore.purchase` and 完成教學 once for the first
/// record, and Meta is off without an app id and client token, in UI tests and under XCTest.
/// Everything here is the pure seam; the SDK itself is never started by these tests.
final class MetaEventsTests: XCTestCase {
    private func make(_ appID: String?, _ clientToken: String? = "client-token", arguments: [String] = [], environment: [String: String] = [:]) -> MetaEventsConfig? {
        MetaEventsConfig.make(appID: appID, clientToken: clientToken, arguments: arguments, environment: environment)
    }

    func testMissingOrBlankValuesGiveNoConfig() {
        for appID in [nil, "", " ", "  \n\t "] as [String?] {
            XCTAssertNil(make(appID), "app id \(String(describing: appID)) must leave Meta off")
        }
        for token in [nil, "", " "] as [String?] {
            XCTAssertNil(make("1234567890", token), "client token \(String(describing: token)) must leave Meta off")
        }
    }

    func testUnexpandedBuildSettingGivesNoConfig() {
        // An Info.plist whose $(META_APP_ID) was never substituted is not an app id.
        XCTAssertNil(make("$(META_APP_ID)"))
        XCTAssertNil(make("not an app id"))
    }

    func testValidValuesGiveConfigWithNothingElseOn() throws {
        let config = try XCTUnwrap(make("123456789012345"))
        XCTAssertEqual(config.appID, "123456789012345")
        XCTAssertEqual(config.clientToken, "client-token")
        XCTAssertTrue(config.autoLogAppEventsEnabled, "installs, launches and purchases go to Meta so the install ads can learn")
        XCTAssertFalse(config.advertiserIDCollectionEnabled, "no advertiser id is collected (no ATT prompt)")
    }

    func testSurroundingWhitespaceIsTrimmed() throws {
        let config = try XCTUnwrap(make(" 1234567890 ", " token "))
        XCTAssertEqual(config.appID, "1234567890")
        XCTAssertEqual(config.clientToken, "token")
    }

    func testUITestingAndXCTestGiveNoConfig() {
        XCTAssertNil(make("1234567890", arguments: ["--ui-testing"]))
        XCTAssertNil(make("1234567890", environment: ["XCTestConfigurationFilePath": "/tmp/x.xctestconfiguration"]))
    }

    func testSubscribeCarriesTheProductIDSoMetaCountsThePurchaseOnce() {
        // fb_content_id is the id key the SDK's own purchase event carries and its default dedupe key.
        XCTAssertEqual(MetaEventValues.subscribe(currency: "TWD", productID: "etftogo.member.yearly"),
                       ["fb_currency": "TWD", "fb_content_id": "etftogo.member.yearly"])
    }

    func testFirstRecordIsClaimedOncePerInstall() throws {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: "MetaEventsTests-\(UUID().uuidString)"))
        XCTAssertTrue(MetaEventValues.claimFirstRecord(defaults))
        XCTAssertFalse(MetaEventValues.claimFirstRecord(defaults), "a second record never sends it again")
        XCTAssertFalse(MetaEventValues.claimFirstRecord(defaults))
        XCTAssertEqual(MetaEventValues.firstRecord, ["fb_content_id": "first_record", "fb_success": "1"])
    }
}
