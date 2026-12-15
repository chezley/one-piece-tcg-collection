import XCTest
import SwiftData
@testable import OnePieceTCG

final class DeckBuilderViewModelTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var repository: SwiftDataDeckRepository!

    private let playRates = PlayRateStore(dataset: PlayRateDataset(
        generatedAt: "", windowDays: 90, from: "", to: "", sources: [:],
        leaders: ["L-RED": LeaderPlayRates(decks: 10, tournamentDecks: 4, simDecks: 6, cards: [
            "RED-2": CardPlayRate(rate: 0.9, avgCopies: 4, tournamentRate: 1, simRate: 0.83),
            "RED-1": CardPlayRate(rate: 0.3, avgCopies: 2, tournamentRate: nil, simRate: 0.5),
        ])]
    ))

    override func setUpWithError() throws {
        container = PersistenceController.makeContainer(inMemory: true)
        context = ModelContext(container)
        repository = SwiftDataDeckRepository(modelContext: context)
        for (id, type) in [("L-RED", "Leader"), ("L-UNPLAYED", "Leader"), ("RED-1", "Character"),
                           ("RED-2", "Event"), ("RED-3", "Character"), ("RED-4", "Stage")] {
            context.insert(Card(id: id, name: id, setCode: "T", cardNumber: id, rarity: "C", type: type, colors: ["Red"]))
        }
        try context.save()
    }

    override func tearDownWithError() throws {
        container = nil
        context = nil
        repository = nil
    }

    private func model(leader: String) throws -> DeckBuilderViewModel {
        let leaderCard = try XCTUnwrap(try repository.card(withID: leader))
        let deck = try repository.createDeck(name: "Test", leader: leaderCard)
        return DeckBuilderViewModel(deck: deck, repository: repository, playRates: playRates)
    }

    func testUnplayedCardsAreHiddenByDefaultAndSortedByPlayRate() throws {
        let model = try model(leader: "L-RED")

        XCTAssertTrue(model.hidesUnplayedCards)
        XCTAssertEqual(model.filteredPool.map(\.id), ["RED-2", "RED-1"])
        XCTAssertEqual(model.unplayedCardCount, 2)
    }

    func testUnplayedCardsCanBeShownAfterThePlayedOnes() throws {
        let model = try model(leader: "L-RED")

        model.showUnplayedCards = true

        XCTAssertEqual(model.filteredPool.map(\.id), ["RED-2", "RED-1", "RED-3", "RED-4"])
    }

    func testLeaderWithoutPlayRateDataShowsEveryEligibleCard() throws {
        let model = try model(leader: "L-UNPLAYED")

        XCTAssertFalse(model.hasPlayRateData)
        XCTAssertFalse(model.hidesUnplayedCards)
        XCTAssertEqual(model.filteredPool.map(\.id), ["RED-1", "RED-2", "RED-3", "RED-4"])
    }

    // MARK: rename (ticket #202)

    func testRenameSavesACleanedName() throws {
        let model = try model(leader: "L-RED")
        XCTAssertTrue(model.rename(to: "  Red   Aggro "))
        XCTAssertEqual(model.deck.name, "Red Aggro")
        XCTAssertNil(model.errorMessage)
    }

    func testRenameRefusesATakenOrEmptyNameWithAMessage() throws {
        let red = try XCTUnwrap(try repository.card(withID: "L-RED"))
        try repository.createDeck(name: "Zoro", leader: red)
        let model = try model(leader: "L-RED")
        XCTAssertFalse(model.rename(to: "zoro"))
        XCTAssertEqual(model.errorMessage, "You already have a deck called “zoro”. Pick another name.")
        XCTAssertEqual(model.deck.name, "Test")
        XCTAssertFalse(model.rename(to: "   "))
        XCTAssertEqual(model.errorMessage, "Give the deck a name.")
    }
}
