package com.chezley.onepiecetcg.domain

/**
 * Virtual binder (Collection → Binder): a set's cards laid out in pages of
 * 9, 12 or 16 pockets, in card-number order, with an empty pocket for every
 * card the user is missing. Port of the website's `web/src/lib/binder.ts` and
 * iOS's `Catalog/Binder.swift` — change them together (tests: binder.test.ts ↔
 * BinderTests.swift ↔ BinderTest.kt).
 *
 * By default a pocket holds one card, whatever its printing: it shows the art
 * the user owns, and when several arts are owned the one they picked
 * (`BinderArtStore`, saved and included in the backup), else the first owned
 * one in printing order (standard art first). With "alt arts as their own
 * pockets" every printing gets a pocket of its own, right after its card.
 */

/** Pockets on one binder page. */
enum class PocketsPerPage(val count: Int) {
    NINE(9), TWELVE(12), SIXTEEN(16);

    /** Columns of a page: 3×3 for 9 pockets, 4×3 for 12, 4×4 for 16. */
    val columns: Int get() = if (this == NINE) 3 else 4

    companion object {
        fun of(count: Int): PocketsPerPage? = entries.firstOrNull { it.count == count }
    }
}

/** One pocket of the binder. Same as `BinderPocket` on the website and iOS. */
data class BinderPocket(
    val cardId: String,
    /** The art shown in the pocket (the card ID for the standard art). */
    val printing: String,
    /** Copies owned: of the card (every art) or, for an alt-art pocket, of that art. 0 = an empty pocket. */
    val owned: Int,
    /**
     * The arts the user owns that could fill the pocket, in printing order.
     * The pocket offers to pick one when there are several. Empty for an alt-art pocket.
     */
    val choices: List<String>,
)

object Binder {
    /** What the binder needs to know about a card. */
    data class CardRef(val id: String, val setCode: String, val variants: List<String> = emptyList())

    data class Progress(val filled: Int, val total: Int)

    /** Columns of a binder page. */
    fun columns(pockets: PocketsPerPage): Int = pockets.columns

    /** The cards of a set, ordered by card number. */
    fun cards(cards: List<CardRef>, set: String): List<CardRef> =
        cards.filter { it.setCode == set }.sortedBy { it.id }

    /** The printings of a card the user owns copies of, in printing order. [owned]: printing ID -> copies. */
    fun ownedPrintings(id: String, variants: List<String>, owned: Map<String, Int>): List<String> =
        Printings.printings(id, variants).filter { (owned[it] ?: 0) > 0 }

    /**
     * The art a card's pocket shows: the art picked for it when the user owns
     * it, else the first owned art in printing order, else the standard art.
     */
    fun pocketPrinting(id: String, variants: List<String>, owned: Map<String, Int>, art: Map<String, String>): String {
        val printings = ownedPrintings(id, variants, owned)
        val picked = art[id]
        if (picked != null && picked in printings) return picked
        return printings.firstOrNull() ?: id
    }

    /**
     * The binder's pockets for [cards] (one set's, from [cards]), in order:
     * one per card, or with [altArts] one per printing. [ownedOnly] drops the empty ones.
     */
    fun pockets(
        cards: List<CardRef>,
        owned: Map<String, Int>,
        art: Map<String, String>,
        altArts: Boolean,
        ownedOnly: Boolean,
    ): List<BinderPocket> {
        val pockets = cards.flatMap { card ->
            if (altArts) {
                Printings.printings(card.id, card.variants).map { BinderPocket(card.id, it, owned[it] ?: 0, emptyList()) }
            } else {
                val choices = ownedPrintings(card.id, card.variants, owned)
                listOf(BinderPocket(card.id, pocketPrinting(card.id, card.variants, owned, art), choices.sumOf { owned[it] ?: 0 }, choices))
            }
        }
        return if (ownedOnly) pockets.filter { it.owned > 0 } else pockets
    }

    /** Splits pockets into pages of [perPage]. Always at least one (possibly empty) page. */
    fun <T> pages(items: List<T>, perPage: Int): List<List<T>> =
        items.chunked(maxOf(1, perPage)).ifEmpty { listOf(emptyList()) }

    /** [page] kept within 0 until [pageCount]. */
    fun clampPage(page: Int, pageCount: Int): Int = page.coerceIn(0, maxOf(0, pageCount - 1))

    /** How many of the pockets are filled: "23 of 121". */
    fun progress(pockets: List<BinderPocket>): Progress = Progress(pockets.count { it.owned > 0 }, pockets.size)

    /**
     * The binder art after picking [printing] for [cardId]'s pocket. Picking the
     * standard art removes the entry (it is the default when owned), so the map
     * only holds real choices.
     */
    fun withArt(art: Map<String, String>, cardId: String, printing: String): Map<String, String> =
        if (printing == cardId) art - cardId else art + (cardId to printing)

    /**
     * Binder art read from storage or a backup, without entries that aren't an
     * alternate printing of their card (`OP01-001` -> `OP01-001_p1`).
     */
    fun validArt(art: Map<String, String>): Map<String, String> =
        art.filter { (cardId, printing) -> printing != cardId && Printings.baseId(printing) == cardId }

    /** The set the binder opens on: the first set (in [setCodes] order) with a card the user owns, else the first set. */
    fun defaultSet(setCodes: List<String>, cards: List<CardRef>, ownedTotals: Map<String, Int>): String {
        val ownedSets = cards.filter { (ownedTotals[it.id] ?: 0) > 0 }.map { it.setCode }.toSet()
        return setCodes.firstOrNull { it in ownedSets } ?: setCodes.firstOrNull() ?: ""
    }
}
