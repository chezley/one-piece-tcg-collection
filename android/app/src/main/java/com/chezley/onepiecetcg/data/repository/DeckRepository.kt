package com.chezley.onepiecetcg.data.repository

import androidx.room.withTransaction
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.DeckEntity
import com.chezley.onepiecetcg.data.db.DeckEntryEntity
import com.chezley.onepiecetcg.data.db.decodeArt
import com.chezley.onepiecetcg.data.db.encodeArt
import com.chezley.onepiecetcg.data.db.decodeArtCopies
import com.chezley.onepiecetcg.data.db.encodeArtCopies
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.BanList
import com.chezley.onepiecetcg.domain.BanViolation
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.DeckNames
import com.chezley.onepiecetcg.domain.DeckRuleViolation
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.Printings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** A deck rule forbids the change (see [DeckRules]). */
class DeckRuleException(val violation: DeckRuleViolation) : IllegalStateException(violation.description)

/** A tournament deck refused a banned card, Leader or pair (see [BanList.refusal]). */
class DeckBanException(val violation: BanViolation) : IllegalStateException(BanList.describeRefusal(violation))

/** The deck can't become a tournament deck: it breaks the ban list. */
class DeckFormatException(message: String) : IllegalStateException(message)

/** The name is empty or another deck has it ([DeckNames.error]). */
class DeckNameException(message: String) : IllegalStateException(message)

/**
 * Decks. Every mutation enforces [DeckRules], so a deck can never hold more
 * than 50 main-deck cards, more than 4 copies of a card, a card outside the
 * Leader's colors, or a Leader in the main deck. In a tournament (Competitive)
 * deck, mutations also enforce the ban list ([BanList.refusal]). Mirrors
 * `DeckRepository` on iOS.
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

    /** Characters / Events / Stages sharing a color with [leader] and allowed by its deckbuilding rules. */
    suspend fun eligibleCards(leader: Card): List<Card> =
        cards.getMainDeckCards().map { it.toDomain() }.filter { DeckRules.isEligible(it, leader) }

    private suspend fun names(): List<DeckNames.Named> = decks.getAll().map { DeckNames.Named(it.deck.id, it.deck.name) }

    /**
     * A new deck named [name] (default: the Leader's name); a taken name gets " (2)", " (3)"… ([DeckNames.unique]).
     * @throws DeckBanException for a banned Leader in a tournament deck.
     */
    suspend fun createDeck(leader: Card, format: DeckFormat = DeckFormat.TOURNAMENT, name: String = leader.name): Deck {
        if (!leader.isLeader) throw DeckRuleException(DeckRuleViolation.NotALeader(leader.id))
        BanList.refusal(format, leader.id, null, emptyList())?.let { throw DeckBanException(it) }
        val time = now()
        val entity = DeckEntity(UUID.randomUUID().toString(), DeckNames.unique(names(), name), leader.id, "{}", time, time, format = format.raw)
        decks.insert(entity)
        return Deck(entity.id, entity.name, entity.leaderId, emptyMap(), emptyMap(), time, time, emptyMap(), format)
    }

    /**
     * Moves the deck to the other Decks tab.
     * @throws DeckFormatException when a deck that breaks the ban list would become a tournament deck.
     */
    suspend fun setFormat(deckId: String, format: DeckFormat) {
        val current = deck(deckId) ?: return
        BanList.formatChangeRefusal(format, current.leaderId, current.cards.keys)?.let { throw DeckFormatException(it) }
        touch(deckId) { it.copy(format = format.raw) }
    }

    /** @throws DeckNameException when the name is empty or another deck has it (names are unique, [DeckNames]). */
    suspend fun rename(deckId: String, name: String) {
        DeckNames.error(names(), name, deckId)?.let { throw DeckNameException(it) }
        touch(deckId) { it.copy(name = DeckNames.clean(name)) }
    }

    /** Changing the Leader drops main-deck cards (and their art) that no longer match its colors. */
    suspend fun setLeader(deckId: String, leader: Card) = database.withTransaction {
        if (!leader.isLeader) throw DeckRuleException(DeckRuleViolation.NotALeader(leader.id))
        val current = decks.get(deckId) ?: return@withTransaction
        val eligible = cards.getByIds(current.entries.map { it.cardId })
            .map { it.toDomain() }.filter { DeckRules.isEligible(it, leader) }.map { it.id }
        // A tournament deck refuses a Leader that is banned, or banned together with a card it keeps.
        BanList.refusal(DeckFormat.from(current.deck.format), leader.id, null, eligible)?.let { throw DeckBanException(it) }
        decks.deleteEntriesExcept(deckId, eligible)
        // Keep art choices only for cards still in the deck.
        val art = decodeArt(current.deck.art).filterKeys { it in eligible }
        val artCopies = decodeArtCopies(current.deck.artCopies).filterKeys { Printings.baseId(it) in eligible }
        decks.update(current.deck.copy(leaderId = leader.id, art = encodeArt(art), artCopies = encodeArtCopies(artCopies),
                                       updatedAt = now()))
    }

    /**
     * Saves a new deck holding [cardCounts] (card ID -> copies), e.g. a tournament
     * list. Cards go through the deck rules, so anything unknown or illegal is left out.
     * [format] is the Decks tab chosen for it; null picks one: a tournament deck
     * unless the list breaks the ban list ([BanList.importFormat]), so nothing
     * banned is dropped.
     * @throws DeckFormatException if a list that breaks the ban list is imported as a tournament deck.
     */
    suspend fun importDeck(name: String, leader: Card, cardCounts: Map<String, Int>, format: DeckFormat? = null): Deck {
        val cardIds = cardCounts.filterValues { it > 0 }.keys
        if (format != null) BanList.importRefusal(format, leader.id, cardIds)?.let { throw DeckFormatException(it) }
        val created = createDeck(leader, format ?: BanList.importFormat(leader.id, cardIds), name)
        for (id in cardCounts.keys.sorted()) {
            val count = cardCounts[id] ?: continue
            if (count <= 0) continue
            val card = cards.getById(id)?.toDomain() ?: continue
            runCatching { addCopies(created.id, card, count) }
        }
        return deck(created.id) ?: created
    }

    /** @throws DeckRuleException if a deck rule forbids another copy. */
    suspend fun addCopy(deckId: String, card: Card) = addCopies(deckId, card, 1)

    /** Adds up to [count] copies, as many as the rules allow; throws only when not even one can be added. */
    suspend fun addCopies(deckId: String, card: Card, count: Int) = database.withTransaction {
        if (count <= 0) return@withTransaction
        val current = decks.get(deckId)?.toDomain() ?: return@withTransaction
        val leader = current.leaderId?.let { cards.getById(it)?.toDomain() }
        DeckRules.additionViolation(card, current.cards, leader)?.let { throw DeckRuleException(it) }
        BanList.refusal(current.format, card.id, current.leaderId, current.cards.keys)?.let { throw DeckBanException(it) }
        val added = DeckRules.addableCopies(card, current.cards, leader, count)
        decks.upsertEntry(DeckEntryEntity(deckId, card.id, (current.cards[card.id] ?: 0) + added))
        touch(deckId) { it }
    }

    suspend fun removeCopy(deckId: String, card: Card) = removeCopies(deckId, card, 1)

    /** Removes up to [count] copies. */
    suspend fun removeCopies(deckId: String, card: Card, count: Int) = database.withTransaction {
        if (count <= 0) return@withTransaction
        val current = decks.get(deckId)?.toDomain() ?: return@withTransaction
        val copies = current.cards[card.id] ?: return@withTransaction
        if (copies > count) decks.upsertEntry(DeckEntryEntity(deckId, card.id, copies - count)) else decks.deleteEntry(deckId, card.id)
        touch(deckId) { it }
    }

    /** Picks the art (printing) the deck uses for every copy of [card]; ignored if [printingId] isn't one of its printings. */
    suspend fun setArt(deckId: String, card: Card, printingId: String) {
        if (printingId !in card.printings) return
        touch(deckId) {
            it.copy(
                art = encodeArt(Printings.setting(decodeArt(it.art), card.id, printingId)),
                artCopies = encodeArtCopies(Printings.removingCopies(decodeArtCopies(it.artCopies), card.id)),
            )
        }
    }

    /** Moves one copy of [card] from its main art to [printingId] (delta 1) or back (-1), to mix arts. */
    suspend fun stepArt(deckId: String, card: Card, printingId: String, delta: Int) = database.withTransaction {
        val current = decks.get(deckId)?.toDomain() ?: return@withTransaction
        val next = Printings.stepped(current.art, current.artCopies, card.id, card.variants, current.copies(card), printingId, delta)
        if (next == current.artCopies) return@withTransaction
        touch(deckId) { it.copy(artCopies = encodeArtCopies(next)) }
    }

    /**
     * Puts the deck's cards and arts back as they were (deck builder undo / redo, [com.chezley.onepiecetcg.domain.DeckUndo]).
     * Not checked against the rules: it only restores what the deck held before.
     */
    suspend fun restore(deckId: String, cardCounts: Map<String, Int>, art: Map<String, String>, artCopies: Map<String, Int>) =
        database.withTransaction {
            decks.get(deckId) ?: return@withTransaction
            val kept = cardCounts.filterValues { it > 0 }
            decks.deleteEntriesExcept(deckId, kept.keys.toList())
            for ((id, count) in kept) decks.upsertEntry(DeckEntryEntity(deckId, id, count))
            touch(deckId) { it.copy(art = encodeArt(art), artCopies = encodeArtCopies(artCopies)) }
        }

    /** Owned copies per printing ID (the card ID for the standard art) across all conditions. */
    suspend fun ownedCopies(): Map<String, Int> =
        database.ownedCardDao().getAll().groupingBy { it.ownedCard.printing ?: it.card.id }
            .fold(0) { total, owned -> total + owned.ownedCard.quantity }

    suspend fun deleteDeck(deckId: String) = decks.delete(deckId)

    private suspend fun touch(deckId: String, change: (DeckEntity) -> DeckEntity) {
        val current = decks.get(deckId)?.deck ?: return
        decks.update(change(current).copy(updatedAt = now()))
    }
}
