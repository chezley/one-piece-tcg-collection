import XCTest
@testable import OnePieceTCG

/// Same cases as `web/src/lib/legal.test.ts`. That test also checks that `Legal.swift` has the
/// website's strings word for word, so the two platforms show the same text.
final class LegalTests: XCTestCase {
    func testNamesTheAppAndSaysItIsUnofficialAndUnaffiliated() {
        XCTAssertEqual(Legal.appName, "LogPoseDeck")
        XCTAssertTrue(Legal.disclaimer.contains("unofficial, fan-made app"))
        for owner in ["Bandai", "Bandai Namco", "Shueisha", "Toei Animation", "Eiichiro Oda"] {
            XCTAssertTrue(Legal.disclaimer.contains(owner), owner)
        }
        XCTAssertEqual(Legal.copyright, "©Eiichiro Oda/Shueisha, Toei Animation")
    }

    func testListsEveryDataSourceOnceWithAnHTTPSLink() {
        XCTAssertEqual(Legal.dataSources.map(\.id), [
            "bandai", "bandai-tcg-plus", "card-kaizoku", "limitless", "optcg-gg", "optcgapi", "tcgplayer", "cardmarket", "x",
        ])
        for source in Legal.dataSources {
            XCTAssertEqual(source.url.scheme, "https", source.id)
        }
    }

    func testCreditsTheSourcesOnThePagesThatShowTheirData() {
        XCTAssertTrue(Legal.Credits.tournaments.contains("Limitless TCG"))
        XCTAssertTrue(Legal.Credits.playRates.contains("Limitless TCG"))
        XCTAssertTrue(Legal.Credits.spoilers.contains("Card Kaizoku"))
        XCTAssertTrue(Legal.Credits.spoilers.contains("OPTCG.GG"))
        XCTAssertTrue(Legal.Credits.pricesTcgplayer.contains("TCGplayer"))
        XCTAssertTrue(Legal.Credits.pricesCardmarket.contains("Cardmarket"))
        XCTAssertTrue(Legal.Credits.catalog.contains(Legal.copyright))
    }

    func testHasADatedPrivacyPolicyThatCoversOptionalAccounts() {
        XCTAssertNotNil(Legal.privacyUpdated.range(of: #"^\d{4}-\d{2}-\d{2}$"#, options: .regularExpression))
        XCTAssertEqual(Legal.privacyPolicy.first?.title, "The short version")
        XCTAssertTrue(Legal.privacyPolicy.first?.paragraphs.first?.contains("Signing in is optional.") ?? false)
        XCTAssertTrue(Legal.privacyPolicy.first?.paragraphs.first?.contains("we never sell or share your personal data.") ?? false)
        let accounts = Legal.privacyPolicy.first { $0.title == "Accounts" }?.paragraphs.joined(separator: " ") ?? ""
        for s in ["Apple, Google or Discord", "never see or store a password", "Export account data", "Delete account", "Cloudflare D1"] {
            XCTAssertTrue(accounts.contains(s), s)
        }
        XCTAssertTrue(Legal.privacyPolicy.map(\.title).contains("Contact"))
        XCTAssertEqual(Legal.contactURL.scheme, "https")
    }

    func testPolicyLinksAreTappable() {
        let hosting = Legal.privacyPolicy.first { $0.title == "Hosting" }!.paragraphs[0]
        let linked = PrivacyPolicyView.linked(hosting)
        let links = linked.runs.compactMap { $0.link }
        XCTAssertEqual(links, [URL(string: "https://www.cloudflare.com/privacypolicy/")!])
    }

    func testBundlesAPrivacyManifestWithNoTrackingAndTheAccountData() throws {
        // The tests run inside the app, so its bundle is Bundle.main.
        let url = try XCTUnwrap(Bundle.main.url(forResource: "PrivacyInfo", withExtension: "xcprivacy"))
        let plist = try XCTUnwrap(PropertyListSerialization.propertyList(from: Data(contentsOf: url), format: nil) as? [String: Any])
        XCTAssertEqual(plist["NSPrivacyTracking"] as? Bool, false)
        // Accounts: email, name and user ID, linked to the person. Practice statistics (#168): gameplay
        // content, not linked to anyone. Sync (#133): the collection, decks and settings as other user
        // content, linked to the account. All for app functionality only, never tracking.
        let collected = plist["NSPrivacyCollectedDataTypes"] as? [[String: Any]] ?? []
        XCTAssertEqual(Set(collected.compactMap { $0["NSPrivacyCollectedDataType"] as? String }), [
            "NSPrivacyCollectedDataTypeEmailAddress", "NSPrivacyCollectedDataTypeName", "NSPrivacyCollectedDataTypeUserID",
            "NSPrivacyCollectedDataTypeOtherUserContent", "NSPrivacyCollectedDataTypeGameplayContent",
        ])
        for type in collected {
            let anonymous = type["NSPrivacyCollectedDataType"] as? String == "NSPrivacyCollectedDataTypeGameplayContent"
            XCTAssertEqual(type["NSPrivacyCollectedDataTypeLinked"] as? Bool, !anonymous)
            XCTAssertEqual(type["NSPrivacyCollectedDataTypeTracking"] as? Bool, false)
            XCTAssertEqual(type["NSPrivacyCollectedDataTypePurposes"] as? [String], ["NSPrivacyCollectedDataTypePurposeAppFunctionality"])
        }
        let apis = plist["NSPrivacyAccessedAPITypes"] as? [[String: Any]] ?? []
        XCTAssertEqual(apis.first?["NSPrivacyAccessedAPIType"] as? String, "NSPrivacyAccessedAPICategoryUserDefaults")
    }
}
