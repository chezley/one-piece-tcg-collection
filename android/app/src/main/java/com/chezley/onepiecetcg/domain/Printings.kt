package com.chezley.onepiecetcg.domain

/**
 * Alternate-art printings of a card. Port of web/src/lib/printings.ts and
 * DeckBuilding/Printings.swift — change them together.
 *
 * The catalog folds every printing of a card into one entry: `id` is the
 * standard art and `variants` lists the others in Bandai's numbering —
 * `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
 * reprints in a later product (e.g. PRB-01). Decks reference the base card
 * ID; the art a player picked is stored separately in `Deck.art`. Owned
 * copies likewise keep the base card ID and record their printing in
 * `OwnedCard.printing`.
 */
object Printings {
    private val SUFFIX = Regex("_([pr])(\\d+)$")

    private data class Suffix(val kind: Char, val number: Int)

    private fun suffix(printingId: String): Suffix? =
        SUFFIX.find(printingId)?.let { Suffix(it.groupValues[1][0], it.groupValues[2].toInt()) }

    /** Sort key: standard art first, then parallels p1, p2…, then reprints r1, r2…. */
    fun rank(printingId: String): Int =
        suffix(printingId)?.let { (if (it.kind == 'p') 1000 else 2000) + it.number } ?: 0

    /** Every printing of a card, standard art first, in Bandai's numbering order. */
    fun printings(id: String, variants: List<String>): List<String> =
        listOf(id) + variants.distinct().filter { it != id }.sortedBy { rank(it) }

    /** "Standard", "Parallel 2", "Reprint 1". */
    fun label(printingId: String): String =
        suffix(printingId)?.let { "${if (it.kind == 'p') "Parallel" else "Reprint"} ${it.number}" } ?: "Standard"

    fun isParallel(printingId: String): Boolean = suffix(printingId)?.kind == 'p'

    /** N of a parallel `_pN`; null for the standard art and reprints. */
    fun parallelNumber(printingId: String): Int? = suffix(printingId)?.takeIf { it.kind == 'p' }?.number

    /** The base card ID of a printing ID (`OP01-001_p1` → `OP01-001`). */
    fun baseId(printingId: String): String = printingId.replace(SUFFIX, "")

    /** The printing a deck uses for a card: the one the player picked, else the standard art. */
    fun chosen(art: Map<String, String>, id: String, variants: List<String>): String =
        art[id]?.takeIf { it in printings(id, variants) } ?: id

    /** [art] with [cardId] set to [printingId]; picking the standard art removes the entry. */
    fun setting(art: Map<String, String>, cardId: String, printingId: String): Map<String, String> =
        if (printingId == cardId) art - cardId else art + (cardId to printingId)

    /** Bandai's image for a printing: same folder as the standard art, named by print ID. */
    fun imageUrl(standard: String?, cardId: String, printingId: String): String? {
        if (standard == null || printingId == cardId) return standard
        val slash = standard.lastIndexOf('/')
        return if (slash < 0) standard else standard.substring(0, slash + 1) + "$printingId.png"
    }
}
