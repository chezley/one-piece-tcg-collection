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

    func testDifferentConditionsAreSeparateEntries() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCard(card, quantity: 2, condition: .nearMint)
        try repository.addOwnedCard(card, quantity: 1, condition: .lightlyPlayed)

        XCTAssertEqual(try repository.fetchOwnedCards().count, 2)
        XCTAssertEqual(try repository.ownedQuantities(of: card), [.nearMint: 2, .lightlyPlayed: 1])
    }

    func testSetOwnedQuantityPerCondition() throws {
        let card = makeCard()
        context.insert(card)

        try repository.setOwnedQuantity(3, of: card, condition: .damaged)
        try repository.setOwnedQuantity(1, of: card, condition: .nearMint)
        try repository.setOwnedQuantity(2, of: card, condition: .damaged)
        XCTAssertEqual(try repository.ownedQuantities(of: card), [.damaged: 2, .nearMint: 1])

        try repository.setOwnedQuantity(0, of: card, condition: .damaged)
        XCTAssertEqual(try repository.ownedQuantities(of: card), [.nearMint: 1])
        try repository.setOwnedQuantity(0, of: card, condition: .heavilyPlayed) // nothing to remove
        XCTAssertEqual(try repository.fetchOwnedCards().count, 1)
    }

    /// Mirrors 'printings in the collection' in web/src/lib/collection.test.ts.
    func testStandardAndAlternateArtCopiesAreSeparateEntries() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCard(card, quantity: 2, condition: .nearMint)
        try repository.addOwnedCard(card, quantity: 1, condition: .nearMint, printingID: "OP01-001_p1")
        try repository.addOwnedCard(card, quantity: 1, condition: .nearMint, printingID: "OP01-001_p1")
        try repository.addOwnedCard(card, quantity: 1, condition: .nearMint, printingID: "OP01-001") // the base ID means standard art

        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 2)
        XCTAssertEqual(Set(owned.map { "\($0.printing)|\($0.quantity)" }), ["OP01-001|3", "OP01-001_p1|2"])
        XCTAssertEqual(owned.filter(\.isAlternateArt).map(\.printingID), ["OP01-001_p1"])
        XCTAssertEqual(try repository.ownedQuantities(of: card), [.nearMint: 5])
        XCTAssertEqual(try repository.ownedQuantities(of: card, printingID: "OP01-001"), [.nearMint: 3])
        XCTAssertEqual(try repository.ownedQuantities(of: card, printingID: "OP01-001_p1"), [.nearMint: 2])
        XCTAssertEqual(try repository.ownedQuantitiesByPrinting(of: card), ["OP01-001": 3, "OP01-001_p1": 2])
    }

    func testSetOwnedQuantityPerPrinting() throws {
        let card = makeCard()
        context.insert(card)

        try repository.addOwnedCard(card, quantity: 2, condition: .nearMint)
        try repository.setOwnedQuantity(4, of: card, condition: .nearMint, printingID: "OP01-001_p2")
        XCTAssertEqual(try repository.ownedQuantities(of: card, printingID: "OP01-001_p2"), [.nearMint: 4])

        try repository.setOwnedQuantity(0, of: card, condition: .nearMint, printingID: "OP01-001_p2")
        let owned = try repository.fetchOwnedCards()
        XCTAssertEqual(owned.count, 1)
        XCTAssertEqual(owned.first?.quantity, 2)
        XCTAssertNil(owned.first?.printingID)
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
