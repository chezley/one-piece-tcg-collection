package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/deckRules.test.ts and DeckRulesTests.swift. */
class DeckRulesTest {
    private val leader = card("OP01-001", type = "Leader", colors = listOf("Red", "Green"))
    private val red = card("OP01-004", colors = listOf("Red"))
    private val blue = card("OP01-060", colors = listOf("Blue"))
    private val event = card("OP01-026", type = "Event", colors = listOf("Green"))

    @Test fun `requires a leader`() = assertEquals(DeckRuleViolation.NoLeader, DeckRules.additionViolation(red, emptyMap(), null))

    @Test fun `allows matching colors`() {
        assertNull(DeckRules.additionViolation(red, emptyMap(), leader))
        assertNull(DeckRules.additionViolation(event, emptyMap(), leader))
    }

    @Test fun `rejects off-color cards and leaders`() {
        assertEquals(DeckRuleViolation.ColorMismatch(blue.id), DeckRules.additionViolation(blue, emptyMap(), leader))
        val otherLeader = leader.copy(id = "OP01-002")
        assertEquals(DeckRuleViolation.LeaderInMainDeck("OP01-002"), DeckRules.additionViolation(otherLeader, emptyMap(), leader))
    }

    @Test fun `caps copies at 4`() =
        assertEquals(DeckRuleViolation.TooManyCopies(red.id, 4), DeckRules.additionViolation(red, mapOf(red.id to 4), leader))

    @Test fun `caps the deck at 50`() =
        assertEquals(DeckRuleViolation.DeckFull, DeckRules.additionViolation(red, mapOf("other" to 50), leader))

    @Test fun `flags wrong size and lists issues in card order`() {
        val issues = DeckRules.validate(leader, listOf(blue to 1, red to 5))
        assertEquals(
            listOf(DeckRuleViolation.TooManyCopies(red.id, 4), DeckRuleViolation.ColorMismatch(blue.id), DeckRuleViolation.WrongDeckSize(6)),
            issues,
        )
        assertTrue(issues[2].description.contains("it has 6"))
    }

    @Test fun `accepts a legal deck`() {
        val cards = (0 until 13).map { card("X-$it") to if (it < 12) 4 else 2 }
        assertEquals(emptyList<DeckRuleViolation>(), DeckRules.validate(leader, cards))
    }
}
