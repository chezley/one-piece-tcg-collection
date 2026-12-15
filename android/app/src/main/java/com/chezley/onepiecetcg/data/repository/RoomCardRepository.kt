package com.chezley.onepiecetcg.data.repository

import com.chezley.onepiecetcg.data.db.CardDao
import com.chezley.onepiecetcg.data.db.CardSetDao
import com.chezley.onepiecetcg.data.db.OwnedCardDao
import com.chezley.onepiecetcg.data.db.OwnedCardEntity
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.CardSet
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.domain.Grading
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class RoomCardRepository(
    private val cardDao: CardDao,
    private val ownedCardDao: OwnedCardDao,
    private val cardSetDao: CardSetDao? = null,
) : CardRepository {

    override suspend fun fetchAllCards(): List<Card> = cardDao.getAll().map { it.toDomain() }

    override suspend fun fetchCards(setCode: String): List<Card> =
        cardDao.getBySet(setCode).map { it.toDomain() }

    override suspend fun fetchCard(id: String): Card? = cardDao.getById(id)?.toDomain()

    override suspend fun fetchCards(ids: List<String>): List<Card> =
        ids.chunked(500).flatMap { chunk -> cardDao.getByIds(chunk) }.map { it.toDomain() }

    override suspend fun fetchSets(): List<CardSet> = cardSetDao?.getAll()?.map { it.toDomain() }.orEmpty()

    override suspend fun fetchOwnedCards(): List<OwnedCard> = ownedCardDao.getAll().map { it.toDomain() }

    override fun observeCards(): Flow<List<Card>> = cardDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeSets(): Flow<List<CardSet>> =
        cardSetDao?.observeAll()?.map { list -> list.map { it.toDomain() } } ?: flowOf(emptyList())

    override fun observeOwnedCards(): Flow<List<OwnedCard>> =
        ownedCardDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun fetchOwnedCard(cardId: String): OwnedCard? = ownedCardDao.getByCardId(cardId)?.toDomain()

    override suspend fun addOwnedCard(card: Card, quantity: Int, condition: CardCondition, printing: String?): OwnedCard {
        if (quantity <= 0) throw InvalidQuantityException(quantity)
        val stored = storedPrinting(card, printing)

        val existing = ownedCardDao.getEntry(card.id, condition.name, stored)
        if (existing != null) {
            val updated = existing.copy(quantity = existing.quantity + quantity)
            ownedCardDao.update(updated)
            return updated.toDomainWith(card)
        }

        val entity = OwnedCardEntity(
            cardId = card.id,
            quantity = quantity,
            condition = condition,
            dateAdded = System.currentTimeMillis(),
            printing = stored,
        )
        val id = ownedCardDao.insert(entity)
        return entity.copy(id = id).toDomainWith(card)
    }

    override suspend fun updateOwnedCard(ownedCard: OwnedCard, quantity: Int) {
        if (quantity <= 0) {
            removeOwnedCard(ownedCard)
            return
        }
        ownedCardDao.update(ownedCard.toEntity().copy(quantity = quantity))
    }

    override suspend fun removeOwnedCard(ownedCard: OwnedCard) {
        ownedCardDao.delete(ownedCard.toEntity())
    }

    override suspend fun setOwnedQuantity(card: Card, quantity: Int, printing: String?) {
        val stored = storedPrinting(card, printing)
        val entries = ownedCardDao.getPrintingEntries(card.id, stored)
        if (quantity <= 0) {
            entries.forEach { ownedCardDao.delete(it) }
            return
        }
        val keep = entries.maxByOrNull { it.dateAdded }
        if (keep == null) {
            addOwnedCard(card, quantity, CardCondition.NEAR_MINT, printing)
            return
        }
        // Update first: if the app dies in between, copies are counted twice rather than lost.
        ownedCardDao.update(keep.copy(quantity = quantity, condition = CardCondition.NEAR_MINT))
        entries.filter { it.id != keep.id }.forEach { ownedCardDao.delete(it) }
    }

    override suspend fun adjustOwnedQuantity(card: Card, delta: Int, printing: String?) {
        val current = ownedCardDao.getPrintingEntries(card.id, storedPrinting(card, printing)).sumOf { it.quantity }
        setOwnedQuantity(card, current + delta, printing)
    }

    override suspend fun addGradedCopy(card: Card, grading: Grading, printing: String?): Boolean {
        val g = grading.normalized() ?: return false
        val stored = storedPrinting(card, printing)
        val same = ownedCardDao.getGradedEntries(card.id).firstOrNull { it.printing == stored && it.grading?.key == g.key }
        if (same != null) {
            if (g.certNumber != null) return false
            ownedCardDao.update(same.copy(quantity = same.quantity + 1))
        } else {
            ownedCardDao.insert(
                OwnedCardEntity(cardId = card.id, quantity = 1, condition = CardCondition.NEAR_MINT,
                                dateAdded = System.currentTimeMillis(), printing = stored).withGrading(g),
            )
        }
        return true
    }

    override suspend fun editGrading(entry: OwnedCard, grading: Grading) {
        val g = grading.normalized() ?: return
        val current = ownedCardDao.getById(entry.id) ?: return
        val old = current.grading ?: return
        if (old.key == g.key) {
            ownedCardDao.update(current.withGrading(g))
            return
        }
        val target = ownedCardDao.getGradedEntries(entry.card.id)
            .firstOrNull { it.id != current.id && it.printing == current.printing && it.grading?.key == g.key }
        if (target == null) {
            ownedCardDao.update(current.withGrading(g))
        } else if (g.certNumber == null) {
            ownedCardDao.update(target.copy(quantity = target.quantity + current.quantity))
            ownedCardDao.delete(current)
        } // else: that certification number is already in the collection
    }

    override suspend fun gradeRawCopy(card: Card, grading: Grading, printing: String?): Boolean {
        val stored = storedPrinting(card, printing)
        val from = ownedCardDao.getPrintingEntries(card.id, stored).maxByOrNull { it.dateAdded } ?: return false
        if (grading.normalized() == null || !addGradedCopy(card, grading, printing)) return false
        if (from.quantity > 1) ownedCardDao.update(from.copy(quantity = from.quantity - 1)) else ownedCardDao.delete(from)
        return true
    }

    /** How a printing is stored: null for the standard art (the card's own ID or no printing). */
    private fun storedPrinting(card: Card, printing: String?): String? = printing?.takeIf { it != card.id }

    private fun OwnedCard.toEntity() = OwnedCardEntity(
        id = id,
        cardId = card.id,
        quantity = quantity,
        condition = condition,
        dateAdded = dateAdded,
        printing = printing,
    ).withGrading(grading)

    private fun OwnedCardEntity.toDomainWith(card: Card): OwnedCard = OwnedCard(
        id = id,
        card = card,
        quantity = quantity,
        condition = condition,
        dateAdded = dateAdded,
        printing = printing,
        grading = grading,
    )
}
