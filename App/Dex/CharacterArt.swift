import SwiftUI

/// A fund's character in a window of any shape, laid by `CharacterFraming`: its head and as much of it as `fit` asks,
/// at about one size on every card. Where the square render does not cover the window, the window shows the render's own backdrop colours
/// and the square's edges fade into them, so the join does not show. A character the bundle has no frame for fills
/// the window as the cards did before.
struct CharacterArt: View {
    let code: String
    /// The strip at the window's foot that something covers (the card's code plate); the character stands above it.
    var foot: CGFloat = 0
    /// The whole character, or head to hips for the dex card.
    var fit: CharacterFraming.Fit = .whole
    var interpolation: Image.Interpolation = .high
    /// The VoiceOver label (the character's name); nil hides the picture from VoiceOver.
    var label: String? = nil
    var identifier = ""

    var body: some View {
        GeometryReader { geo in
            let size = geo.size
            let width = Double(size.width)
            let height = Double(size.height)
            if let asset = DexCharacters.asset(code) {
                if let frame = DexCharacters.frame(code), width > 0, height > 0 {
                    let spot = CharacterFraming.place(frame, width: width, height: height, foot: Double(foot), fit: fit)
                    let start = UnitPoint(x: 0.5, y: CGFloat(spot.y / height))
                    let end = UnitPoint(x: 0.5, y: CGFloat((spot.y + spot.side) / height))
                    LinearGradient(colors: [Color(rgb: frame.topColour), Color(rgb: frame.footColour)],
                                   startPoint: start, endPoint: end)
                        .frame(width: size.width, height: size.height)
                        .overlay(alignment: .topLeading) {
                            picture(asset)
                                .frame(width: CGFloat(spot.side), height: CGFloat(spot.side))
                                .mask(EdgeFade(share: CharacterFraming.fade))
                                .offset(x: CGFloat(spot.x), y: CGFloat(spot.y))
                        }
                } else {
                    picture(asset).scaledToFill().frame(width: size.width, height: size.height)
                }
            }
        }
        .clipped()
    }

    @ViewBuilder private func picture(_ asset: String) -> some View {
        let image = Image(asset).resizable().interpolation(interpolation)
        if let label {
            image.accessibilityLabel(label).accessibilityIdentifier(identifier)
        } else {
            image.accessibilityHidden(true)
        }
    }
}

/// Opaque in the middle, clear at the four edges over `share` of each side.
private struct EdgeFade: View {
    let share: Double

    var body: some View {
        let stops: [Gradient.Stop] = [.init(color: .clear, location: 0), .init(color: .black, location: share),
                                      .init(color: .black, location: 1 - share), .init(color: .clear, location: 1)]
        LinearGradient(stops: stops, startPoint: .leading, endPoint: .trailing)
            .mask(LinearGradient(stops: stops, startPoint: .top, endPoint: .bottom))
    }
}
