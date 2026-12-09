package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/handOdds.test.ts and iOS HandOddsTests.swift. */
class HandOddsTest {
    // Hypergeometric odds

    @Test fun binomialCoefficients() {
        assertEquals(2_118_760.0, HandOdds.choose(50, 5), 0.0)
        assertEquals(1_370_754.0, HandOdds.choose(46, 5), 0.0)
        assertEquals(1.0, HandOdds.choose(5, 0), 0.0)
        assertEquals(0.0, HandOdds.choose(4, 5), 0.0)
    }

    @Test fun knownValuesForAFiftyCardDeck() {
        // 1 − C(46,5)/C(50,5): a 4-of in the opening hand.
        assertEquals(0.3530395137, HandOdds.chanceAtLeastOne(50, 4, 5), 1e-9)
        assertEquals(0.4105471125, HandOdds.chanceAtLeastOne(50, 4, 6), 1e-9)
        assertEquals(0.4641337386, HandOdds.chanceAtLeastOne(50, 4, 7), 1e-9)
        assertEquals(0.5139817629, HandOdds.chanceAtLeastOne(50, 4, 8), 1e-9)
        assertEquals(0.5985066737, HandOdds.chanceAtLeastOne(50, 8, 5), 1e-9)
        assertEquals(0.7630963394, HandOdds.chanceAtLeastOne(50, 12, 5), 1e-9)
        assertEquals(0.1, HandOdds.chanceAtLeastOne(50, 1, 5), 1e-12)
    }

    @Test fun edgeCases() {
        assertEquals(0.0, HandOdds.chanceAtLeastOne(50, 0, 5), 0.0)
        assertEquals(1.0, HandOdds.chanceAtLeastOne(50, 50, 5), 0.0)
        assertEquals(0.0, HandOdds.chanceAtLeastOne(50, 4, 0), 0.0)
        assertEquals(0.0, HandOdds.chanceAtLeastOne(0, 0, 5), 0.0)
        // Seeing more cards than the deck holds sees every card.
        assertEquals(1.0, HandOdds.chanceAtLeastOne(3, 1, 5), 0.0)
    }

    @Test fun mulligansHandsWithoutAHit() {
        assertEquals(0.5814421291, HandOdds.chanceWithMulligan(50, 4, 5), 1e-9)
        assertEquals(0.6855654050, HandOdds.chanceWithMulligan(50, 4, 8), 1e-9)
        assertEquals(0.0, HandOdds.chanceWithMulligan(50, 0, 8), 0.0)
    }

    @Test fun formatOddsShowsOneDecimal() {
        assertEquals("35.3%", HandOdds.formatOdds(0.3530395137))
        assertEquals("10.0%", HandOdds.formatOdds(0.1))
        assertEquals("100.0%", HandOdds.formatOdds(0.99996))
        assertEquals("0%", HandOdds.formatOdds(0.0))
        assertEquals("100%", HandOdds.formatOdds(1.0))
    }

    // Cards seen by turn

    @Test fun skipsTheTurnOneDrawGoingFirst() {
        assertEquals(listOf(5, 5, 6, 7), (0..3).map { HandOdds.cardsSeen(it, true) })
        assertEquals(listOf(5, 6, 7, 8), (0..3).map { HandOdds.cardsSeen(it, false) })
    }

    @Test fun buildsTheOddsTable() {
        val rows = HandOdds.oddsTable(50, 4, goingFirst = false)
        assertEquals(listOf("Opening hand", "By turn 1", "By turn 2", "By turn 3"), rows.map { it.label })
        assertEquals(listOf(5, 6, 7, 8), rows.map { it.seen })
        assertEquals(0.5139817629, rows[3].noMulligan, 1e-9)
        assertEquals(0.6855654050, rows[3].withMulligan, 1e-9)
        assertEquals(0.3530395137, HandOdds.oddsTable(50, 4, goingFirst = true)[1].noMulligan, 1e-9)
    }

    // Groups

    private val lines = listOf(
        HandOdds.OddsCard("A", 1, null) to 4,
        HandOdds.OddsCard("B", 2, "[On Play] Look at 5 cards from the top of your deck; reveal up to 1…") to 4,
        HandOdds.OddsCard("C", 2, null) to 3,
        HandOdds.OddsCard("D", 4, "[On Play] look at up to 3 cards from the top of your deck") to 2,
        HandOdds.OddsCard("E", 5, "Look at 5 cards from the top of your opponent’s deck") to 1,
    )

    @Test fun findsSearchers() {
        assertEquals(listOf(false, true, false, true, false), lines.map { HandOdds.isSearcher(it.first.effect) })
    }

    @Test fun countsCopiesPerGroup() {
        assertEquals(7, HandOdds.copiesWhere(lines) { HandOdds.inGroup(HandOdds.Group.COST2, it) })
        assertEquals(11, HandOdds.copiesWhere(lines) { HandOdds.inGroup(HandOdds.Group.COST1TO2, it) })
        assertEquals(6, HandOdds.copiesWhere(lines) { HandOdds.inGroup(HandOdds.Group.SEARCHER, it) })
        assertEquals(5, HandOdds.copiesWhere(lines) { it.id == "A" || it.id == "E" })
    }

    // Simulator

    @Test fun seededRandomSequenceIsMulberry32() {
        val random = HandOdds.SeededRandom(42u)
        assertEquals(0.6011037519201636, random.next(), 1e-15)
        assertEquals(0.44829055899754167, random.next(), 1e-15)
        assertEquals(0.8524657934904099, random.next(), 1e-15)
        assertEquals(0.26642920868471265, HandOdds.SeededRandom(0u).next(), 1e-15)
        assertEquals(0.8964226141106337, HandOdds.SeededRandom(4_294_967_295u).next(), 1e-15)
    }

    @Test fun shufflesTheSameWayForTheSameSeed() {
        assertEquals(listOf(6, 5, 8, 1, 2, 3, 4, 7, 9, 0), HandOdds.shuffled((0..9).toList(), HandOdds.SeededRandom(7u)))
    }

    @Test fun expandsADeckInCardIdOrder() {
        assertEquals(listOf("A", "B", "B"), HandOdds.expandDeck(mapOf("B" to 2, "A" to 1, "C" to 0)))
    }

    @Test fun dealsMulligansOnceAndDrawsAfterTheLifeCards() {
        val random = HandOdds.SeededRandom(2026u)
        var hand = HandOdds.dealHand(mapOf("A" to 4, "B" to 4, "C" to 2), random, goingFirst = false, life = 2)
        assertEquals("B,B,A,C,A,A,C,B,A,B", hand.order.joinToString(","))
        assertEquals(listOf("B", "B", "A", "C", "A"), hand.opening)
        assertEquals(emptyList<String>(), hand.drawn)
        assertTrue(hand.canMulligan)

        hand = HandOdds.mulligan(hand, random)
        assertEquals("B,C,C,B,A,A,A,A,B,B", hand.order.joinToString(","))
        assertFalse(hand.canMulligan)
        assertEquals(hand, HandOdds.mulligan(hand, random))

        // Going second: one draw on turn 1, skipping the 2 Life cards.
        hand = HandOdds.nextTurn(hand)
        assertEquals(listOf("B", "C", "C", "B", "A"), hand.opening)
        assertEquals(listOf("A"), hand.drawn)
        hand = HandOdds.nextTurn(HandOdds.nextTurn(hand))
        assertEquals(listOf("A", "B", "B"), hand.drawn)
        assertFalse(hand.canDraw)
        assertEquals(hand, HandOdds.nextTurn(hand))
    }

    @Test fun drawsNothingOnTurnOneGoingFirst() {
        val hand = HandOdds.nextTurn(HandOdds.dealHand(mapOf("A" to 50), HandOdds.SeededRandom(1u), goingFirst = true))
        assertEquals(emptyList<String>(), hand.drawn)
        assertEquals(listOf("A"), HandOdds.nextTurn(hand).drawn)
        assertFalse(hand.canMulligan)
    }

    @Test fun stopsDrawingWhenASmallDeckRunsOut() {
        val hand = HandOdds.nextTurn(HandOdds.nextTurn(HandOdds.nextTurn(
            HandOdds.dealHand(mapOf("A" to 6), HandOdds.SeededRandom(1u), goingFirst = false))))
        assertEquals(listOf("A", "A", "A", "A", "A"), hand.opening)
        assertEquals(emptyList<String>(), hand.drawn)
    }
}
