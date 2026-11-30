package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.CardCondition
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

/**
 * The Collection tab's rows and collection totals. Port of
 * web/src/lib/collection.ts and Catalog/CollectionList.swift — change them
 * together. Copies are tracked per (card, condition, printing); `card` is the
 * base card, so totals count every printing.
 */
object CollectionList {
    private val collator: Collator = Collator.getInstance().apply { strength = Collator.SECONDARY }

    private val byPrinting = compareBy<OwnedCard> { Printings.rank(it.printingId) }

    /**
     * Owned entries whose card matches [query] (same search as Browse) and
     * whose printing matches [filter], sorted by most recently added, card
     * number (then printing, then condition) or name (then number, printing).
     * Ties keep the original order (sortedWith is stable).
     */
    fun rows(owned: List<OwnedCard>, query: String, sort: CollectionSort, filter: PrintingFilter = PrintingFilter.ALL): List<OwnedCard> {
        val matching = owned.filter { filter.matches(it) && CardSearch.matchesQuery(it.card, query) }
        return when (sort) {
            CollectionSort.RECENT -> matching.sortedByDescending { it.dateAdded }
            CollectionSort.NAME -> matching.sortedWith(
                Comparator<OwnedCard> { a, b -> collator.compare(a.card.name, b.card.name) }
                    .thenBy { it.card.id }.then(byPrinting),
            )
            CollectionSort.NUMBER -> matching.sortedWith(
                compareBy<OwnedCard> { it.card.id }.then(byPrinting).thenBy { it.condition.label },
            )
        }
    }

    /** Copies of a card, optionally only in one condition and/or one printing ID (the card ID is the standard art). */
    fun quantityOf(owned: List<OwnedCard>, cardId: String, condition: CardCondition? = null, printing: String? = null): Int =
        owned.filter { it.card.id == cardId && (condition == null || it.condition == condition) && (printing == null || it.printingId == printing) }
            .sumOf { it.quantity }

    /** Printing ID -> copies of one card (across conditions), for printings that have any. */
    fun quantitiesByPrinting(owned: List<OwnedCard>, cardId: String): Map<String, Int> =
        owned.filter { it.card.id == cardId }.groupingBy { it.printingId }.fold(0) { sum, entry -> sum + entry.quantity }

    /** "Near Mint" for the standard art, "Parallel 1 · Near Mint" for others. */
    fun label(entry: OwnedCard): String =
        if (entry.isAlternateArt) "${Printings.label(entry.printingId)} · ${entry.condition.label}" else entry.condition.label

    /** Copies of alternate arts and reprints across the whole collection. */
    fun alternateArtCopies(owned: List<OwnedCard>): Int = owned.filter { it.isAlternateArt }.sumOf { it.quantity }

    /** Distinct cards owned and total copies. */
    fun totals(owned: List<OwnedCard>): Pair<Int, Int> =
        owned.map { it.card.id }.toSet().size to owned.sumOf { it.quantity }

    /** Card ID -> copies owned across conditions and printings. */
    fun totalsByCard(owned: List<OwnedCard>): Map<String, Int> =
        owned.groupingBy { it.card.id }.fold(0) { sum, entry -> sum + entry.quantity }
}
