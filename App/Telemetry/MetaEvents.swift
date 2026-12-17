import FacebookCore
import Foundation
import UIKit

/// Meta (Facebook) App Events, as in 喵的，又要上班了: the SDK logs installs, launches and in-app purchases
/// automatically (the owner, 2026-11-11: without them Meta's install ads never leave 學習中), `Subscribe` is
/// sent by hand when a membership purchase succeeds (`MembershipStore.purchase`) — renewals, restores and
/// entitlement syncs never send it — and 完成教學 once, when the user saves a first record (`firstRecord`).
/// Apple's anonymous ad report (SKAdNetwork) is left to the SDK: `FacebookSKAdNetworkReportEnabled` is not set, so it
/// is on (the SDK's default, `Settings.isSKAdNetworkReportEnabled`) and the SDK sets the conversion value from the
/// schema in Meta's Events Manager. No advertiser id is collected, so there is no ATT prompt. Off without an app id (the TestFlight workflow fills it from
/// the repository's META_APP_ID; Debug and CI builds leave it empty), in UI tests and under XCTest, exactly as `CrashReporting` is without
/// a DSN.
enum MetaEvents {
    private static let lock = NSLock()
    private static var started = false

    /// Called once from `ETFToGoApp.init`. The app id and client token come from Info.plist `FacebookAppID` /
    /// `FacebookClientToken` (build settings `META_APP_ID` / `META_CLIENT_TOKEN` in project.yml, filled in
    /// once the Meta app exists).
    static func start(bundle: Bundle = .main, process: ProcessInfo = .processInfo) {
        guard let config = MetaEventsConfig.make(appID: bundle.object(forInfoDictionaryKey: "FacebookAppID") as? String,
                                                 clientToken: bundle.object(forInfoDictionaryKey: "FacebookClientToken") as? String,
                                                 arguments: process.arguments, environment: process.environment) else { return }
        lock.lock(); defer { lock.unlock() }
        guard !started else { return }
        Settings.shared.appID = config.appID
        Settings.shared.clientToken = config.clientToken
        Settings.shared.isAutoLogAppEventsEnabled = config.autoLogAppEventsEnabled
        Settings.shared.isAdvertiserIDCollectionEnabled = config.advertiserIDCollectionEnabled
        ApplicationDelegate.shared.application(UIApplication.shared, didFinishLaunchingWithOptions: nil)
        started = true
    }

    /// A membership purchase has succeeded: StoreKit verified the transaction in `MembershipStore.purchase`.
    /// `price`, `currency` and `productID` are the App Store's own, read off the purchased product. Does nothing
    /// while Meta is off.
    ///
    /// The SDK also logs this purchase by itself (auto-logging is on). The product id goes along as `fb_content_id`,
    /// the key the SDK's own purchase event carries, so Meta can pair the two and count the purchase once: the SDK
    /// (19.0.1, `IAPDedupeProcessor`) treats a hand-sent `Subscribe` as the same purchase when the name, value,
    /// currency and one id key (`fb_content_id` by default, `FBSDKAppEventsConfiguration`) match within 60 seconds.
    static func subscribe(price: Decimal, currency: String, productID: String) {
        lock.lock(); let send = started; lock.unlock()
        guard send else { return }
        AppEvents.shared.logEvent(.subscribe, valueToSum: NSDecimalNumber(decimal: price).doubleValue,
                                  parameters: parameters(MetaEventValues.subscribe(currency: currency, productID: productID)))
    }

    /// The user has saved their first record on this phone: a buy (新增持有, 記一筆定投, 新增交易紀錄) or a dividend
    /// (記一筆配息). Sent once per install as Meta's standard 完成教學 event (`fb_mobile_tutorial_completion`), so an
    /// install ad can later learn from people who actually start using the app, not only from installs. Later records,
    /// edits, imports and cloud restores never send it. Does nothing while Meta is off.
    static func firstRecord(defaults: UserDefaults = .standard) {
        lock.lock(); let send = started; lock.unlock()
        guard send, MetaEventValues.claimFirstRecord(defaults) else { return }
        AppEvents.shared.logEvent(.completedTutorial, parameters: parameters(MetaEventValues.firstRecord))
    }

    private static func parameters(_ values: [String: String]) -> [AppEvents.ParameterName: Any] {
        var out: [AppEvents.ParameterName: Any] = [:]
        for (key, value) in values { out[AppEvents.ParameterName(key)] = value }
        return out
    }
}

/// What the hand-sent events carry, as plain strings so tests read them without the SDK.
enum MetaEventValues {
    /// The flag that keeps 記下第一筆 to one event per install.
    static let firstRecordKey = "meta-first-record-sent-v1"
    /// `fb_content_id` names what was done; `fb_success` 1 is Meta's way of saying it finished.
    static let firstRecord: [String: String] = ["fb_content_id": "first_record", "fb_success": "1"]

    static func subscribe(currency: String, productID: String) -> [String: String] {
        ["fb_currency": currency, "fb_content_id": productID]
    }

    /// True the first time only: the flag is set as it is claimed.
    static func claimFirstRecord(_ defaults: UserDefaults) -> Bool {
        guard !defaults.bool(forKey: firstRecordKey) else { return false }
        defaults.set(true, forKey: firstRecordKey)
        return true
    }
}

/// The values Meta starts with, as plain values so tests read them without the SDK.
struct MetaEventsConfig: Equatable {
    var appID: String
    var clientToken: String
    /// The SDK's automatic events (installs, launches, in-app purchases) are on, so Meta's install ads can learn.
    var autoLogAppEventsEnabled = true
    /// No advertiser id is collected, so nothing asks for tracking permission.
    var advertiserIDCollectionEnabled = false

    /// nil (Meta stays off) when either value is missing or blank, the app id is not the numeric id Meta
    /// issues (an unexpanded `$(META_APP_ID)` is refused), with `--ui-testing`, or under XCTest.
    static func make(appID: String?, clientToken: String?, arguments: [String], environment: [String: String]) -> MetaEventsConfig? {
        guard let appID = appID?.trimmingCharacters(in: .whitespacesAndNewlines), isAppID(appID),
              let clientToken = clientToken?.trimmingCharacters(in: .whitespacesAndNewlines), !clientToken.isEmpty,
              !arguments.contains("--ui-testing"),
              environment["XCTestConfigurationFilePath"] == nil else { return nil }
        return MetaEventsConfig(appID: appID, clientToken: clientToken)
    }

    /// Meta app ids are decimal digits; anything else is a build setting that was never filled in.
    static func isAppID(_ text: String) -> Bool {
        !text.isEmpty && text.allSatisfy { $0.isASCII && $0.isNumber }
    }
}
