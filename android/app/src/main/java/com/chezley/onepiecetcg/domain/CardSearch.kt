package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card

/** Browse filters (shared rarity helpers: Collection, deck builder). Port of `CardFilters` in web/src/lib/search.ts and Catalog/CardSearch.swift — change them together. */
data class CardFilters(
    val query: String = "",
    /** Set codes to show; empty means all. */
    val setCodes: List<String> = emptyList(),
    /** Colours to show (a multi-colour card matches any of them); empty means all. */
    val colors: List<String> = emptyList(),
    /** Categories (Leader, Character…) to show; empty means all. */
    val categories: List<String> = emptyList(),
    /** Rarities to show; empty means all. */
    val rarities: List<String> = emptyList(),
    /** Lowest play cost (Leaders: life) to show; null means no lower limit. */
    val costMin: Int? = null,
    /** Highest play cost (Leaders: life) to show; null means no upper limit. */
    val costMax: Int? = null,
    val ownedOnly: Boolean = false,
) {
    /** Filters set besides the search text (for the "Filters (n)" badge); each list and the cost range count once. */
    val activeCount: Int
        get() = listOf(setCodes, colors, categories, rarities).count { it.isNotEmpty() } +
            (if (costMin == null && costMax == null) 0 else 1) + (if (ownedOnly) 1 else 0)

    /** Clears every filter but keeps the search text. */
    fun cleared(): CardFilters = CardFilters(query = query)
}

object CardSearch {
    /** Rarities in display order (labels: [Card.RARITY_LABELS]). */
    val RARITY_ORDER = listOf("L", "C", "UC", "R", "SR", "SEC", "SP CARD", "TR", "P")

    /** Adds the value if it isn't picked, removes it if it is. */
    fun toggleValue(values: List<String>, value: String): List<String> =
        if (value in values) values - value else values + value

    /**
     * Reads a cost / life text field: a whole number from 0 to 99, or null for
     * empty or anything else (negative, decimals, letters), meaning "no limit".
     */
    fun parseCostBound(text: String): Int? {
        val t = text.trim()
        return if (t.length in 1..2 && t.all { it in '0'..'9' }) t.toInt() else null
    }

    /** True when the cost (Leaders: life) is in the range; a min above the max is read the other way round. */
    fun matchesCost(cost: Int?, min: Int?, max: Int?): Boolean {
        if (min == null && max == null) return true
        if (cost == null) return false
        val lo = if (min != null && max != null) minOf(min, max) else min
        val hi = if (min != null && max != null) maxOf(min, max) else max
        return (lo == null || cost >= lo) && (hi == null || cost <= hi)
    }

    /** Matches name, card number, traits and effect text (case-insensitive). */
    fun matchesQuery(card: Card, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return card.name.lowercase().contains(q) ||
            card.id.lowercase().contains(q) ||
            card.traits.any { it.lowercase().contains(q) } ||
            (card.effect ?: "").lowercase().contains(q)
    }

    /** True when no rarity is picked, or [rarity] is one of them. */
    fun matchesRarities(rarity: String, rarities: List<String>): Boolean = rarities.isEmpty() || rarity in rarities

    /** Adds the rarity if it isn't picked, removes it if it is (kept in display order). */
    fun toggleRarity(rarities: List<String>, rarity: String): List<String> =
        sortRarities(if (rarity in rarities) rarities - rarity else rarities + rarity)

    /** Sorts rarity codes into display order; unknown codes go last, alphabetically. */
    fun sortRarities(rarities: List<String>): List<String> {
        fun rank(r: String) = RARITY_ORDER.indexOf(r).let { if (it < 0) RARITY_ORDER.size else it }
        return rarities.sortedWith(compareBy<String>({ rank(it) }, { it }))
    }

    /** The rarities that occur in these cards, in display order. */
    fun raritiesIn(cards: List<Card>): List<String> = sortRarities(cards.map { it.rarity }.distinct())

    fun matches(card: Card, f: CardFilters, owned: Map<String, Int> = emptyMap()): Boolean {
        if (f.setCodes.isNotEmpty() && card.setCode !in f.setCodes) return false
        if (f.colors.isNotEmpty() && card.colors.none { it in f.colors }) return false
        if (f.categories.isNotEmpty() && (card.type ?: "") !in f.categories) return false
        if (!matchesRarities(card.rarity, f.rarities)) return false
        if (!matchesCost(card.cost ?: card.life, f.costMin, f.costMax)) return false
        if (f.ownedOnly && (owned[card.id] ?: 0) == 0) return false
        return matchesQuery(card, f.query)
    }

    fun filter(cards: List<Card>, f: CardFilters, owned: Map<String, Int> = emptyMap()): List<Card> =
        cards.filter { matches(it, f, owned) }

    /** Catalog order, same as the website: by set code, then card number. */
    fun catalogOrder(cards: List<Card>): List<Card> = cards.sortedWith(compareBy({ it.setCode }, { it.id }))
}
