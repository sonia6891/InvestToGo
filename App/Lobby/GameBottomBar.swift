import SwiftUI

/// The bar under every feature screen (spec 4.3, changed 使用者 2026-12-07: the big button in the middle looked like the
/// way home but opened the quick pick). In the middle, the skin's big button with a house and 「大廳」: back to the
/// lobby. On the left, 「‹ 上一頁」 on a screen below a feature's first page (nothing on the first page: the middle
/// button is the way out). On the right, the page's name with 「▴」 in a light outline: tap it to switch to another
/// feature (the quick pick), which dims the screen. Put it in a full-screen overlay aligned to the bottom; screens keep
/// `GameBottomBar.height` clear with `gameBarSpace()`.
struct GameBottomBar: View {
    let title: String
    var onLobby: () -> Void
    var onPick: (Feature) -> Void
    /// One screen back; nil on a feature's first page.
    var onBack: (() -> Void)? = nil
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @State private var open = false

    static let height: CGFloat = 76
    /// The fade above the bar's solid backing; screens keep it clear too (`gameBarSpace()`).
    static let fade: CGFloat = 14

    var body: some View {
        ZStack(alignment: .bottom) {
            if open {
                QuickPick(open: $open) { feature in
                    open = false
                    onPick(feature)
                }
                .transition(.opacity)
            }
            bar
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .easeOut(duration: 0.18), value: open)
    }

    private var bar: some View {
        HStack(spacing: 0) {
            back.frame(width: 96, alignment: .leading)
            Spacer(minLength: 4)
            Button { open = false; onLobby() } label: { LobbyHomeButton() }
                .buttonStyle(.plain)
                .accessibilityLabel("回大廳")
                .accessibilityIdentifier("bar-lobby")
            Spacer(minLength: 4)
            switcher.frame(width: 96, alignment: .trailing)
        }
        .padding(.horizontal, 20)
        .frame(height: Self.height)
        .background(alignment: .bottom) {
            // A solid page-coloured backing behind the whole bar, so list rows scrolling past never show under its
            // buttons (spec 3.3), with a short fade just above it. Never takes taps.
            VStack(spacing: 0) {
                LinearGradient(colors: [skin.color(\.page).opacity(0), skin.color(\.page)], startPoint: .top, endPoint: .bottom)
                    .frame(height: Self.fade)
                skin.color(\.page)
            }
            .padding(.top, -Self.fade)
            .ignoresSafeArea(edges: .bottom)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }

    @ViewBuilder private var back: some View {
        if let onBack {
            Button { open = false; onBack() } label: {
                Text("‹ 上一頁").skinFont(.body(14)).skinForeground(\.ink)
                    .frame(minWidth: 80, minHeight: 44, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("上一頁")
            .accessibilityIdentifier("bar-back")
        }
    }

    /// The page's name, which switches feature: 「▴」 says it opens upwards, the outline says it can be tapped.
    private var switcher: some View {
        Button { open.toggle() } label: {
            HStack(spacing: 4) {
                Text(title).skinFont(.body(13)).lineLimit(1).minimumScaleFactor(0.7)
                Text(open ? "▾" : "▴").font(.system(size: 10, weight: .bold))
            }
            .skinForeground(\.ink)
            .padding(.horizontal, 10).padding(.vertical, 6)
            .overlay(Capsule().strokeBorder(skin.color(\.sub).opacity(0.6), lineWidth: 1))
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityHint(open ? "收起功能選單" : "切換到其他功能")
        .accessibilityIdentifier("bar-title")
    }
}

/// The lobby button in the skin's style (`style.quick`): a gold hexagon (black-gold), a pink block with a white
/// frame and hard shadow (pixel), a red paper disc with a seam (stitch), a hand-drawn yellow circle (sketch), with a
/// house and 「大廳」 on it, so it says where it goes.
struct LobbyHomeButton: View {
    @Environment(\.skin) private var skin

    var body: some View {
        ZStack {
            chrome
            VStack(spacing: 1) {
                Image(systemName: "house.fill").font(.system(size: 19, weight: .bold))
                Text("大廳").font(.system(size: 11, weight: .heavy))
            }
            .foregroundStyle(skin.onFill(skin.colors.accent))
            .accessibilityHidden(true)
        }
        .frame(width: 66, height: 62)
        .contentShape(Rectangle())
    }

    @ViewBuilder private var chrome: some View {
        let accent = skin.color(\.accent)
        switch skin.style.quick {
        case .goldHex:
            RegularHexagonShape().fill(accent).frame(width: 66, height: 60)
        case .pinkBlock:
            Rectangle().fill(accent).hardShadow(skin.extra(2, or: \.line), offset: 5)
                .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 3))
                .frame(width: 58, height: 58)
        case .stitchDisc:
            Circle().fill(accent).paperShadow(opacity: 0.3, x: 3, y: 4)
                .overlay(StitchSeam(color: skin.color(\.card), cornerRadius: 0, inset: 8, lineWidth: 2, circle: true))
                .frame(width: 62, height: 62)
        case .sketchDot:
            SketchCircleShape(seed: 58).fill(accent)
                .overlay(SketchCircleShape(seed: 58).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2.5, lineCap: .round)))
                .frame(width: 58, height: 58)
        }
    }
}
