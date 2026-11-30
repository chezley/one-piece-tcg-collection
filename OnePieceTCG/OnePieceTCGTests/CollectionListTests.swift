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
        func card(_ id: String, _ name: String, traits: [String] = []) -> Card {
            Card(id: id, name: name, setCode: String(id.prefix(4)), cardNumber: id, rarity: "C", cost: 1,
                 type: "Character", colors: ["Red"], traits: traits)
        }
        func day(_ d: Int) -> Date { Date(timeIntervalSince1970: 1_767_225_600 + Double(d) * 86_400) }
        let nami = card("OP01-016", "Nami", traits: ["Straw Hat Crew"])
        let zoro = card("OP01-001", "Zoro")
        let izo = card("EB01-002", "Izo")
        let gone = OwnedCard(card: card("GONE-001", "Gone"), quantity: 1, condition: .nearMint, dateAdded: day(5))
        gone.card = nil // its card is no longer in the catalog
        owned = [
            OwnedCard(card: nami, quantity: 2, condition: .nearMint, dateAdded: day(2)),
            OwnedCard(card: zoro, quantity: 1, condition: .nearMint, dateAdded: day(3)),
            OwnedCard(card: nami, quantity: 1, condition: .damaged, dateAdded: day(1)),
            OwnedCard(card: izo, quantity: 3, condition: .lightlyPlayed, dateAdded: day(4)),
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

    private func keys(_ query: String = "", _ sort: CollectionSort) -> [String] {
        CollectionList.rows(owned, query: query, sort: sort).map { "\($0.card?.id ?? "?")/\($0.condition.rawValue)" }
    }

    func testRecentFirstSkippingCardsNotInCatalog() {
        XCTAssertEqual(keys(.recent), ["EB01-002/Lightly Played", "OP01-001/Near Mint", "OP01-016/Near Mint", "OP01-016/Damaged"])
    }

    func testByNumberThenCondition() {
        XCTAssertEqual(keys(.number), ["EB01-002/Lightly Played", "OP01-001/Near Mint", "OP01-016/Damaged", "OP01-016/Near Mint"])
    }

    func testByNameThenNumber() {
        XCTAssertEqual(keys(.name), ["EB01-002/Lightly Played", "OP01-016/Near Mint", "OP01-016/Damaged", "OP01-001/Near Mint"])
    }

    func testSearchesLikeBrowse() {
        XCTAssertEqual(keys("straw hat", .number), ["OP01-016/Damaged", "OP01-016/Near Mint"])
    }

    func testTotals() {
        let totals = CollectionList.totals(owned)
        XCTAssertEqual(totals.unique, 3)
        XCTAssertEqual(totals.copies, 7)
    }
}

/// Mirrors the printing cases of 'printings in the collection' in `web/src/lib/collection.test.ts`.
final class CollectionListPrintingTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var owned: [OwnedCard] = []

    override func setUp() {
        container = PersistenceController.makeContainer(inMemory: true)
        func card(_ id: String, _ name: String) -> Card {
            Card(id: id, name: name, setCode: String(id.prefix(4)), cardNumber: id, rarity: "C", cost: 1,
                 type: "Character", colors: ["Red"])
        }
        func day(_ d: Int) -> Date { Date(timeIntervalSince1970: 1_767_225_600 + Double(d) * 86_400) }
        let nami = card("OP01-016", "Nami")
        let zoro = card("OP01-001", "Zoro")
        owned = [
            OwnedCard(card: nami, quantity: 1, condition: .nearMint, dateAdded: day(1), printingID: "OP01-016_r1"),
            OwnedCard(card: nami, quantity: 2, condition: .nearMint, dateAdded: day(2)),
            OwnedCard(card: nami, quantity: 1, condition: .damaged, dateAdded: day(3), printingID: "OP01-016_p1"),
            OwnedCard(card: zoro, quantity: 1, condition: .nearMint, dateAdded: day(4), printingID: "OP01-001_p2"),
        ]
        context = ModelContext(container)
        owned.forEach { context.insert($0) }
    }

    override func tearDown() {
        owned = []
        context = nil
        container = nil
    }

    private func keys(_ filter: PrintingFilter = .all) -> [String] {
        CollectionList.rows(owned, query: "", sort: .number, filter: filter).map { "\($0.printing)/\($0.condition.rawValue)" }
    }

    func testByNumberThenPrintingThenCondition() {
        XCTAssertEqual(keys(), ["OP01-001_p2/Near Mint", "OP01-016/Near Mint", "OP01-016_p1/Damaged", "OP01-016_r1/Near Mint"])
    }

    func testFiltersStandardOrAlternateArt() {
        XCTAssertEqual(keys(.standard), ["OP01-016/Near Mint"])
        XCTAssertEqual(keys(.alternate), ["OP01-001_p2/Near Mint", "OP01-016_p1/Damaged", "OP01-016_r1/Near Mint"])
    }

    func testLabels() {
        XCTAssertEqual(owned.map(CollectionList.label), [
            "Reprint 1 · Near Mint", "Near Mint", "Parallel 1 · Damaged", "Parallel 2 · Near Mint",
        ])
        XCTAssertEqual(CollectionList.alternateArtCopies(owned), 3)
    }

    /// Mirrors 'totals standard and alternate art per card' in web/src/lib/collection.test.ts.
    func testTotalsStandardAndAlternateArtPerCard() {
        let splits = CollectionList.printingSplits(owned)
        XCTAssertEqual(splits["OP01-016"], .init(standard: 2, alternate: 2, printings: 3))
        XCTAssertEqual(splits["OP01-016"]?.total, 4)
        XCTAssertEqual(splits["OP01-001"], .init(standard: 0, alternate: 1, printings: 1))
        XCTAssertEqual(splits["OP01-016"]?.summary, "Total 4 · 2 standard · 2 alt art")
    }

    func testStandardArtPrintingIDIsStoredAsNil() {
        let card = Card(id: "OP01-002", name: "Law", setCode: "OP01", cardNumber: "OP01-002", rarity: "C")
        let entry = OwnedCard(card: card, printingID: "OP01-002")
        XCTAssertNil(entry.printingID)
        XCTAssertEqual(entry.printing, "OP01-002")
        XCTAssertFalse(entry.isAlternateArt)
    }
}
