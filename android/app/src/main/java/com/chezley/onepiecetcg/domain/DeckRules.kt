package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card

enum class CardCategory(val label: String) {
    LEADER("Leader"), CHARACTER("Character"), EVENT("Event"), STAGE("Stage");

    companion object {
        /** Categories that may go in the 50-card main deck. */
        val MAIN_DECK = listOf(CHARACTER, EVENT, STAGE)
    }
}

/** The six card colors, in the order the official card list uses. */
enum class CardColor(val label: String) {
    RED("Red"), GREEN("Green"), BLUE("Blue"), PURPLE("Purple"), BLACK("Black"), YELLOW("Yellow")
}

/** A deckbuilding rule printed on a Leader. Same as `LeaderRule` in web/src/lib/deckRules.ts and iOS. */
sealed interface LeaderRule {
    val description: String

    /** No [category] cards (any card when null) with a cost of [cost] or more ([orMore]) or less. */
    data class Cost(val category: CardCategory?, val cost: Int, val orMore: Boolean) : LeaderRule {
        override val description: String
            get() = "no ${category?.let { "${it.label}s" } ?: "cards"} with a cost of $cost or ${if (orMore) "more" else "less"}"
    }

    /** Only cards of this type ({East Blue}). */
    data class OnlyType(val type: String) : LeaderRule {
        override val description: String get() = "only {$type} type cards"
    }
}

sealed class DeckRuleViolation(val description: String) {
    data object NoLeader : DeckRuleViolation("Choose a Leader first.")
    data class NotALeader(val id: String) : DeckRuleViolation("$id is not a Leader card.")
    data class LeaderInMainDeck(val id: String) : DeckRuleViolation("$id is a Leader and can't go in the main deck.")
    data class NotAMainDeckCard(val id: String) : DeckRuleViolation("$id can't be put in a deck.")
    data class ColorMismatch(val id: String) : DeckRuleViolation("$id doesn't share a color with your Leader.")
    data class LeaderRuleBroken(val id: String, val rule: LeaderRule) : DeckRuleViolation("$id isn't allowed by your Leader: ${rule.description}.")
    data class TooManyCopies(val id: String, val max: Int) : DeckRuleViolation("You can run at most $max copies of $id.")
    data object DeckFull : DeckRuleViolation("Your deck already has ${DeckRules.MAIN_DECK_SIZE} cards.")
    data class WrongDeckSize(val count: Int) :
        DeckRuleViolation("A deck needs exactly ${DeckRules.MAIN_DECK_SIZE} cards (plus the Leader); it has $count.")
}

/**
 * Official One Piece Card Game construction rules. Port of `DeckRules` on iOS
 * (DeckBuilding/DeckRules.swift) and web/src/lib/deckRules.ts — change them together.
 * - exactly 1 Leader, plus a main deck of exactly 50 cards (51 with the Leader);
 * - the main deck holds Characters, Events and Stages only;
 * - every main-deck card must share at least one color with the Leader;
 * - at most 4 copies of any card number, except cards whose text says "you
 *   may have any number of this card in your deck" (Pacifista, Biscuit Warrior…);
 * - deckbuilding rules printed on the Leader ("Under the rules of this game,
 *   you can only include {East Blue} type cards in your deck", see [leaderRules]).
 */
object DeckRules {
    const val MAIN_DECK_SIZE = 50
    const val MAX_COPIES = 4

    /** How many copies a bulk "+4" adds at once. */
    const val BULK_COPIES = MAX_COPIES

    /** Whether the card's text lifts the 4-copy limit ("you may have any number of this card in your deck"). */
    fun allowsAnyNumber(card: Card): Boolean =
        card.effect?.contains("any number of this card in your deck", ignoreCase = true) == true

    /** Most copies of [card] a deck may run: 4, or the whole main deck for "any number" cards. */
    fun copyLimit(card: Card): Int = if (allowsAnyNumber(card)) MAIN_DECK_SIZE else MAX_COPIES

    fun isEligible(card: Card, leader: Card): Boolean = eligibilityViolation(card, leader) == null

    fun eligibilityViolation(card: Card, leader: Card): DeckRuleViolation? {
        if (card.category == CardCategory.LEADER) return DeckRuleViolation.LeaderInMainDeck(card.id)
        if (card.category !in CardCategory.MAIN_DECK) return DeckRuleViolation.NotAMainDeckCard(card.id)
        if (card.colors.none { it in leader.colors }) return DeckRuleViolation.ColorMismatch(card.id)
        brokenLeaderRule(card, leader)?.let { return DeckRuleViolation.LeaderRuleBroken(card.id, it) }
        return null
    }

    private val categoryWords = mapOf(
        "cards" to null, "characters" to CardCategory.CHARACTER, "events" to CardCategory.EVENT, "stages" to CardCategory.STAGE,
    )
    private val costRule = Regex("""cannot include (cards|characters|events|stages) with a cost of (\d+) or (more|less)""", RegexOption.IGNORE_CASE)
    private val typeRule = Regex("""can only include \{([^}]+)\} type cards""", RegexOption.IGNORE_CASE)

    /**
     * The deckbuilding rules in a Leader's text ("Under the rules of this game, you cannot
     * include Events with a cost of 2 or more in your deck"), e.g. P-117 Nami, OP12-001
     * Silvers Rayleigh and OP13-079 Imu. Read from the text, so new Leaders are covered too.
     */
    fun leaderRules(leader: Card): List<LeaderRule> {
        val text = leader.effect.orEmpty()
        val rules = mutableListOf<LeaderRule>()
        for (m in costRule.findAll(text)) {
            val (word, cost, direction) = m.destructured
            val key = word.lowercase()
            if (key !in categoryWords) continue
            rules += LeaderRule.Cost(categoryWords[key], cost.toInt(), direction.lowercase() == "more")
        }
        for (m in typeRule.findAll(text)) rules += LeaderRule.OnlyType(m.groupValues[1])
        return rules
    }

    /** The first rule of the Leader's that [card] breaks, or null. */
    fun brokenLeaderRule(card: Card, leader: Card): LeaderRule? {
        for (rule in leaderRules(leader)) {
            when (rule) {
                is LeaderRule.OnlyType -> if (rule.type !in card.traits) return rule
                is LeaderRule.Cost -> {
                    if (rule.category != null && card.category != rule.category) continue
                    val cost = card.cost ?: continue
                    if (if (rule.orMore) cost >= rule.cost else cost <= rule.cost) return rule
                }
            }
        }
        return null
    }

    /** Why one more copy of [card] can't be added, or null if it can. [counts]: card ID -> copies. */
    fun additionViolation(card: Card, counts: Map<String, Int>, leader: Card?): DeckRuleViolation? {
        leader ?: return DeckRuleViolation.NoLeader
        eligibilityViolation(card, leader)?.let { return it }
        if ((counts[card.id] ?: 0) >= copyLimit(card)) return DeckRuleViolation.TooManyCopies(card.id, copyLimit(card))
        if (totalCards(counts) >= MAIN_DECK_SIZE) return DeckRuleViolation.DeckFull
        return null
    }

    /**
     * How many of [wanted] copies of [card] can be added right now: as many as
     * fit under the copy limit and the 50-card cap, or 0 when even one can't
     * (then [additionViolation] says why). Mirrors `addableCopies` in web/src/lib/deckRules.ts.
     */
    fun addableCopies(card: Card, counts: Map<String, Int>, leader: Card?, wanted: Int = BULK_COPIES): Int {
        if (wanted <= 0 || additionViolation(card, counts, leader) != null) return 0
        return minOf(wanted, copyLimit(card) - (counts[card.id] ?: 0), MAIN_DECK_SIZE - totalCards(counts))
    }

    fun totalCards(counts: Map<String, Int>): Int = counts.values.sum()

    /** Every rule a finished deck breaks; empty means tournament-legal (ban list aside). */
    fun validate(leader: Card?, cards: List<Pair<Card, Int>>): List<DeckRuleViolation> {
        leader ?: return listOf(DeckRuleViolation.NoLeader)
        val violations = mutableListOf<DeckRuleViolation>()
        if (leader.category != CardCategory.LEADER) violations += DeckRuleViolation.NotALeader(leader.id)
        for ((card, count) in cards.sortedBy { it.first.id }) {
            if (count <= 0) continue
            eligibilityViolation(card, leader)?.let { violations += it }
            if (count > copyLimit(card)) violations += DeckRuleViolation.TooManyCopies(card.id, copyLimit(card))
        }
        val total = cards.sumOf { it.second }
        if (total != MAIN_DECK_SIZE) violations += DeckRuleViolation.WrongDeckSize(total)
        return violations
    }
}
