import SwiftUI

/// 前 3 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md): once this phone's 3 days
/// are over and no plan is held (`MembershipStore.paywalled`), `LaunchGate` shows this in place of the lobby, after the
/// opening, onboarding, the lock screen and sign-in. The 會員 page with the paywall's card (`MemberView(lockedOut:)`),
/// in a stack of its own so 「帳號與資料」 can open the account and the backup. Nothing else of the app is on screen and
/// no record is touched; a purchase (`owned`) turns `paywalled` off and the lobby comes back.
struct PaywallView: View {
    @ObservedObject private var skins = SkinStore.shared

    var body: some View {
        NavigationStack {
            MemberView(lockedOut: true)
                // One container, so the page's own identifiers (member-buy, member-paywall-account…) stay its children's.
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("member-paywall")
                .appRoutes()
        }
        .tint(Palette.blue)
        .environment(\.skin, skins.skin)
        .preferredColorScheme(skins.colorScheme)
    }
}
