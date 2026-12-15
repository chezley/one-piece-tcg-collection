package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.OwnedCard
import java.text.Collator

/** How the Collection tab orders owned entries. */
enum class CollectionSort(val title: String) {
    RECENT("Recently added"), NUMBER("Card number"), NAME("Name")
}

/**
 * Which printings the Collection tab lists. Reprints count as alternate art.
 * Same as `PrintingFilter` in web/src/lib/collection.ts and CollectionList.swift.
 */
enum class PrintingFilter(val title: String) {
    ALL("All printings"), STANDARD("Standard"), ALTERNATE("Alternate art");

    fun matches(entry: OwnedCard): Boolean = when (this) {
        ALL -> true
        STANDARD -> !entry.isAlternateArt
        ALTERNATE -> entry.isAlternateArt
    }
}

/** One Collection tab row: the raw copies of one printing of a card, or one graded entry (slab). */
data class CollectionRow(
    val card: Card,
    /** Printing ID; the card ID for the standard art. */
    val printing: String,
    val quantity: Int,
    /** When the most recent of these copies was added. */
    val dateAdded: Long,
    /** Set on a graded entry's row. */
    val grading: Grading? = null,
    /** The graded entry the row shows (null for raw copies). */
    val gradedEntry: OwnedCard? = null,
) {
    /** Unique per row: card, printing and grading. */
    val key: String get() = "${card.id}|$printing" + (grading?.let { "|${it.key}" } ?: "")

    val isAlternateArt: Boolean get() = printing != card.id
}

/** A card's copies split into standard and alternate art (reprints count as alternate art). */
data class PrintingSplit(val standard: Int, val alternate: Int) {
    val total: Int get() = standard + alternate

    /** "Total 3 · 1 standard · 2 alt art". */
    val summary: String get() = "Total $total · $standard standard · $alternate alt art"
}

/**
 * The Collection tab's rows and collection totals. Port of
 * web/src/lib/collection.ts and Catalog/CollectionList.swift — change them
 * together.
 *
 * The collection counts copies per card and printing (standard vs. alternate
 * art); card condition isn't tracked. Entries still carry a condition so
 * backups stay compatible: entries saved in different conditions are added
 * together. `card` is the base card, so totals count every printing.
 */
object CollectionList {
    private val collator: Collator = Collator.getInstance().apply { strength = Collator.SECONDARY }

    // Raw copies before graded ones of the same printing, then the higher grade first.
    private val byPrinting = compareBy<CollectionRow>({ Printings.rank(it.printing) }, { it.grading != null }, { -(it.grading?.grade ?: 0.0) })

    /**
     * One row per card and printing (copies added together), for cards that
     * match [query] (same search as Browse) and printings that match
     * [filter] (and, when [rarities] isn't empty, cards of those rarities), sorted by most recently added, card number (then printing)
     * or name (then number, printing).
     */
    fun rows(
        owned: List<OwnedCard>,
        query: String,
        sort: CollectionSort,
        filter: PrintingFilter = PrintingFilter.ALL,
        rarities: List<String> = emptyList(),
    ): List<CollectionRow> {
        val rows = linkedMapOf<String, CollectionRow>()
        for (o in owned) {
            if (o.quantity <= 0 || !filter.matches(o) || !CardSearch.matchesRarities(o.card.rarity, rarities) ||
                !CardSearch.matchesQuery(o.card, query)) continue
            val key = "${o.card.id}|${o.printingId}" + (o.grading?.let { "|${it.key}" } ?: "")
            val row = rows[key]
            rows[key] = row?.copy(quantity = row.quantity + o.quantity, dateAdded = maxOf(row.dateAdded, o.dateAdded))
                ?: CollectionRow(o.card, o.printingId, o.quantity, o.dateAdded, o.grading, o.takeIf { it.grading != null })
        }
        val list = rows.values.toList()
        return when (sort) {
            CollectionSort.RECENT -> list.sortedByDescending { it.dateAdded }
            CollectionSort.NAME -> list.sortedWith(
                Comparator<CollectionRow> { a, b -> collator.compare(a.card.name, b.card.name) }
                    .thenBy { it.card.id }.then(byPrinting),
            )
            CollectionSort.NUMBER -> list.sortedWith(compareBy<CollectionRow> { it.card.id }.then(byPrinting))
        }
    }

    /** Copies of a card, optionally only of one printing ID (the card ID is the standard art). */
    fun quantityOf(owned: List<OwnedCard>, cardId: String, printing: String? = null): Int =
        owned.filter { it.card.id == cardId && (printing == null || it.printingId == printing) }.sumOf { it.quantity }

    /** Printing ID -> copies of one card, for printings that have any. */
    fun quantitiesByPrinting(owned: List<OwnedCard>, cardId: String): Map<String, Int> =
        owned.filter { it.card.id == cardId }.groupingBy { it.printingId }.fold(0) { sum, entry -> sum + entry.quantity }

    /** Card ID -> copies split into standard and alternate art. */
    fun printingSplits(owned: List<OwnedCard>): Map<String, PrintingSplit> =
        owned.groupingBy { it.card.id }.fold(PrintingSplit(0, 0)) { s, o ->
            if (o.isAlternateArt) s.copy(alternate = s.alternate + o.quantity) else s.copy(standard = s.standard + o.quantity)
        }

    /** Copies of alternate arts and reprints across the whole collection. */
    fun alternateArtCopies(owned: List<OwnedCard>): Int = owned.filter { it.isAlternateArt }.sumOf { it.quantity }

    /** Distinct cards owned and total copies. */
    fun totals(owned: List<OwnedCard>): Pair<Int, Int> =
        owned.map { it.card.id }.toSet().size to owned.sumOf { it.quantity }

    /** Card ID -> copies owned across printings. */
    fun totalsByCard(owned: List<OwnedCard>): Map<String, Int> =
        owned.groupingBy { it.card.id }.fold(0) { sum, entry -> sum + entry.quantity }
}
