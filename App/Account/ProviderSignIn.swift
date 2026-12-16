import AuthenticationServices
import UIKit

/// The window the system's sign-in sheets come up over.
@MainActor enum SignInAnchor {
    static func window() -> UIWindow {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        // The app's own window, never the hidden 上鎖 window above it (`LockWindow`, level .alert + 1), which may still be
        // key just after it hid: a sheet anchored there would not show, and the sign-in button would seem to do nothing.
        let app = windows.filter { !$0.isHidden && $0.windowLevel == .normal }
        return app.first { $0.isKeyWindow } ?? app.first ?? windows.first { $0.isKeyWindow } ?? windows.first ?? UIWindow()
    }
}

/// What Sign in with Apple gave back.
struct AppleCredential {
    let idToken: String
    /// A one-time code, good for five minutes: deleting the account sends it so Apple's authorisation is revoked.
    let authorizationCode: String?
    let rawNonce: String
    /// The person's name as they let Apple share it, at the account's first authorization only (Apple sends it once);
    /// nil afterwards, or when they chose not to share it. Kept on this phone by `AccountStore` (`appleName`).
    var fullName: String? = nil
}

/// Sign in with Apple through `ASAuthorizationController`, as one async call. Used to delete the account (a fresh
/// authorisation code is needed to revoke it); the sign-in screen uses the system's own button.
final class AppleSignIn: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    private var continuation: CheckedContinuation<AppleCredential, Error>?
    private var nonce = ""
    /// Kept alive while the sheet is up (the controller holds its delegate weakly). One per request: a second request
    /// while one is up no longer drops the first, whose continuation would then never resume.
    @MainActor private static var running: [ObjectIdentifier: AppleSignIn] = [:]

    @MainActor static func request() async throws -> AppleCredential {
        let helper = AppleSignIn()
        running[ObjectIdentifier(helper)] = helper
        AppLock.shared.beginSystemPrompt()
        defer {
            running[ObjectIdentifier(helper)] = nil
            AppLock.shared.endSystemPrompt()
        }
        return try await withCheckedThrowingContinuation { continuation in
            helper.continuation = continuation
            helper.nonce = AuthCrypto.randomString(length: 32)
            let request = ASAuthorizationAppleIDProvider().createRequest()
            request.requestedScopes = [.fullName, .email]
            request.nonce = AuthCrypto.sha256Hex(helper.nonce)
            let controller = ASAuthorizationController(authorizationRequests: [request])
            controller.delegate = helper
            controller.presentationContextProvider = helper
            controller.performRequests()
        }
    }

    /// The credential the sign-in button's completion gave, checked and read.
    static func read(_ authorization: ASAuthorization, nonce: String) throws -> AppleCredential {
        guard let credential = authorization.credential as? ASAuthorizationAppleIDCredential,
              let tokenData = credential.identityToken, let token = String(data: tokenData, encoding: .utf8) else {
            throw AuthError.refused("Apple 沒有回傳登入憑證")
        }
        let code = credential.authorizationCode.flatMap { String(data: $0, encoding: .utf8) }
        return AppleCredential(idToken: token, authorizationCode: code, rawNonce: nonce, fullName: name(credential.fullName))
    }

    /// The name as the phone's language writes it (「王小明」, 「Ming Wang」); nil when Apple gave none or it is blank.
    static func name(_ components: PersonNameComponents?) -> String? {
        guard let components else { return nil }
        let text = PersonNameComponentsFormatter.localizedString(from: components, style: .default, options: [])
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty ? nil : text
    }

    /// An error from the Apple sheet: closing it is `cancelled`, so nothing is said.
    static func mapped(_ error: Error) -> Error {
        if let error = error as? ASAuthorizationError, error.code == .canceled { return AuthError.cancelled }
        if (error as NSError).domain == NSURLErrorDomain { return AuthError.offline }
        return AuthError.refused(error.localizedDescription)
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        do { continuation?.resume(returning: try Self.read(authorization, nonce: nonce)) } catch { continuation?.resume(throwing: error) }
        continuation = nil
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        continuation?.resume(throwing: Self.mapped(error))
        continuation = nil
    }

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        MainActor.assumeIsolated { SignInAnchor.window() }
    }
}

/// Google's own sign-in page in the system's web sheet (no Google SDK), for 存股獸's iOS client, with PKCE: the page
/// sends a one-time code back to the client's reversed id, Google trades it (with the verifier only this phone has)
/// for an id token, and Supabase signs in with that token as it does with Apple's.
final class GoogleSignIn: NSObject, ASWebAuthenticationPresentationContextProviding {
    private static var running: GoogleSignIn?
    private var session: ASWebAuthenticationSession?

    @MainActor static func start() async throws -> AuthSession {
        let verifier = AuthCrypto.randomString(length: 64)
        let nonce = AuthCrypto.randomString(length: 32)
        let url = AuthAPI.googleURL(challenge: AuthCrypto.challenge(verifier), nonceHash: AuthCrypto.sha256Hex(nonce))
        let helper = GoogleSignIn()
        running = helper
        AppLock.shared.beginSystemPrompt()
        defer {
            running = nil
            AppLock.shared.endSystemPrompt()
        }
        let callback: URL = try await withCheckedThrowingContinuation { checked in
            // Resumed once only: a session that fails to start may still call its completion, and a second resume
            // would crash the app.
            let continuation = OnceContinuation(checked)
            let session = ASWebAuthenticationSession(url: url, callback: .customScheme(CloudConfig.googleScheme)) { url, error in
                if let url { continuation.resume(returning: url); return }
                if let error = error as? ASWebAuthenticationSessionError, error.code == .canceledLogin {
                    continuation.resume(throwing: AuthError.cancelled)
                } else {
                    continuation.resume(throwing: error.map { ($0 as NSError).domain == NSURLErrorDomain ? AuthError.offline : AuthError.refused($0.localizedDescription) } ?? AuthError.cancelled)
                }
            }
            session.presentationContextProvider = helper
            // A private browser session: no shared Safari cookies, so the system does not first ask to let the app
            // use 「google.com」 to sign in, and the Google page always starts at its account chooser.
            session.prefersEphemeralWebBrowserSession = true
            helper.session = session
            if !session.start() { continuation.resume(throwing: AuthError.refused("無法開啟 Google 登入頁")) }
        }
        let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard let code = items.first(where: { $0.name == "code" })?.value, !code.isEmpty else {
            let said = items.first { $0.name == "error_description" }?.value ?? items.first { $0.name == "error" }?.value
            throw AuthError.refused(said ?? "Google 沒有回傳登入憑證")
        }
        let idToken = try await AuthAPI.googleIDToken(code: code, verifier: verifier)
        return try await AuthAPI.signInWithGoogle(idToken: idToken, nonce: nonce)
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated { SignInAnchor.window() }
    }
}

/// A continuation that ignores every resume after the first (`GoogleSignIn.start`).
final class OnceContinuation<T>: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<T, Error>?
    init(_ continuation: CheckedContinuation<T, Error>) { self.continuation = continuation }
    private func take() -> CheckedContinuation<T, Error>? {
        lock.lock(); defer { lock.unlock() }
        let taken = continuation
        continuation = nil
        return taken
    }
    func resume(returning value: T) { take()?.resume(returning: value) }
    func resume(throwing error: Error) { take()?.resume(throwing: error) }
}
