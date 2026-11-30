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
}
