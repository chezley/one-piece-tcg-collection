package com.chezley.onepiecetcg.domain

import java.time.LocalDate

/**
 * The official ban list: cards no deck may include, and pairs of cards that
 * can't be in the same deck. Port of web/src/lib/banList.ts and iOS
 * DeckBuilding/BanList.swift — change them together (same tests).
 *
 * Source: https://en.onepiece-cardgame.com/rules/restriction/ (Bandai). Bans
 * cover every printing of a card; decks store the base card number.
 *
 * Decks come in two formats (the two tabs of the Decks screen): Competitive
 * decks refuse anything the ban list forbids, and cards that have rotated out of
 * Standard ([Rotation]), Casual decks accept them and warn.
 */
enum class DeckFormat(val raw: String, val title: String) {
    TOURNAMENT("tournament", "Competitive"),
    CASUAL("casual", "Casual");

    val other: DeckFormat get() = if (this == TOURNAMENT) CASUAL else TOURNAMENT

    companion object {
        /** "casual" is a Casual deck; anything else (or nothing) is a tournament deck. */
        fun from(raw: String?): DeckFormat = if (raw == CASUAL.raw) CASUAL else TOURNAMENT
    }
}

sealed interface BanViolation {
    data class Banned(val id: String) : BanViolation
    data class BannedPair(val a: String, val b: String) : BanViolation

    /** A card that has left Standard (see [Rotation]), with the block Standard counts it as. */
    data class Rotated(val id: String, val block: Int) : BanViolation
}

object BanList {
    /** When the current list took effect (YYYY-MM-DD). */
    const val EFFECTIVE = "2026-11-27"

    /** Where players can read the official list. */
    const val URL = "https://en.onepiece-cardgame.com/rules/restriction/"

    /** Cards that can't be included in any deck, by card number. */
    val bannedCards = mapOf(
        "OP03-040" to "Nami",
        "OP06-047" to "Charlotte Pudding",
        "OP06-086" to "Gecko Moria",
        "OP06-116" to "Reject",
        "OP14-020" to "Dracule Mihawk",
        "ST10-001" to "Trafalgar Law",
    )

    /** Pairs of cards that can't be included in the same deck (either may be the Leader). */
    val bannedPairs = listOf(
        "EB04-058" to "OP07-115",
        "OP11-040" to "OP11-067",
        "OP11-040" to "OP08-069",
        "EB05-001" to "OP13-001",
        "EB05-001" to "OP01-002",
    )

    fun isBanned(id: String): Boolean = id in bannedCards

    /** A card that has left Standard and isn't banned anyway, as a violation. */
    private fun rotation(id: String, today: LocalDate): BanViolation? =
        if (isBanned(id) || !Rotation.isRotatedOut(id, today)) null else BanViolation.Rotated(id, Rotation.standardBlock(id) ?: 0)

    /** What a list of violations is called on a badge: "Banned" if anything is banned, else "Rotated out". */
    fun violationLabel(violations: List<BanViolation>): String? = when {
        violations.isEmpty() -> null
        violations.any { it !is BanViolation.Rotated } -> "Banned"
        else -> "Rotated out"
    }

    /** "the ban list", "Standard rotation" or both: what a list of violations breaks. */
    fun brokenRules(violations: List<BanViolation>): String {
        val rotated = violations.any { it is BanViolation.Rotated }
        val banned = violations.any { it !is BanViolation.Rotated }
        return if (banned && rotated) "the ban list and Standard rotation" else if (rotated) "Standard rotation" else "the ban list"
    }

    /** [names] maps card numbers to names for the message; falls back to the bare number. */
    fun describe(violation: BanViolation, names: (String) -> String? = { null }): String {
        fun label(id: String): String = (names(id) ?: bannedCards[id])?.let { "$it ($id)" } ?: id
        return when (violation) {
            is BanViolation.Banned -> "${label(violation.id)} is banned and can't be played in official events."
            is BanViolation.BannedPair -> "${label(violation.a)} and ${label(violation.b)} are banned together and can't be in the same deck."
            is BanViolation.Rotated -> "${label(violation.id)} is a block ${violation.block} card and left Standard on ${Rotation.rotationDate(violation.block)}."
        }
    }

    /**
     * Every ban the deck breaks: banned cards first (Leader, then cards by number),
     * then banned pairs in list order, then cards that have rotated out of Standard
     * on [today] (Leader, then by number). [cardIds]: the main deck's card numbers.
     */
    fun violations(leaderId: String?, cardIds: Collection<String>, today: LocalDate = LocalDate.now()): List<BanViolation> {
        val inDeck = cardIds.toMutableSet().apply { leaderId?.let { add(it) } }
        val ids = inDeck.sortedWith(compareBy<String> { it != leaderId }.thenBy { it })
        val banned = ids.filter(::isBanned).map { BanViolation.Banned(it) }
        val pairs = bannedPairs.filter { (a, b) -> a in inDeck && b in inDeck }.map { (a, b) -> BanViolation.BannedPair(a, b) }
        val rotated = ids.mapNotNull { rotation(it, today) }
        return banned + pairs + rotated
    }

    /** The bans that adding [cardId] (as a card or the Leader) would newly break. */
    fun bansAdded(cardId: String, leaderId: String?, cardIds: Collection<String>, today: LocalDate = LocalDate.now()): List<BanViolation> {
        val inDeck = cardIds.toMutableSet().apply { leaderId?.let { add(it) } }
        if (cardId in inDeck) return emptyList()
        val result = mutableListOf<BanViolation>()
        if (isBanned(cardId)) result += BanViolation.Banned(cardId)
        for ((a, b) in bannedPairs) {
            if ((a == cardId && b in inDeck) || (b == cardId && a in inDeck)) result += BanViolation.BannedPair(a, b)
        }
        rotation(cardId, today)?.let { result += it }
        return result
    }

    /** Why a deck of [format] refuses [cardId]: the first ban it would newly break in a tournament deck. */
    fun refusal(
        format: DeckFormat,
        cardId: String,
        leaderId: String?,
        cardIds: Collection<String>,
        today: LocalDate = LocalDate.now(),
    ): BanViolation? = if (format == DeckFormat.TOURNAMENT) bansAdded(cardId, leaderId, cardIds, today).firstOrNull() else null

    /** The message for a refusal from [refusal]. */
    fun describeRefusal(violation: BanViolation, names: (String) -> String? = { null }): String =
        "${describe(violation, names)} ${DeckFormat.TOURNAMENT.title} decks follow " +
            "${if (violation is BanViolation.Rotated) "Standard rotation" else "the ban list"}: make it a ${DeckFormat.CASUAL.title} deck to play it anyway."

    /** Why a deck can't move to [format], or null: only a deck that breaks no ban may become a tournament deck. */
    fun formatChangeRefusal(format: DeckFormat, leaderId: String?, cardIds: Collection<String>, today: LocalDate = LocalDate.now()): String? {
        if (format != DeckFormat.TOURNAMENT) return null
        val found = violations(leaderId, cardIds, today)
        val n = found.size
        if (n == 0) return null
        val banned = found.any { it !is BanViolation.Rotated }
        val rotated = found.any { it is BanViolation.Rotated }
        val what = if (banned) (if (rotated) "banned and rotated-out" else "banned") else "rotated-out"
        return "This deck breaks ${brokenRules(found)} ($n ${if (n == 1) "problem" else "problems"}). " +
            "Remove the $what cards before making it a ${DeckFormat.TOURNAMENT.title} deck."
    }

    /**
     * Why a list can't be imported as a [format] deck, or null if it can: a list
     * that breaks the ban list can only become a casual deck.
     */
    fun importRefusal(format: DeckFormat, leaderId: String, cardIds: Collection<String>, today: LocalDate = LocalDate.now()): String? {
        if (format != DeckFormat.TOURNAMENT) return null
        val found = violations(leaderId, cardIds, today)
        val n = found.size
        if (n == 0) return null
        return "This list breaks ${brokenRules(found)} ($n ${if (n == 1) "problem" else "problems"}), so it can only be a ${DeckFormat.CASUAL.title} deck."
    }

    /** The format an imported list goes in when none is chosen: tournament, unless it breaks the ban list or Standard rotation. */
    fun importFormat(leaderId: String, cardIds: Collection<String>, today: LocalDate = LocalDate.now()): DeckFormat =
        if (violations(leaderId, cardIds, today).isEmpty()) DeckFormat.TOURNAMENT else DeckFormat.CASUAL
}
