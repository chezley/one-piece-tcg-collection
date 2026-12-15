package com.chezley.onepiecetcg.data.model

import com.chezley.onepiecetcg.domain.Grading

/**
 * Copies of one card the user owns in one condition and printing: a reference
 * to a [Card] plus how many copies, in what condition, and when it was added
 * to the collection. Different conditions and different printings (standard
 * vs. alternate art) are separate entries; [card] is always the base card, so
 * totals, stats, deck building and Quick buy count every printing.
 */
data class OwnedCard(
    val id: Long,
    val card: Card,
    val quantity: Int,
    val condition: CardCondition,
    val dateAdded: Long,
    /**
     * Printing ID of an alternate art or reprint (`OP01-001_p1`); null for the
     * standard art and for copies added before printings were tracked.
     */
    val printing: String? = null,
    /**
     * Set for a graded copy (a slab), domain/Grading.kt. A graded copy is its
     * own entry and never merges with raw copies.
     */
    val grading: Grading? = null,
) {
    val isGraded: Boolean get() = grading != null

    /** The printing these copies are: [printing], or the card ID for the standard art. */
    val printingId: String get() = printing ?: card.id

    val isAlternateArt: Boolean get() = printingId != card.id
}
