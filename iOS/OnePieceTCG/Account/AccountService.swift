import AuthenticationServices
import Foundation
import SwiftUI
import UIKit

/// The app's side of the accounts API (`web/worker/api.ts`). Port of the website's
/// `web/src/state/account.ts`, plus what only the app needs:
/// - Google and Discord (and Apple when native sign-in isn't set up) open in
///   `ASWebAuthenticationSession`; the server returns to `logposedeck://auth?code=…` and the app
///   swaps that one-time code, with the verifier only it knows, for a session token;
/// - Sign in with Apple is native (`signInWithApple`): the server checks Apple's identity token;
/// - the session token lives in the Keychain (`SessionKeychain`).
/// Signing in is optional: everything else in the app works signed out.
@MainActor
final class AccountStore: NSObject, ObservableObject {
    static let shared = AccountStore()

    enum Status: Equatable {
        case loading
        /// The server has accounts off, or can't be reached.
        case unavailable
        case signedOut
        case signedIn(AccountInfo)
    }

    struct APIError: LocalizedError {
        let code: String
        let status: Int
        var errorDescription: String? { Account.authErrorMessage(code) }
    }

    private struct Config: Decodable {
        let accounts: Bool
        let providers: [String]
        let nativeApple: Bool?
    }

    private struct TokenResponse: Decodable {
        let token: String
        let expiresAt: Double
    }

    @Published private(set) var status: Status = .loading
    @Published private(set) var providers: [AuthProvider] = []
    @Published private(set) var nativeApple = false
    @Published private(set) var isWorking = false
    /// Last outcome to show under the account section: success (`message`) or failure (`errorMessage`).
    @Published var message: String?
    @Published var errorMessage: String?

    private let base: URL
    private let session: URLSession
    private var webAuth: ASWebAuthenticationSession?

    init(base: URL = Account.apiOrigin, session: URLSession = .shared) {
        self.base = base
        self.session = session
    }

    var account: AccountInfo? {
        if case .signedIn(let account) = status { return account }
        return nil
    }

    // MARK: - Loading

    func reload() async {
        let config: Config
        do {
            config = try await request("/api/auth/config", auth: false)
        } catch {
            status = .unavailable
            return
        }
        providers = AuthProvider.allCases.filter { config.providers.contains($0.rawValue) }
        nativeApple = config.nativeApple ?? false
        guard config.accounts, !providers.isEmpty else {
            status = .unavailable
            return
        }
        guard SessionKeychain.load() != nil else {
            status = .signedOut
            return
        }
        do {
            status = .signedIn(try await request("/api/account"))
        } catch let error as APIError where error.status == 401 {
            SessionKeychain.delete()
            status = .signedOut
        } catch {
            // Offline or a server hiccup: keep the token and try again next time.
            status = .unavailable
        }
    }

    // MARK: - Signing in and linking

    /// Signs in (or, when signed in, adds the method) through the provider's web page.
    func signIn(with provider: AuthProvider) async {
        await perform {
            let verifier = Account.makeVerifier()
            var ticket: String?
            if self.account != nil {
                let response: [String: String] = try await self.request("/api/auth/link-ticket", method: "POST")
                ticket = response["ticket"]
            }
            let path = Account.startPath(provider, platform: "ios", challenge: Account.challenge(for: verifier), ticket: ticket)
            let callback = try await self.authenticate(URL(string: path, relativeTo: self.base)!.absoluteURL)
            try await self.finish(Account.parseAuthResult(callback.query ?? ""), verifier: verifier)
        }
    }

    /// Completes native Sign in with Apple. `nonce` is the raw nonce whose SHA-256 went to Apple.
    func signInWithApple(_ result: Result<ASAuthorization, Error>, nonce: String) async {
        await perform {
            let authorization = try result.get()
            guard let credential = authorization.credential as? ASAuthorizationAppleIDCredential,
                  let tokenData = credential.identityToken,
                  let identityToken = String(data: tokenData, encoding: .utf8) else {
                throw APIError(code: "failed", status: 0)
            }
            let name = credential.fullName.map { PersonNameComponentsFormatter().string(from: $0) } ?? ""
            let linking = self.account != nil
            let body = ["identityToken": identityToken, "nonce": nonce, "name": name]
            if linking {
                let _: [String: String] = try await self.request("/api/auth/apple/native", method: "POST", body: body)
                self.message = "Apple sign-in added."
            } else {
                let token: TokenResponse = try await self.request("/api/auth/apple/native", method: "POST", body: body, auth: false)
                SessionKeychain.save(token.token)
                self.message = "Signed in with Apple."
            }
            await self.reload()
        }
    }

    private func finish(_ result: AuthResult?, verifier: String) async throws {
        switch result {
        case .code(let code):
            let token: TokenResponse = try await request("/api/auth/token", method: "POST", body: ["code": code, "verifier": verifier], auth: false)
            SessionKeychain.save(token.token)
            await reload()
            message = "Signed in."
        case .linked(let provider):
            await reload()
            message = "\(provider.name) sign-in added."
        case .signedIn(let provider):
            await reload()
            message = "Signed in with \(provider.name)."
        case .error(let code, _):
            throw APIError(code: code, status: 0)
        case nil:
            throw APIError(code: "failed", status: 0)
        }
    }

    private func authenticate(_ url: URL) async throws -> URL {
        try await withCheckedThrowingContinuation { continuation in
            let auth = ASWebAuthenticationSession(url: url, callbackURLScheme: Account.callbackScheme) { callback, error in
                if let callback {
                    continuation.resume(returning: callback)
                } else if let error = error as? ASWebAuthenticationSessionError, error.code == .canceledLogin {
                    continuation.resume(throwing: APIError(code: "cancelled", status: 0))
                } else {
                    continuation.resume(throwing: error ?? APIError(code: "failed", status: 0))
                }
            }
            auth.presentationContextProvider = self
            webAuth = auth
            if !auth.start() {
                continuation.resume(throwing: APIError(code: "failed", status: 0))
            }
        }
    }

    // MARK: - Account management

    func removeIdentity(_ provider: AuthProvider) async {
        await perform {
            let _: [String: Bool] = try await self.request("/api/account/identities/\(provider.rawValue)", method: "DELETE")
            self.message = "\(provider.name) sign-in removed."
            await self.reload()
        }
    }

    /// Everything the server stores about the account, as the JSON file the website downloads.
    func exportData() async -> Data? {
        var data: Data?
        await perform { data = try await self.requestData("/api/account/export") }
        return data
    }

    func signOut(everywhere: Bool = false) async {
        await perform {
            let _: [String: Bool]? = try? await self.request(everywhere ? "/api/auth/signout?all=1" : "/api/auth/signout", method: "POST")
            SessionKeychain.delete()
            self.status = .signedOut
            self.message = "Signed out."
        }
    }

    func deleteAccount() async {
        await perform {
            let _: [String: Bool] = try await self.request("/api/account", method: "DELETE")
            SessionKeychain.delete()
            self.status = .signedOut
            self.message = "Your account and its data were deleted."
        }
    }

    // MARK: - Plumbing

    private func perform(_ action: @MainActor () async throws -> Void) async {
        isWorking = true
        message = nil
        errorMessage = nil
        defer { isWorking = false }
        do {
            try await action()
        } catch let error as APIError {
            errorMessage = error.errorDescription
            if error.status == 401 {
                SessionKeychain.delete()
                status = .signedOut
            }
        } catch let error as ASAuthorizationError where error.code == .canceled {
            errorMessage = Account.authErrorMessage("cancelled")
        } catch {
            errorMessage = Account.authErrorFallback
        }
    }

    private func requestData(_ path: String, method: String = "GET", body: [String: String]? = nil, auth: Bool = true) async throws -> Data {
        var req = URLRequest(url: URL(string: path, relativeTo: base)!.absoluteURL)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if auth, let token = SessionKeychain.load() {
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await session.data(for: req)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            let code = (try? JSONDecoder().decode([String: String].self, from: data))?["error"] ?? "failed"
            throw APIError(code: code, status: status)
        }
        return data
    }

    private func request<T: Decodable>(_ path: String, method: String = "GET", body: [String: String]? = nil, auth: Bool = true) async throws -> T {
        try JSONDecoder().decode(T.self, from: try await requestData(path, method: method, body: body, auth: auth))
    }
}

extension AccountStore: ASWebAuthenticationPresentationContextProviding {
    nonisolated func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            UIApplication.shared.connectedScenes
                .compactMap { $0 as? UIWindowScene }
                .flatMap(\.windows)
                .first { $0.isKeyWindow } ?? ASPresentationAnchor()
        }
    }
}
