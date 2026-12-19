import XCTest

/// The keys XcodeGen writes into the generated Info.plist (project.yml `INFOPLIST_KEY_*`), and the privacy manifest's
/// account and battle entries. A missing usage description makes iOS end the app the moment the feature asks, so each
/// one the app can trigger is checked here, in the built app (the unit tests run inside it).
final class InfoPlistKeysTests: XCTestCase {
    private func info(_ key: String) -> String? { Bundle.main.object(forInfoDictionaryKey: key) as? String }

    func testTheUsageDescriptionsAreInTheBuiltApp() {
        // 分享 › 儲存影像 for the level-up card and the report card (ShareLink with an image).
        let photos = info("NSPhotoLibraryAddUsageDescription") ?? ""
        XCTAssertFalse(photos.isEmpty, "Saving a shared image to Photos needs NSPhotoLibraryAddUsageDescription")
        XCTAssertTrue(photos.contains("照片"), photos)
        // App 上鎖's Face ID (no space before the name: 「用 Face ID 解鎖存股獸」).
        let faceID = info("NSFaceIDUsageDescription") ?? ""
        XCTAssertTrue(faceID.contains("Face ID") && faceID.contains("存股獸"), faceID)
    }

    func testVoiceEntryCanAskForTheMicrophoneAndSpeechRecognition() {
        // 語音記帳 (App/AI/VoiceRecognizer.swift) asks for both the first time the person taps to speak.
        let microphone = info("NSMicrophoneUsageDescription") ?? ""
        XCTAssertFalse(microphone.isEmpty, "Listening for 語音記帳 needs NSMicrophoneUsageDescription")
        XCTAssertTrue(microphone.contains("語音記帳"), microphone)
        XCTAssertTrue(microphone.contains("問怪獸"), microphone)
        let speech = info("NSSpeechRecognitionUsageDescription") ?? ""
        XCTAssertFalse(speech.isEmpty, "Speech to text for 語音記帳 needs NSSpeechRecognitionUsageDescription")
        XCTAssertTrue(speech.contains("文字"), speech)
    }

    func testFaceToFaceCanAskForBluetooth() {
        // 面對面對戰 (App/Battle/Nearby/BluetoothNearbyLink.swift) asks the first time a room is opened or looked for.
        let bluetooth = info("NSBluetoothAlwaysUsageDescription") ?? ""
        XCTAssertFalse(bluetooth.isEmpty, "面對面對戰 needs NSBluetoothAlwaysUsageDescription")
        XCTAssertTrue(bluetooth.contains("面對面對戰"), bluetooth)
    }

    func testTheAppIsCalledByItsName() {
        XCTAssertEqual(info("CFBundleDisplayName"), "存股獸")
    }

    func testThePrivacyManifestDeclaresTheAccountAndBattleData() throws {
        let url = try XCTUnwrap(Bundle.main.url(forResource: "PrivacyInfo", withExtension: "xcprivacy"), "The manifest ships in the app")
        let plist = try XCTUnwrap(PropertyListSerialization.propertyList(from: Data(contentsOf: url), format: nil) as? [String: Any])
        let types = try XCTUnwrap(plist["NSPrivacyCollectedDataTypes"] as? [[String: Any]])
        var byType: [String: [String: Any]] = [:]
        for entry in types {
            if let type = entry["NSPrivacyCollectedDataType"] as? String { byType[type] = entry }
        }
        // The account (user id, e-mail, the name from Apple or Google), the battle nickname (a user id), and the battle
        // decks and records (gameplay content): linked to the person, for the app's own function, never tracking.
        let linked = ["UserID", "EmailAddress", "Name", "GameplayContent", "OtherFinancialInfo"].map { "NSPrivacyCollectedDataType" + $0 }
        for type in linked {
            let entry = try XCTUnwrap(byType[type], "\(type) is declared")
            XCTAssertEqual(entry["NSPrivacyCollectedDataTypeLinked"] as? Bool, true, type)
            XCTAssertEqual(entry["NSPrivacyCollectedDataTypeTracking"] as? Bool, false, type)
            XCTAssertEqual(entry["NSPrivacyCollectedDataTypePurposes"] as? [String], ["NSPrivacyCollectedDataTypePurposeAppFunctionality"], type)
        }
        XCTAssertEqual(plist["NSPrivacyTracking"] as? Bool, false)
        XCTAssertEqual((plist["NSPrivacyTrackingDomains"] as? [String])?.isEmpty, true)
    }
}
