import XCTest
@testable import OnePieceTCG

final class DeckRulesTests: XCTestCase {
    private let redLeader = DeckCard(id: "OP01-001", category: .leader, colors: ["Red"])
    private let redGreenLeader = DeckCard(id: "OP01-002", category: .leader, colors: ["Red", "Green"])

    private func card(_ id: String, _ category: CardCategory = .character, _ colors: [String] = ["Red"]) -> DeckCard {
        DeckCard(id: id, category: category, colors: colors)
    }

    func testOnlyCardsSharingALeaderColorAreEligible() {
        XCTAssertTrue(DeckRules.isEligible(card("A", .character, ["Red"]), for: redLeader))
        XCTAssertFalse(DeckRules.isEligible(card("B", .character, ["Blue"]), for: redLeader))
        XCTAssertTrue(DeckRules.isEligible(card("C", .event, ["Green"]), for: redGreenLeader))
        XCTAssertTrue(DeckRules.isEligible(card("D", .stage, ["Blue", "Red"]), for: redLeader), "multicolor card sharing one color")
        XCTAssertFalse(DeckRules.isEligible(card("E", .character, ["Blue", "Purple"]), for: redGreenLeader))
    }

    func testLeadersAreNeverEligibleForTheMainDeck() {
        XCTAssertEqual(DeckRules.eligibilityViolation(card("L", .leader, ["Red"]), for: redLeader), .leaderInMainDeck("L"))
    }

    func testCannotAddWithoutALeader() {
        XCTAssertEqual(DeckRules.additionViolation(adding: card("A"), to: [:], leader: nil), .noLeader)
    }

    func testAtMostFourCopies() {
        XCTAssertNil(DeckRules.additionViolation(adding: card("A"), to: ["A": 3], leader: redLeader))
        XCTAssertEqual(DeckRules.additionViolation(adding: card("A"), to: ["A": 4], leader: redLeader), .tooManyCopies("A", 4))
    }

    func testMainDeckCapsAtFiftyCards() {
        var counts: [String: Int] = [:]
        for i in 0..<12 { counts["C\(i)"] = 4 }   // 48
        counts["X"] = 2                            // 50
        XCTAssertEqual(DeckRules.totalCards(counts), 50)
        XCTAssertEqual(DeckRules.additionViolation(adding: card("NEW"), to: counts, leader: redLeader), .deckFull)
    }

    // Same cases as `addableCopies` in web/src/lib/deckRules.test.ts.
    func testAddableCopiesAddsFourOfANewCard() {
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: [:], leader: redLeader), 4)
    }

    func testAddableCopiesTopsUpToTheCopyLimit() {
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: ["A": 1], leader: redLeader), 3)
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: ["A": 4], leader: redLeader), 0)
    }

    func testAddableCopiesStopsAtFiftyCards() {
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: ["other": DeckRules.mainDeckSize - 2], leader: redLeader), 2)
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: ["other": DeckRules.mainDeckSize], leader: redLeader), 0)
    }

    func testAddableCopiesAddsNothingThatBreaksARule() {
        XCTAssertEqual(DeckRules.addableCopies(of: card("B", .character, ["Blue"]), to: [:], leader: redLeader), 0)
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: [:], leader: nil), 0)
    }

    func testAddableCopiesHonoursASmallerRequest() {
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: [:], leader: redLeader, wanted: 1), 1)
        XCTAssertEqual(DeckRules.addableCopies(of: card("A"), to: [:], leader: redLeader, wanted: 0), 0)
    }

    func testValidateAcceptsAFiftyCardDeckPlusLeader() {
        var cards: [DeckCard: Int] = [:]
        for i in 0..<12 { cards[card("C\(i)")] = 4 }
        cards[card("X", .event)] = 2
        XCTAssertEqual(DeckRules.validate(leader: redLeader, cards: cards), [])
    }

    func testValidateReportsWrongSizeAndOffColorCards() {
        let cards: [DeckCard: Int] = [card("A"): 4, card("B", .character, ["Blue"]): 1]
        let issues = DeckRules.validate(leader: redLeader, cards: cards)
        XCTAssertTrue(issues.contains(.colorMismatch("B")))
        XCTAssertTrue(issues.contains(.wrongDeckSize(5)))
    }

    // Same cases as '"any number of this card" cards' in web/src/lib/deckRules.test.ts.
    private let pacifista = DeckCard(
        id: "OP01-075", category: .character, colors: ["Red"],
        effect: "Under the rules of this game, you may have any number of this card in your deck. [Blocker]"
    )

    func testAnyNumberCardsLiftTheCopyLimit() {
        XCTAssertEqual(DeckRules.copyLimit(card("A")), 4)
        XCTAssertEqual(DeckRules.copyLimit(pacifista), DeckRules.mainDeckSize)
        XCTAssertNil(DeckRules.additionViolation(adding: pacifista, to: ["OP01-075": 9], leader: redLeader))
        XCTAssertEqual(DeckRules.addableCopies(of: pacifista, to: ["OP01-075": 4], leader: redLeader), 4)
    }

    func testAnyNumberCardsAreLegalWithMoreThanFourCopies() {
        var cards: [DeckCard: Int] = [pacifista: 10]
        for i in 0..<10 { cards[card("X-\(i)")] = 4 }
        XCTAssertEqual(DeckRules.validate(leader: redLeader, cards: cards), [])
    }
}
