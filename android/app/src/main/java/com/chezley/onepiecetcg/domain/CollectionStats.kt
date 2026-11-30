package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import kotlin.math.roundToInt

/**
 * Collection completion stats for the Stats tab. Port of `collectionStats` in
 * web/src/lib/stats.ts and Catalog/CollectionStats.swift — change them together.
 */
data class CollectionStats(
    val bySet: Map<String, Completion>,
    val byColor: Map<String, Completion>,
    val byCategory: Map<String, Completion>,
    val byRarity: Map<String, Completion>,
    /** Distinct cards owned (any condition). */
    val unique: Int,
    /** Total copies owned. */
    val copies: Int,
    /** Whole-number percent of the catalog owned. */
    val completion: Int,
) {
    data class Completion(val total: Int = 0, val collected: Int = 0) {
        val fraction: Float get() = if (total > 0) collected.toFloat() / total else 0f
    }

    companion object {
        /** [owned]: card ID -> copies owned across conditions. */
        fun of(cards: List<Card>, owned: Map<String, Int>): CollectionStats {
            fun group(keys: (Card) -> List<String>): Map<String, Completion> {
                val groups = mutableMapOf<String, Completion>()
                for (card in cards) {
                    val has = (owned[card.id] ?: 0) > 0
                    for (key in keys(card)) {
                        val g = groups[key] ?: Completion()
                        groups[key] = Completion(g.total + 1, g.collected + if (has) 1 else 0)
                    }
                }
                return groups
            }
            val unique = owned.values.count { it > 0 }
            return CollectionStats(
                bySet = group { listOf(it.setCode) },
                byColor = group { it.colors },
                byCategory = group { listOf(it.type ?: "") },
                byRarity = group { listOf(it.rarity) },
                unique = unique,
                copies = owned.values.sum(),
                completion = if (cards.isEmpty()) 0 else (unique.toDouble() / cards.size * 100).roundToInt(),
            )
        }
    }
}
