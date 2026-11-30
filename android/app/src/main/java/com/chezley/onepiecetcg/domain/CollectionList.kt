package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.OwnedCard
import java.text.Collator

/** How the Collection tab orders owned entries. */
enum class CollectionSort(val title: String) {
    RECENT("Recently added"), NUMBER("Card number"), NAME("Name")
}

/**
 * The Collection tab's rows. Port of `collectionRows` in web/src/lib/collection.ts
 * and Catalog/CollectionList.swift — change them together.
 */
object CollectionList {
    private val collator: Collator = Collator.getInstance().apply { strength = Collator.SECONDARY }

    /**
     * Owned entries whose card matches [query] (same search as Browse), sorted
     * by most recently added, card number (then condition) or name (then
     * number). Ties keep the original order (sortedWith is stable).
     */
    fun rows(owned: List<OwnedCard>, query: String, sort: CollectionSort): List<OwnedCard> {
        val matching = owned.filter { CardSearch.matchesQuery(it.card, query) }
        return when (sort) {
            CollectionSort.RECENT -> matching.sortedByDescending { it.dateAdded }
            CollectionSort.NAME -> matching.sortedWith(
                Comparator<OwnedCard> { a, b -> collator.compare(a.card.name, b.card.name) }.thenBy { it.card.id },
            )
            CollectionSort.NUMBER -> matching.sortedWith(compareBy({ it.card.id }, { it.condition.label }))
        }
    }

    /** Distinct cards owned and total copies. */
    fun totals(owned: List<OwnedCard>): Pair<Int, Int> =
        owned.map { it.card.id }.toSet().size to owned.sumOf { it.quantity }

    /** Card ID -> copies owned across conditions. */
    fun totalsByCard(owned: List<OwnedCard>): Map<String, Int> =
        owned.groupingBy { it.card.id }.fold(0) { sum, entry -> sum + entry.quantity }
}
