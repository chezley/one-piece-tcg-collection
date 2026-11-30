package com.chezley.onepiecetcg.data.model

/**
 * A user-built deck: one Leader plus a 50-card main deck. Cards are referenced
 * by catalog ID. Same shape as `Deck` on the website and iOS.
 */
data class Deck(
    val id: String,
    val name: String,
    val leaderId: String?,
    /** Card ID -> copies in the main deck. */
    val cards: Map<String, Int>,
    /** Alternate art chosen per card: base card ID -> print ID (`OP01-001_p1`). */
    val art: Map<String, String> = emptyMap(),
    val createdAt: Long,
    val updatedAt: Long,
) {
    val mainDeckCount: Int get() = cards.values.sum()
}
