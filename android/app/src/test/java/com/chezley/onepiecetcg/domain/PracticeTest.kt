package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.Practice.Action
import com.chezley.onepiecetcg.domain.Practice.Condition
import com.chezley.onepiecetcg.domain.Practice.Cost
import com.chezley.onepiecetcg.domain.Practice.CountKind
import com.chezley.onepiecetcg.domain.Practice.Effect
import com.chezley.onepiecetcg.domain.Practice.EffectKind
import com.chezley.onepiecetcg.domain.Practice.Phase
import com.chezley.onepiecetcg.domain.Practice.PracticeCard
import com.chezley.onepiecetcg.domain.Practice.Restriction
import com.chezley.onepiecetcg.domain.Practice.Rules
import com.chezley.onepiecetcg.domain.Practice.Slot
import com.chezley.onepiecetcg.domain.Practice.Source
import com.chezley.onepiecetcg.domain.Practice.State
import com.chezley.onepiecetcg.domain.Practice.Timing
import com.chezley.onepiecetcg.domain.Practice.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/practice.test.ts and iOS PracticeTests.swift. */
class PracticeTest {
    companion object {
        fun card(id: String, category: String, cost: Int?, counter: Int? = null, power: Int? = null, effect: String? = null) =
            PracticeCard(id = id, name = id, category = category, cost = cost, power = power, counter = counter, colors = listOf("Red"), effect = effect)

        const val RAMP = "[On Play] Add up to 1 DON!! card from your DON!! deck and set it as active."
        const val RESTAND_MINKS = "[Activate: Main] You may rest this Character: If your Leader has the {Minks} type, set up to 1 of your DON!! cards as active."

        val leader = PracticeCard(id = "L", name = "Test Leader", category = "Leader", life = 5, traits = listOf("Minks"), power = 5000, colors = listOf("Red"))
        val deck: List<Pair<PracticeCard, Int>> = listOf(
            card("A", "Character", 1, counter = 1000, power = 2000) to 8,
            card("B", "Character", 2, counter = 1000, power = 3000) to 8,
            card("C", "Character", 3, power = 5000) to 8,
            card("D", "Character", 4, power = 6000) to 6,
            card("E", "Character", 5, power = 7000) to 4,
            card("R", "Character", 2, counter = 1000, effect = RAMP) to 4,
            card("S", "Character", 3, effect = RESTAND_MINKS) to 4,
            card("V", "Event", 1, effect = "[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle.") to 4,
            card("W", "Event", 2, effect = "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active.") to 4,
        )
        val rules = Rules(leader, deck)

        // Pinned from a run of practice.test.ts; the web and iOS tests check the same values.
        const val AVERAGE_12345 = 10.8025
        val GRADE_12345: List<Any> = listOf(12.5, 12.5, Verdict.RIGHT, 100, 0, 14, 0, 40, "F")
    }

    /** A round in turn 1's Main Phase with this hand and DON!!. */
    private fun inPlay(r: Rules, hand: List<String>, donActive: Int): State =
        Practice.decide(r, Practice.newRound(r, 2u), true).copy(hand = hand, donActive = donActive, donRested = 0, donDeck = 10 - donActive)

    private fun play(id: String, pay: Boolean = true, trash: List<String> = emptyList()) = Action.Play(id, pay, trash)

    // Parsing effects that set DON!! as active

    @Test fun readsRampFromAnEvent() {
        assertEquals(
            listOf(Practice.Ability(Timing.MAIN, false, null, listOf(Effect(EffectKind.RAMP_ACTIVE, 1)), emptyList())),
            Practice.donAbilities("Event", "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active."),
        )
    }

    @Test fun readsARestandWithARestThisCostAndALeaderTypeCondition() {
        assertEquals(
            listOf(
                Practice.Ability(
                    Timing.ACTIVATE_MAIN, false, Cost(restSelf = true),
                    listOf(Effect(EffectKind.RESTAND, 1, listOf(Condition.Leader(listOf("Minks"), emptyList())))), emptyList(),
                ),
            ),
            Practice.donAbilities("Character", RESTAND_MINKS),
        )
    }

    @Test fun readsALeaderWithATrashCost() {
        val ab = Practice.donAbilities(
            "Leader",
            "[Activate: Main] [Once Per Turn] You can trash 1 {Land of Wano} type card from your hand: Set up to 2 of your DON!! cards as active.",
        ).single()
        assertTrue(ab.oncePerTurn)
        assertEquals(Cost(trash = 1, trashTrait = "Land of Wano"), ab.cost)
        assertEquals(listOf(Effect(EffectKind.RESTAND, 2)), ab.effects)
    }

    @Test fun readsALeaderTriggerOnPlayingACharacterWithNoBaseEffect() {
        assertEquals(
            listOf(
                Practice.Ability(
                    Timing.PLAY_VANILLA, true, null,
                    listOf(Effect(EffectKind.RESTAND, 2, listOf(Condition.Count(CountKind.CHARACTERS, 3, true)))), emptyList(),
                ),
            ),
            Practice.donAbilities(
                "Leader",
                "[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active.",
            ),
        )
    }

    @Test fun readsFollowUpLimits() {
        assertEquals(
            listOf(Restriction.NoCharacterDonEffects),
            Practice.donAbilities(
                "Character",
                "[Activate: Main] Set up to 1 of your DON!! cards as active. Then, you cannot set DON!! cards as active using Character effects during this turn.",
            )[0].restrictions,
        )
        assertEquals(
            listOf(Restriction.CharacterCostBelow(5)),
            Practice.donAbilities(
                "Character",
                "[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn.",
            )[0].restrictions,
        )
        val all = Practice.donAbilities("Character", "[On Play] Set all of your DON!! cards as active. Then, you cannot play cards from your hand during this turn.")[0]
        assertEquals(listOf(EffectKind.RESTAND to 10), all.effects.map { it.kind to it.amount })
        assertEquals(listOf(Restriction.NoCards), all.restrictions)
    }

    @Test fun readsARestDonCostWrittenAsACircledNumber() {
        assertEquals(
            Cost(restDon = 1),
            Practice.donAbilities(
                "Character",
                "[On Play] ➀ (You may rest the specified number of DON!! cards in your cost area.): Add up to 1 DON!! card from your DON!! deck and set it as active.",
            )[0].cost,
        )
    }

    @Test fun readsAnExtraRestedDonNextToAnActiveOne() {
        assertEquals(
            listOf(EffectKind.RAMP_ACTIVE to 1, EffectKind.RAMP_RESTED to 1),
            Practice.donAbilities(
                "Character",
                "[On Play] If your Leader has the {Navy} type, add up to 1 DON!! card from your DON!! deck and set it as active, and add up to 1 additional DON!! card and rest it.",
            )[0].effects.map { it.kind to it.amount },
        )
    }

    @Test fun readsSeveralConditionsNamesAndAttributes() {
        assertEquals(
            listOf(Condition.Leader(listOf("Supernovas"), emptyList()), Condition.NoOtherNamed("Cavendish")),
            Practice.donAbilities(
                "Character",
                "[On Play]/[When Attacking] If your Leader has the {Supernovas} type and you have no other [Cavendish] Characters, set up to 2 of your DON!! cards as active.",
            )[0].effects[0].conditions,
        )
        assertEquals(
            listOf(Condition.Leader(listOf("FILM"), listOf("Strike"))),
            Practice.donAbilities(
                "Character",
                "[Blocker] (After your opponent declares an attack, you may rest this card to make it the new target of the attack.) [On Play] If your Leader has the {FILM} type or the <Strike> attribute, set up to 1 of your DON!! cards as active.",
            )[0].effects[0].conditions,
        )
    }

    @Test fun dropsEffectsWhoseConditionIsAboutTheOpponent() {
        val ab = Practice.donAbilities(
            "Event",
            "[Main] Add up to 1 DON!! card from your DON!! deck and set it as active. Then, if your opponent has a Character with 6000 power or more, add up to 1 DON!! card from your DON!! deck and set it as active.",
        ).single()
        assertEquals(listOf(Effect(EffectKind.RAMP_ACTIVE, 1)), ab.effects)
        assertEquals(
            emptyList<Practice.Ability>(),
            Practice.donAbilities(
                "Character",
                "[On Play] If your Leader has the {Foxy Pirates} type and the number of DON!! cards on your field is equal to or less than the number on your opponent's field, add up to 1 DON!! card from your DON!! deck and set it as active.",
            ),
        )
    }

    @Test fun ignoresEffectsOutsideYourMainPhaseOrLaterInTheTurn() {
        val none = listOf(
            "Character" to "[End of Your Turn] Set up to 1 of your DON!! cards as active.",
            "Character" to "[DON!! x2] [When Attacking] Set up to 1 of your DON!! cards as active.",
            "Character" to "[On Play] If your Leader has the {Supernovas} type, rest up to 1 of your opponent's Characters with a cost of 5 or less. Then, set up to 1 of your DON!! cards as active at the end of this turn.",
            "Event" to "[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle. Then, set up to 1 of your DON!! cards as active.",
            "Character" to "[On Play] Look at 5 cards from the top of your deck; reveal up to 1 card and add it to your hand.",
            "Character" to null,
        )
        for ((category, effect) in none) assertEquals(effect, emptyList<Practice.Ability>(), Practice.donAbilities(category, effect))
    }

    @Test fun skipsEffectsWhoseCostItCannotPlay() {
        assertEquals(
            emptyList<Practice.Ability>(),
            Practice.donAbilities(
                "Character",
                "[On Play] You may add 1 card from the top of your Life cards to your hand: If your Leader has the {Kid Pirates} type, add up to 1 DON!! card from your DON!! deck and set it as active.",
            ),
        )
        assertEquals(
            emptyList<Practice.Ability>(),
            Practice.donAbilities(
                "Character",
                "[On Play] DON!! −2 (You may return the specified number of DON!! cards from your field to your DON!! deck.): Add up to 1 DON!! card from your DON!! deck and set it as active.",
            ),
        )
    }

    @Test fun tellsMainEventsBadgesAndDonDeckSize() {
        assertTrue(Practice.isMainEvent("Event", "[Main] Draw 1 card."))
        assertFalse(Practice.isMainEvent("Event", "[Counter] Up to 1 of your Leader gains +2000 power during this battle."))
        assertTrue(Practice.hasSimulatedDonEffect("Character", RAMP))
        assertFalse(Practice.hasSimulatedDonEffect("Character", "[Blocker]"))
        assertEquals(6, Practice.donDeckSize("Under the rules of this game, your DON!! deck consists of 6 cards. [Activate: Main] …"))
        assertEquals(10, Practice.donDeckSize(leader.effect))
    }

    // A round

    @Test fun dealsTheSameHandAsTheTestHandAndPicksTheTurnOrder() {
        val s = Practice.newRound(rules, 12345u)
        assertEquals(HandOdds.dealHand(rules.counts, HandOdds.SeededRandom(12345u), true).order, s.original)
        assertEquals(s.original.take(5), s.hand)
        assertTrue(Practice.goingFirst(12344u))
        assertFalse(Practice.goingFirst(12345u))
        assertTrue(Practice.canPractice(leader.life, true, 50))
        assertFalse(Practice.canPractice(leader.life, true, 12))
        assertFalse(Practice.canPractice(null, false, 50))
    }

    @Test fun keepsOrMulligansThenDealsDonAndDrawsEachTurn() {
        val first = Practice.decide(rules, Practice.newRound(rules, 2u), true)
        assertTrue(first.goingFirst)
        assertEquals(listOf(1, 5, 1, 9), listOf(first.turn, first.hand.size, first.donActive, first.donDeck))
        val t2 = Practice.apply(rules, first, Action.EndTurn)
        assertEquals(listOf(2, 6, 3), listOf(t2.turn, t2.hand.size, t2.donActive))
        assertEquals(t2.original[10], t2.hand[5])
        val t3 = Practice.apply(rules, t2, Action.EndTurn)
        assertEquals(listOf(3, 7, 5), listOf(t3.turn, t3.hand.size, t3.donActive))
        assertEquals(Phase.DONE, Practice.apply(rules, t3, Action.EndTurn).phase)

        val second = Practice.decide(rules, Practice.newRound(rules, 3u), false)
        assertFalse(second.goingFirst)
        assertTrue(second.mulliganed)
        assertEquals(second.reshuffled.take(5), second.hand.take(5))
        assertEquals(listOf(6, 2), listOf(second.hand.size, second.donActive))
    }

    @Test fun paysForCardsAndRefreshesDonAtTheStartOfTheTurn() {
        var s = inPlay(rules, listOf("B", "C", "V"), 3)
        assertEquals("Counter Event", Practice.cannotPlay(rules, s, "V"))
        s = Practice.apply(rules, s, play("B"))
        assertEquals(listOf(1, 2, 2), listOf(s.donActive, s.donRested, s.boardCost))
        assertEquals("Not enough DON!!", Practice.cannotPlay(rules, s, "C"))
        s = Practice.apply(rules, s, Action.EndTurn)
        assertEquals(listOf(5, 0), listOf(s.donActive, s.donRested))
    }

    @Test fun rampsAnActiveDonWhenACardIsPlayed() {
        var s = inPlay(rules, listOf("R", "A"), 2)
        s = Practice.apply(rules, s, play("R"))
        assertEquals(listOf(1, 2, 7), listOf(s.donActive, s.donRested, s.donDeck))
        s = Practice.apply(rules, s, play("A"))
        assertEquals(3, s.boardCost)
    }

    @Test fun restandsDonOnceAndOnlyIfTheLeaderQualifies() {
        var s = inPlay(rules, listOf("S", "B"), 3)
        s = Practice.apply(rules, s, play("S"))
        assertTrue(Practice.canActivate(rules, s, Source.Character("S"), 0))
        s = Practice.apply(rules, s, Action.Activate(Source.Character("S"), 0))
        assertEquals(listOf(1, 2), listOf(s.donActive, s.donRested))
        assertEquals(listOf(Slot("S", rested = true)), s.characters)
        assertFalse(Practice.canActivate(rules, s, Source.Character("S"), 0))

        val noMinks = Rules(leader.copy(traits = emptyList()), deck)
        var t = inPlay(noMinks, listOf("S"), 3)
        t = Practice.apply(noMinks, t, play("S"))
        t = Practice.apply(noMinks, t, Action.Activate(Source.Character("S"), 0))
        assertEquals(listOf(0, 3), listOf(t.donActive, t.donRested))
    }

    @Test fun appliesFollowUpLimitsAndLeaderTriggers() {
        val limiter = card(
            "X", "Character", 4,
            effect = "[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn.",
        )
        val vanillaLeader = PracticeCard(
            id = "VL", name = "VL", category = "Leader", life = 4, colors = listOf("Red"),
            effect = "[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active.",
        )
        val r = Rules(vanillaLeader, deck + (limiter to 1))
        assertEquals(4, r.life)
        var s = inPlay(r, listOf("X", "E", "A", "C"), 5)
        s = Practice.apply(r, s, play("X"))
        assertEquals(listOf(3, 2), listOf(s.donActive, s.donRested))
        assertEquals("You can't play Characters costing 5 or more this turn", Practice.cannotPlay(r, s, "E"))
        s = Practice.apply(r, s, play("C"))
        assertEquals(listOf(2, 3), listOf(s.donActive, s.donRested))
        s = Practice.apply(r, s, play("A"))
        assertEquals(listOf(1, 4), listOf(s.donActive, s.donRested))
    }

    @Test fun paysAnOptionalTrashCostOnlyWhenAsked() {
        val trasher = card("T", "Character", 3, effect = "[On Play] You may trash 1 card from your hand: Add up to 1 DON!! card from your DON!! deck and set it as active.")
        val r = Rules(leader, deck + (trasher to 1))
        val s = inPlay(r, listOf("T", "A", "A", "B"), 3)
        assertEquals(listOf(listOf("A"), listOf("B")), Practice.trashChoices(r, listOf("A", "A", "B"), Cost(trash = 1)))
        assertEquals(
            listOf(play("T", true, listOf("A")), play("T", true, listOf("B")), play("T", false)),
            Practice.legalActions(r, s).filter { it is Action.Play && it.card == "T" },
        )
        val paid = Practice.apply(r, s, play("T", true, listOf("B")))
        assertEquals(1, paid.donActive)
        assertEquals(listOf("A", "A"), paid.hand)
        assertEquals(listOf("B"), paid.trash)
        val unpaid = Practice.apply(r, s, play("T", false))
        assertEquals(0, unpaid.donActive)
        assertEquals(listOf("A", "A", "B"), unpaid.hand)
        assertEquals("Play T (3), trashing B", Practice.describe(r, play("T", true, listOf("B"))))
        assertEquals("Play T (3), without its effect", Practice.describe(r, play("T", false)))
    }

    // The best line

    @Test fun usesRampToPutMoreOnTheBoard() {
        // Turn 1 going first (1 DON!!), with W in hand: W costs 2, so it can't be played yet.
        val s = inPlay(rules, listOf("A", "R", "C", "W", "D"), 1)
        val best = Practice.bestLine(rules, s)
        assertTrue(best.boardCost >= 1)
        val firstTurn = best.actions.filter { it.turn == s.turn && it.action is Action.Play }
        assertEquals(listOf(Practice.LogEntry(1, play("A"))), firstTurn)
    }

    @Test fun beatsOrEqualsAnyLineAPlayerCanTake() {
        val start = Practice.decide(rules, Practice.newRound(rules, 777u), true)
        val best = Practice.bestLine(rules, start)
        // A simple greedy player: play the most expensive card it can, until it can't.
        var s = start
        while (s.phase == Phase.PLAY) {
            val plays = Practice.legalActions(rules, s).filterIsInstance<Action.Play>().filter { it.pay }
            val pick = plays.sortedByDescending { rules.card(it.card).cost ?: 0 }.firstOrNull()
            s = Practice.apply(rules, s, pick ?: Action.EndTurn)
        }
        assertTrue(best.boardCost >= s.boardCost)
        // Replaying the best line reaches its board.
        var replay = start
        for (a in best.actions) replay = Practice.apply(rules, replay, a.action)
        assertEquals(best.boardCost, replay.boardCost)
    }

    // Grading

    @Test fun scoresTheCurveAHandCanPlay() {
        assertEquals(9, Practice.curveCost(rules, listOf("A", "B", "C", "D", "E"), true))
        assertEquals(12, Practice.curveCost(rules, listOf("A", "B", "C", "D", "E"), false))
        assertEquals(5, Practice.curveCost(rules, listOf("E", "E", "V", "W", "W"), true))
        assertEquals(10.0, Practice.handScore(rules, listOf("A", "B", "C", "D", "E"), true), 0.0)
        assertEquals(3.0, Practice.handScore(rules, listOf("E", "E", "E", "V", "W"), true), 0.0)
    }

    @Test fun gradesTheKeepOrMulliganAgainstTheAverageHand() {
        assertEquals(Verdict.RIGHT to 100, Practice.decisionScore(6.0, 5.0, true))
        assertEquals(Verdict.RIGHT to 100, Practice.decisionScore(4.0, 5.0, false))
        assertEquals(Verdict.CLOSE to 100, Practice.decisionScore(5.3, 5.0, false))
        assertEquals(Verdict.WRONG to 50, Practice.decisionScore(7.0, 5.0, false))
        assertEquals(Verdict.WRONG to 0, Practice.decisionScore(1.0, 6.0, true))
        assertEquals(listOf("S", "A", "B", "C", "F"), listOf(95, 85, 70, 50, 49).map(Practice::letterGrade))
    }

    @Test fun givesTheSameNumbersAsWebAndIosForTheSameSeed() {
        assertEquals(AVERAGE_12345, Practice.averageHandScore(rules, 12345u, false, 200), 1e-9)
        val s = Practice.decide(rules, Practice.newRound(rules, 12345u), true)
        var played = s
        while (played.phase == Phase.PLAY) played = Practice.apply(rules, played, Action.EndTurn)
        val g = Practice.gradeRound(rules, played, 200)
        assertEquals(GRADE_12345, listOf(g.handScore, g.otherScore, g.verdict, g.decisionScore, g.boardCost, g.best.boardCost, g.playScore, g.total, g.grade))
        // The best line: B, then D, then R (ramp), S, S's re-stand, C.
        assertEquals(
            listOf("Play B (2)", "End turn", "Play D (4)", "End turn", "Play R (2)", "Play S (3)", "Use S's effect", "Play C (3)", "End turn"),
            g.best.actions.map { Practice.describe(rules, it.action) },
        )
        var replay = s
        for (a in g.best.actions) replay = Practice.apply(rules, replay, a.action)
        val again = Practice.gradeRound(rules, replay, 200)
        assertEquals(100, again.total)
        assertEquals("S", again.grade)
    }

    // History

    @Test fun keepsRoundsTheAverageGradeAndTheStreak() {
        var h = Practice.History()
        assertNull(h.averageGrade)
        for (total in listOf(90, 75, 40, 88, 100)) h = h.adding(Practice.Result("2026-12-10", "Deck", "L", total, Practice.letterGrade(total)))
        assertEquals(listOf(5, 393, 2, 2, 5, 100), listOf(h.rounds, h.totalSum, h.streak, h.bestStreak, h.recent.size, h.recent[0].total))
        assertEquals("B", h.averageGrade)
        assertEquals(h, Practice.History.decode(h.encoded()))
        assertEquals(Practice.History(), Practice.History.decode("nonsense"))
        assertEquals(Practice.History(), Practice.History.decode("""{"rounds":-3,"recent":[{"date":1}]}"""))
    }

    // How other players decided

    @Test fun groupsHandsIntoBucketsByLeaderTurnOrderAndHandProfile() {
        val named = Rules(leader.copy(id = "OP01-001"), deck)
        assertEquals("OP01-001:f:l2:c1:b1", Practice.handBucket(named, listOf("A", "B", "C", "D", "E"), true))
        assertEquals("OP01-001:s:l4:c2:b0", Practice.handBucket(named, listOf("A", "A", "B", "R", "V"), false))
        assertEquals("OP01-001:f:l0:c0:b2", Practice.handBucket(named, listOf("E", "E", "E", "W", "W"), true))
        assertNull(Practice.handBucket(rules, listOf("A", "B", "C", "D", "E"), true))
        assertEquals("Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, 1 card costing 5+", Practice.describeBucket("OP01-001:f:l2:c1:b1"))
        assertEquals("Going second, 4+ Characters/Stages costing 2 or less, 6000+ counter, no cards costing 5+", Practice.describeBucket("OP01-001:s:l4:c3:b0"))
        assertEquals("Going second, 1 Character/Stage costing 2 or less, 0–1000 counter, 2+ cards costing 5+", Practice.describeBucket("OP01-001:s:l1:c0:b2"))
    }

    @Test fun readsTheServerAnswer() {
        assertEquals(
            Practice.Stats(3, 1, 250, 80),
            Practice.parseStats("""{"bucket": "x", "kept": 3, "mulliganed": 1, "keptTotal": 250, "mulliganedTotal": 80}"""),
        )
        assertNull(Practice.parseStats("""{"kept": -1, "mulliganed": 1, "keptTotal": 0, "mulliganedTotal": 0}"""))
        assertNull(Practice.parseStats("""{"kept": 1.5, "mulliganed": 1, "keptTotal": 0, "mulliganedTotal": 0}"""))
        assertNull(Practice.parseStats("nope"))
    }

    @Test fun showsSharesOnlyOnceEnoughPlayersHavePlayedHandsLikeThis() {
        assertEquals(
            listOf("Not enough players yet: 19 of 20 rounds with hands like this."),
            Practice.statsSummary(Practice.Stats(12, 7, 900, 500), true),
        )
        assertEquals(
            listOf(
                "68% of players kept hands like this and 32% mulliganed (25 rounds).",
                "You kept, like most players.",
                "Players who kept averaged A (85) and players who mulliganed averaged C (65).",
            ),
            Practice.statsSummary(Practice.Stats(17, 8, 1445, 520), true),
        )
        assertEquals("You mulliganed; most players kept.", Practice.statsSummary(Practice.Stats(17, 8, 1445, 520), false)[1])
        assertEquals(
            listOf(
                "50% of players kept hands like this and 50% mulliganed (20 rounds).",
                "Players are split on hands like this.",
                "Players who kept averaged B (70) and players who mulliganed averaged S (100).",
            ),
            Practice.statsSummary(Practice.Stats(10, 10, 700, 1000), true),
        )
        assertEquals(
            listOf(
                "0% of players kept hands like this and 100% mulliganed (21 rounds).",
                "You kept; most players mulliganed.",
                "Players who mulliganed averaged C (50).",
            ),
            Practice.statsSummary(Practice.Stats(0, 21, 0, 1050), true),
        )
    }
}
