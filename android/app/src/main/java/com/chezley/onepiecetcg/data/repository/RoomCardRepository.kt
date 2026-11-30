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

    override suspend fun setOwnedQuantity(card: Card, condition: CardCondition, quantity: Int, printing: String?) {
        val existing = ownedCardDao.getEntry(card.id, condition.name, storedPrinting(card, printing))
        when {
            existing != null && quantity <= 0 -> ownedCardDao.delete(existing)
            existing != null -> ownedCardDao.update(existing.copy(quantity = quantity))
            quantity > 0 -> addOwnedCard(card, quantity, condition, printing)
        }
    }

    override suspend fun adjustOwnedQuantity(card: Card, condition: CardCondition, delta: Int, printing: String?) {
        val current = ownedCardDao.getEntry(card.id, condition.name, storedPrinting(card, printing))?.quantity ?: 0
        setOwnedQuantity(card, condition, current + delta, printing)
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
    )

    private fun OwnedCardEntity.toDomainWith(card: Card): OwnedCard = OwnedCard(
        id = id,
        card = card,
        quantity = quantity,
        condition = condition,
        dateAdded = dateAdded,
        printing = printing,
    )
}
