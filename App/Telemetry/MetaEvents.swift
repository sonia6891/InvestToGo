import FacebookCore
import Foundation
import UIKit

/// Meta (Facebook) App Events: exactly one event, `Subscribe`, sent by hand when a membership purchase
/// succeeds (`MembershipStore.purchase`), with the same spec as the other three apps. Nothing else: the SDK's
/// automatic event logging is off (the Info.plist setting in project.yml, and again here), no advertiser id is
/// collected (so no ATT prompt, as in the other three apps), and this file holds the only call site — renewals,
/// restores and entitlement syncs never send it. Off without an app id (the 存股獸 Meta app does not exist yet,
/// so both build settings are empty), in UI tests and under XCTest, exactly as `CrashReporting` is without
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
    /// `price` and `currency` are the App Store's own, read off the purchased product. Does nothing while
    /// Meta is off.
    static func subscribe(price: Decimal, currency: String) {
        lock.lock(); let send = started; lock.unlock()
        guard send else { return }
        AppEvents.shared.logEvent(.subscribe, valueToSum: NSDecimalNumber(decimal: price).doubleValue,
                                  parameters: [.currency: currency])
    }
}

/// The values Meta starts with, as plain values so tests read them without the SDK.
struct MetaEventsConfig: Equatable {
    var appID: String
    var clientToken: String
    /// The SDK's automatic events (installs, sessions, its own purchase logging) stay off: the `Subscribe`
    /// sent by hand is the only event this app ever sends.
    var autoLogAppEventsEnabled = false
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
