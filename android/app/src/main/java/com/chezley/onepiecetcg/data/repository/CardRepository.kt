package com.chezley.onepiecetcg.data.repository

import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.CardSet
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.domain.Grading
import kotlinx.coroutines.flow.Flow

/** Thrown when an owned-card operation is given an invalid quantity. */
class InvalidQuantityException(val quantity: Int) :
    IllegalArgumentException("Quantity must be positive, got $quantity")

/**
 * Repository API for cards and owned cards. UI code depends on this
 * interface, never on Room DAOs directly, so the persistence framework can
 * be swapped without touching UI code. Mirrors `CardRepository` on iOS.
 *
 * Like the website and iOS, the collection counts copies per card and
 * printing (standard vs. alternate art); the app doesn't ask for a card
 * condition. Entries still carry one so backups keep restoring theirs:
 * [setOwnedQuantity] merges a printing's entries into one Near Mint entry.
 * Methods take the printing as a printing ID (`OP01-001_p1`), where null or
 * the card's own ID means the standard art.
 */
interface CardRepository {
    suspend fun fetchAllCards(): List<Card>
    suspend fun fetchCards(setCode: String): List<Card>
    suspend fun fetchCard(id: String): Card?
    suspend fun fetchCards(ids: List<String>): List<Card>
    suspend fun fetchSets(): List<CardSet>
    suspend fun fetchOwnedCards(): List<OwnedCard>
    suspend fun fetchOwnedCard(cardId: String): OwnedCard?

    /** The whole catalog in catalog order; emits again when the background seed lands. */
    fun observeCards(): Flow<List<Card>>
    fun observeSets(): Flow<List<CardSet>>
    /** Every owned entry; emits again whenever the collection changes. */
    fun observeOwnedCards(): Flow<List<OwnedCard>>

    /**
     * Adds [quantity] copies of [card] in [condition] and [printing] (standard
     * art by default), or increments the existing entry for that card,
     * condition and printing. The app's screens use [setOwnedQuantity]; new
     * copies there are Near Mint.
     *
     * @throws InvalidQuantityException if [quantity] is not positive.
     */
    suspend fun addOwnedCard(
        card: Card,
        quantity: Int = 1,
        condition: CardCondition = CardCondition.NEAR_MINT,
        printing: String? = null,
    ): OwnedCard

    /** Sets [ownedCard]'s quantity; zero or less removes the entry, mirroring [removeOwnedCard]. */
    suspend fun updateOwnedCard(ownedCard: OwnedCard, quantity: Int)

    suspend fun removeOwnedCard(ownedCard: OwnedCard)

    /**
     * Sets the raw copies of one printing of [card] (standard art by default); 0
     * or less removes them; graded copies (slabs) are never touched. Its entries (one per condition saved before
     * conditions were dropped) become a single Near Mint entry that keeps the
     * most recent dateAdded, so the card doesn't jump around in "Recently
     * added". Same as `setOwnedQuantity` on the website and iOS.
     */
    suspend fun setOwnedQuantity(card: Card, quantity: Int, printing: String? = null)

    /** Adds [delta] (may be negative) to the raw copies of one printing of [card], reading the current count first. */
    suspend fun adjustOwnedQuantity(card: Card, delta: Int, printing: String? = null)

    // Graded copies (slabs), domain/Grading.kt. Same as web/src/lib/grading.ts.

    /**
     * Adds one graded copy of a printing. It joins an identical slab without a
     * certification number; a slab whose certification number is already in
     * the collection isn't added twice. Returns whether anything changed.
     */
    suspend fun addGradedCopy(card: Card, grading: Grading, printing: String? = null): Boolean

    /** Changes a graded entry's grading. When it then matches another slab without a certification number, the two become one entry. */
    suspend fun editGrading(entry: OwnedCard, grading: Grading)

    /** Turns one raw copy of a printing into a graded one. Does nothing (false) without a raw copy. */
    suspend fun gradeRawCopy(card: Card, grading: Grading, printing: String? = null): Boolean
}
