import Foundation

/// The app's own link, `etftogo://lobby`: what a tap on the 「連續定投」 widget opens. The widget extension compiles
/// this file too, so it must not use anything the extension cannot.
enum AppURL {
    static let lobby = URL(string: "etftogo://lobby")!

    /// True for the scheme `etftogo` with the host `lobby`, and nothing else.
    static func opensLobby(_ url: URL) -> Bool {
        url.scheme?.lowercased() == "etftogo" && url.host?.lowercased() == "lobby"
    }

    /// A battle challenge's link, `etftogo://battle?code=123456` (contract 2026-12-06 §D.5). Built from components so
    /// any text is encoded; the lobby's link stands in should the system refuse to build it.
    static func battle(code: String) -> URL {
        var parts = URLComponents()
        parts.scheme = "etftogo"
        parts.host = "battle"
        parts.queryItems = [URLQueryItem(name: "code", value: code)]
        return parts.url ?? lobby
    }

    /// The challenge code of a battle link: the scheme `etftogo` and the host `battle` in any case, and a `code` of
    /// exactly six ASCII digits (full-width digits are refused). Nil for anything else, the sign-in callback included.
    static func battleCode(from url: URL) -> String? {
        guard url.scheme?.lowercased() == "etftogo", url.host?.lowercased() == "battle",
              let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
              let code = items.first(where: { $0.name == "code" })?.value,
              code.unicodeScalars.count == 6,
              code.unicodeScalars.allSatisfy({ (48...57).contains($0.value) }) else { return nil }
        return code
    }
}
