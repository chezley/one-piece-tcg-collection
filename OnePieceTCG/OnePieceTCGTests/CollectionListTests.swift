import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors the `collectionRows` cases in `web/src/lib/collection.test.ts`.
final class CollectionListTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var owned: [OwnedCard] = []

    override func setUp() {
        // SwiftData needs a container for the model types before models can be created.
        container = PersistenceController.makeContainer(inMemory: true)
        func card(_ id: String, _ name: String, traits: [String] = [], rarity: String = "C") -> Card {
            Card(id: id, name: name, setCode: String(id.prefix(4)), cardNumber: id, rarity: rarity, cost: 1,
                 type: "Character", colors: ["Red"], traits: traits)
        }
        func day(_ d: Int) -> Date { Date(timeIntervalSince1970: 1_767_225_600 + Double(d) * 86_400) }
        let nami = card("OP01-016", "Nami", traits: ["Straw Hat Crew"])
        let zoro = card("OP01-001", "Zoro", rarity: "L")
        let izo = card("EB01-002", "Izo")
        let gone = OwnedCard(card: card("GONE-001", "Gone"), quantity: 1, condition: .nearMint, dateAdded: day(5))
        gone.card = nil // its card is no longer in the catalog
        owned = [
            OwnedCard(card: nami, quantity: 2, condition: .nearMint, dateAdded: day(2)),
            OwnedCard(card: zoro, quantity: 1, condition: .nearMint, dateAdded: day(3), printingID: "OP01-001_p2"),
            OwnedCard(card: nami, quantity: 1, condition: .damaged, dateAdded: day(1)),
            OwnedCard(card: izo, quantity: 3, condition: .lightlyPlayed, dateAdded: day(4)),
            OwnedCard(card: nami, quantity: 1, condition: .nearMint, dateAdded: day(6), printingID: "OP01-016_r1"),
            OwnedCard(card: nami, quantity: 1, condition: .nearMint, dateAdded: day(0), printingID: "OP01-016_p1"),
            gone,
        ]
        context = ModelContext(container)
        owned.forEach { context.insert($0) }
    }

    override func tearDown() {
        owned = []
        context = nil
        container = nil
    }

    private func keys(_ sort: CollectionSort, query: String = "", filter: PrintingFilter = .all,
                      rarities: [String] = []) -> [String] {
        CollectionList.rows(owned, query: query, sort: sort, filter: filter, rarities: rarities).map { "\($0.printing)/\($0.quantity)" }
    }

    func testAddsConditionsTogetherOneRowPerCardAndPrinting() {
        let nami = CollectionList.rows(owned, query: "nami", sort: .number)
        XCTAssertEqual(nami.map { "\($0.printing)/\($0.quantity)" }, ["OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"])
        XCTAssertEqual(nami.first?.dateAdded, owned[0].dateAdded) // the most recent of its copies
    }

    func testRecentFirstSkippingCardsNotInCatalog() {
        XCTAssertEqual(keys(.recent), ["OP01-016_r1/1", "EB01-002/3", "OP01-001_p2/1", "OP01-016/3", "OP01-016_p1/1"])
    }

    func testByNumberThenPrinting() {
        XCTAssertEqual(keys(.number), ["EB01-002/3", "OP01-001_p2/1", "OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"])
    }

    func testByNameThenNumber() {
        XCTAssertEqual(keys(.name), ["EB01-002/3", "OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1", "OP01-001_p2/1"])
    }

    func testSearchesLikeBrowse() {
        XCTAssertEqual(keys(.number, query: "straw hat"), ["OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"])
    }

    func testFiltersStandardOrAlternateArt() {
        XCTAssertEqual(keys(.number, filter: .standard), ["EB01-002/3", "OP01-016/3"])
        XCTAssertEqual(keys(.number, filter: .alternate), ["OP01-001_p2/1", "OP01-016_p1/1", "OP01-016_r1/1"])
    }

    func testFiltersByTheCardsRarityAnyOfSeveral() {
        XCTAssertEqual(keys(.number, rarities: ["L"]), ["OP01-001_p2/1"])
        XCTAssertEqual(keys(.number, filter: .standard, rarities: ["L", "C"]), ["EB01-002/3", "OP01-016/3"])
        XCTAssertEqual(keys(.number, rarities: ["SEC"]), [])
        XCTAssertEqual(keys(.number, rarities: []).count, 5)
    }

    /// Mirrors 'totals standard and alternate art per card' in web/src/lib/collection.test.ts.
    func testTotalsStandardAndAlternateArtPerCard() {
        let splits = CollectionList.printingSplits(owned)
        XCTAssertEqual(splits["OP01-016"], .init(standard: 3, alternate: 2))
        XCTAssertEqual(splits["OP01-016"]?.total, 5)
        XCTAssertEqual(splits["OP01-016"]?.summary, "Total 5 · 3 standard · 2 alt art")
        XCTAssertEqual(CollectionList.totalsByCard(owned), ["OP01-016": 5, "OP01-001": 1, "EB01-002": 3])
        XCTAssertEqual(CollectionList.alternateArtCopies(owned), 3)
    }

    func testTotals() {
        let totals = CollectionList.totals(owned)
        XCTAssertEqual(totals.unique, 3)
        XCTAssertEqual(totals.copies, 9)
    }

    func testStandardArtPrintingIDIsStoredAsNil() {
        let card = Card(id: "OP01-002", name: "Law", setCode: "OP01", cardNumber: "OP01-002", rarity: "C")
        let entry = OwnedCard(card: card, printingID: "OP01-002")
        XCTAssertNil(entry.printingID)
        XCTAssertEqual(entry.printing, "OP01-002")
        XCTAssertFalse(entry.isAlternateArt)
    }
}
