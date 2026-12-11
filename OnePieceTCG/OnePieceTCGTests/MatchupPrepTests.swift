import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/matchupPrep.test.ts and Android MatchupPrepTest.kt.
final class MatchupPrepTests: XCTestCase {
    private typealias P = MatchupPrep

    private func card(_ id: String, _ category: String, _ cost: Int?, _ power: Int?, _ effect: String? = nil, _ trigger: String? = nil) -> P.PrepCard {
        P.PrepCard(id: id, category: category, cost: cost, power: power, effect: effect, trigger: trigger)
    }

    private func leader(_ entries: Int, _ decks: Int, _ cards: [String: CardPlayRate] = [:]) -> LeaderPlayRates {
        LeaderPlayRates(decks: decks, tournamentDecks: decks, simDecks: 0, entries: entries, cards: cards)
    }

    private func rate(_ r: Double, _ copies: Double = 4) -> CardPlayRate {
        CardPlayRate(rate: r, avgCopies: copies, tournamentRate: nil, simRate: nil)
    }

    private func first(_ text: String) -> P.Removal? { P.removals(text).first }

    // MARK: removals

    func testReadsKOWithACostLimit() {
        XCTAssertEqual(
            P.removals("[On Play] K.O. up to 1 of your opponent's Characters with a cost of 4 or less."),
            [P.Removal(kind: .ko, characters: true, stages: false, maxCost: 4, exactCost: nil, maxPower: nil, restedOnly: false)]
        )
    }

    func testReadsBaseCostPowerAndBasePowerLimits() {
        XCTAssertEqual(first("K.O. up to 2 of your opponent's Characters with a base cost of 3 or less.")?.maxCost, 3)
        XCTAssertEqual(first("K.O. up to 1 of your opponent's Characters with 3000 power or less.")?.maxPower, 3000)
        let bounce = first("Return up to 1 of your opponent's Characters with a base power of 3000 or less to the owner's hand.")
        XCTAssertEqual(bounce?.kind, .bounce)
        XCTAssertEqual(bounce?.maxPower, 3000)
    }

    func testReadsAnExactCostAndRestedOnlyTargets() {
        let stage = first("K.O. up to 1 of your opponent's Stages with a cost of 7.")
        XCTAssertEqual(stage?.kind, .ko)
        XCTAssertEqual(stage?.characters, false)
        XCTAssertEqual(stage?.stages, true)
        XCTAssertEqual(stage?.exactCost, 7)
        XCTAssertNil(stage?.maxCost)
        let rested = first("K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.")
        XCTAssertEqual(rested?.restedOnly, true)
        XCTAssertEqual(rested?.maxCost, 5)
    }

    func testReadsReturnBottomTrashAndRest() {
        let bounce = first("Return up to 1 of your opponent's Characters to the owner's hand.")
        XCTAssertEqual(bounce?.kind, .bounce)
        XCTAssertNil(bounce?.maxCost)
        let bottom = first("Place up to 1 Character with a base cost of 1 at the bottom of the owner's deck.")
        XCTAssertEqual(bottom?.kind, .bottom)
        XCTAssertEqual(bottom?.exactCost, 1)
        let trash = first("Trash up to 1 of your opponent's Characters with a cost of 2 or less.")
        XCTAssertEqual(trash?.kind, .trash)
        XCTAssertEqual(trash?.maxCost, 2)
        let rest = first("Rest up to 1 of your opponent's cards.")
        XCTAssertEqual(rest?.kind, .rest)
        XCTAssertEqual(rest?.characters, true)
        XCTAssertEqual(rest?.stages, true)
    }

    func testReadsEveryClauseAndCurlyApostrophes() {
        let r = P.removals("• Rest up to 1 of your opponent’s Characters with a cost of 5 or less.\n• K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.")
        XCTAssertEqual(r.map(\.kind), [.rest, .ko])
    }

    func testSkipsConditionsItCannotJudgeAndEffectsOnYourOwnCards() {
        XCTAssertEqual(P.removals("K.O. up to 1 of your opponent's Characters with a cost equal to or less than the number of your opponent's Life cards."), [])
        XCTAssertEqual(P.removals("K.O. up to 2 of your opponent's Characters with a total power of 4000 or less."), [])
        XCTAssertEqual(P.removals("K.O. up to 1 of your opponent's Characters with a cost of 6 or more."), [])
        XCTAssertEqual(P.removals("Rest up to 1 of your Characters."), [])
        XCTAssertEqual(P.removals("Return up to 1 Character card from your trash to your hand."), [])
        XCTAssertEqual(P.removals("Place up to 1 Character card from your trash at the bottom of your deck."), [])
        XCTAssertEqual(P.removals(nil), [])
    }

    // MARK: keywords

    func testFindsBlockerAndRushAsKeywordsOnly() {
        XCTAssertTrue(P.hasBlocker(card("B", "Character", 2, 3000, "[Blocker] (After your opponent declares an attack, you may rest this card.)")))
        XCTAssertTrue(P.hasBlocker(card("B", "Character", 2, 3000, "If you have 3 Life, this Character gains [Blocker].")))
        XCTAssertFalse(P.hasBlocker(card("B", "Character", 2, 3000, "Your opponent cannot activate [Blocker].")))
        XCTAssertTrue(P.hasRush(card("R", "Character", 5, 6000, "[Rush] (This card can attack on the turn in which it is played.)")))
        XCTAssertTrue(P.hasRush(card("R", "Character", 5, 6000, "[On Play] Draw 1 card.\n[Rush]")))
        XCTAssertFalse(P.hasRush(card("R", "Character", 5, 6000, nil)))
    }

    // MARK: canHit

    private lazy var ko4 = first("K.O. up to 1 of your opponent's Characters with a cost of 4 or less.")!

    func testCanHitComparesCostAndPower() {
        XCTAssertTrue(P.canHit(ko4, card("T", "Character", 4, 5000)))
        XCTAssertFalse(P.canHit(ko4, card("T", "Character", 5, 5000)))
        let p = first("K.O. up to 1 of your opponent's Characters with 5000 power or less.")!
        XCTAssertTrue(P.canHit(p, card("T", "Character", 9, 5000)))
        XCTAssertFalse(P.canHit(p, card("T", "Character", 1, 6000)))
    }

    func testCanHitOnlyTheCategoriesItNames() {
        XCTAssertFalse(P.canHit(ko4, card("S", "Stage", 1, nil)))
        XCTAssertFalse(P.canHit(ko4, card("E", "Event", 1, nil)))
        let stage = first("K.O. up to 1 of your opponent's Stages with a cost of 3 or less.")!
        XCTAssertTrue(P.canHit(stage, card("S", "Stage", 1, nil)))
        XCTAssertFalse(P.canHit(stage, card("T", "Character", 1, 1000)))
    }

    // MARK: answers

    private lazy var yours = [
        card("REST", "Character", 3, 4000, "[On Play] Rest up to 1 of your opponent's Characters with a cost of 6 or less."),
        card("KO", "Event", 2, nil, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 5 or less."),
        card("WALL", "Character", 2, 2000, "[Blocker] (After your opponent declares an attack, you may rest this card.)"),
        card("SMALL", "Event", 1, nil, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 2 or less."),
        card("TRIG", "Event", 1, nil, nil, "Return up to 1 of your opponent's Characters with a cost of 5 or less to the owner's hand."),
        card("RESTED", "Event", 1, nil, "[Main] K.O. up to 1 of your opponent's rested Characters with a cost of 6 or less."),
    ]

    func testAnswersStrongestFirstRestedOnlyLast() {
        let answers = P.answers(for: card("T", "Character", 5, 7000, "[Rush]"), from: yours)
        XCTAssertEqual(answers, [
            P.Answer(cardID: "KO", kind: .ko, restedOnly: false),
            P.Answer(cardID: "TRIG", kind: .bounce, restedOnly: false),
            P.Answer(cardID: "REST", kind: .rest, restedOnly: false),
            P.Answer(cardID: "WALL", kind: .blocker, restedOnly: false),
            P.Answer(cardID: "RESTED", kind: .ko, restedOnly: true),
        ])
    }

    func testAnswersListBlockersOnlyAgainstRush() {
        XCTAssertEqual(P.answers(for: card("T", "Character", 6, 7000), from: yours).map(\.cardID), ["REST", "RESTED"])
    }

    func testAnswersGiveEachCardItsBestAnswerOnce() {
        let both = card("BOTH", "Character", 4, 5000, "[On Play] Rest up to 1 of your opponent's Characters.\n[When Attacking] K.O. up to 1 of your opponent's Characters with a cost of 3 or less.")
        XCTAssertEqual(P.answers(for: card("T", "Character", 3, 4000), from: [both]), [P.Answer(cardID: "BOTH", kind: .ko, restedOnly: false)])
        XCTAssertEqual(P.answers(for: card("T", "Character", 4, 4000), from: [both]), [P.Answer(cardID: "BOTH", kind: .rest, restedOnly: false)])
    }

    // MARK: opponents, key cards, rows

    private lazy var dataset = PlayRateDataset(
        generatedAt: "", windowDays: 0, from: "", to: "", sources: [:],
        leaders: [
            "ME": leader(300, 100),
            "BIG": leader(500, 200, [
                "BIG_A": rate(1, 4), "BIG_B": rate(1, 3), "BIG_E": rate(0.9, 2), "BIG_C": rate(0.6),
                "BIG_RARE": rate(0.2), "MISSING": rate(0.95),
            ]),
            "MID": leader(200, 50, ["MID_A": rate(0.8)]),
            "TIE": leader(200, 0),
            "TINY": leader(5, 5),
        ],
        matchups: [
            "ME": ["BIG": MatchupRecord(games: 40, wins: 22, firstGames: 20, firstWins: 12, secondGames: 20, secondWins: 10)],
        ]
    )

    func testOpponentsMostPlayedFirstOwnAndRarelyPlayedLeft() {
        let opps = P.opponents(dataset, leaderID: "ME")
        XCTAssertEqual(opps.map(\.id), ["BIG", "MID", "TIE"])
        XCTAssertEqual(opps[0].playShare, 500.0 / 1205.0, accuracy: 1e-9)
        XCTAssertEqual(opps[1].playShare, 200.0 / 1205.0, accuracy: 1e-9)
        XCTAssertEqual(P.opponents(dataset, leaderID: "ME", count: 1).map(\.id), ["BIG"])
        XCTAssertTrue(P.opponents(.empty, leaderID: "ME").isEmpty)
    }

    func testKeyCardsMostPlayedThenCopiesThenID() {
        XCTAssertEqual(P.keyCards(dataset, leaderID: "BIG").map(\.cardID), ["BIG_A", "BIG_B", "MISSING", "BIG_E", "BIG_C"])
        XCTAssertEqual(P.keyCards(dataset, leaderID: "BIG", count: 2).map(\.cardID), ["BIG_A", "BIG_B"])
        XCTAssertTrue(P.keyCards(dataset, leaderID: "NOBODY").isEmpty)
    }

    private lazy var catalog: [String: P.PrepCard] = [
        "ME": card("ME", "Leader", nil, 5000, "[Activate: Main] K.O. up to 1 of your opponent's Characters with a cost of 1 or less."),
        "KO3": card("KO3", "Event", 1, nil, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 3 or less."),
        "BIG_A": card("BIG_A", "Character", 1, 2000),
        "BIG_B": card("BIG_B", "Character", 7, 9000, "[Rush]"),
        "BIG_E": card("BIG_E", "Event", 2, nil),
        "BIG_C": card("BIG_C", "Stage", 1, nil),
        "MID_A": card("MID_A", "Character", 3, 5000),
    ]

    private func prep() -> [P.Row] {
        let catalog = self.catalog
        return P.rows(dataset, leaderID: "ME", yourCardIDs: ["ME", "KO3", "UNKNOWN"], lookup: { catalog[$0] })
    }

    func testRowsCoverTheLikelyOpponentsWithYourRecord() {
        let rows = prep()
        XCTAssertEqual(rows.map(\.opponent), ["BIG", "MID", "TIE"])
        XCTAssertEqual(rows[0].lists, 200)
        XCTAssertEqual(rows[0].record.overall, MatchupSplit(games: 40, wins: 22))
        XCTAssertEqual(rows[0].record.overall.winRate, 0.55)
        XCTAssertEqual(rows[0].record.first?.winRate, 0.6)
        XCTAssertNil(rows[1].record.overall.winRate)
        XCTAssertEqual(rows[2].threats, [])
    }

    func testRowsListKeyCardsFoundInTheCatalogWithYourAnswers() {
        let rows = prep()
        let threats = rows[0].threats
        XCTAssertEqual(threats.map(\.cardID), ["BIG_A", "BIG_B", "BIG_E", "BIG_C"])
        XCTAssertEqual(threats.map(\.answerable), [true, true, false, true])
        XCTAssertEqual(threats.map { $0.answers.map(\.cardID) }, [["ME", "KO3"], [], [], []])
        XCTAssertEqual(threats[0].rate, 1)
        XCTAssertEqual(threats[0].avgCopies, 4)
        XCTAssertEqual(rows[1].threats.map { $0.answers.map(\.cardID) }, [["KO3"]])
    }
}
