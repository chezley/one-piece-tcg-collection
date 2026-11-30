package com.chezley.onepiecetcg.data.repository

import androidx.room.withTransaction
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.DeckEntity
import com.chezley.onepiecetcg.data.db.DeckEntryEntity
import com.chezley.onepiecetcg.data.db.decodeArt
import com.chezley.onepiecetcg.data.db.encodeArt
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.DeckRuleViolation
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.Printings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** A deck rule forbids the change (see [DeckRules]). */
class DeckRuleException(val violation: DeckRuleViolation) : IllegalStateException(violation.description)

/**
 * Decks. Every mutation enforces [DeckRules], so a deck can never hold more
 * than 50 main-deck cards, more than 4 copies of a card, a card outside the
 * Leader's colors, or a Leader in the main deck. Mirrors `DeckRepository` on iOS.
 */
class DeckRepository(
    private val database: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val decks = database.deckDao()
    private val cards = database.cardDao()

    fun observeDecks(): Flow<List<Deck>> = decks.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeDeck(id: String): Flow<Deck?> = decks.observe(id).map { it?.toDomain() }

    suspend fun deck(id: String): Deck? = decks.get(id)?.toDomain()

    suspend fun leaders(): List<Card> = cards.getLeaders().map { it.toDomain() }

    /** Characters / Events / Stages sharing a color with [leader]. */
    suspend fun eligibleCards(leader: Card): List<Card> =
        cards.getMainDeckCards().map { it.toDomain() }.filter { DeckRules.isEligible(it, leader) }

    suspend fun createDeck(leader: Card): Deck {
        if (!leader.isLeader) throw DeckRuleException(DeckRuleViolation.NotALeader(leader.id))
        val time = now()
        val entity = DeckEntity(UUID.randomUUID().toString(), leader.name, leader.id, "{}", time, time)
        decks.insert(entity)
        return Deck(entity.id, entity.name, entity.leaderId, emptyMap(), emptyMap(), time, time)
    }

    suspend fun rename(deckId: String, name: String) = touch(deckId) { it.copy(name = name) }

    /** Changing the Leader drops main-deck cards (and their art) that no longer match its colors. */
    suspend fun setLeader(deckId: String, leader: Card) = database.withTransaction {
        if (!leader.isLeader) throw DeckRuleException(DeckRuleViolation.NotALeader(leader.id))
        val current = decks.get(deckId) ?: return@withTransaction
        val eligible = cards.getByIds(current.entries.map { it.cardId })
            .map { it.toDomain() }.filter { DeckRules.isEligible(it, leader) }.map { it.id }
        decks.deleteEntriesExcept(deckId, eligible)
        val art = decodeArt(current.deck.art).filterKeys { it in eligible }
        decks.update(current.deck.copy(leaderId = leader.id, art = encodeArt(art), updatedAt = now()))
    }

    /** @throws DeckRuleException if a deck rule forbids another copy. */
    suspend fun addCopy(deckId: String, card: Card) = database.withTransaction {
        val current = decks.get(deckId)?.toDomain() ?: return@withTransaction
        val leader = current.leaderId?.let { cards.getById(it)?.toDomain() }
        DeckRules.additionViolation(card, current.cards, leader)?.let { throw DeckRuleException(it) }
        decks.upsertEntry(DeckEntryEntity(deckId, card.id, (current.cards[card.id] ?: 0) + 1))
        touch(deckId) { it }
    }

    suspend fun removeCopy(deckId: String, card: Card) = database.withTransaction {
        val current = decks.get(deckId)?.toDomain() ?: return@withTransaction
        val copies = current.cards[card.id] ?: return@withTransaction
        if (copies > 1) decks.upsertEntry(DeckEntryEntity(deckId, card.id, copies - 1)) else decks.deleteEntry(deckId, card.id)
        touch(deckId) { it }
    }

    /** Picks the art (printing) the deck uses for [card]; ignored if [printingId] isn't one of its printings. */
    suspend fun setArt(deckId: String, card: Card, printingId: String) {
        if (printingId !in card.printings) return
        touch(deckId) { it.copy(art = encodeArt(Printings.setting(decodeArt(it.art), card.id, printingId))) }
    }

    suspend fun deleteDeck(deckId: String) = decks.delete(deckId)

    private suspend fun touch(deckId: String, change: (DeckEntity) -> DeckEntity) {
        val current = decks.get(deckId)?.deck ?: return
        decks.update(change(current).copy(updatedAt = now()))
    }
}
