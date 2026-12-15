import XCTest
import SwiftData
@testable import OnePieceTCG

final class DeckRepositoryTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var repository: SwiftDataDeckRepository!
    private var redLeader: Card!
    private var blueLeader: Card!

    override func setUpWithError() throws {
        container = PersistenceController.makeContainer(inMemory: true)
        context = ModelContext(container)
        repository = SwiftDataDeckRepository(modelContext: context)
        redLeader = insert("L-RED", type: "Leader", colors: ["Red"])
        blueLeader = insert("L-BLUE", type: "Leader", colors: ["Blue"])
        try context.save()
    }

    override func tearDownWithError() throws {
        container = nil
        context = nil
        repository = nil
    }

    @discardableResult
    private func insert(_ id: String, type: String = "Character", colors: [String] = ["Red"]) -> Card {
        let card = Card(id: id, name: id, setCode: "T", cardNumber: id, rarity: "C", type: type, colors: colors)
        context.insert(card)
        return card
    }

    func testEligibleCardsMatchLeaderColorsAndExcludeLeaders() throws {
        insert("RED-1"); insert("RED-EVENT", type: "Event"); insert("BLUE-1", colors: ["Blue"])
        insert("RB-1", colors: ["Red", "Blue"]); insert("RED-STAGE", type: "Stage")
        try context.save()

        let ids = Set(try repository.eligibleCards(for: redLeader).map(\.id))

        XCTAssertEqual(ids, ["RED-1", "RED-EVENT", "RB-1", "RED-STAGE"])
    }

    func testImportDeckAddsTheListUnderTheRules() throws {
        insert("RED-1"); insert("RED-2", type: "Event"); insert("BLUE-1", colors: ["Blue"])
        try context.save()

        let deck = try repository.importDeck(name: "Imported", leader: redLeader,
                                             cards: ["RED-1": 4, "RED-2": 2, "BLUE-1": 1, "MISSING": 3])
        XCTAssertEqual(deck.name, "Imported")
        XCTAssertEqual(deck.leaderID, "L-RED")
        XCTAssertEqual(deck.counts, ["RED-1": 4, "RED-2": 2])
        XCTAssertEqual(try repository.fetchDecks().count, 1)
    }

    func testCreateDeckRequiresALeader() throws {
        let character = insert("RED-1")
        XCTAssertThrowsError(try repository.createDeck(name: "x", leader: character))
        let deck = try repository.createDeck(name: "Red", leader: redLeader)
        XCTAssertEqual(deck.leaderID, "L-RED")
        XCTAssertEqual(try repository.fetchDecks().count, 1)
    }

    func testAddingEnforcesCopyLimitAndColors() throws {
        let red = insert("RED-1"), blue = insert("BLUE-1", colors: ["Blue"])
        let deck = try repository.createDeck(name: "Red", leader: redLeader)

        for _ in 0..<4 { try repository.addCopy(of: red, to: deck) }
        XCTAssertThrowsError(try repository.addCopy(of: red, to: deck)) {
            XCTAssertEqual($0 as? DeckRepositoryError, .rule(.tooManyCopies("RED-1", 4)))
        }
        XCTAssertThrowsError(try repository.addCopy(of: blue, to: deck)) {
            XCTAssertEqual($0 as? DeckRepositoryError, .rule(.colorMismatch("BLUE-1")))
        }
        XCTAssertEqual(deck.counts, ["RED-1": 4])
    }

    func testDeckStopsAtFiftyCards() throws {
        let deck = try repository.createDeck(name: "Red", leader: redLeader)
        let cards = (0..<13).map { insert("RED-\($0)") }
        for card in cards.prefix(12) { for _ in 0..<4 { try repository.addCopy(of: card, to: deck) } } // 48
        try repository.addCopy(of: cards[12], to: deck)
        try repository.addCopy(of: cards[12], to: deck) // 50

        XCTAssertEqual(deck.mainDeckCount, 50)
        XCTAssertThrowsError(try repository.addCopy(of: cards[12], to: deck)) {
            XCTAssertEqual($0 as? DeckRepositoryError, .rule(.deckFull))
        }
    }

    func testRemovingLastCopyDeletesEntry() throws {
        let red = insert("RED-1")
        let deck = try repository.createDeck(name: "Red", leader: redLeader)
        try repository.addCopy(of: red, to: deck)
        try repository.removeCopy(of: red, from: deck)
        XCTAssertTrue(deck.entries.isEmpty)
    }

    func testAddingFourAtOnceCapsAtTheCopyLimitAndDeckSize() throws {
        let deck = try repository.createDeck(name: "Red", leader: redLeader)
        let cards = (0..<13).map { insert("RED-\($0)") }
        try repository.addCopy(of: cards[0], to: deck)
        try repository.addCopies(4, of: cards[0], to: deck)
        XCTAssertEqual(deck.counts["RED-0"], 4, "tops up to 4 copies")
        XCTAssertThrowsError(try repository.addCopies(4, of: cards[0], to: deck)) {
            XCTAssertEqual($0 as? DeckRepositoryError, .rule(.tooManyCopies("RED-0", 4)))
        }

        for card in cards[1..<12] { try repository.addCopies(4, of: card, to: deck) } // 48
        try repository.addCopies(4, of: cards[12], to: deck)
        XCTAssertEqual(deck.counts["RED-12"], 2, "only what fits in 50 cards")
        XCTAssertEqual(deck.mainDeckCount, 50)
    }

    func testRemovingFourAtOnceRemovesEveryCopy() throws {
        let red = insert("RED-1")
        let deck = try repository.createDeck(name: "Red", leader: redLeader)
        try repository.addCopies(4, of: red, to: deck)
        try repository.removeCopies(4, of: red, from: deck)
        XCTAssertTrue(deck.entries.isEmpty)

        try repository.addCopies(3, of: red, to: deck)
        try repository.removeCopies(4, of: red, from: deck)
        XCTAssertTrue(deck.entries.isEmpty, "removing more than the deck holds just empties it")
    }

    func testChangingLeaderDropsCardsOutsideItsColors() throws {
        let red = insert("RED-1"), both = insert("RB-1", colors: ["Red", "Blue"])
        let deck = try repository.createDeck(name: "Deck", leader: redLeader)
        try repository.addCopy(of: red, to: deck)
        try repository.addCopy(of: both, to: deck)

        try repository.setLeader(blueLeader, for: deck)

        XCTAssertEqual(deck.leaderID, "L-BLUE")
        XCTAssertEqual(deck.counts, ["RB-1": 1])
    }

    func testArtChoiceIsSavedAndDroppedWithTheCard() throws {
        let red = Card(id: "RED-1", name: "Red", setCode: "T", cardNumber: "RED-1", rarity: "C",
                       type: "Character", colors: ["Red"], variants: ["RED-1_p1", "RED-1_p2"])
        context.insert(red)
        let deck = try repository.createDeck(name: "Deck", leader: redLeader)
        try repository.addCopy(of: red, to: deck)

        try repository.setArt("RED-1_p2", for: red, in: deck)
        XCTAssertEqual(deck.printing(of: red), "RED-1_p2")
        try repository.setArt("RED-1_p9", for: red, in: deck) // not a printing of this card: ignored
        XCTAssertEqual(deck.printing(of: red), "RED-1_p2")
        try repository.setArt("RED-1", for: red, in: deck)
        XCTAssertEqual(deck.art, [:])

        try repository.setArt("RED-1_p1", for: red, in: deck)
        try repository.setLeader(blueLeader, for: deck) // RED-1 leaves the deck
        XCTAssertEqual(deck.art, [:])
    }

    func testOwnedCopiesSumsConditionsPerPrinting() throws {
        let red = insert("RED-1")
        context.insert(OwnedCard(card: red, quantity: 2, condition: .nearMint))
        context.insert(OwnedCard(card: red, quantity: 1, condition: .damaged))
        context.insert(OwnedCard(card: red, quantity: 1, condition: .damaged, printingID: "RED-1_p1"))
        try context.save()
        XCTAssertEqual(try repository.ownedCopies(), ["RED-1": 3, "RED-1_p1": 1])
    }

    func testMixingArtsIsSavedAndClearedByPickingOneArt() throws {
        let red = Card(id: "RED-1", name: "Red", setCode: "T", cardNumber: "RED-1", rarity: "C",
                       type: "Character", colors: ["Red"], variants: ["RED-1_p1", "RED-1_p2"])
        context.insert(red)
        let deck = try repository.createDeck(name: "Deck", leader: redLeader)
        try repository.addCopies(4, of: red, to: deck)

        try repository.stepArt("RED-1_p1", delta: 1, for: red, in: deck)
        try repository.stepArt("RED-1_p2", delta: 1, for: red, in: deck)
        XCTAssertEqual(deck.artSplit(of: red), [
            ArtCopies(printing: "RED-1", copies: 2), ArtCopies(printing: "RED-1_p1", copies: 1),
            ArtCopies(printing: "RED-1_p2", copies: 1),
        ])
        XCTAssertFalse(deck.canStepArt("RED-1", delta: 1, for: red))

        // Picking one art plays every copy in it.
        try repository.setArt("RED-1_p2", for: red, in: deck)
        XCTAssertEqual(deck.artCopies, [:])
        XCTAssertEqual(deck.artSplit(of: red), [ArtCopies(printing: "RED-1_p2", copies: 4)])

        try repository.stepArt("RED-1", delta: 1, for: red, in: deck)
        XCTAssertEqual(deck.artCopies, ["RED-1": 1])
        try repository.setLeader(blueLeader, for: deck) // RED-1 leaves the deck
        XCTAssertEqual(deck.artCopies, [:])
    }

    // MARK: - Tournament / Casual decks and the ban list

    func testTournamentDecksRefuseBannedCardsAndPairs() throws {
        let reject = insert("OP06-116") // banned
        let luffy = insert("OP11-040", type: "Leader") // banned with OP11-067
        let katakuri = insert("OP11-067")
        try context.save()

        let deck = try repository.createDeck(name: "T", leader: redLeader)
        XCTAssertEqual(deck.format, .tournament)
        XCTAssertThrowsError(try repository.addCopies(1, of: reject, to: deck)) { error in
            XCTAssertEqual(error as? DeckRepositoryError, .banned(.banned("OP06-116")))
        }
        XCTAssertEqual(deck.counts, [:])

        try repository.addCopies(2, of: katakuri, to: deck)
        XCTAssertThrowsError(try repository.setLeader(luffy, for: deck)) { error in
            XCTAssertEqual(error as? DeckRepositoryError, .banned(.bannedPair("OP11-040", "OP11-067")))
        }
        XCTAssertEqual(deck.leaderID, "L-RED")
    }

    func testTournamentDecksRefuseABannedLeader() throws {
        let law = insert("ST10-001", type: "Leader")
        try context.save()
        XCTAssertThrowsError(try repository.createDeck(name: "Law", leader: law, format: .tournament)) { error in
            XCTAssertEqual(error as? DeckRepositoryError, .banned(.banned("ST10-001")))
        }
        let casual = try repository.createDeck(name: "Law", leader: law, format: .casual)
        XCTAssertEqual(casual.format, .casual)
    }

    func testCasualDecksAcceptBannedCards() throws {
        let reject = insert("OP06-116")
        try context.save()
        let deck = try repository.createDeck(name: "Fun", leader: redLeader, format: .casual)
        try repository.addCopies(4, of: reject, to: deck)
        XCTAssertEqual(deck.counts, ["OP06-116": 4])

        // It can't become a tournament deck while it plays a banned card.
        XCTAssertThrowsError(try repository.setFormat(.tournament, for: deck))
        XCTAssertEqual(deck.format, .casual)
        try repository.removeCopies(4, of: reject, from: deck)
        try repository.setFormat(.tournament, for: deck)
        XCTAssertEqual(deck.format, .tournament)
        try repository.setFormat(.casual, for: deck)
        XCTAssertEqual(deck.format, .casual)

        let id = deck.id
        try repository.deleteDeck(deck)
        XCTAssertEqual(DeckFormatStore.format(of: id), .tournament)
    }

    func testImportedListsThatBreakTheBanListBecomeCasualDecks() throws {
        insert("RED-1"); insert("OP06-116")
        try context.save()
        let legal = try repository.importDeck(name: "Legal", leader: redLeader, cards: ["RED-1": 4])
        XCTAssertEqual(legal.format, .tournament)
        let banned = try repository.importDeck(name: "Old list", leader: redLeader, cards: ["RED-1": 4, "OP06-116": 2])
        XCTAssertEqual(banned.format, .casual)
        XCTAssertEqual(banned.counts, ["RED-1": 4, "OP06-116": 2])
    }

    func testImportedListsGoInTheChosenDecksTab() throws {
        insert("RED-1"); insert("OP06-116")
        try context.save()
        let casual = try repository.importDeck(name: "Fun", leader: redLeader, cards: ["RED-1": 4], format: .casual)
        XCTAssertEqual(casual.format, .casual)
        let competitive = try repository.importDeck(name: "Legal", leader: redLeader, cards: ["RED-1": 4], format: .tournament)
        XCTAssertEqual(competitive.format, .tournament)
        let bannedCasual = try repository.importDeck(name: "Old list", leader: redLeader, cards: ["RED-1": 4, "OP06-116": 2], format: .casual)
        XCTAssertEqual(bannedCasual.counts, ["RED-1": 4, "OP06-116": 2])
        let before = try repository.fetchDecks().count
        XCTAssertThrowsError(try repository.importDeck(name: "Old list", leader: redLeader,
                                                       cards: ["RED-1": 4, "OP06-116": 2], format: .tournament))
        XCTAssertEqual(try repository.fetchDecks().count, before)
    }

    // MARK: unique names (DeckNames)

    func testNewDecksGetAUniqueName() throws {
        let first = try repository.createDeck(name: "Zoro", leader: redLeader)
        let second = try repository.createDeck(name: "zoro", leader: redLeader)
        XCTAssertEqual(first.name, "Zoro")
        XCTAssertEqual(second.name, "zoro (2)")
    }

    func testRenameRefusesATakenOrEmptyName() throws {
        let zoro = try repository.createDeck(name: "Zoro", leader: redLeader)
        let nami = try repository.createDeck(name: "Nami", leader: blueLeader)
        XCTAssertThrowsError(try repository.rename(nami, to: " ZORO ")) { error in
            XCTAssertEqual(error as? DeckRepositoryError, .name("You already have a deck called “ZORO”. Pick another name."))
        }
        XCTAssertThrowsError(try repository.rename(nami, to: "  "))
        try repository.rename(zoro, to: "  Zoro   Red ")
        XCTAssertEqual(zoro.name, "Zoro Red")
        XCTAssertEqual(nami.name, "Nami")
    }
}
