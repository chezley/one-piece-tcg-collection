package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card

/** Browse filters. Port of `CardFilters` in web/src/lib/search.ts and Catalog/CardSearch.swift. */
data class CardFilters(
    val query: String = "",
    val setCode: String? = null,
    val color: String? = null,
    val category: String? = null,
    val rarity: String? = null,
    /** Exact play cost (Leaders: life); 10 means "10 or more". */
    val cost: Int? = null,
    val ownedOnly: Boolean = false,
) {
    /** Filters set besides the search text (for the "Filters (n)" badge). */
    val activeCount: Int
        get() = listOfNotNull(setCode, color, category, rarity, cost).size + (if (ownedOnly) 1 else 0)

    /** Clears every filter but keeps the search text. */
    fun cleared(): CardFilters = CardFilters(query = query)
}

object CardSearch {
    /** Rarities in display order (labels: [Card.RARITY_LABELS]). */
    val RARITY_ORDER = listOf("L", "C", "UC", "R", "SR", "SEC", "SP CARD", "TR", "P")

    /** Cost / life choices; the last one means "10 or more". */
    val COSTS = (0..10).toList()

    /** Matches name, card number, traits and effect text (case-insensitive). */
    fun matchesQuery(card: Card, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return card.name.lowercase().contains(q) ||
            card.id.lowercase().contains(q) ||
            card.traits.any { it.lowercase().contains(q) } ||
            (card.effect ?: "").lowercase().contains(q)
    }

    fun matches(card: Card, f: CardFilters, owned: Map<String, Int> = emptyMap()): Boolean {
        if (f.setCode != null && card.setCode != f.setCode) return false
        if (f.color != null && f.color !in card.colors) return false
        if (f.category != null && card.type != f.category) return false
        if (f.rarity != null && card.rarity != f.rarity) return false
        if (f.cost != null) {
            val cost = card.cost ?: card.life
            if (if (f.cost >= 10) (cost ?: -1) < 10 else cost != f.cost) return false
        }
        if (f.ownedOnly && (owned[card.id] ?: 0) == 0) return false
        return matchesQuery(card, f.query)
    }

    fun filter(cards: List<Card>, f: CardFilters, owned: Map<String, Int> = emptyMap()): List<Card> =
        cards.filter { matches(it, f, owned) }

    /** Catalog order, same as the website: by set code, then card number. */
    fun catalogOrder(cards: List<Card>): List<Card> = cards.sortedWith(compareBy({ it.setCode }, { it.id }))
}
