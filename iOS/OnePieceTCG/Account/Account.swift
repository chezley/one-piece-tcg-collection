import CryptoKit
import Foundation
import Security

/// Accounts on the client: sign-in methods, results of a sign-in, error messages, and which
/// sign-in methods can be added or removed. The server is `web/worker/api.ts`.
/// Port of `web/src/lib/account.ts`. Change them together; `AccountTests` and
/// `web/src/lib/account.test.ts` have the same cases.
enum AuthProvider: String, CaseIterable, Codable, Identifiable {
    case apple, google, discord

    var id: String { rawValue }

    var name: String {
        switch self {
        case .apple: "Apple"
        case .google: "Google"
        case .discord: "Discord"
        }
    }
}

struct LinkedIdentity: Codable, Equatable, Identifiable {
    let provider: AuthProvider
    let email: String?
    let createdAt: String

    var id: String { provider.rawValue }
}

struct AccountInfo: Codable, Equatable {
    struct User: Codable, Equatable {
        let id: String
        let displayName: String?
        let email: String?
        let createdAt: String
    }

    let user: User
    let identities: [LinkedIdentity]
}

/// What the server told the app at the end of a sign-in.
enum AuthResult: Equatable {
    case signedIn(AuthProvider)
    case linked(AuthProvider)
    case code(String)
    case error(code: String, message: String)
}

enum Account {
    /// Where the app reaches the API: the production website.
    static let apiOrigin = URL(string: "https://logposedeck.com")!
    /// The sign-in callback, logposedeck://auth?… (ASWebAuthenticationSession's callback scheme).
    static let callbackScheme = "logposedeck"

    static let authErrors: [String: String] = [
        "cancelled": "Sign-in was cancelled.",
        "expired": "That sign-in took too long or was already used. Please try again.",
        "identity_in_use": "That sign-in method already belongs to another account.",
        "last_identity": "You can’t remove your only sign-in method. Add another one first, or delete your account.",
        "rate_limited": "Too many attempts. Please wait a few minutes and try again.",
        "unavailable": "Accounts aren’t available right now. Everything else keeps working without one.",
        "unauthorized": "You’ve been signed out. Please sign in again.",
    ]
    static let authErrorFallback = "Sign-in didn’t work. Please try again."

    static func authErrorMessage(_ code: String) -> String {
        authErrors[code] ?? authErrorFallback
    }

    static func providerName(_ provider: String) -> String {
        AuthProvider(rawValue: provider)?.name ?? provider
    }

    /// A sign-in button's label: "Sign in with Google", or "Continue with Google" when adding a
    /// sign-in method to an account (the wordings Google's and Apple's button guidelines allow).
    static func signInLabel(_ provider: AuthProvider, linking: Bool = false) -> String {
        "\(linking ? "Continue" : "Sign in") with \(provider.name)"
    }

    /// Reads the result of a sign-in from the query the server returned with: the website's
    /// `#/settings?signed_in=google`, or the app's `logposedeck://auth?code=…`. Nil when the
    /// query is about something else.
    static func parseAuthResult(_ query: String) -> AuthResult? {
        let trimmed = query.hasPrefix("?") ? String(query.dropFirst()) : query
        var values: [String: String] = [:]
        for item in URLComponents(string: "x://x?" + trimmed)?.queryItems ?? [] where values[item.name] == nil {
            values[item.name] = item.value ?? ""
        }
        if let error = values["auth_error"] ?? values["error"], !error.isEmpty {
            return .error(code: error, message: authErrorMessage(error))
        }
        if let linked = values["linked"].flatMap(AuthProvider.init(rawValue:)) { return .linked(linked) }
        if let signedIn = values["signed_in"].flatMap(AuthProvider.init(rawValue:)) { return .signedIn(signedIn) }
        if let code = values["code"], !code.isEmpty { return .code(code) }
        return nil
    }

    /// The path that starts a sign-in (or, with a ticket, links another method to the account).
    static func startPath(_ provider: AuthProvider, platform: String? = nil, challenge: String? = nil, ticket: String? = nil) -> String {
        var items: [String] = []
        if platform == "ios" { items.append("platform=ios") }
        if let challenge { items.append("challenge=\(encode(challenge))") }
        if let ticket { items.append("ticket=\(encode(ticket))") }
        return "/api/auth/\(provider.rawValue)/start" + (items.isEmpty ? "" : "?" + items.joined(separator: "&"))
    }

    /// A sign-in method can be removed only while another one is left.
    static func canRemoveIdentity(_ identities: [LinkedIdentity], _ provider: AuthProvider) -> Bool {
        identities.count > 1 && identities.contains { $0.provider == provider }
    }

    /// Methods the server offers that the account doesn't have yet, in display order.
    static func linkableProviders(available: [AuthProvider], identities: [LinkedIdentity]) -> [AuthProvider] {
        AuthProvider.allCases.filter { p in available.contains(p) && !identities.contains { $0.provider == p } }
    }

    /// How the account is named in Settings: its name, else its email, else a plain label.
    static func accountTitle(_ account: AccountInfo) -> String {
        if let name = account.user.displayName?.trimmingCharacters(in: .whitespaces), !name.isEmpty { return name }
        return account.user.email ?? "Your account"
    }

    // MARK: - Proof keys (app side only)

    /// A random PKCE-style verifier: the app proves it started the sign-in when it swaps the
    /// one-time code for a session token.
    static func makeVerifier() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return base64url(Data(bytes))
    }

    /// base64url(SHA-256(verifier)), the S256 challenge (RFC 7636).
    static func challenge(for verifier: String) -> String {
        base64url(Data(SHA256.hash(data: Data(verifier.utf8))))
    }

    /// SHA-256 as hex: Sign in with Apple gets the hash of the nonce, the server the nonce.
    static func sha256Hex(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func base64url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static func encode(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_.~"))) ?? value
    }
}
