import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors `web/src/lib/search.test.ts` and Android `CardSearchTest.kt`: Browse filters the same way everywhere.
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
            Card(id: "OP02-004", name: "Kozuki Oden", setCode: "OP02", cardNumber: "OP02-004", rarity: "SR", cost: 7,
                 type: "Character", colors: ["Green", "Purple"], traits: ["Land of Wano"]),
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
        XCTAssertEqual(ids(CardFilters()).count, 6)
    }

    func testFiltersCombine() {
        XCTAssertEqual(ids(CardFilters(setCodes: ["OP01"], categories: ["Character"])), ["OP01-016", "OP01-120"])
        XCTAssertEqual(ids(CardFilters(colors: ["Blue"])), ["ST03-001"])
        XCTAssertEqual(ids(CardFilters(rarities: ["L"])), ["OP01-001", "ST03-001"])
    }

    func testRarityFilterShowsAnyOfSeveral() {
        XCTAssertEqual(ids(CardFilters(rarities: ["R", "SEC"])), ["OP01-016", "OP01-120", "EB01-002"])
        XCTAssertEqual(ids(CardFilters(setCodes: ["EB01"], rarities: ["SEC"])), [])
        XCTAssertEqual(ids(CardFilters(rarities: [])).count, 6)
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
        XCTAssertEqual(CardSearch.raritiesIn(cards), ["L", "R", "SR", "SEC"])
    }

    func testSeveralSetsColorsAndCategories() {
        XCTAssertEqual(ids(CardFilters(setCodes: ["ST03", "EB01"])), ["ST03-001", "EB01-002"])
        XCTAssertEqual(ids(CardFilters(colors: ["Blue", "Purple"])), ["ST03-001", "OP02-004"])
        XCTAssertEqual(ids(CardFilters(colors: ["Green"])), ["OP02-004"])
        XCTAssertEqual(ids(CardFilters(categories: ["Leader", "Character"])).count, 6)
        XCTAssertEqual(ids(CardFilters(setCodes: ["OP01", "OP02"], colors: ["Red", "Green"], categories: ["Character"])),
                       ["OP01-016", "OP01-120", "OP02-004"])
    }

    func testCostRangeUsesLifeForLeaders() {
        XCTAssertEqual(ids(CardFilters(costMin: 5, costMax: 5)), ["OP01-001", "ST03-001", "EB01-002"])
        XCTAssertEqual(ids(CardFilters(costMin: 7)), ["OP01-120", "OP02-004"])
        XCTAssertEqual(ids(CardFilters(costMax: 1)), ["OP01-016"])
        XCTAssertEqual(ids(CardFilters(costMin: 5, costMax: 7)), ["OP01-001", "ST03-001", "EB01-002", "OP02-004"])
        // A min above the max is read the other way round.
        XCTAssertEqual(ids(CardFilters(costMin: 7, costMax: 5)), ["OP01-001", "ST03-001", "EB01-002", "OP02-004"])
        XCTAssertTrue(CardSearch.matchesCost(nil, min: nil, max: nil))
        XCTAssertFalse(CardSearch.matchesCost(nil, min: 0, max: nil))
        XCTAssertTrue(CardSearch.matchesCost(0, min: 0, max: 0))
    }

    func testParseCostBound() {
        XCTAssertEqual(CardSearch.parseCostBound("3"), 3)
        XCTAssertEqual(CardSearch.parseCostBound(" 10 "), 10)
        XCTAssertEqual(CardSearch.parseCostBound("0"), 0)
        XCTAssertNil(CardSearch.parseCostBound(""))
        XCTAssertNil(CardSearch.parseCostBound("-2"))
        XCTAssertNil(CardSearch.parseCostBound("2.5"))
        XCTAssertNil(CardSearch.parseCostBound("abc"))
        XCTAssertNil(CardSearch.parseCostBound("100"))
    }

    func testToggleValue() {
        XCTAssertEqual(CardSearch.toggleValue([], "Red"), ["Red"])
        XCTAssertEqual(CardSearch.toggleValue(["Red"], "Green"), ["Red", "Green"])
        XCTAssertEqual(CardSearch.toggleValue(["Red", "Green"], "Red"), ["Green"])
    }

    func testOwnedOnly() {
        XCTAssertEqual(ids(CardFilters(ownedOnly: true), owned: ["OP01-016": 2, "OP01-120": 0]), ["OP01-016"])
    }

    func testActiveCountAndClear() {
        XCTAssertEqual(CardFilters().activeCount, 0)
        XCTAssertEqual(CardFilters(query: "zoro", setCodes: ["OP01", "OP02"], colors: ["Red", "Green"], costMax: 3, ownedOnly: true).activeCount, 4)
        XCTAssertEqual(CardFilters(categories: ["Leader"], rarities: ["L"], costMin: 0).activeCount, 3)
        var f = CardFilters(query: "zoro", setCodes: ["OP01"], costMin: 0, ownedOnly: true)
        XCTAssertEqual(f.activeCount, 3)
        f.clear()
        XCTAssertEqual(f, CardFilters(query: "zoro"))
    }

    func testCatalogOrderIsSetThenNumber() {
        XCTAssertEqual(CardSearch.catalogOrder(cards.reversed()).map(\.id),
                       ["EB01-002", "OP01-001", "OP01-016", "OP01-120", "OP02-004", "ST03-001"])
    }
}
