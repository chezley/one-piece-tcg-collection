import XCTest
import SwiftData
@testable import OnePieceTCG

@MainActor
final class CardRepositoryTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var repository: SwiftDataCardRepository!

    override func setUpWithError() throws {
        container = PersistenceController.makeContainer(inMemory: true)
        context = ModelContext(container)
        repository = SwiftDataCardRepository(modelContext: context)
    }

    override func tearDownWithError() throws {
        container = nil
        context = nil
        repository = nil
    }

    private func makeCard(id: String = "OP01-001", setCode: String = "OP01") -> Card {
        Card(id: id, name: "Monkey D. Luffy", setCode: setCode, cardNumber: id, rarity: "L")
    }

    func testAddingOwnedCardCreatesEntry() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCard(card, quantity: 2, condition: .nearMint)

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 2)
        XCTAssertEqual(owned.first?.card?.id, card.id)
    }

    func testAddingOwnedCardTwiceIncrementsQuantityInsteadOfDuplicating() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCard(card, quantity: 1, condition: .nearMint)
        try repository.addOwnedCard(card, quantity: 2, condition: .nearMint)

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 3)
    }

    func testRemovingOwnedCard() throws {
        let card = makeCard()
        context.insert(card)
        let ownedCard = try repository.addOwnedCard(card, quantity: 1, condition: .nearMint)

        try repository.removeOwnedCard(ownedCard)

        XCTAssertTrue(try repository.fetchOwnedCards().isEmpty)
    }

    func testUpdatingQuantityToZeroRemovesTheOwnedCard() throws {
        let card = makeCard()
        context.insert(card)
        let ownedCard = try repository.addOwnedCard(card, quantity: 3, condition: .nearMint)

        try repository.updateOwnedCard(ownedCard, quantity: 0)

        XCTAssertTrue(try repository.fetchOwnedCards().isEmpty)
    }

    func testFetchCardsBySet() throws {
        let op01Card = makeCard(id: "OP01-001", setCode: "OP01")
        let op02Card = makeCard(id: "OP02-001", setCode: "OP02")
        context.insert(op01Card)
        context.insert(op02Card)

        let result = try repository.fetchCards(inSet: "OP01")

        XCTAssertEqual(result.map(\.id), ["OP01-001"])
    }

    func testDataPersistsAcrossRelaunchUsingFileBackedStore() throws {
        let storeURL = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString)
            .appendingPathExtension("store")
        defer { try? FileManager.default.removeItem(at: storeURL) }

        do {
            let firstLaunchContainer = PersistenceController.makeContainer(url: storeURL)
            let firstLaunchContext = ModelContext(firstLaunchContainer)
            let firstLaunchRepository = SwiftDataCardRepository(modelContext: firstLaunchContext)

            let card = makeCard()
            firstLaunchContext.insert(card)
            try firstLaunchRepository.addOwnedCard(card, quantity: 4, condition: .lightlyPlayed)
        }

        let secondLaunchContainer = PersistenceController.makeContainer(url: storeURL)
        let secondLaunchContext = ModelContext(secondLaunchContainer)
        let secondLaunchRepository = SwiftDataCardRepository(modelContext: secondLaunchContext)

        let owned = try secondLaunchRepository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 4)
        XCTAssertEqual(owned.first?.condition, .lightlyPlayed)
    }

    /// Mirrors 'counts copies per printing, standard art by default' in web/src/lib/collection.test.ts.
    func testCountsCopiesPerPrinting() throws {
        let card = makeCard()
        context.insert(card)

        try repository.setOwnedQuantity(2, of: card, printingID: nil)
        try repository.setOwnedQuantity(3, of: card, printingID: "OP01-001_p1")
        try repository.setOwnedQuantity(1, of: card, printingID: "OP01-001") // the base ID means standard art

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(Set(owned.map { "\($0.printing)|\($0.quantity)" }), ["OP01-001|1", "OP01-001_p1|3"])
        XCTAssertEqual(owned.filter(\.isAlternateArt).map(\.printingID), ["OP01-001_p1"])
        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: nil), 1)
        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: "OP01-001_p1"), 3)
        XCTAssertEqual(try repository.ownedQuantitiesByPrinting(of: card), ["OP01-001": 1, "OP01-001_p1": 3])
    }

    /// Mirrors 'adds and removes copies four at a time, per printing' in web/src/lib/collection.test.ts.
    func testAddsAndRemovesCopiesFourAtATimePerPrinting() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCopies(4, of: card)
        try repository.addOwnedCopies(4, of: card, printingID: "OP01-001")
        try repository.addOwnedCopies(1, of: card, printingID: "OP01-001_p1")
        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: nil), 8)
        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: "OP01-001_p1"), 1)

        try repository.addOwnedCopies(-4, of: card)
        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: nil), 4)
        try repository.addOwnedCopies(-4, of: card)
        try repository.addOwnedCopies(-4, of: card) // nothing left to remove
        try repository.addOwnedCopies(0, of: card)

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.map(\.printingID), ["OP01-001_p1"])
        XCTAssertEqual(owned.first?.quantity, 1)
    }

    func testRemovesAPrintingWhenSetToZero() throws {
        let card = makeCard()
        context.insert(card)

        try repository.setOwnedQuantity(2, of: card, printingID: nil)
        try repository.setOwnedQuantity(4, of: card, printingID: "OP01-001_p2")
        try repository.setOwnedQuantity(0, of: card, printingID: "OP01-001_p2")
        try repository.setOwnedQuantity(0, of: card, printingID: "OP01-001_p3") // nothing to remove

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 2)
        XCTAssertNil(owned.first?.printingID)
    }

    /// Mirrors 'adds together and merges copies saved in different conditions' in web/src/lib/collection.test.ts.
    func testAddsTogetherAndMergesCopiesInDifferentConditions() throws {
        let card = makeCard()
        context.insert(card)
        let older = Date(timeIntervalSince1970: 1_767_225_600)
        let newer = older.addingTimeInterval(86_400)
        context.insert(OwnedCard(card: card, quantity: 2, condition: .nearMint, dateAdded: older))
        context.insert(OwnedCard(card: card, quantity: 1, condition: .damaged, dateAdded: newer))
        try context.save()

        XCTAssertEqual(try repository.ownedQuantity(of: card, printingID: nil), 3)

        try repository.setOwnedQuantity(4, of: card, printingID: nil)
        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 4)
        XCTAssertEqual(owned.first?.condition, .nearMint)
        XCTAssertEqual(owned.first?.dateAdded, newer)
    }

    func testLooksUpCardsAndSets() throws {
        context.insert(makeCard(id: "OP01-001"))
        context.insert(CardSet(code: "OP01", name: "Romance Dawn"))
        try context.save()

        XCTAssertEqual(try repository.card(withID: "OP01-001")?.id, "OP01-001")
        XCTAssertNil(try repository.card(withID: "NOPE"))
        XCTAssertEqual(try repository.cardSet(code: "OP01")?.name, "Romance Dawn")
    }
}
