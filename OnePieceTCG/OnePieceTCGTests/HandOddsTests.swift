import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/handOdds.test.ts.
final class HandOddsTests: XCTestCase {
    // MARK: Hypergeometric odds

    func testBinomialCoefficients() {
        XCTAssertEqual(HandOdds.choose(50, 5), 2_118_760)
        XCTAssertEqual(HandOdds.choose(46, 5), 1_370_754)
        XCTAssertEqual(HandOdds.choose(5, 0), 1)
        XCTAssertEqual(HandOdds.choose(4, 5), 0)
    }

    func testKnownValuesForAFiftyCardDeck() {
        // 1 − C(46,5)/C(50,5): a 4-of in the opening hand.
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 4, seen: 5), 0.3530395137, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 4, seen: 6), 0.4105471125, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 4, seen: 7), 0.4641337386, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 4, seen: 8), 0.5139817629, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 8, seen: 5), 0.5985066737, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 12, seen: 5), 0.7630963394, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 1, seen: 5), 0.1, accuracy: 1e-12)
    }

    func testEdgeCases() {
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 0, seen: 5), 0)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 50, seen: 5), 1)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 50, hits: 4, seen: 0), 0)
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 0, hits: 0, seen: 5), 0)
        // Seeing more cards than the deck holds sees every card.
        XCTAssertEqual(HandOdds.chanceAtLeastOne(deckSize: 3, hits: 1, seen: 5), 1)
    }

    func testMulligansHandsWithoutAHit() {
        XCTAssertEqual(HandOdds.chanceWithMulligan(deckSize: 50, hits: 4, seen: 5), 0.5814421291, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceWithMulligan(deckSize: 50, hits: 4, seen: 8), 0.6855654050, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.chanceWithMulligan(deckSize: 50, hits: 0, seen: 8), 0)
    }

    // MARK: formatOdds

    func testFormatOddsShowsOneDecimal() {
        XCTAssertEqual(HandOdds.formatOdds(0.3530395137), "35.3%")
        XCTAssertEqual(HandOdds.formatOdds(0.1), "10.0%")
        XCTAssertEqual(HandOdds.formatOdds(0.99996), "100.0%")
        XCTAssertEqual(HandOdds.formatOdds(0), "0%")
        XCTAssertEqual(HandOdds.formatOdds(1), "100%")
    }

    // MARK: Cards seen by turn

    func testSkipsTheTurnOneDrawGoingFirst() {
        XCTAssertEqual((0...3).map { HandOdds.cardsSeen(turn: $0, goingFirst: true) }, [5, 5, 6, 7])
        XCTAssertEqual((0...3).map { HandOdds.cardsSeen(turn: $0, goingFirst: false) }, [5, 6, 7, 8])
    }

    func testBuildsTheOddsTable() {
        let rows = HandOdds.oddsTable(deckSize: 50, hits: 4, goingFirst: false)
        XCTAssertEqual(rows.map(\.label), ["Opening hand", "By turn 1", "By turn 2", "By turn 3"])
        XCTAssertEqual(rows.map(\.seen), [5, 6, 7, 8])
        XCTAssertEqual(rows[3].noMulligan, 0.5139817629, accuracy: 1e-9)
        XCTAssertEqual(rows[3].withMulligan, 0.6855654050, accuracy: 1e-9)
        XCTAssertEqual(HandOdds.oddsTable(deckSize: 50, hits: 4, goingFirst: true)[1].noMulligan, 0.3530395137, accuracy: 1e-9)
    }

    // MARK: Groups

    private let lines: [(card: HandOdds.OddsCard, count: Int)] = [
        (HandOdds.OddsCard(id: "A", cost: 1, effect: nil), 4),
        (HandOdds.OddsCard(id: "B", cost: 2, effect: "[On Play] Look at 5 cards from the top of your deck; reveal up to 1…"), 4),
        (HandOdds.OddsCard(id: "C", cost: 2, effect: nil), 3),
        (HandOdds.OddsCard(id: "D", cost: 4, effect: "[On Play] look at up to 3 cards from the top of your deck"), 2),
        (HandOdds.OddsCard(id: "E", cost: 5, effect: "Look at 5 cards from the top of your opponent’s deck"), 1),
    ]

    func testFindsSearchers() {
        XCTAssertEqual(lines.map { HandOdds.isSearcher(effect: $0.card.effect) }, [false, true, false, true, false])
    }

    func testCountsCopiesPerGroup() {
        XCTAssertEqual(HandOdds.copiesWhere(lines) { HandOdds.inGroup(.cost2, $0) }, 7)
        XCTAssertEqual(HandOdds.copiesWhere(lines) { HandOdds.inGroup(.cost1to2, $0) }, 11)
        XCTAssertEqual(HandOdds.copiesWhere(lines) { HandOdds.inGroup(.searcher, $0) }, 6)
        XCTAssertEqual(HandOdds.copiesWhere(lines) { $0.id == "A" || $0.id == "E" }, 5)
    }

    // MARK: Simulator

    func testSeededRandomSequenceIsMulberry32() {
        var random = HandOdds.SeededRandom(seed: 42)
        XCTAssertEqual(random.next(), 0.6011037519201636, accuracy: 1e-15)
        XCTAssertEqual(random.next(), 0.44829055899754167, accuracy: 1e-15)
        XCTAssertEqual(random.next(), 0.8524657934904099, accuracy: 1e-15)
        var zero = HandOdds.SeededRandom(seed: 0)
        XCTAssertEqual(zero.next(), 0.26642920868471265, accuracy: 1e-15)
        var max = HandOdds.SeededRandom(seed: 4_294_967_295)
        XCTAssertEqual(max.next(), 0.8964226141106337, accuracy: 1e-15)
    }

    func testShufflesTheSameWayForTheSameSeed() {
        var random = HandOdds.SeededRandom(seed: 7)
        XCTAssertEqual(HandOdds.shuffled(Array(0...9), &random), [6, 5, 8, 1, 2, 3, 4, 7, 9, 0])
    }

    func testExpandsADeckInCardIDOrder() {
        XCTAssertEqual(HandOdds.expandDeck(["B": 2, "A": 1, "C": 0]), ["A", "B", "B"])
    }

    func testDealsMulligansOnceAndDrawsAfterTheLifeCards() {
        var random = HandOdds.SeededRandom(seed: 2026)
        var hand = HandOdds.dealHand(["A": 4, "B": 4, "C": 2], &random, goingFirst: false, life: 2)
        XCTAssertEqual(hand.order.joined(separator: ","), "B,B,A,C,A,A,C,B,A,B")
        XCTAssertEqual(hand.opening, ["B", "B", "A", "C", "A"])
        XCTAssertEqual(hand.drawn, [])
        XCTAssertTrue(hand.canMulligan)

        hand = HandOdds.mulligan(hand, &random)
        XCTAssertEqual(hand.order.joined(separator: ","), "B,C,C,B,A,A,A,A,B,B")
        XCTAssertFalse(hand.canMulligan)
        XCTAssertEqual(HandOdds.mulligan(hand, &random), hand)

        // Going second: one draw on turn 1, skipping the 2 Life cards.
        hand = HandOdds.nextTurn(hand)
        XCTAssertEqual(hand.opening, ["B", "C", "C", "B", "A"])
        XCTAssertEqual(hand.drawn, ["A"])
        hand = HandOdds.nextTurn(HandOdds.nextTurn(hand))
        XCTAssertEqual(hand.drawn, ["A", "B", "B"])
        XCTAssertFalse(hand.canDraw)
        XCTAssertEqual(HandOdds.nextTurn(hand), hand)
    }

    func testDrawsNothingOnTurnOneGoingFirst() {
        var random = HandOdds.SeededRandom(seed: 1)
        let hand = HandOdds.nextTurn(HandOdds.dealHand(["A": 50], &random, goingFirst: true))
        XCTAssertEqual(hand.drawn, [])
        XCTAssertEqual(HandOdds.nextTurn(hand).drawn, ["A"])
        XCTAssertFalse(hand.canMulligan)
    }

    func testStopsDrawingWhenASmallDeckRunsOut() {
        var random = HandOdds.SeededRandom(seed: 1)
        let hand = HandOdds.nextTurn(HandOdds.nextTurn(HandOdds.nextTurn(
            HandOdds.dealHand(["A": 6], &random, goingFirst: false))))
        XCTAssertEqual(hand.opening, ["A", "A", "A", "A", "A"])
        XCTAssertEqual(hand.drawn, [])
    }
}
