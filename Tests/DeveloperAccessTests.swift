import XCTest
@testable import ETFToGo

/// 開發者帳號: the server's answer, kept per account, sets `MembershipStore.developer` with the developer's switch.
@MainActor final class DeveloperAccessTests: XCTestCase {
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        defaults = UserDefaults(suiteName: "DeveloperAccessTests")
        defaults.removePersistentDomain(forName: "DeveloperAccessTests")
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: "DeveloperAccessTests")
        super.tearDown()
    }

    func testTheKeptAnswerBelongsToOneAccount() {
        XCTAssertTrue(DeveloperAccess.listed(user: "a", kept: "a"))
        XCTAssertFalse(DeveloperAccess.listed(user: "b", kept: "a"), "another account signed in")
        XCTAssertFalse(DeveloperAccess.listed(user: nil, kept: "a"), "signed out")
        XCTAssertFalse(DeveloperAccess.listed(user: "", kept: ""))
        XCTAssertFalse(DeveloperAccess.listed(user: "a", kept: nil))
    }

    func testTheServersAnswerIsABareBoolean() throws {
        XCTAssertTrue(try DeveloperAccess.answer(Data("true".utf8)))
        XCTAssertFalse(try DeveloperAccess.answer(Data("false".utf8)))
        XCTAssertThrowsError(try DeveloperAccess.answer(Data("{\"message\":\"x\"}".utf8)))
        XCTAssertThrowsError(try DeveloperAccess.answer(Data()))
    }

    func testTheSwitchAndTheListTogetherMakeTheDeveloper() {
        let membership = MembershipStore(memberOpen: MemberOpenDays(vault: MemoryMemberOpenVault(), now: { Date() }))
        defaults.set("user-1", forKey: DeveloperAccess.listedKey)
        let access = DeveloperAccess(defaults: defaults, membership: membership, enabled: true)
        XCTAssertTrue(access.on, "on by default")
        access.load(user: "user-1")
        XCTAssertTrue(access.listed)
        XCTAssertTrue(membership.developer)
        access.on = false
        XCTAssertFalse(membership.developer, "switched off: as anyone else")
        XCTAssertEqual(defaults.object(forKey: DeveloperAccess.onKey) as? Bool, false, "the switch is kept")
        access.on = true
        access.load(user: "user-2")
        XCTAssertFalse(membership.developer, "another account is not on the list")
        access.load(user: nil)
        XCTAssertFalse(membership.developer)
    }

    func testNeverUnderUITesting() {
        let membership = MembershipStore(memberOpen: MemberOpenDays(vault: MemoryMemberOpenVault(), now: { Date() }))
        defaults.set("user-1", forKey: DeveloperAccess.listedKey)
        let access = DeveloperAccess(defaults: defaults, membership: membership, enabled: false)
        access.load(user: "user-1")
        XCTAssertFalse(membership.developer)
    }
}
