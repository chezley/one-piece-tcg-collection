package com.chezley.onepiecetcg.data.repository

import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.CardSet
import com.chezley.onepiecetcg.data.model.OwnedCard
import kotlinx.coroutines.flow.Flow

/** Thrown when an owned-card operation is given an invalid quantity. */
class InvalidQuantityException(val quantity: Int) :
    IllegalArgumentException("Quantity must be positive, got $quantity")

/**
 * Repository API for cards and owned cards. UI code depends on this
 * interface, never on Room DAOs directly, so the persistence framework can
 * be swapped without touching UI code. Mirrors `CardRepository` on iOS.
 *
 * Copies are tracked per (card, condition, printing), like the website and
 * iOS: adding a Lightly Played copy never bumps a Near Mint entry, and an
 * alternate-art copy never bumps a standard one. Methods take the printing as
 * a printing ID (`OP01-001_p1`), where null or the card's own ID means the
 * standard art.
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
     * condition and printing.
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

    /** Sets the copies of [card] in one condition and printing (standard art by default); 0 or less removes that entry. */
    suspend fun setOwnedQuantity(card: Card, condition: CardCondition, quantity: Int, printing: String? = null)

    /**
     * Adds [delta] (may be negative) to the copies of [card] in [condition] and
     * [printing], reading the current count first.
     */
    suspend fun adjustOwnedQuantity(card: Card, condition: CardCondition, delta: Int, printing: String? = null)
}
