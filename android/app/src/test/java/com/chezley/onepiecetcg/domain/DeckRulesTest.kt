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

    // Same cases as `addableCopies` in web/src/lib/deckRules.test.ts and DeckRulesTests.swift.
    private val redLeader = card("L-1", type = "Leader", colors = listOf("Red"))
    private val a = card("A", colors = listOf("Red"))

    @Test fun `addable copies adds four of a new card`() = assertEquals(4, DeckRules.addableCopies(a, emptyMap(), redLeader))

    @Test fun `addable copies tops up to the copy limit`() {
        assertEquals(3, DeckRules.addableCopies(a, mapOf("A" to 1), redLeader))
        assertEquals(0, DeckRules.addableCopies(a, mapOf("A" to 4), redLeader))
    }

    @Test fun `addable copies stops at fifty cards`() {
        assertEquals(2, DeckRules.addableCopies(a, mapOf("other" to DeckRules.MAIN_DECK_SIZE - 2), redLeader))
        assertEquals(0, DeckRules.addableCopies(a, mapOf("other" to DeckRules.MAIN_DECK_SIZE), redLeader))
    }

    @Test fun `addable copies adds nothing that breaks a rule`() {
        assertEquals(0, DeckRules.addableCopies(card("B", colors = listOf("Blue")), emptyMap(), redLeader))
        assertEquals(0, DeckRules.addableCopies(a, emptyMap(), null))
    }

    @Test fun `addable copies honours a smaller request`() {
        assertEquals(1, DeckRules.addableCopies(a, emptyMap(), redLeader, wanted = 1))
        assertEquals(0, DeckRules.addableCopies(a, emptyMap(), redLeader, wanted = 0))
    }

    private val pacifista = card("OP01-075", colors = listOf("Red"),
        effect = "Under the rules of this game, you may have any number of this card in your deck. [Blocker]")

    @Test fun `any number cards lift the copy limit`() {
        assertEquals(4, DeckRules.copyLimit(a))
        assertEquals(DeckRules.MAIN_DECK_SIZE, DeckRules.copyLimit(pacifista))
        assertNull(DeckRules.additionViolation(pacifista, mapOf("OP01-075" to 9), redLeader))
        assertEquals(4, DeckRules.addableCopies(pacifista, mapOf("OP01-075" to 4), redLeader))
    }

    @Test fun `any number cards are legal with more than four copies`() {
        val cards = listOf(pacifista to 10) + (0 until 10).map { card("X-$it", colors = listOf("Red")) to 4 }
        assertEquals(emptyList<DeckRuleViolation>(), DeckRules.validate(redLeader, cards))
    }

    // Leader deckbuilding rules (same cases as iOS DeckRulesTests and web/src/lib/deckRules.test.ts)

    private val nami = card("P-117", type = "Leader", colors = listOf("Blue"),
        effect = "Under the rules of this game, you can only include {East Blue} type cards in your deck and when your deck is reduced to 0, you win the game instead of losing.")
    private val rayleigh = card("OP12-001", type = "Leader", colors = listOf("Red"),
        effect = "Under the rules of this game, you cannot include cards with a cost of 5 or more in your deck.")
    private val imu = card("OP13-079", type = "Leader", colors = listOf("Black"),
        effect = "Under the rules of this game, you cannot include Events with a cost of 2 or more in your deck and at the start of the game, play up to 1 {Mary Geoise} type Stage card from your deck.")

    private fun ruleCard(id: String, type: String, color: String, cost: Int?, traits: List<String> = emptyList()) =
        card(id, type = type, colors = listOf(color), cost = cost, traits = traits)

    @Test
    fun leaderRulesAreReadFromTheLeaderText() {
        assertEquals(listOf(LeaderRule.OnlyType("East Blue")), DeckRules.leaderRules(nami))
        assertEquals(listOf(LeaderRule.Cost(null, 5, true)), DeckRules.leaderRules(rayleigh))
        assertEquals(listOf(LeaderRule.Cost(CardCategory.EVENT, 2, true)), DeckRules.leaderRules(imu))
        assertEquals(emptyList<LeaderRule>(), DeckRules.leaderRules(redLeader))
    }

    @Test
    fun leaderRulesOnlyEastBlueForPromoNami() {
        assertNull(DeckRules.eligibilityViolation(ruleCard("A", "Character", "Blue", 3, listOf("East Blue", "Straw Hat Crew")), nami))
        val violation = DeckRules.eligibilityViolation(ruleCard("B", "Character", "Blue", 3, listOf("Navy")), nami)
        assertEquals(DeckRuleViolation.LeaderRuleBroken("B", LeaderRule.OnlyType("East Blue")), violation)
        assertEquals("B isn't allowed by your Leader: only {East Blue} type cards.", violation?.description)
        assertTrue(DeckRules.eligibilityViolation(ruleCard("C", "Event", "Blue", 1), nami) != null)
    }

    @Test
    fun leaderRulesNoCostFiveOrMoreForRayleigh() {
        assertNull(DeckRules.eligibilityViolation(ruleCard("A", "Character", "Red", 4), rayleigh))
        assertEquals("B isn't allowed by your Leader: no cards with a cost of 5 or more.",
            DeckRules.eligibilityViolation(ruleCard("B", "Event", "Red", 5), rayleigh)?.description)
        assertTrue(DeckRules.eligibilityViolation(ruleCard("C", "Character", "Red", 7), rayleigh) != null)
    }

    @Test
    fun leaderRulesNoEventsCostTwoOrMoreForImu() {
        assertNull(DeckRules.eligibilityViolation(ruleCard("A", "Event", "Black", 1), imu))
        assertNull(DeckRules.eligibilityViolation(ruleCard("B", "Character", "Black", 9), imu))
        assertEquals("C isn't allowed by your Leader: no Events with a cost of 2 or more.",
            DeckRules.eligibilityViolation(ruleCard("C", "Event", "Black", 2), imu)?.description)
    }

    @Test
    fun leaderRulesComeAfterColorsAndApplyToAdditionsAndWholeDecks() {
        assertEquals(DeckRuleViolation.ColorMismatch("A"), DeckRules.eligibilityViolation(ruleCard("A", "Character", "Red", 1, listOf("Navy")), nami))
        val six = ruleCard("B", "Character", "Red", 6)
        assertEquals(DeckRuleViolation.LeaderRuleBroken("B", LeaderRule.Cost(null, 5, true)), DeckRules.additionViolation(six, emptyMap(), rayleigh))
        assertEquals(listOf(DeckRuleViolation.LeaderRuleBroken("B", LeaderRule.Cost(null, 5, true)), DeckRuleViolation.WrongDeckSize(1)),
            DeckRules.validate(rayleigh, listOf(six to 1)))
    }
}
