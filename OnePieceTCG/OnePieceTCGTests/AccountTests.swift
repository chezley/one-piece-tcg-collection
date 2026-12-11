import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/account.test.ts`: both platforms must read sign-in results, explain errors
/// and guard the last sign-in method the same way.
final class AccountTests: XCTestCase {
    private func id(_ provider: AuthProvider) -> LinkedIdentity {
        LinkedIdentity(provider: provider, email: nil, createdAt: "2026-12-08T00:00:00.000Z")
    }

    func testOffersAppleGoogleAndDiscordInThatOrder() {
        XCTAssertEqual(AuthProvider.allCases.map(\.rawValue), ["apple", "google", "discord"])
        XCTAssertEqual(Account.providerName("google"), "Google")
        XCTAssertEqual(Account.providerName("github"), "github")
    }

    func testLabelsSignInButtonsAndButtonsThatAddASignInMethod() {
        XCTAssertEqual(Account.signInLabel(.google), "Sign in with Google")
        XCTAssertEqual(Account.signInLabel(.discord), "Sign in with Discord")
        XCTAssertEqual(Account.signInLabel(.apple, linking: true), "Continue with Apple")
        XCTAssertEqual(Account.signInLabel(.discord, linking: true), "Continue with Discord")
    }

    func testReadsSignInResultsFromTheWebsiteAndTheIOSCallback() {
        XCTAssertEqual(Account.parseAuthResult("?signed_in=google"), .signedIn(.google))
        XCTAssertEqual(Account.parseAuthResult("linked=discord"), .linked(.discord))
        XCTAssertEqual(Account.parseAuthResult("code=abc-123"), .code("abc-123"))
        XCTAssertEqual(Account.parseAuthResult("auth_error=cancelled"), .error(code: "cancelled", message: "Sign-in was cancelled."))
        XCTAssertEqual(Account.parseAuthResult("error=identity_in_use"),
                       .error(code: "identity_in_use", message: "That sign-in method already belongs to another account."))
        XCTAssertNil(Account.parseAuthResult("signed_in=github"))
        XCTAssertNil(Account.parseAuthResult("tab=decks"))
        XCTAssertNil(Account.parseAuthResult(""))
    }

    func testExplainsEveryErrorWithAFallback() {
        XCTAssertTrue(Account.authErrorMessage("last_identity").contains("only sign-in method"))
        XCTAssertTrue(Account.authErrorMessage("rate_limited").contains("Too many attempts"))
        XCTAssertEqual(Account.authErrorMessage("something_new"), Account.authErrorFallback)
    }

    func testBuildsSignInStartPaths() {
        XCTAssertEqual(Account.startPath(.google), "/api/auth/google/start")
        XCTAssertEqual(Account.startPath(.discord, ticket: "t1"), "/api/auth/discord/start?ticket=t1")
        XCTAssertEqual(Account.startPath(.apple, platform: "ios", challenge: "ch", ticket: "t2"),
                       "/api/auth/apple/start?platform=ios&challenge=ch&ticket=t2")
    }

    func testNeverLetsTheLastSignInMethodBeRemoved() {
        XCTAssertFalse(Account.canRemoveIdentity([id(.google)], .google))
        XCTAssertTrue(Account.canRemoveIdentity([id(.google), id(.apple)], .google))
        XCTAssertFalse(Account.canRemoveIdentity([id(.google), id(.apple)], .discord))
    }

    func testOffersToAddTheMethodsTheAccountDoesNotHaveYet() {
        XCTAssertEqual(Account.linkableProviders(available: [.discord, .google, .apple], identities: [id(.google)]), [.apple, .discord])
        XCTAssertEqual(Account.linkableProviders(available: [.google], identities: [id(.google)]), [])
    }

    func testNamesTheAccountByNameThenEmail() {
        func account(_ name: String?, _ email: String?) -> AccountInfo {
            AccountInfo(user: .init(id: "u", displayName: name, email: email, createdAt: ""), identities: [])
        }
        XCTAssertEqual(Account.accountTitle(account("Nami", "nami@example.com")), "Nami")
        XCTAssertEqual(Account.accountTitle(account(" ", "nami@example.com")), "nami@example.com")
        XCTAssertEqual(Account.accountTitle(account(nil, nil)), "Your account")
    }

    // App-only: the proof key the app swaps a one-time code with (same vector as web/worker/providers.test.ts).
    func testHashesLikeThePKCESpec() {
        XCTAssertEqual(Account.challenge(for: "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"), "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
        XCTAssertEqual(Account.sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        let verifier = Account.makeVerifier()
        XCTAssertNotNil(verifier.range(of: #"^[A-Za-z0-9_-]{43}$"#, options: .regularExpression))
        XCTAssertNotEqual(Account.makeVerifier(), verifier)
    }

    func testDecodesTheServersAccountResponse() throws {
        let json = #"{"user":{"id":"u1","displayName":"Nami","email":"nami@example.com","createdAt":"2026-12-08T00:00:00.000Z"},"identities":[{"provider":"google","email":"nami@example.com","createdAt":"2026-12-08T00:00:00.000Z"}],"session":{"platform":"ios","expiresAt":1}}"#
        let account = try JSONDecoder().decode(AccountInfo.self, from: Data(json.utf8))
        XCTAssertEqual(account.user.displayName, "Nami")
        XCTAssertEqual(account.identities.map(\.provider), [.google])
    }
}
