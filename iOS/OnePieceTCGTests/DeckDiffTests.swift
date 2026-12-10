import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/deckDiff.test.ts.
final class DeckDiffTests: XCTestCase {
    private func standing(_ place: Int, _ leader: String, _ cards: [String: Int]? = nil) -> TournamentStanding {
        TournamentStanding(place: place, player: "p\(place)", leader: leader, record: nil, cards: cards)
    }

    private func event(_ id: String, _ date: String, _ standings: [TournamentStanding]) -> TournamentEvent {
        TournamentEvent(id: id, name: "Event \(id)", date: date, kind: "regional", country: nil, format: "OP17", players: 64, url: "", standings: standings)
    }

    private func red(_ id: String, effect: String? = nil) -> DeckCard {
        DeckCard(id: id, category: .character, colors: ["Red"], effect: effect)
    }

    private let leader = DeckCard(id: "L", category: .leader, colors: ["Red"])

    // MARK: overlap

    func testOverlapSumsTheSmallerCopyCountOfEachCard() {
        XCTAssertEqual(DeckDiff.overlap(["A": 4, "B": 2, "C": 1], ["A": 3, "B": 4, "D": 4]), 5)
        XCTAssertEqual(DeckDiff.overlap([:], ["A": 4]), 0)
    }

    // MARK: closestLists

    private var rankedEvents: [TournamentEvent] {
        [
            event("new", "2026-11-20", [standing(1, "L", ["A": 4, "B": 4]), standing(2, "X", ["A": 4]), standing(3, "L")]),
            event("old", "2026-10-01", [standing(5, "L", ["A": 4, "C": 4]), standing(2, "L", ["A": 4, "B": 4])]),
        ]
    }

    func testRanksTheLeadersListsByOverlapThenNewerEventThenBetterPlacing() {
        let ranked = DeckDiff.closestLists(rankedEvents, leaderID: "L", cards: ["A": 4, "C": 2])
        XCTAssertEqual(ranked.map(\.event.id), ["old", "new", "old"])
        XCTAssertEqual(ranked.map(\.standing.place), [5, 1, 2])
        XCTAssertEqual(ranked.map(\.overlap), [6, 4, 4])
    }

    func testSkipsOtherLeadersAndPlacingsWithoutAList() {
        XCTAssertEqual(DeckDiff.closestLists(rankedEvents, leaderID: "X", cards: [:]).map(\.event.id), ["new"])
        XCTAssertEqual(DeckDiff.closestLists(rankedEvents, leaderID: "Z", cards: ["A": 4]), [])
    }

    // MARK: diff

    func testListsAdditionsFirstThenCutsBiggestChangeFirst() {
        XCTAssertEqual(DeckDiff.diff(["A": 4, "B": 1, "C": 3, "D": 1], ["A": 4, "B": 3, "E": 4, "F": 2]), [
            DeckDiff.Line(id: "E", delta: 4, ours: 0, theirs: 4),
            DeckDiff.Line(id: "B", delta: 2, ours: 1, theirs: 3),
            DeckDiff.Line(id: "F", delta: 2, ours: 0, theirs: 2),
            DeckDiff.Line(id: "C", delta: -3, ours: 3, theirs: 0),
            DeckDiff.Line(id: "D", delta: -1, ours: 1, theirs: 0),
        ])
    }

    func testDiffIsEmptyWhenTheDeckMatchesTheList() {
        XCTAssertEqual(DeckDiff.diff(["A": 4, "B": 2], ["B": 2, "A": 4]), [])
    }

    // MARK: staples

    private var stapleEvents: [TournamentEvent] {
        [
            event("e1", "2026-11-01", [
                standing(1, "L", ["A": 4, "B": 2, "C": 1]),
                standing(2, "L", ["A": 4, "B": 2]),
                standing(3, "L", ["A": 3, "B": 1, "C": 1]),
                standing(4, "L", ["A": 4, "C": 1]),
                standing(5, "L", ["A": 4, "B": 3]),
                standing(12, "L", ["Z": 4]),
            ]),
        ]
    }

    func testUsesTheTop8ListsWhenThereAreAny() {
        XCTAssertEqual(DeckDiff.topLists(stapleEvents, leaderID: "L").count, 5)
    }

    func testFindsCardsInAtLeast80PercentOfTheTopListsWithTheirUsualCopies() {
        XCTAssertEqual(DeckDiff.stapleShare, 0.8)
        XCTAssertEqual(DeckDiff.staples(stapleEvents, leaderID: "L"), [
            DeckDiff.Staple(id: "A", share: 1, copies: 4), // 19 copies over 5 lists
            DeckDiff.Staple(id: "B", share: 0.8, copies: 2), // 8 over 4
        ])
    }

    func testUsesEveryListWhenTheLeaderHasNoTop8List() {
        let late = [event("e", "2026-11-01", [standing(9, "L", ["Z": 4]), standing(16, "L", ["Z": 2, "Y": 1])])]
        XCTAssertEqual(DeckDiff.staples(late, leaderID: "L"), [DeckDiff.Staple(id: "Z", share: 1, copies: 3)])
    }

    func testLeavesOutStaplesTheDeckAlreadyRuns() {
        XCTAssertEqual(DeckDiff.missingStaples(stapleEvents, leaderID: "L", cards: ["A": 1]).map(\.id), ["B"])
        XCTAssertEqual(DeckDiff.missingStaples(stapleEvents, leaderID: "L", cards: ["A": 4, "B": 2]), [])
        XCTAssertEqual(DeckDiff.missingStaples(stapleEvents, leaderID: "Q", cards: [:]), [])
    }

    // MARK: applicableCopies

    func testAddsAsManyCopiesAsTheRulesAllow() {
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: 3, card: red("A"), counts: ["A": 2], leader: leader), 2)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: 2, card: red("A"), counts: ["A": 1, "B": 48], leader: leader), 1)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: 2, card: red("A"), counts: ["B": 50], leader: leader), 0)
        let green = DeckCard(id: "G", category: .character, colors: ["Green"])
        XCTAssertEqual(DeckDiff.applicableCopies(id: "G", delta: 2, card: green, counts: [:], leader: leader), 0)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "Q", delta: 2, card: nil, counts: [:], leader: leader), 0)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: 2, card: red("A"), counts: [:], leader: nil), 0)
        let any = red("P", effect: "You may have any number of this card in your deck.")
        XCTAssertEqual(DeckDiff.applicableCopies(id: "P", delta: 6, card: any, counts: ["P": 4], leader: leader), 6)
    }

    func testCutsUpToTheCopiesInTheDeck() {
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: -3, card: red("A"), counts: ["A": 4], leader: leader), 3)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: -3, card: nil, counts: ["A": 2], leader: leader), 2)
        XCTAssertEqual(DeckDiff.applicableCopies(id: "A", delta: -1, card: red("A"), counts: [:], leader: leader), 0)
    }

    // MARK: labels

    func testFormatsChangesWithPlusAndMinusSigns() {
        XCTAssertEqual(DeckDiff.changeLabel(2, "Nami"), "+2 Nami")
        XCTAssertEqual(DeckDiff.changeLabel(-3, "Zoro"), "−3 Zoro")
    }

    func testNamesTheListByEventPlacingAndDate() {
        let e = event("e", "2026-11-01", [])
        XCTAssertEqual(DeckDiff.listLabel(event: e, standing: standing(1, "L")), "Event e · 1st · 2026-11-01")
        XCTAssertEqual(DeckDiff.listLabel(event: e, standing: standing(22, "L")), "Event e · 22nd · 2026-11-01")
    }
}
