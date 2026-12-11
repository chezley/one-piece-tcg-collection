package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as web/src/lib/deckDiff.test.ts and iOS DeckDiffTests.swift. */
class DeckDiffTest {
    private fun standing(place: Int, leader: String, cards: Map<String, Int>? = null) = TournamentStanding(place, "p$place", leader, null, cards)
    private fun event(id: String, date: String, standings: List<TournamentStanding>) =
        TournamentEvent(id, "Event $id", date, "regional", null, "OP17", 64, "", standings)
    private fun red(id: String, effect: String? = null) = card(id, effect = effect)
    private val leader = card("L", type = "Leader")

    @Test fun overlapSumsTheSmallerCopyCountOfEachCard() {
        assertEquals(5, DeckDiff.overlap(mapOf("A" to 4, "B" to 2, "C" to 1), mapOf("A" to 3, "B" to 4, "D" to 4)))
        assertEquals(0, DeckDiff.overlap(emptyMap(), mapOf("A" to 4)))
    }

    private val rankedEvents = listOf(
        event("new", "2026-11-20", listOf(standing(1, "L", mapOf("A" to 4, "B" to 4)), standing(2, "X", mapOf("A" to 4)), standing(3, "L"))),
        event("old", "2026-10-01", listOf(standing(5, "L", mapOf("A" to 4, "C" to 4)), standing(2, "L", mapOf("A" to 4, "B" to 4)))),
    )

    @Test fun ranksTheLeadersListsByOverlapThenNewerEventThenBetterPlacing() {
        val ranked = DeckDiff.closestLists(rankedEvents, "L", mapOf("A" to 4, "C" to 2))
        assertEquals(listOf("old", "new", "old"), ranked.map { it.event.id })
        assertEquals(listOf(5, 1, 2), ranked.map { it.standing.place })
        assertEquals(listOf(6, 4, 4), ranked.map { it.overlap })
    }

    @Test fun skipsOtherLeadersAndPlacingsWithoutAList() {
        assertEquals(listOf("new"), DeckDiff.closestLists(rankedEvents, "X", emptyMap()).map { it.event.id })
        assertEquals(emptyList<DeckDiff.ReferenceList>(), DeckDiff.closestLists(rankedEvents, "Z", mapOf("A" to 4)))
    }

    @Test fun listsAdditionsFirstThenCutsBiggestChangeFirst() {
        assertEquals(listOf(
            DeckDiff.Line("E", 4, 0, 4),
            DeckDiff.Line("B", 2, 1, 3),
            DeckDiff.Line("F", 2, 0, 2),
            DeckDiff.Line("C", -3, 3, 0),
            DeckDiff.Line("D", -1, 1, 0),
        ), DeckDiff.diff(mapOf("A" to 4, "B" to 1, "C" to 3, "D" to 1), mapOf("A" to 4, "B" to 3, "E" to 4, "F" to 2)))
    }

    @Test fun diffIsEmptyWhenTheDeckMatchesTheList() {
        assertEquals(emptyList<DeckDiff.Line>(), DeckDiff.diff(mapOf("A" to 4, "B" to 2), mapOf("B" to 2, "A" to 4)))
    }

    private val stapleEvents = listOf(
        event("e1", "2026-11-01", listOf(
            standing(1, "L", mapOf("A" to 4, "B" to 2, "C" to 1)),
            standing(2, "L", mapOf("A" to 4, "B" to 2)),
            standing(3, "L", mapOf("A" to 3, "B" to 1, "C" to 1)),
            standing(4, "L", mapOf("A" to 4, "C" to 1)),
            standing(5, "L", mapOf("A" to 4, "B" to 3)),
            standing(12, "L", mapOf("Z" to 4)),
        )),
    )

    @Test fun usesTheTop8ListsWhenThereAreAny() {
        assertEquals(5, DeckDiff.topLists(stapleEvents, "L").size)
    }

    @Test fun findsCardsInAtLeast80PercentOfTheTopListsWithTheirUsualCopies() {
        assertEquals(0.8, DeckDiff.STAPLE_SHARE, 0.0)
        assertEquals(listOf(
            DeckDiff.Staple("A", 1.0, 4), // 19 copies over 5 lists
            DeckDiff.Staple("B", 0.8, 2), // 8 over 4
        ), DeckDiff.staples(stapleEvents, "L"))
    }

    @Test fun usesEveryListWhenTheLeaderHasNoTop8List() {
        val late = listOf(event("e", "2026-11-01", listOf(standing(9, "L", mapOf("Z" to 4)), standing(16, "L", mapOf("Z" to 2, "Y" to 1)))))
        assertEquals(listOf(DeckDiff.Staple("Z", 1.0, 3)), DeckDiff.staples(late, "L"))
    }

    @Test fun leavesOutStaplesTheDeckAlreadyRuns() {
        assertEquals(listOf("B"), DeckDiff.missingStaples(stapleEvents, "L", mapOf("A" to 1)).map { it.id })
        assertEquals(emptyList<DeckDiff.Staple>(), DeckDiff.missingStaples(stapleEvents, "L", mapOf("A" to 4, "B" to 2)))
        assertEquals(emptyList<DeckDiff.Staple>(), DeckDiff.missingStaples(stapleEvents, "Q", emptyMap()))
    }

    @Test fun addsAsManyCopiesAsTheRulesAllow() {
        assertEquals(2, DeckDiff.applicableCopies("A", 3, red("A"), mapOf("A" to 2), leader))
        assertEquals(1, DeckDiff.applicableCopies("A", 2, red("A"), mapOf("A" to 1, "B" to 48), leader))
        assertEquals(0, DeckDiff.applicableCopies("A", 2, red("A"), mapOf("B" to 50), leader))
        val green = card("G", colors = listOf("Green"))
        assertEquals(0, DeckDiff.applicableCopies("G", 2, green, emptyMap(), leader))
        assertEquals(0, DeckDiff.applicableCopies("Q", 2, null, emptyMap(), leader))
        assertEquals(0, DeckDiff.applicableCopies("A", 2, red("A"), emptyMap(), null))
        val any = red("P", effect = "You may have any number of this card in your deck.")
        assertEquals(6, DeckDiff.applicableCopies("P", 6, any, mapOf("P" to 4), leader))
    }

    @Test fun cutsUpToTheCopiesInTheDeck() {
        assertEquals(3, DeckDiff.applicableCopies("A", -3, red("A"), mapOf("A" to 4), leader))
        assertEquals(2, DeckDiff.applicableCopies("A", -3, null, mapOf("A" to 2), leader))
        assertEquals(0, DeckDiff.applicableCopies("A", -1, red("A"), emptyMap(), leader))
    }

    @Test fun formatsChangesWithPlusAndMinusSigns() {
        assertEquals("+2 Nami", DeckDiff.changeLabel(2, "Nami"))
        assertEquals("−3 Zoro", DeckDiff.changeLabel(-3, "Zoro"))
    }

    @Test fun namesTheListByEventPlacingAndDate() {
        val e = event("e", "2026-11-01", emptyList())
        assertEquals("Event e · 1st · 2026-11-01", DeckDiff.listLabel(e, standing(1, "L")))
        assertEquals("Event e · 22nd · 2026-11-01", DeckDiff.listLabel(e, standing(22, "L")))
    }
}
