package com.chezley.onepiecetcg.domain

/** Copies of a card played in one printing. Same as the website's `ArtCopies`. */
data class ArtCopies(val printing: String, val copies: Int)

/**
 * Alternate-art printings of a card. Port of web/src/lib/printings.ts and
 * DeckBuilding/Printings.swift — change them together.
 *
 * The catalog folds every printing of a card into one entry: `id` is the
 * standard art and `variants` lists the others in Bandai's numbering —
 * `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
 * reprints in a later product (e.g. PRB-01). Decks reference the base card
 * ID; the art a player picked is stored separately in `Deck.art` (and
 * `Deck.artCopies` when a deck mixes arts of one card). Owned copies likewise
 * keep the base card ID and record their printing in `OwnedCard.printing`.
 *
 * Alt arts are named by their rarity (`Card.variantRarities`): "SP", "TR",
 * "STP", "UP", "Manga Rare"… or "SR Alt Art" for a plain parallel of the
 * card's own rarity. Reprints are named after the product they were reprinted
 * in (`Card.reprintSets`): "PRB-01 Reprint".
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

    /** Alt-art rarities that aren't a plain parallel of the card's own rarity, with their full names. */
    val ALT_ART_RARITIES: Map<String, String> = mapOf(
        "SP" to "Special Rare",
        "TR" to "Treasure Rare",
        "JDG" to "Judge Promo",
        "STP" to "Store Tournament Promo",
        "PRE" to "Pre-Release Promo",
        "CS" to "Championship Promo",
        "UP" to "Unnumbered Promo",
        "MR" to "Manga Rare",
    )

    /** Rarities shown by their full name rather than their code. */
    private val SPELLED_OUT = setOf("MR")

    private fun printingName(printingId: String, rarities: Map<String, String>, reprintSets: Map<String, String>): String? {
        val code = rarities[printingId]
        if (!code.isNullOrEmpty()) {
            if (code in SPELLED_OUT) ALT_ART_RARITIES[code]?.let { return it }
            return if (ALT_ART_RARITIES.containsKey(code)) code else "$code Alt Art"
        }
        if (suffix(printingId)?.kind != 'r') return null
        val product = reprintSets[printingId]
        return if (product.isNullOrEmpty()) null else "$product Reprint"
    }

    /**
     * "Standard", "SP", "STP 2", "Manga Rare", "SR Alt Art", "PRB-01 Reprint".
     * Numbered when a card has several of one name ("UP", "UP 2"…, in printing
     * order). Without rarity or product: "Parallel 2" / "Reprint 1".
     */
    fun label(
        printingId: String,
        id: String? = null,
        variants: List<String> = emptyList(),
        rarities: Map<String, String> = emptyMap(),
        reprintSets: Map<String, String> = emptyMap(),
    ): String {
        val s = suffix(printingId) ?: return "Standard"
        val name = printingName(printingId, rarities, reprintSets)
        if (name == null || id == null) return "${if (s.kind == 'p') "Parallel" else "Reprint"} ${s.number}"
        val same = printings(id, variants).filter { printingName(it, rarities, reprintSets) == name }
        val n = same.indexOf(printingId).coerceAtLeast(0) + 1
        return if (n > 1) "$name $n" else name
    }

    /** "Special Rare (SP)" for promo / special rarities, else the short label. */
    fun title(
        printingId: String,
        id: String? = null,
        variants: List<String> = emptyList(),
        rarities: Map<String, String> = emptyMap(),
        reprintSets: Map<String, String> = emptyMap(),
    ): String {
        val short = label(printingId, id, variants, rarities, reprintSets)
        val code = rarities[printingId] ?: return short
        if (code in SPELLED_OUT) return short
        val name = ALT_ART_RARITIES[code] ?: return short
        return "$name ($short)"
    }

    /** Encodes `Card.variantRarities` (or `reprintSets`) for storage: "OP01-016_p4=SP/OP01-016_p1=R". */
    fun encodeRarities(rarities: Map<String, String>): String =
        rarities.entries.sortedBy { it.key }.joinToString("/") { "${it.key}=${it.value}" }

    fun decodeRarities(raw: String): Map<String, String> =
        raw.split("/").mapNotNull { pair ->
            val parts = pair.split("=", limit = 2)
            if (parts.size == 2 && parts[0].isNotEmpty()) parts[0] to parts[1] else null
        }.toMap()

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

    // Mixing arts
    //
    // A deck can play a card in several arts ("2× Standard, 1× TR, 1× SP").
    // `Deck.art` holds the card's main art; `Deck.artCopies` holds, per printing
    // ID, the copies played in another art. The main art takes whatever copies
    // are left, so adding copies adds main-art copies, and removing copies takes
    // them from the main art first, then from the last alt arts in printing order.

    /** How a deck's [count] copies of a card split across its printings, in printing order, leaving out empty ones. */
    fun split(art: Map<String, String>, artCopies: Map<String, Int>, id: String, variants: List<String>, count: Int): List<ArtCopies> {
        val all = printings(id, variants)
        val main = chosen(art, id, variants)
        val copies = mutableMapOf<String, Int>()
        var left = maxOf(0, count)
        for (p in all) {
            if (p == main) continue
            val n = minOf(left, maxOf(0, artCopies[p] ?: 0))
            if (n > 0) copies[p] = n
            left -= n
        }
        if (left > 0) copies[main] = left
        return all.mapNotNull { p -> copies[p]?.let { ArtCopies(p, it) } }
    }

    /** [artCopies] without any entry for [cardId]'s printings. */
    fun removingCopies(artCopies: Map<String, Int>, cardId: String): Map<String, Int> =
        artCopies.filterKeys { baseId(it) != cardId }

    /** Whether [printing] can take one more copy from the main art (delta 1), or give one back (-1). */
    fun canStep(
        art: Map<String, String>, artCopies: Map<String, Int>, id: String, variants: List<String>,
        count: Int, printing: String, delta: Int,
    ): Boolean {
        val main = chosen(art, id, variants)
        if (printing == main || printing !in printings(id, variants)) return false
        val split = split(art, artCopies, id, variants, count)
        fun copies(p: String) = split.firstOrNull { it.printing == p }?.copies ?: 0
        return if (delta > 0) copies(main) > 0 else copies(printing) > 0
    }

    /**
     * [artCopies] after moving one copy of a card from its main art to
     * [printing] (delta 1) or back (-1). Unchanged when that isn't possible
     * (see [canStep]). Rewrites the card's entries from what the deck actually
     * plays, so copies dropped by removing cards don't come back.
     */
    fun stepped(
        art: Map<String, String>, artCopies: Map<String, Int>, id: String, variants: List<String>,
        count: Int, printing: String, delta: Int,
    ): Map<String, Int> {
        if (!canStep(art, artCopies, id, variants, count, printing, delta)) return artCopies
        val main = chosen(art, id, variants)
        val next = removingCopies(artCopies, id).toMutableMap()
        for (s in split(art, artCopies, id, variants, count)) if (s.printing != main) next[s.printing] = s.copies
        val n = (next[printing] ?: 0) + (if (delta > 0) 1 else -1)
        if (n > 0) next[printing] = n else next.remove(printing)
        return next
    }

    /**
     * What the deck builder's art button says: null for all-standard, the art's
     * name when every copy uses one art ("SP"), else "2× Standard · 1× TR · 1× SP".
     */
    fun summary(split: List<ArtCopies>, id: String, label: (String) -> String): String? {
        val first = split.firstOrNull() ?: return null
        if (split.size == 1) return if (first.printing == id) null else label(first.printing)
        return split.joinToString(" · ") { "${it.copies}× ${label(it.printing)}" }
    }

    /** Bandai's image for a printing: same folder as the standard art, named by print ID. */
    fun imageUrl(standard: String?, cardId: String, printingId: String): String? {
        if (standard == null || printingId == cardId) return standard
        val slash = standard.lastIndexOf('/')
        return if (slash < 0) standard else standard.substring(0, slash + 1) + "$printingId.png"
    }
}
