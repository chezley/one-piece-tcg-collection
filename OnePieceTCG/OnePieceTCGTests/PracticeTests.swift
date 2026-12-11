import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/practice.test.ts and android PracticeTest.kt.
final class PracticeTests: XCTestCase {
    typealias P = Practice

    private static func card(_ id: String, _ category: String, _ cost: Int?, counter: Int? = nil, power: Int? = nil, effect: String? = nil) -> P.PracticeCard {
        P.PracticeCard(id: id, name: id, category: category, cost: cost, power: power, counter: counter, colors: ["Red"], effect: effect)
    }

    private static let ramp = "[On Play] Add up to 1 DON!! card from your DON!! deck and set it as active."
    private static let restandMinks = "[Activate: Main] You may rest this Character: If your Leader has the {Minks} type, set up to 1 of your DON!! cards as active."

    private static let leader = P.PracticeCard(id: "L", name: "Test Leader", category: "Leader", cost: nil, power: 5000, colors: ["Red"], traits: ["Minks"], life: 5)
    private static let deck: [(card: P.PracticeCard, count: Int)] = [
        (card("A", "Character", 1, counter: 1000, power: 2000), 8),
        (card("B", "Character", 2, counter: 1000, power: 3000), 8),
        (card("C", "Character", 3, power: 5000), 8),
        (card("D", "Character", 4, power: 6000), 6),
        (card("E", "Character", 5, power: 7000), 4),
        (card("R", "Character", 2, counter: 1000, effect: ramp), 4),
        (card("S", "Character", 3, effect: restandMinks), 4),
        (card("V", "Event", 1, effect: "[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle."), 4),
        (card("W", "Event", 2, effect: "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active."), 4),
    ]
    private let rules = P.Rules(leader: PracticeTests.leader, deck: PracticeTests.deck)

    /// A round in turn 1's Main Phase with this hand and DON!!.
    private func inPlay(_ r: P.Rules, _ hand: [String], _ donActive: Int) -> P.State {
        var s = P.decide(r, P.newRound(r, seed: 2), keep: true)
        s.hand = hand
        s.donActive = donActive
        s.donRested = 0
        s.donDeck = 10 - donActive
        return s
    }

    private func play(_ id: String, pay: Bool = true, trash: [String] = []) -> P.Action { .play(card: id, pay: pay, trash: trash) }

    // MARK: Parsing effects that set DON!! as active

    func testReadsRampFromAnEvent() {
        XCTAssertEqual(
            P.donAbilities(category: "Event", effect: "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active."),
            [P.Ability(timing: .main, effects: [P.Effect(kind: .rampActive, amount: 1)])]
        )
    }

    func testReadsARestandWithARestThisCostAndALeaderTypeCondition() {
        XCTAssertEqual(
            P.donAbilities(category: "Character", effect: Self.restandMinks),
            [P.Ability(
                timing: .activateMain,
                cost: P.Cost(restSelf: true),
                effects: [P.Effect(kind: .restand, amount: 1, conditions: [.leader(traits: ["Minks"], attributes: [])])]
            )]
        )
    }

    func testReadsALeaderWithATrashCost() {
        let ab = P.donAbilities(
            category: "Leader",
            effect: "[Activate: Main] [Once Per Turn] You can trash 1 {Land of Wano} type card from your hand: Set up to 2 of your DON!! cards as active."
        )[0]
        XCTAssertTrue(ab.oncePerTurn)
        XCTAssertEqual(ab.cost, P.Cost(trash: 1, trashTrait: "Land of Wano"))
        XCTAssertEqual(ab.effects, [P.Effect(kind: .restand, amount: 2)])
    }

    func testReadsALeaderTriggerOnPlayingACharacterWithNoBaseEffect() {
        XCTAssertEqual(
            P.donAbilities(
                category: "Leader",
                effect: "[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active."
            ),
            [P.Ability(
                timing: .playVanilla,
                oncePerTurn: true,
                effects: [P.Effect(kind: .restand, amount: 2, conditions: [.count(.characters, n: 3, atMost: true)])]
            )]
        )
    }

    func testReadsFollowUpLimits() {
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[Activate: Main] Set up to 1 of your DON!! cards as active. Then, you cannot set DON!! cards as active using Character effects during this turn."
            )[0].restrictions,
            [.noCharacterDonEffects]
        )
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn."
            )[0].restrictions,
            [.characterCostBelow(5)]
        )
        let all = P.donAbilities(category: "Character", effect: "[On Play] Set all of your DON!! cards as active. Then, you cannot play cards from your hand during this turn.")[0]
        XCTAssertEqual(all.effects.map(\.kind), [.restand])
        XCTAssertEqual(all.effects.map(\.amount), [10])
        XCTAssertEqual(all.restrictions, [.noCards])
    }

    func testReadsARestDonCostWrittenAsACircledNumber() {
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play] ➀ (You may rest the specified number of DON!! cards in your cost area.): Add up to 1 DON!! card from your DON!! deck and set it as active."
            )[0].cost,
            P.Cost(restDon: 1)
        )
    }

    func testReadsAnExtraRestedDonNextToAnActiveOne() {
        let effects = P.donAbilities(
            category: "Character",
            effect: "[On Play] If your Leader has the {Navy} type, add up to 1 DON!! card from your DON!! deck and set it as active, and add up to 1 additional DON!! card and rest it."
        )[0].effects
        XCTAssertEqual(effects.map(\.kind), [.rampActive, .rampRested])
        XCTAssertEqual(effects.map(\.amount), [1, 1])
    }

    func testReadsSeveralConditionsNamesAndAttributes() {
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play]/[When Attacking] If your Leader has the {Supernovas} type and you have no other [Cavendish] Characters, set up to 2 of your DON!! cards as active."
            )[0].effects[0].conditions,
            [.leader(traits: ["Supernovas"], attributes: []), .noOtherNamed("Cavendish")]
        )
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[Blocker] (After your opponent declares an attack, you may rest this card to make it the new target of the attack.) [On Play] If your Leader has the {FILM} type or the <Strike> attribute, set up to 1 of your DON!! cards as active."
            )[0].effects[0].conditions,
            [.leader(traits: ["FILM"], attributes: ["Strike"])]
        )
    }

    func testDropsEffectsWhoseConditionIsAboutTheOpponent() {
        let ab = P.donAbilities(
            category: "Event",
            effect: "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active. Then, if your opponent has a Character with 6000 power or more, add up to 1 DON!! card from your DON!! deck and set it as active."
        )[0]
        XCTAssertEqual(ab.effects, [P.Effect(kind: .rampActive, amount: 1)])
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play] If your Leader has the {Foxy Pirates} type and the number of DON!! cards on your field is equal to or less than the number on your opponent's field, add up to 1 DON!! card from your DON!! deck and set it as active."
            ),
            []
        )
    }

    func testIgnoresEffectsOutsideYourMainPhaseOrLaterInTheTurn() {
        let none: [(String, String?)] = [
            ("Character", "[End of Your Turn] Set up to 1 of your DON!! cards as active."),
            ("Character", "[DON!! x2] [When Attacking] Set up to 1 of your DON!! cards as active."),
            ("Character", "[On Play] If your Leader has the {Supernovas} type, rest up to 1 of your opponent's Characters with a cost of 5 or less. Then, set up to 1 of your DON!! cards as active at the end of this turn."),
            ("Event", "[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle. Then, set up to 1 of your DON!! cards as active."),
            ("Character", "[On Play] Look at 5 cards from the top of your deck; reveal up to 1 card and add it to your hand."),
            ("Character", nil),
        ]
        for (category, effect) in none {
            XCTAssertEqual(P.donAbilities(category: category, effect: effect), [], effect ?? "nil")
        }
    }

    func testSkipsEffectsWhoseCostItCannotPlay() {
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play] You may add 1 card from the top of your Life cards to your hand: If your Leader has the {Kid Pirates} type, add up to 1 DON!! card from your DON!! deck and set it as active."
            ),
            []
        )
        XCTAssertEqual(
            P.donAbilities(
                category: "Character",
                effect: "[On Play] DON!! −2 (You may return the specified number of DON!! cards from your field to your DON!! deck.): Add up to 1 DON!! card from your DON!! deck and set it as active."
            ),
            []
        )
    }

    func testTellsMainEventsBadgesAndDonDeckSize() {
        XCTAssertTrue(P.isMainEvent(category: "Event", effect: "[Main] Draw 1 card."))
        XCTAssertFalse(P.isMainEvent(category: "Event", effect: "[Counter] Up to 1 of your Leader gains +2000 power during this battle."))
        XCTAssertTrue(P.hasSimulatedDonEffect(category: "Character", effect: Self.ramp))
        XCTAssertFalse(P.hasSimulatedDonEffect(category: "Character", effect: "[Blocker]"))
        XCTAssertEqual(P.donDeckSize(leaderEffect: "Under the rules of this game, your DON!! deck consists of 6 cards. [Activate: Main] …"), 6)
        XCTAssertEqual(P.donDeckSize(leaderEffect: nil), 10)
    }

    // MARK: A round

    func testDealsTheSameHandAsTheTestHandAndPicksTheTurnOrderFromTheSeed() {
        let s = P.newRound(rules, seed: 12345)
        var random = HandOdds.SeededRandom(seed: 12345)
        XCTAssertEqual(s.original, HandOdds.dealHand(rules.counts, &random, goingFirst: true).order)
        XCTAssertEqual(s.hand, Array(s.original.prefix(5)))
        XCTAssertTrue(P.goingFirst(seed: 12344))
        XCTAssertFalse(P.goingFirst(seed: 12345))
        XCTAssertTrue(P.canPractice(leaderLife: 5, hasLeader: true, deckSize: 50))
        XCTAssertFalse(P.canPractice(leaderLife: 5, hasLeader: true, deckSize: 12))
        XCTAssertFalse(P.canPractice(leaderLife: nil, hasLeader: false, deckSize: 50))
    }

    func testKeepsOrMulligansThenDealsDonAndDrawsEachTurn() {
        let first = P.decide(rules, P.newRound(rules, seed: 2), keep: true)
        XCTAssertTrue(first.goingFirst)
        XCTAssertEqual([first.turn, first.hand.count, first.donActive, first.donDeck], [1, 5, 1, 9])
        let t2 = P.apply(rules, first, .endTurn)
        XCTAssertEqual([t2.turn, t2.hand.count, t2.donActive], [2, 6, 3])
        XCTAssertEqual(t2.hand[5], t2.original[10])
        let t3 = P.apply(rules, t2, .endTurn)
        XCTAssertEqual([t3.turn, t3.hand.count, t3.donActive], [3, 7, 5])
        XCTAssertEqual(P.apply(rules, t3, .endTurn).phase, .done)

        let second = P.decide(rules, P.newRound(rules, seed: 3), keep: false)
        XCTAssertFalse(second.goingFirst)
        XCTAssertTrue(second.mulliganed)
        XCTAssertEqual(Array(second.hand.prefix(5)), Array(second.reshuffled.prefix(5)))
        XCTAssertEqual([second.hand.count, second.donActive], [6, 2])
    }

    func testPaysForCardsAndRefreshesDonAtTheStartOfTheTurn() {
        var s = inPlay(rules, ["B", "C", "V"], 3)
        XCTAssertEqual(P.cannotPlay(rules, s, "V"), "Counter Event")
        s = P.apply(rules, s, play("B"))
        XCTAssertEqual([s.donActive, s.donRested, s.boardCost], [1, 2, 2])
        XCTAssertEqual(P.cannotPlay(rules, s, "C"), "Not enough DON!!")
        s = P.apply(rules, s, .endTurn)
        XCTAssertEqual([s.donActive, s.donRested], [5, 0])
    }

    func testRampsAnActiveDonWhenACardIsPlayed() {
        var s = inPlay(rules, ["R", "A"], 2)
        s = P.apply(rules, s, play("R"))
        XCTAssertEqual([s.donActive, s.donRested, s.donDeck], [1, 2, 7])
        s = P.apply(rules, s, play("A"))
        XCTAssertEqual(s.boardCost, 3)
    }

    func testRestandsDonWithAnActivateMainEffectOnceAndOnlyIfTheLeaderQualifies() {
        var s = inPlay(rules, ["S", "B"], 3)
        s = P.apply(rules, s, play("S"))
        XCTAssertTrue(P.canActivate(rules, s, .character("S"), 0))
        s = P.apply(rules, s, .activate(source: .character("S"), ability: 0, trash: []))
        XCTAssertEqual([s.donActive, s.donRested], [1, 2])
        XCTAssertEqual(s.characters, [P.Slot(id: "S", rested: true)])
        XCTAssertFalse(P.canActivate(rules, s, .character("S"), 0))

        var noMinksLeader = Self.leader
        noMinksLeader.traits = []
        let noMinks = P.Rules(leader: noMinksLeader, deck: Self.deck)
        var t = inPlay(noMinks, ["S"], 3)
        t = P.apply(noMinks, t, play("S"))
        t = P.apply(noMinks, t, .activate(source: .character("S"), ability: 0, trash: []))
        XCTAssertEqual([t.donActive, t.donRested], [0, 3])
    }

    func testAppliesFollowUpLimitsAndLeaderTriggers() {
        let limiter = Self.card("X", "Character", 4, effect: "[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn.")
        let vanillaLeader = P.PracticeCard(
            id: "VL", name: "VL", category: "Leader", cost: nil, colors: ["Red"],
            effect: "[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active.",
            life: 4
        )
        let r = P.Rules(leader: vanillaLeader, deck: Self.deck + [(card: limiter, count: 1)])
        XCTAssertEqual(r.life, 4)
        var s = inPlay(r, ["X", "E", "A", "C"], 5)
        s = P.apply(r, s, play("X"))
        XCTAssertEqual([s.donActive, s.donRested], [3, 2])
        XCTAssertEqual(P.cannotPlay(r, s, "E"), "You can't play Characters costing 5 or more this turn")
        s = P.apply(r, s, play("C"))
        XCTAssertEqual([s.donActive, s.donRested], [2, 3])
        s = P.apply(r, s, play("A"))
        XCTAssertEqual([s.donActive, s.donRested], [1, 4])
    }

    func testPaysAnOptionalTrashCostOnlyWhenAsked() {
        let trasher = Self.card("T", "Character", 3, effect: "[On Play] You may trash 1 card from your hand: Add up to 1 DON!! card from your DON!! deck and set it as active.")
        let r = P.Rules(leader: Self.leader, deck: Self.deck + [(card: trasher, count: 1)])
        let s = inPlay(r, ["T", "A", "A", "B"], 3)
        XCTAssertEqual(P.trashChoices(r, ["A", "A", "B"], P.Cost(trash: 1)), [["A"], ["B"]])
        XCTAssertEqual(
            P.legalActions(r, s).filter { if case let .play(id, _, _) = $0 { return id == "T" } else { return false } },
            [play("T", trash: ["A"]), play("T", trash: ["B"]), play("T", pay: false)]
        )
        let paid = P.apply(r, s, play("T", trash: ["B"]))
        XCTAssertEqual(paid.donActive, 1)
        XCTAssertEqual(paid.hand, ["A", "A"])
        XCTAssertEqual(paid.trash, ["B"])
        let unpaid = P.apply(r, s, play("T", pay: false))
        XCTAssertEqual(unpaid.donActive, 0)
        XCTAssertEqual(unpaid.hand, ["A", "A", "B"])
        XCTAssertEqual(P.describe(r, play("T", trash: ["B"])), "Play T (3), trashing B")
        XCTAssertEqual(P.describe(r, play("T", pay: false)), "Play T (3), without its effect")
    }

    // MARK: The best line

    func testUsesRampToPutMoreOnTheBoard() {
        // Turn 1 going first (1 DON!!), with W in hand: W costs 2, so it can't be played yet.
        let s = inPlay(rules, ["A", "R", "C", "W", "D"], 1)
        let best = P.bestLine(rules, s)
        XCTAssertGreaterThanOrEqual(best.boardCost, 1)
        let firstTurn = best.actions.filter { entry in
            guard entry.turn == s.turn, case .play = entry.action else { return false }
            return true
        }
        XCTAssertEqual(firstTurn, [P.LogEntry(turn: 1, action: play("A"))])
    }

    func testBeatsOrEqualsAnyLineAPlayerCanTake() {
        let start = P.decide(rules, P.newRound(rules, seed: 777), keep: true)
        let best = P.bestLine(rules, start)
        // A simple greedy player: play the most expensive card it can, until it can't.
        var s = start
        while s.phase == .play {
            let plays = P.legalActions(rules, s).compactMap { a -> (P.Action, Int)? in
                guard case let .play(id, pay, _) = a, pay else { return nil }
                return (a, rules.card(id).cost ?? 0)
            }
            let pick = plays.enumerated().max { l, r in l.element.1 != r.element.1 ? l.element.1 < r.element.1 : l.offset > r.offset }?.element.0
            s = P.apply(rules, s, pick ?? .endTurn)
        }
        XCTAssertGreaterThanOrEqual(best.boardCost, s.boardCost)
        // Replaying the best line reaches its board.
        var replay = start
        for a in best.actions { replay = P.apply(rules, replay, a.action) }
        XCTAssertEqual(replay.boardCost, best.boardCost)
    }

    // MARK: Grading

    func testScoresTheCurveAHandCanPlay() {
        XCTAssertEqual(P.curveCost(rules, ["A", "B", "C", "D", "E"], goingFirst: true), 9)
        XCTAssertEqual(P.curveCost(rules, ["A", "B", "C", "D", "E"], goingFirst: false), 12)
        XCTAssertEqual(P.curveCost(rules, ["E", "E", "V", "W", "W"], goingFirst: true), 5)
        XCTAssertEqual(P.handScore(rules, ["A", "B", "C", "D", "E"], goingFirst: true), 10)
        XCTAssertEqual(P.handScore(rules, ["E", "E", "E", "V", "W"], goingFirst: true), 3)
    }

    func testGradesTheKeepOrMulliganAgainstTheAverageHand() {
        func check(_ r: (verdict: P.Verdict, score: Int), _ verdict: P.Verdict, _ score: Int, line: UInt = #line) {
            XCTAssertEqual(r.verdict, verdict, line: line)
            XCTAssertEqual(r.score, score, line: line)
        }
        check(P.decisionScore(handScore: 6, average: 5, kept: true), .right, 100)
        check(P.decisionScore(handScore: 4, average: 5, kept: false), .right, 100)
        check(P.decisionScore(handScore: 5.3, average: 5, kept: false), .close, 100)
        check(P.decisionScore(handScore: 7, average: 5, kept: false), .wrong, 50)
        check(P.decisionScore(handScore: 1, average: 6, kept: true), .wrong, 0)
        XCTAssertEqual([95, 85, 70, 50, 49].map(P.letterGrade), ["S", "A", "B", "C", "F"])
    }

    func testGivesTheSameNumbersAsTheWebsiteForTheSameSeed() {
        XCTAssertEqual(P.averageHandScore(rules, seed: 12345, goingFirst: false, samples: 200), 10.8025, accuracy: 1e-9)
        let s = P.decide(rules, P.newRound(rules, seed: 12345), keep: true)
        var played = s
        while played.phase == .play { played = P.apply(rules, played, .endTurn) }
        let g = P.gradeRound(rules, played, samples: 200)
        XCTAssertEqual(g.handScore, 12.5)
        XCTAssertEqual(g.otherScore, 12.5)
        XCTAssertEqual(g.verdict, .right)
        XCTAssertEqual([g.decisionScore, g.boardCost, g.best.boardCost, g.playScore, g.total], [100, 0, 14, 0, 40])
        XCTAssertEqual(g.grade, "F")
        // The best line: B, then D, then R (ramp), S, S's re-stand, C.
        XCTAssertEqual(g.best.actions.map { P.describe(rules, $0.action) }, [
            "Play B (2)",
            "End turn",
            "Play D (4)",
            "End turn",
            "Play R (2)",
            "Play S (3)",
            "Use S's effect",
            "Play C (3)",
            "End turn",
        ])
        var replay = s
        for a in g.best.actions { replay = P.apply(rules, replay, a.action) }
        let perfect = P.gradeRound(rules, replay, samples: 200)
        XCTAssertEqual(perfect.total, 100)
        XCTAssertEqual(perfect.grade, "S")
    }

    // MARK: History

    func testKeepsRoundsTheAverageGradeAndTheStreak() {
        var h = P.History()
        XCTAssertNil(h.averageGrade)
        for total in [90, 75, 40, 88, 100] {
            h = h.adding(P.Result(date: "2026-12-10", deckName: "Deck", leaderId: "L", total: total, grade: P.letterGrade(total)))
        }
        XCTAssertEqual([h.rounds, h.totalSum, h.streak, h.bestStreak, h.recent.count, h.recent[0].total], [5, 393, 2, 2, 5, 100])
        XCTAssertEqual(h.averageGrade, "B")
        XCTAssertEqual(P.History.decode(h.encoded()), h)
        XCTAssertEqual(P.History.decode(Data("nonsense".utf8)), P.History())
        XCTAssertEqual(P.History.decode(Data(#"{"rounds": -3, "recent": [{"date": 1}]}"#.utf8)), P.History())
    }

    // MARK: How other players decided

    func testGroupsHandsIntoBucketsByLeaderTurnOrderAndHandProfile() {
        var named = PracticeTests.leader
        named.id = "OP01-001"
        let r = P.Rules(leader: named, deck: PracticeTests.deck)
        XCTAssertEqual(P.handBucket(r, ["A", "B", "C", "D", "E"], goingFirst: true), "OP01-001:f:l2:c1:b1")
        XCTAssertEqual(P.handBucket(r, ["A", "A", "B", "R", "V"], goingFirst: false), "OP01-001:s:l4:c2:b0")
        XCTAssertEqual(P.handBucket(r, ["E", "E", "E", "W", "W"], goingFirst: true), "OP01-001:f:l0:c0:b2")
        XCTAssertNil(P.handBucket(rules, ["A", "B", "C", "D", "E"], goingFirst: true))
        XCTAssertEqual(P.describeBucket("OP01-001:f:l2:c1:b1"), "Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, 1 card costing 5+")
        XCTAssertEqual(P.describeBucket("OP01-001:s:l4:c3:b0"), "Going second, 4+ Characters/Stages costing 2 or less, 6000+ counter, no cards costing 5+")
        XCTAssertEqual(P.describeBucket("OP01-001:s:l1:c0:b2"), "Going second, 1 Character/Stage costing 2 or less, 0–1000 counter, 2+ cards costing 5+")
    }

    func testReadsTheServerAnswer() {
        XCTAssertEqual(P.parseStats(Data(#"{"bucket": "x", "kept": 3, "mulliganed": 1, "keptTotal": 250, "mulliganedTotal": 80}"#.utf8)),
                       P.Stats(kept: 3, mulliganed: 1, keptTotal: 250, mulliganedTotal: 80))
        XCTAssertNil(P.parseStats(Data(#"{"kept": -1, "mulliganed": 1, "keptTotal": 0, "mulliganedTotal": 0}"#.utf8)))
        XCTAssertNil(P.parseStats(Data(#"{"kept": 1.5, "mulliganed": 1, "keptTotal": 0, "mulliganedTotal": 0}"#.utf8)))
        XCTAssertNil(P.parseStats(Data("nope".utf8)))
    }

    func testShowsSharesOnlyOnceEnoughPlayersHavePlayedHandsLikeThis() {
        XCTAssertEqual(P.statsSummary(P.Stats(kept: 12, mulliganed: 7, keptTotal: 900, mulliganedTotal: 500), kept: true), [
            "Not enough players yet: 19 of 20 rounds with hands like this.",
        ])
        XCTAssertEqual(P.statsSummary(P.Stats(kept: 17, mulliganed: 8, keptTotal: 1445, mulliganedTotal: 520), kept: true), [
            "68% of players kept hands like this and 32% mulliganed (25 rounds).",
            "You kept, like most players.",
            "Players who kept averaged A (85) and players who mulliganed averaged C (65).",
        ])
        XCTAssertEqual(P.statsSummary(P.Stats(kept: 17, mulliganed: 8, keptTotal: 1445, mulliganedTotal: 520), kept: false)[1], "You mulliganed; most players kept.")
        XCTAssertEqual(P.statsSummary(P.Stats(kept: 10, mulliganed: 10, keptTotal: 700, mulliganedTotal: 1000), kept: true), [
            "50% of players kept hands like this and 50% mulliganed (20 rounds).",
            "Players are split on hands like this.",
            "Players who kept averaged B (70) and players who mulliganed averaged S (100).",
        ])
        XCTAssertEqual(P.statsSummary(P.Stats(kept: 0, mulliganed: 21, keptTotal: 0, mulliganedTotal: 1050), kept: true), [
            "0% of players kept hands like this and 100% mulliganed (21 rounds).",
            "You kept; most players mulliganed.",
            "Players who mulliganed averaged C (50).",
        ])
    }
}
