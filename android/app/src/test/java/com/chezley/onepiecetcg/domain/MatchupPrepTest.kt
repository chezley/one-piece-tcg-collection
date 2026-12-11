package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.MatchupPrep.Answer
import com.chezley.onepiecetcg.domain.MatchupPrep.AnswerKind
import com.chezley.onepiecetcg.domain.MatchupPrep.PrepCard
import com.chezley.onepiecetcg.domain.MatchupPrep.Removal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/matchupPrep.test.ts and iOS MatchupPrepTests.swift. */
class MatchupPrepTest {
    private fun card(id: String, category: String, cost: Int?, power: Int?, effect: String? = null, trigger: String? = null) =
        PrepCard(id, category, cost, power, effect, trigger)

    private fun leader(entries: Int, decks: Int, cards: Map<String, CardPlayRate> = emptyMap()) =
        LeaderPlayRates(decks = decks, tournamentDecks = decks, simDecks = 0, entries = entries, cards = cards)

    private fun rate(r: Double, copies: Double = 4.0) = CardPlayRate(rate = r, avgCopies = copies)

    private fun first(text: String) = MatchupPrep.removals(text).first()

    // removals

    @Test fun readsKoWithACostLimit() {
        assertEquals(
            listOf(Removal(AnswerKind.KO, characters = true, stages = false, maxCost = 4, exactCost = null, maxPower = null, restedOnly = false)),
            MatchupPrep.removals("[On Play] K.O. up to 1 of your opponent's Characters with a cost of 4 or less."),
        )
    }

    @Test fun readsBaseCostPowerAndBasePowerLimits() {
        assertEquals(3, first("K.O. up to 2 of your opponent's Characters with a base cost of 3 or less.").maxCost)
        assertEquals(3000, first("K.O. up to 1 of your opponent's Characters with 3000 power or less.").maxPower)
        val bounce = first("Return up to 1 of your opponent's Characters with a base power of 3000 or less to the owner's hand.")
        assertEquals(AnswerKind.BOUNCE, bounce.kind)
        assertEquals(3000, bounce.maxPower)
    }

    @Test fun readsAnExactCostAndRestedOnlyTargets() {
        val stage = first("K.O. up to 1 of your opponent's Stages with a cost of 7.")
        assertEquals(AnswerKind.KO, stage.kind)
        assertFalse(stage.characters)
        assertTrue(stage.stages)
        assertEquals(7, stage.exactCost)
        assertNull(stage.maxCost)
        val rested = first("K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.")
        assertTrue(rested.restedOnly)
        assertEquals(5, rested.maxCost)
    }

    @Test fun readsReturnBottomTrashAndRest() {
        val bounce = first("Return up to 1 of your opponent's Characters to the owner's hand.")
        assertEquals(AnswerKind.BOUNCE, bounce.kind)
        assertNull(bounce.maxCost)
        val bottom = first("Place up to 1 Character with a base cost of 1 at the bottom of the owner's deck.")
        assertEquals(AnswerKind.BOTTOM, bottom.kind)
        assertEquals(1, bottom.exactCost)
        val trash = first("Trash up to 1 of your opponent's Characters with a cost of 2 or less.")
        assertEquals(AnswerKind.TRASH, trash.kind)
        assertEquals(2, trash.maxCost)
        val rest = first("Rest up to 1 of your opponent's cards.")
        assertEquals(AnswerKind.REST, rest.kind)
        assertTrue(rest.characters)
        assertTrue(rest.stages)
    }

    @Test fun readsEveryClauseAndCurlyApostrophes() {
        val r = MatchupPrep.removals("• Rest up to 1 of your opponent’s Characters with a cost of 5 or less.\n• K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.")
        assertEquals(listOf(AnswerKind.REST, AnswerKind.KO), r.map { it.kind })
    }

    @Test fun skipsConditionsItCannotJudgeAndEffectsOnYourOwnCards() {
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("K.O. up to 1 of your opponent's Characters with a cost equal to or less than the number of your opponent's Life cards."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("K.O. up to 2 of your opponent's Characters with a total power of 4000 or less."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("K.O. up to 1 of your opponent's Characters with a cost of 6 or more."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("Rest up to 1 of your Characters."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("Return up to 1 Character card from your trash to your hand."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals("Place up to 1 Character card from your trash at the bottom of your deck."))
        assertEquals(emptyList<Removal>(), MatchupPrep.removals(null))
    }

    // keywords

    @Test fun findsBlockerAndRushAsKeywordsOnly() {
        assertTrue(MatchupPrep.hasBlocker(card("B", "Character", 2, 3000, "[Blocker] (After your opponent declares an attack, you may rest this card.)")))
        assertTrue(MatchupPrep.hasBlocker(card("B", "Character", 2, 3000, "If you have 3 Life, this Character gains [Blocker].")))
        assertFalse(MatchupPrep.hasBlocker(card("B", "Character", 2, 3000, "Your opponent cannot activate [Blocker].")))
        assertTrue(MatchupPrep.hasRush(card("R", "Character", 5, 6000, "[Rush] (This card can attack on the turn in which it is played.)")))
        assertTrue(MatchupPrep.hasRush(card("R", "Character", 5, 6000, "[On Play] Draw 1 card.\n[Rush]")))
        assertFalse(MatchupPrep.hasRush(card("R", "Character", 5, 6000, null)))
    }

    // canHit

    private val ko4 = first("K.O. up to 1 of your opponent's Characters with a cost of 4 or less.")

    @Test fun canHitComparesCostAndPower() {
        assertTrue(MatchupPrep.canHit(ko4, card("T", "Character", 4, 5000)))
        assertFalse(MatchupPrep.canHit(ko4, card("T", "Character", 5, 5000)))
        val p = first("K.O. up to 1 of your opponent's Characters with 5000 power or less.")
        assertTrue(MatchupPrep.canHit(p, card("T", "Character", 9, 5000)))
        assertFalse(MatchupPrep.canHit(p, card("T", "Character", 1, 6000)))
    }

    @Test fun canHitOnlyTheCategoriesItNames() {
        assertFalse(MatchupPrep.canHit(ko4, card("S", "Stage", 1, null)))
        assertFalse(MatchupPrep.canHit(ko4, card("E", "Event", 1, null)))
        val stage = first("K.O. up to 1 of your opponent's Stages with a cost of 3 or less.")
        assertTrue(MatchupPrep.canHit(stage, card("S", "Stage", 1, null)))
        assertFalse(MatchupPrep.canHit(stage, card("T", "Character", 1, 1000)))
    }

    // answersFor

    private val yours = listOf(
        card("REST", "Character", 3, 4000, "[On Play] Rest up to 1 of your opponent's Characters with a cost of 6 or less."),
        card("KO", "Event", 2, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 5 or less."),
        card("WALL", "Character", 2, 2000, "[Blocker] (After your opponent declares an attack, you may rest this card.)"),
        card("SMALL", "Event", 1, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 2 or less."),
        card("TRIG", "Event", 1, null, null, "Return up to 1 of your opponent's Characters with a cost of 5 or less to the owner's hand."),
        card("RESTED", "Event", 1, null, "[Main] K.O. up to 1 of your opponent's rested Characters with a cost of 6 or less."),
    )

    @Test fun answersStrongestFirstRestedOnlyLast() {
        assertEquals(
            listOf(
                Answer("KO", AnswerKind.KO, false),
                Answer("TRIG", AnswerKind.BOUNCE, false),
                Answer("REST", AnswerKind.REST, false),
                Answer("WALL", AnswerKind.BLOCKER, false),
                Answer("RESTED", AnswerKind.KO, true),
            ),
            MatchupPrep.answersFor(card("T", "Character", 5, 7000, "[Rush]"), yours),
        )
    }

    @Test fun answersListBlockersOnlyAgainstRush() {
        assertEquals(listOf("REST", "RESTED"), MatchupPrep.answersFor(card("T", "Character", 6, 7000), yours).map { it.cardId })
    }

    @Test fun answersGiveEachCardItsBestAnswerOnce() {
        val both = card("BOTH", "Character", 4, 5000, "[On Play] Rest up to 1 of your opponent's Characters.\n[When Attacking] K.O. up to 1 of your opponent's Characters with a cost of 3 or less.")
        assertEquals(listOf(Answer("BOTH", AnswerKind.KO, false)), MatchupPrep.answersFor(card("T", "Character", 3, 4000), listOf(both)))
        assertEquals(listOf(Answer("BOTH", AnswerKind.REST, false)), MatchupPrep.answersFor(card("T", "Character", 4, 4000), listOf(both)))
    }

    // opponents, key cards, rows

    private val dataset = PlayRateDataset(
        leaders = mapOf(
            "ME" to leader(300, 100),
            "BIG" to leader(500, 200, mapOf(
                "BIG_A" to rate(1.0, 4.0), "BIG_B" to rate(1.0, 3.0), "BIG_E" to rate(0.9, 2.0), "BIG_C" to rate(0.6),
                "BIG_RARE" to rate(0.2), "MISSING" to rate(0.95),
            )),
            "MID" to leader(200, 50, mapOf("MID_A" to rate(0.8))),
            "TIE" to leader(200, 0),
            "TINY" to leader(5, 5),
        ),
        matchups = mapOf(
            "ME" to mapOf("BIG" to MatchupRecord(40, 22, firstGames = 20, firstWins = 12, secondGames = 20, secondWins = 10)),
        ),
    )

    @Test fun opponentsMostPlayedFirstOwnAndRarelyPlayedLeftOut() {
        val opps = MatchupPrep.opponents(dataset, "ME")
        assertEquals(listOf("BIG", "MID", "TIE"), opps.map { it.id })
        assertEquals(500.0 / 1205.0, opps[0].playShare, 1e-9)
        assertEquals(200.0 / 1205.0, opps[1].playShare, 1e-9)
        assertEquals(listOf("BIG"), MatchupPrep.opponents(dataset, "ME", 1).map { it.id })
        assertTrue(MatchupPrep.opponents(PlayRateDataset.EMPTY, "ME").isEmpty())
    }

    @Test fun keyCardsMostPlayedThenCopiesThenId() {
        assertEquals(listOf("BIG_A", "BIG_B", "MISSING", "BIG_E", "BIG_C"), MatchupPrep.keyCards(dataset, "BIG").map { it.cardId })
        assertEquals(listOf("BIG_A", "BIG_B"), MatchupPrep.keyCards(dataset, "BIG", 2).map { it.cardId })
        assertTrue(MatchupPrep.keyCards(dataset, "NOBODY").isEmpty())
    }

    private val catalog = mapOf(
        "ME" to card("ME", "Leader", null, 5000, "[Activate: Main] K.O. up to 1 of your opponent's Characters with a cost of 1 or less."),
        "KO3" to card("KO3", "Event", 1, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 3 or less."),
        "BIG_A" to card("BIG_A", "Character", 1, 2000),
        "BIG_B" to card("BIG_B", "Character", 7, 9000, "[Rush]"),
        "BIG_E" to card("BIG_E", "Event", 2, null),
        "BIG_C" to card("BIG_C", "Stage", 1, null),
        "MID_A" to card("MID_A", "Character", 3, 5000),
    )

    private fun prep() = MatchupPrep.rows(dataset, "ME", listOf("ME", "KO3", "UNKNOWN"), { catalog[it] })

    @Test fun rowsCoverTheLikelyOpponentsWithYourRecord() {
        val rows = prep()
        assertEquals(listOf("BIG", "MID", "TIE"), rows.map { it.opponent })
        assertEquals(200, rows[0].lists)
        assertEquals(MatchupSplit(40, 22), rows[0].record.overall)
        assertEquals(0.55, rows[0].record.overall.winRate!!, 0.0)
        assertEquals(0.6, rows[0].record.first!!.winRate!!, 0.0)
        assertNull(rows[1].record.overall.winRate)
        assertTrue(rows[2].threats.isEmpty())
    }

    @Test fun rowsListKeyCardsFoundInTheCatalogWithYourAnswers() {
        val rows = prep()
        val threats = rows[0].threats
        assertEquals(listOf("BIG_A", "BIG_B", "BIG_E", "BIG_C"), threats.map { it.cardId })
        assertEquals(listOf(true, true, false, true), threats.map { it.answerable })
        assertEquals(listOf(listOf("ME", "KO3"), emptyList(), emptyList(), emptyList<String>()), threats.map { t -> t.answers.map { it.cardId } })
        assertEquals(1.0, threats[0].rate, 0.0)
        assertEquals(4.0, threats[0].avgCopies, 0.0)
        assertEquals(listOf(listOf("KO3")), rows[1].threats.map { t -> t.answers.map { it.cardId } })
    }
}
