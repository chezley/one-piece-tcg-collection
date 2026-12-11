package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.DeckHealth.HealthCard
import com.chezley.onepiecetcg.domain.DeckHealth.Metric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/deckHealth.test.ts and iOS DeckHealthTests.swift. */
class DeckHealthTest {
    private fun card(id: String, category: CardCategory? = CardCategory.CHARACTER, cost: Int? = 2, counter: Int? = 1000,
                     trigger: String? = null, effect: String? = null) = HealthCard(id, category, cost, counter, trigger, effect)

    private val cards = mapOf(
        "C1" to card("C1", cost = 1, counter = 1000),
        "C2" to card("C2", cost = 2, counter = 2000),
        "C5" to card("C5", cost = 5, counter = null, effect = "[Blocker] (After your opponent declares an attack…)"),
        "C12" to card("C12", cost = 12, counter = null),
        "E1" to card("E1", category = CardCategory.EVENT, cost = 1, counter = null, trigger = "Activate this card’s [Main] effect."),
        "S1" to card("S1", category = CardCategory.STAGE, cost = 1, counter = null),
        "G1" to card("G1", cost = 3, counter = 1000, effect = "[DON!! x1] This Character gains [Blocker]."),
    )
    private val lookup: (String) -> HealthCard? = { cards[it] }

    private fun event(standings: List<TournamentStanding>) =
        TournamentEvent("e", "Event", "2026-11-01", "regional", null, "OP17", 64, "", standings)

    private fun standing(place: Int, leader: String, cards: Map<String, Int>?) = TournamentStanding(place, "p$place", leader, null, cards)

    @Test fun countsCurveCountersTriggersBlockersAndTypes() {
        val m = DeckHealth.metrics(mapOf("C1" to 4, "C2" to 4, "C5" to 2, "C12" to 1, "E1" to 3, "S1" to 1, "G1" to 2, "XX" to 4), lookup)
        assertEquals(17.0, m.cards, 0.0) // XX is not in the catalog
        assertEquals(listOf(0, 8, 4, 2, 0, 2, 0, 0, 0, 0, 1).map { it.toDouble() }, m.curve)
        assertEquals(14000.0, m.counterTotal, 0.0) // 4 × 1000 + 4 × 2000 + 2 × 1000
        assertEquals(6.0, m.counter1000, 0.0)
        assertEquals(4.0, m.counter2000, 0.0)
        assertEquals(7.0, m.noCounter, 0.0)
        assertEquals(3.0, m.triggers, 0.0)
        assertEquals(2.0, m.blockers, 0.0)
        assertEquals(13.0, m.characters, 0.0)
        assertEquals(3.0, m.events, 0.0)
        assertEquals(1.0, m.stages, 0.0)
        assertEquals(44.0 / 17, m.averageCost, 1e-9) // 4 + 8 + 10 + 12 + 3 + 1 + 6
    }

    @Test fun emptyDeckIsAllZeros() {
        val m = DeckHealth.metrics(emptyMap(), lookup)
        assertEquals(0.0, m.cards, 0.0)
        assertEquals(0.0, m.averageCost, 0.0)
        assertTrue(m.curve.all { it == 0.0 })
    }

    @Test fun onlyCountsTheBlockerKeywordItself() {
        assertTrue(DeckHealth.isBlocker(cards.getValue("C5")))
        assertTrue(DeckHealth.isBlocker(card("x", effect = "[On Play] Draw 1 card.\n[Blocker]")))
        assertFalse(DeckHealth.isBlocker(cards.getValue("G1")))
        assertFalse(DeckHealth.isBlocker(card("x")))
    }

    private val events = listOf(
        event(listOf(
            standing(1, "L1", mapOf("C1" to 4, "C2" to 4)),
            standing(2, "L1", mapOf("C1" to 8)),
            standing(9, "L1", mapOf("C12" to 8)),
            standing(3, "L2", mapOf("C5" to 8)),
            standing(4, "L1", null),
        )),
        event(listOf(standing(12, "L3", mapOf("E1" to 4)))),
    )

    @Test fun averagesTheTopEightListsForTheLeader() {
        val b = DeckHealth.benchmark(events, "L1", lookup)!!
        assertEquals(2, b.lists)
        assertTrue(b.topCut)
        assertEquals(10000.0, b.metrics.counterTotal, 0.0) // (12,000 + 8,000) / 2
        assertEquals(6.0, b.metrics.counter1000, 0.0)
        assertEquals(2.0, b.metrics.counter2000, 0.0)
        assertEquals(6.0, b.metrics.curve[1], 0.0)
    }

    @Test fun fallsBackToEveryListWhenNoneMadeTheTopEight() {
        val b = DeckHealth.benchmark(events, "L3", lookup)!!
        assertEquals(1, b.lists)
        assertFalse(b.topCut)
        assertEquals(4.0, b.metrics.events, 0.0)
    }

    @Test fun isNullForALeaderWithoutLists() {
        assertNull(DeckHealth.benchmark(events, "L9", lookup))
        assertNull(DeckHealth.average(emptyList()))
    }

    // 14,000 counter, 6 +1000, 4 +2000
    private val bench = DeckHealth.Benchmark(DeckHealth.metrics(mapOf("C1" to 6, "C2" to 4, "E1" to 2), lookup), 5, true)

    @Test fun noNotesWhenTheDeckMatchesTheBenchmark() {
        assertEquals(emptyList<String>(), DeckHealth.notes(bench.metrics, bench))
    }

    @Test fun explainsBigGapsInPlainLanguage() {
        val deck = DeckHealth.metrics(mapOf("C5" to 8, "E1" to 4), lookup)
        assertEquals(listOf(
            "You run 14,000 less counter than the average top-8 list (avg 14,000).",
            "Your curve is higher than the average top-8 list: average cost 3.7 vs 1.3.",
            "You run 6 fewer +1000 counter cards than the average top-8 list (avg 6).",
            "You run 4 fewer +2000 counter cards than the average top-8 list (avg 4).",
            "You run 10 more cards without a counter than the average top-8 list (avg 2).",
            "You run 8 more Blockers than the average top-8 list (avg 0).",
        ), DeckHealth.notes(deck, bench))
    }

    @Test fun namesTheReferenceWhenNoTopEightListsExist() {
        val deck = DeckHealth.metrics(mapOf("C1" to 6, "C2" to 4, "E1" to 2, "S1" to 3), lookup)
        val b = DeckHealth.Benchmark(bench.metrics, 5, false)
        assertEquals(listOf("You run 3 more Stages than the average tournament list (avg 0)."), DeckHealth.notes(deck, b))
    }

    @Test fun formatsNumbersTheSameOnEveryPlatform() {
        assertEquals("8.5", DeckHealth.formatOne(8.46))
        assertEquals("9", DeckHealth.formatOne(9.0))
        assertEquals("9", DeckHealth.formatOne(8.96))
        assertEquals("14,000", DeckHealth.formatThousands(14000.0))
        assertEquals("1,234,567", DeckHealth.formatThousands(1_234_567.4))
        assertEquals("950", DeckHealth.formatThousands(950.0))
        assertEquals("21,378", DeckHealth.format(Metric.COUNTER_TOTAL, 21377.55))
        assertEquals("2.3", DeckHealth.format(Metric.TRIGGERS, 2.25))
        assertEquals("0", DeckHealth.curveLabel(0))
        assertEquals("10+", DeckHealth.curveLabel(10))
    }
}
