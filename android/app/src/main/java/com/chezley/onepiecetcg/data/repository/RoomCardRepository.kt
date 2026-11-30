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

    override suspend fun addOwnedCard(card: Card, quantity: Int, condition: CardCondition): OwnedCard {
        if (quantity <= 0) throw InvalidQuantityException(quantity)

        val existing = ownedCardDao.getByCardIdAndCondition(card.id, condition.name)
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
        )
        val id = ownedCardDao.insert(entity)
        return entity.copy(id = id).toDomainWith(card)
    }

    override suspend fun updateOwnedCard(ownedCard: OwnedCard, quantity: Int) {
        if (quantity <= 0) {
            removeOwnedCard(ownedCard)
            return
        }
        val entity = OwnedCardEntity(
            id = ownedCard.id,
            cardId = ownedCard.card.id,
            quantity = quantity,
            condition = ownedCard.condition,
            dateAdded = ownedCard.dateAdded,
        )
        ownedCardDao.update(entity)
    }

    override suspend fun removeOwnedCard(ownedCard: OwnedCard) {
        val entity = OwnedCardEntity(
            id = ownedCard.id,
            cardId = ownedCard.card.id,
            quantity = ownedCard.quantity,
            condition = ownedCard.condition,
            dateAdded = ownedCard.dateAdded,
        )
        ownedCardDao.delete(entity)
    }

    override suspend fun setOwnedQuantity(card: Card, condition: CardCondition, quantity: Int) {
        val existing = ownedCardDao.getByCardIdAndCondition(card.id, condition.name)
        when {
            existing != null && quantity <= 0 -> ownedCardDao.delete(existing)
            existing != null -> ownedCardDao.update(existing.copy(quantity = quantity))
            quantity > 0 -> addOwnedCard(card, quantity, condition)
        }
    }

    override suspend fun adjustOwnedQuantity(card: Card, condition: CardCondition, delta: Int) {
        val current = ownedCardDao.getByCardIdAndCondition(card.id, condition.name)?.quantity ?: 0
        setOwnedQuantity(card, condition, current + delta)
    }

    private fun OwnedCardEntity.toDomainWith(card: Card): OwnedCard = OwnedCard(
        id = id,
        card = card,
        quantity = quantity,
        condition = condition,
        dateAdded = dateAdded,
    )
}
