import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors `web/src/lib/search.test.ts`: Browse filters the same way on both platforms.
final class CardSearchTests: XCTestCase {
    private var container: ModelContainer!
    private var cards: [Card] = []

    override func setUp() {
        // SwiftData needs a container for the model types before `Card`s can be created.
        container = PersistenceController.makeContainer(inMemory: true)
        cards = [
            Card(id: "OP01-001", name: "Roronoa Zoro", setCode: "OP01", cardNumber: "OP01-001", rarity: "L",
                 type: "Leader", colors: ["Red"], life: 5, traits: ["Supernovas", "Straw Hat Crew"]),
            Card(id: "OP01-016", name: "Nami", setCode: "OP01", cardNumber: "OP01-016", rarity: "R", cost: 1,
                 type: "Character", colors: ["Red"], traits: ["Straw Hat Crew"], effect: "[On Play] Look at 5 cards"),
            Card(id: "OP01-120", name: "Shanks", setCode: "OP01", cardNumber: "OP01-120", rarity: "SEC", cost: 10,
                 type: "Character", colors: ["Red"], traits: ["Red-Haired Pirates"]),
            Card(id: "ST03-001", name: "Crocodile", setCode: "ST03", cardNumber: "ST03-001", rarity: "L",
                 type: "Leader", colors: ["Blue"], life: 5, traits: ["Baroque Works"]),
            Card(id: "EB01-002", name: "Izo", setCode: "EB01", cardNumber: "EB01-002", rarity: "R", cost: 5,
                 type: "Character", colors: ["Red"], traits: ["Land of Wano"]),
        ]
    }

    override func tearDown() {
        cards = []
        container = nil
    }

    private func ids(_ f: CardFilters, owned: [String: Int] = [:]) -> [String] {
        CardSearch.filter(cards, f, owned: owned).map(\.id)
    }

    func testQueryMatchesNameNumberTraitAndEffect() {
        XCTAssertEqual(ids(CardFilters(query: "zoro")), ["OP01-001"])
        XCTAssertEqual(ids(CardFilters(query: "st03")), ["ST03-001"])
        XCTAssertEqual(ids(CardFilters(query: "straw hat")), ["OP01-001", "OP01-016"])
        XCTAssertEqual(ids(CardFilters(query: " on play ")), ["OP01-016"])
        XCTAssertEqual(ids(CardFilters()).count, 5)
    }

    func testFiltersCombine() {
        XCTAssertEqual(ids(CardFilters(setCode: "OP01", category: "Character")), ["OP01-016", "OP01-120"])
        XCTAssertEqual(ids(CardFilters(color: "Blue")), ["ST03-001"])
        XCTAssertEqual(ids(CardFilters(rarities: ["L"])), ["OP01-001", "ST03-001"])
    }

    func testRarityFilterShowsAnyOfSeveral() {
        XCTAssertEqual(ids(CardFilters(rarities: ["R", "SEC"])), ["OP01-016", "OP01-120", "EB01-002"])
        XCTAssertEqual(ids(CardFilters(setCode: "EB01", rarities: ["SEC"])), [])
        XCTAssertEqual(ids(CardFilters(rarities: [])).count, 5)
        XCTAssertTrue(CardSearch.matchesRarities("SR", []))
        XCTAssertFalse(CardSearch.matchesRarities("SR", ["R"]))
    }

    func testToggleRarityKeepsDisplayOrder() {
        XCTAssertEqual(CardSearch.toggleRarity([], "SEC"), ["SEC"])
        XCTAssertEqual(CardSearch.toggleRarity(["SEC"], "C"), ["C", "SEC"])
        XCTAssertEqual(CardSearch.toggleRarity(["C", "SEC"], "C"), ["SEC"])
        XCTAssertEqual(CardSearch.sortRarities(["ZZ", "P", "L", "AA"]), ["L", "P", "AA", "ZZ"])
    }

    func testRaritiesInListsPresentRaritiesInOrder() {
        XCTAssertEqual(CardSearch.raritiesIn(cards), ["L", "R", "SEC"])
    }

    func testCostUsesLifeForLeadersAndTenMeansTenOrMore() {
        XCTAssertEqual(ids(CardFilters(cost: 5)), ["OP01-001", "ST03-001", "EB01-002"])
        XCTAssertEqual(ids(CardFilters(cost: 10)), ["OP01-120"])
    }

    func testOwnedOnly() {
        XCTAssertEqual(ids(CardFilters(ownedOnly: true), owned: ["OP01-016": 2, "OP01-120": 0]), ["OP01-016"])
    }

    func testActiveCountAndClear() {
        var f = CardFilters(query: "zoro", setCode: "OP01", cost: 0, ownedOnly: true)
        XCTAssertEqual(f.activeCount, 3)
        f.clear()
        XCTAssertEqual(f, CardFilters(query: "zoro"))
    }

    func testCatalogOrderIsSetThenNumber() {
        XCTAssertEqual(CardSearch.catalogOrder(cards.reversed()).map(\.id),
                       ["EB01-002", "OP01-001", "OP01-016", "OP01-120", "ST03-001"])
    }
}
