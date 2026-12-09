package com.chezley.onepiecetcg.data.model

import com.chezley.onepiecetcg.domain.ArtCopies
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.Printings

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
    /**
     * Copies played in an art other than the card's main art ([art], else the
     * standard art): printing ID -> copies. The main art takes the rest; see
     * [Printings.split]. Same as `Deck.artCopies` on the website and iOS.
     */
    val artCopies: Map<String, Int> = emptyMap(),
    /** Competitive (follows the ban list) or Casual (for fun): the Decks tab it's in. */
    val format: DeckFormat = DeckFormat.TOURNAMENT,
) {
    val mainDeckCount: Int get() = cards.values.sum()

    /** The printing this deck uses for [card]: the player's pick, else the standard art. */
    fun printing(card: Card): String = Printings.chosen(art, card.id, card.variants)

    /** Copies of [card] this deck plays: 1 for its Leader, else its main-deck copies. */
    fun copies(card: Card): Int = if (card.id == leaderId) 1 else cards[card.id] ?: 0

    /** How this deck's copies of [card] split across its arts ("2× Standard, 1× TR, 1× SP"). */
    fun artSplit(card: Card): List<ArtCopies> = Printings.split(art, artCopies, card.id, card.variants, copies(card))

    /** Whether one copy of [card] can move from its main art to [printing] (delta 1) or back (-1). */
    fun canStepArt(printing: String, delta: Int, card: Card): Boolean =
        Printings.canStep(art, artCopies, card.id, card.variants, copies(card), printing, delta)
}
