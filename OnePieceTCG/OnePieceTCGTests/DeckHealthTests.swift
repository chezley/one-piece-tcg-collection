import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/deckHealth.test.ts.
final class DeckHealthTests: XCTestCase {
    private typealias HealthCard = DeckHealth.HealthCard

    private static func card(
        _ id: String,
        category: CardCategory? = .character,
        cost: Int? = 2,
        counter: Int? = 1000,
        trigger: String? = nil,
        effect: String? = nil
    ) -> HealthCard {
        HealthCard(id: id, category: category, cost: cost, counter: counter, trigger: trigger, effect: effect)
    }

    private static let cards: [String: HealthCard] = [
        "C1": card("C1", cost: 1, counter: 1000),
        "C2": card("C2", cost: 2, counter: 2000),
        "C5": card("C5", cost: 5, counter: nil, effect: "[Blocker] (After your opponent declares an attack…)"),
        "C12": card("C12", cost: 12, counter: nil),
        "E1": card("E1", category: .event, cost: 1, counter: nil, trigger: "Activate this card’s [Main] effect."),
        "S1": card("S1", category: .stage, cost: 1, counter: nil),
        "G1": card("G1", cost: 3, counter: 1000, effect: "[DON!! x1] This Character gains [Blocker]."),
    ]
    private let lookup: (String) -> HealthCard? = { DeckHealthTests.cards[$0] }

    private func event(_ standings: [TournamentStanding]) -> TournamentEvent {
        TournamentEvent(id: "e", name: "Event", date: "2026-11-01", kind: "regional", country: nil, format: "OP17", players: 64, url: "", standings: standings)
    }

    private func standing(_ place: Int, _ leader: String, _ cards: [String: Int]?) -> TournamentStanding {
        TournamentStanding(place: place, player: "p\(place)", leader: leader, record: nil, cards: cards)
    }

    // MARK: deckMetrics

    func testCountsCurveCountersTriggersBlockersAndTypes() {
        let m = DeckHealth.metrics(["C1": 4, "C2": 4, "C5": 2, "C12": 1, "E1": 3, "S1": 1, "G1": 2, "XX": 4], lookup: lookup)
        XCTAssertEqual(m.cards, 17) // XX is not in the catalog
        XCTAssertEqual(m.curve, [0, 8, 4, 2, 0, 2, 0, 0, 0, 0, 1])
        XCTAssertEqual(m.counterTotal, 14000) // 4 × 1000 + 4 × 2000 + 2 × 1000
        XCTAssertEqual(m.counter1000, 6)
        XCTAssertEqual(m.counter2000, 4)
        XCTAssertEqual(m.noCounter, 7)
        XCTAssertEqual(m.triggers, 3)
        XCTAssertEqual(m.blockers, 2)
        XCTAssertEqual(m.characters, 13)
        XCTAssertEqual(m.events, 3)
        XCTAssertEqual(m.stages, 1)
        let costSum: Double = 44 // 4 + 8 + 10 + 12 + 3 + 1 + 6
        XCTAssertEqual(m.averageCost, costSum / 17, accuracy: 1e-9)
    }

    func testEmptyDeckIsAllZeros() {
        let m = DeckHealth.metrics([:], lookup: lookup)
        XCTAssertEqual(m.cards, 0)
        XCTAssertEqual(m.averageCost, 0)
        XCTAssertTrue(m.curve.allSatisfy { $0 == 0 })
    }

    func testOnlyCountsTheBlockerKeywordItself() {
        XCTAssertTrue(DeckHealth.isBlocker(Self.cards["C5"]!))
        XCTAssertTrue(DeckHealth.isBlocker(Self.card("x", effect: "[On Play] Draw 1 card.\n[Blocker]")))
        XCTAssertFalse(DeckHealth.isBlocker(Self.cards["G1"]!))
        XCTAssertFalse(DeckHealth.isBlocker(Self.card("x")))
    }

    // MARK: benchmark

    private var events: [TournamentEvent] {
        [
            event([
                standing(1, "L1", ["C1": 4, "C2": 4]),
                standing(2, "L1", ["C1": 8]),
                standing(9, "L1", ["C12": 8]),
                standing(3, "L2", ["C5": 8]),
                standing(4, "L1", nil),
            ]),
            event([standing(12, "L3", ["E1": 4])]),
        ]
    }

    func testAveragesTheTopEightListsForTheLeader() throws {
        let b = try XCTUnwrap(DeckHealth.benchmark(events, leaderID: "L1", lookup: lookup))
        XCTAssertEqual(b.lists, 2)
        XCTAssertTrue(b.topCut)
        XCTAssertEqual(b.metrics.counterTotal, 10000) // (12,000 + 8,000) / 2
        XCTAssertEqual(b.metrics.counter1000, 6)
        XCTAssertEqual(b.metrics.counter2000, 2)
        XCTAssertEqual(b.metrics.curve[1], 6)
    }

    func testFallsBackToEveryListWhenNoneMadeTheTopEight() throws {
        let b = try XCTUnwrap(DeckHealth.benchmark(events, leaderID: "L3", lookup: lookup))
        XCTAssertEqual(b.lists, 1)
        XCTAssertFalse(b.topCut)
        XCTAssertEqual(b.metrics.events, 4)
    }

    func testIsNilForALeaderWithoutLists() {
        XCTAssertNil(DeckHealth.benchmark(events, leaderID: "L9", lookup: lookup))
        XCTAssertNil(DeckHealth.average([]))
    }

    // MARK: notes

    private var bench: DeckHealth.Benchmark {
        // 14,000 counter, 6 +1000, 4 +2000
        DeckHealth.Benchmark(metrics: DeckHealth.metrics(["C1": 6, "C2": 4, "E1": 2], lookup: lookup), lists: 5, topCut: true)
    }

    func testNoNotesWhenTheDeckMatchesTheBenchmark() {
        XCTAssertEqual(DeckHealth.notes(bench.metrics, benchmark: bench), [])
    }

    func testExplainsBigGapsInPlainLanguage() {
        let deck = DeckHealth.metrics(["C5": 8, "E1": 4], lookup: lookup)
        XCTAssertEqual(DeckHealth.notes(deck, benchmark: bench), [
            "You run 14,000 less counter than the average top-8 list (avg 14,000).",
            "Your curve is higher than the average top-8 list: average cost 3.7 vs 1.3.",
            "You run 6 fewer +1000 counter cards than the average top-8 list (avg 6).",
            "You run 4 fewer +2000 counter cards than the average top-8 list (avg 4).",
            "You run 10 more cards without a counter than the average top-8 list (avg 2).",
            "You run 8 more Blockers than the average top-8 list (avg 0).",
        ])
    }

    func testNamesTheReferenceWhenNoTopEightListsExist() {
        let deck = DeckHealth.metrics(["C1": 6, "C2": 4, "E1": 2, "S1": 3], lookup: lookup)
        let b = DeckHealth.Benchmark(metrics: bench.metrics, lists: 5, topCut: false)
        XCTAssertEqual(DeckHealth.notes(deck, benchmark: b), [
            "You run 3 more Stages than the average tournament list (avg 0).",
        ])
    }

    // MARK: formatting

    func testFormatsNumbersTheSameOnEveryPlatform() {
        XCTAssertEqual(DeckHealth.formatOne(8.46), "8.5")
        XCTAssertEqual(DeckHealth.formatOne(9), "9")
        XCTAssertEqual(DeckHealth.formatOne(8.96), "9")
        XCTAssertEqual(DeckHealth.formatThousands(14000), "14,000")
        XCTAssertEqual(DeckHealth.formatThousands(1_234_567.4), "1,234,567")
        XCTAssertEqual(DeckHealth.formatThousands(950), "950")
        XCTAssertEqual(DeckHealth.format(.counterTotal, 21377.55), "21,378")
        XCTAssertEqual(DeckHealth.format(.triggers, 2.25), "2.3")
        XCTAssertEqual(DeckHealth.curveLabel(0), "0")
        XCTAssertEqual(DeckHealth.curveLabel(10), "10+")
    }
}
