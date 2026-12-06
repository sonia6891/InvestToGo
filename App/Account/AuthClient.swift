import Foundation
import Security
import CryptoKit

// 帳號登入 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §2, §3): Supabase Auth over plain
// URLSession, as the usage statistics talk to the same project. No Supabase or Google SDK.
//   Apple   the system's Sign in with Apple gives an id token; Supabase exchanges it (grant_type=id_token).
//   Google  Supabase's own OAuth page in ASWebAuthenticationSession, with PKCE (grant_type=pkce).
// The session (both tokens) is kept in this phone's Keychain only: never in iCloud Keychain, never in a backup.

enum CloudConfig {
    static let base = URL(string: "https://bpovoxjdqdwhhlfwgpep.supabase.co")!
    /// The project's public key: by itself it can only reach what grants `anon` something (the usage statistics'
    /// ingest). Everything of an account's goes with the account's own access token as well.
    static var anonKey: String { WorkstationTransport.anonKey }
    static let callbackScheme = "etftogo"
    static let redirect = "etftogo://auth-callback"
}

/// A signed-in account on this phone.
struct AuthSession: Codable, Equatable {
    var userID: String
    var email: String?
    /// The way this phone signed in: "apple" or "google". Never Supabase's `app_metadata.provider`, which is the way
    /// the account was first made and stays so after another way is linked to it.
    var provider: String
    var accessToken: String
    var refreshToken: String
    var expiresAt: Date
    /// Every way the account can sign in (`app_metadata.providers`), when the server said; nil in sessions saved before
    /// it was kept. Deleting the account asks Apple once more whenever "apple" is among them (DELETE-PROVIDER).
    var providers: [String]? = nil

    /// The access token is used a minute before it runs out at the latest.
    func expiring(now: Date = Date()) -> Bool { expiresAt.timeIntervalSince(now) < 60 }

    /// 「Apple」 or 「Google」, for the account page: the way this phone signed in.
    var providerName: String { provider == "google" ? "Google" : "Apple" }

    /// The account has an Apple identity: signed in with Apple here, or linked to Apple on another phone. Its deletion
    /// then needs a fresh Apple authorization code, so Apple's token can be revoked (guideline 5.1.1(v)).
    var hasApple: Bool { provider == "apple" || (providers ?? []).contains("apple") }
}

enum AuthError: Error, Equatable, LocalizedError {
    /// No network, or the server did not answer.
    case offline
    /// The person closed the sign-in sheet: nothing is said.
    case cancelled
    /// The refresh token was refused (revoked, signed out elsewhere, too old): sign in again.
    case expired
    /// Anything else the server refused, with what it said.
    case refused(String)

    var errorDescription: String? {
        switch self {
        case .offline: return "需要網路才能登入，請連上網路後重試。"
        case .cancelled: return nil
        case .expired: return "登入已過期，請重新登入；手機上的資料都還在。"
        case .refused(let text): return "登入沒有成功：\(text)"
        }
    }
}

// MARK: Keychain

protocol SessionVault: AnyObject {
    func read() -> AuthSession?
    func save(_ session: AuthSession) throws
    func remove()
}

/// The session in the Keychain: this device only, readable after the first unlock (a sync started by the price-alert
/// check in the background never runs, but reading it then must not fail).
final class KeychainSessionVault: SessionVault {
    private let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "ETFToGo.Account",
        kSecAttrAccount as String: "supabase-session",
    ]

    func read() -> AuthSession? {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let bytes = item as? Data else { return nil }
        return try? JSONDecoder().decode(AuthSession.self, from: bytes)
    }

    func save(_ session: AuthSession) throws {
        let bytes = try JSONEncoder().encode(session)
        let update: [String: Any] = [
            kSecValueData as String: bytes,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(query as CFDictionary, update as CFDictionary)
        if status == errSecSuccess { return }
        guard status == errSecItemNotFound else { throw StoreError.keychain(status) }
        var add = query
        add.merge(update) { _, new in new }
        let added = SecItemAdd(add as CFDictionary, nil)
        guard added == errSecSuccess else { throw StoreError.keychain(added) }
    }

    func remove() {
        SecItemDelete(query as CFDictionary)
    }
}

/// UI tests and the unit-test host: nothing in the simulator's Keychain.
final class MemorySessionVault: SessionVault {
    var session: AuthSession?
    init(_ session: AuthSession? = nil) { self.session = session }
    func read() -> AuthSession? { session }
    func save(_ session: AuthSession) throws { self.session = session }
    func remove() { session = nil }
}

// MARK: Supabase Auth

enum AuthAPI {
    private static let session = URLSession(configuration: .ephemeral)

    /// Sign in with Apple's id token (and the raw nonce whose SHA-256 the request carried).
    static func signInWithApple(idToken: String, nonce: String) async throws -> AuthSession {
        try await token(grant: "id_token", body: ["provider": "apple", "id_token": idToken, "nonce": nonce], provider: "apple")
    }

    /// The code Supabase's Google page sent back, with the verifier its challenge was made from.
    static func exchangeCode(_ code: String, verifier: String) async throws -> AuthSession {
        try await token(grant: "pkce", body: ["auth_code": code, "code_verifier": verifier], provider: "google")
    }

    /// A new access token (and a new refresh token: Supabase rotates them).
    static func refresh(_ current: AuthSession) async throws -> AuthSession {
        do {
            var next = try await token(grant: "refresh_token", body: ["refresh_token": current.refreshToken], provider: current.provider)
            if next.email == nil { next.email = current.email }
            if next.providers == nil { next.providers = current.providers }
            return next
        } catch AuthError.refused {
            throw AuthError.expired
        }
    }

    /// Ends the session on the server too (this phone's only). Best effort: signing out never waits on the network.
    static func signOut(_ current: AuthSession) async {
        var request = URLRequest(url: CloudConfig.base.appendingPathComponent("auth/v1/logout"), timeoutInterval: 8)
        request.httpMethod = "POST"
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(current.accessToken)", forHTTPHeaderField: "Authorization")
        _ = try? await session.data(for: request)
    }

    /// The page Google sign-in starts on: Supabase's authorize endpoint, coming back to `etftogo://auth-callback`.
    static func googleURL(challenge: String) -> URL {
        var parts = URLComponents(url: CloudConfig.base.appendingPathComponent("auth/v1/authorize"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [
            URLQueryItem(name: "provider", value: "google"),
            URLQueryItem(name: "redirect_to", value: CloudConfig.redirect),
            URLQueryItem(name: "code_challenge", value: challenge),
            URLQueryItem(name: "code_challenge_method", value: "s256"),
            // Google shows its account chooser every time, as the user's other app does, instead of signing straight
            // into whichever Google account the sheet last used.
            URLQueryItem(name: "prompt", value: "select_account"),
        ]
        return parts.url!
    }

    private struct TokenAnswer: Decodable {
        let accessToken: String
        let refreshToken: String
        let expiresIn: Double?
        let user: User
        struct User: Decodable {
            let id: String
            let email: String?
            let appMetadata: Meta?
        }
        /// `provider` (the first way the account was made) is not read: the session keeps the way used here.
        struct Meta: Decodable { let providers: [String]? }
    }

    private struct ErrorAnswer: Decodable {
        let errorDescription: String?
        let msg: String?
        let message: String?
        let error: String?
    }

    private static func token(grant: String, body: [String: String], provider: String) async throws -> AuthSession {
        var parts = URLComponents(url: CloudConfig.base.appendingPathComponent("auth/v1/token"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [URLQueryItem(name: "grant_type", value: grant)]
        var request = URLRequest(url: parts.url!, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(CloudConfig.anonKey, forHTTPHeaderField: "apikey")
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let bytes: Data
        let response: URLResponse
        do { (bytes, response) = try await session.data(for: request) } catch { throw AuthError.offline }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        guard (200..<300).contains(status) else {
            if status >= 500 || status == 0 { throw AuthError.offline }
            let said = (try? decoder.decode(ErrorAnswer.self, from: bytes)).flatMap { $0.errorDescription ?? $0.msg ?? $0.message ?? $0.error }
            throw AuthError.refused(said ?? "錯誤 \(status)")
        }
        guard let answer = try? decoder.decode(TokenAnswer.self, from: bytes) else { throw AuthError.refused("伺服器回應無法讀取") }
        return AuthSession(userID: answer.user.id, email: answer.user.email, provider: provider,
                           accessToken: answer.accessToken, refreshToken: answer.refreshToken,
                           expiresAt: Date().addingTimeInterval(answer.expiresIn ?? 3600),
                           providers: answer.user.appMetadata?.providers)
    }
}

// MARK: PKCE and the Apple nonce

enum AuthCrypto {
    /// A random URL-safe string (the PKCE verifier, Apple's raw nonce).
    static func randomString(length: Int = 64) -> String {
        let alphabet = Array("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        var bytes = [UInt8](repeating: 0, count: length)
        if SecRandomCopyBytes(kSecRandomDefault, length, &bytes) != errSecSuccess {
            bytes = (0..<length).map { _ in UInt8.random(in: 0...255) }
        }
        return String(bytes.map { alphabet[Int($0) % alphabet.count] })
    }

    /// SHA-256 as lowercase hex (Apple's nonce, as Supabase compares it).
    static func sha256Hex(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// SHA-256 as base64url without padding (the PKCE S256 challenge).
    static func challenge(_ verifier: String) -> String {
        Data(SHA256.hash(data: Data(verifier.utf8))).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
}
