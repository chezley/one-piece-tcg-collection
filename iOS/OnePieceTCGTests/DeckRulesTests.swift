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

    // MARK: - Leader deckbuilding rules (same cases as web/src/lib/deckRules.test.ts)
    // The sweep over every Leader in CatalogData runs in the web test only: both apps read the same files.

    private let nami = DeckCard(id: "P-117", category: .leader, colors: ["Blue"],
                                effect: "Under the rules of this game, you can only include {East Blue} type cards in your deck and when your deck is reduced to 0, you win the game instead of losing.")
    private let rayleigh = DeckCard(id: "OP12-001", category: .leader, colors: ["Red"],
                                    effect: "Under the rules of this game, you cannot include cards with a cost of 5 or more in your deck.")
    private let imu = DeckCard(id: "OP13-079", category: .leader, colors: ["Black"],
                               effect: "Under the rules of this game, you cannot include Events with a cost of 2 or more in your deck and at the start of the game, play up to 1 {Mary Geoise} type Stage card from your deck.")

    private func card(_ id: String, _ category: CardCategory, _ colors: [String], cost: Int?, traits: [String] = []) -> DeckCard {
        DeckCard(id: id, category: category, colors: colors, cost: cost, traits: traits)
    }

    func testLeaderRulesAreReadFromTheLeaderText() {
        XCTAssertEqual(DeckRules.leaderRules(nami), [.onlyType("East Blue")])
        XCTAssertEqual(DeckRules.leaderRules(rayleigh), [.cost(category: nil, cost: 5, orMore: true)])
        XCTAssertEqual(DeckRules.leaderRules(imu), [.cost(category: .event, cost: 2, orMore: true)])
        XCTAssertEqual(DeckRules.leaderRules(redLeader), [])
    }

    func testLeaderRulesOnlyEastBlueForPromoNami() {
        XCTAssertNil(DeckRules.eligibilityViolation(card("A", .character, ["Blue"], cost: 3, traits: ["East Blue", "Straw Hat Crew"]), for: nami))
        let violation = DeckRules.eligibilityViolation(card("B", .character, ["Blue"], cost: 3, traits: ["Navy"]), for: nami)
        XCTAssertEqual(violation, .leaderRule("B", .onlyType("East Blue")))
        XCTAssertEqual(violation?.description, "B isn't allowed by your Leader: only {East Blue} type cards.")
        XCTAssertNotNil(DeckRules.eligibilityViolation(card("C", .event, ["Blue"], cost: 1), for: nami))
    }

    func testLeaderRulesNoCostFiveOrMoreForRayleigh() {
        XCTAssertNil(DeckRules.eligibilityViolation(card("A", .character, ["Red"], cost: 4), for: rayleigh))
        XCTAssertEqual(DeckRules.eligibilityViolation(card("B", .event, ["Red"], cost: 5), for: rayleigh)?.description,
                       "B isn't allowed by your Leader: no cards with a cost of 5 or more.")
        XCTAssertNotNil(DeckRules.eligibilityViolation(card("C", .character, ["Red"], cost: 7), for: rayleigh))
    }

    func testLeaderRulesNoEventsCostTwoOrMoreForImu() {
        XCTAssertNil(DeckRules.eligibilityViolation(card("A", .event, ["Black"], cost: 1), for: imu))
        XCTAssertNil(DeckRules.eligibilityViolation(card("B", .character, ["Black"], cost: 9), for: imu))
        XCTAssertEqual(DeckRules.eligibilityViolation(card("C", .event, ["Black"], cost: 2), for: imu)?.description,
                       "C isn't allowed by your Leader: no Events with a cost of 2 or more.")
    }

    func testLeaderRulesComeAfterColorsAndApplyToAdditionsAndWholeDecks() {
        XCTAssertEqual(DeckRules.eligibilityViolation(card("A", .character, ["Red"], cost: 1, traits: ["Navy"]), for: nami), .colorMismatch("A"))
        XCTAssertEqual(DeckRules.additionViolation(adding: card("B", .character, ["Red"], cost: 6), to: [:], leader: rayleigh),
                       .leaderRule("B", .cost(category: nil, cost: 5, orMore: true)))
        XCTAssertEqual(DeckRules.validate(leader: rayleigh, cards: [card("B", .character, ["Red"], cost: 6): 1]),
                       [.leaderRule("B", .cost(category: nil, cost: 5, orMore: true)), .wrongDeckSize(1)])
    }
}
