package com.chezley.onepiecetcg.data.repository

import androidx.room.withTransaction
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.DeckEntity
import com.chezley.onepiecetcg.data.db.DeckEntryEntity
import com.chezley.onepiecetcg.data.db.OwnedCardEntity
import com.chezley.onepiecetcg.data.db.encodeArt
import com.chezley.onepiecetcg.data.db.encodeArtCopies
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.domain.Backup
import com.chezley.onepiecetcg.domain.BackupCodec
import java.util.UUID

/**
 * Export / import of the backup file shared with the website and iOS app
 * ([Backup]), and "delete all data". Mirrors `BackupService` on iOS.
 */
class BackupRepository(
    private val database: AppDatabase,
    /** The binder's art picks, which travel in the backup too. */
    private val binderArt: BinderArtStore = BinderArtStore(),
    /** The logged games (My games), which travel in the backup too. */
    private val gameLog: GameLogStore = GameLogStore(),
) {

    data class RestoreResult(
        val collectionEntries: Int,
        val decks: Int,
        /** Owned entries and deck cards whose card isn't in this app's catalog. */
        val skippedCards: Int,
    )

    suspend fun makeBackup(version: String, now: Long = System.currentTimeMillis()): Backup {
        val owned = database.ownedCardDao().getAll()
        val decks = database.deckDao().getAll().map { it.toDomain() }
        return Backup(
            version = version,
            exportedAt = BackupCodec.formatDate(now),
            collection = owned.map {
                Backup.OwnedEntry(
                    cardId = it.card.id,
                    condition = it.ownedCard.condition.label,
                    quantity = it.ownedCard.quantity,
                    dateAdded = BackupCodec.formatDate(it.ownedCard.dateAdded),
                    printing = it.ownedCard.printing,
                    grading = it.ownedCard.grading,
                )
            },
            decks = decks.map {
                Backup.DeckEntry(
                    id = it.id,
                    name = it.name,
                    leaderId = it.leaderId,
                    cards = it.cards,
                    art = it.art.ifEmpty { null },
                    artCopies = it.artCopies.ifEmpty { null },
                    format = if (it.format == DeckFormat.CASUAL) DeckFormat.CASUAL.raw else null,
                    createdAt = BackupCodec.formatDate(it.createdAt),
                    updatedAt = BackupCodec.formatDate(it.updatedAt),
                )
            },
            binderArt = binderArt.art.value.ifEmpty { null },
            games = gameLog.games.value.ifEmpty { null },
        )
    }

    /** Deletes the whole collection, every deck, the binder's art picks and the logged games. The catalog is untouched. */
    suspend fun deleteAll() {
        database.withTransaction {
            database.ownedCardDao().deleteAll()
            database.deckDao().deleteAll() // cascades to deck entries
        }
        binderArt.replace(emptyMap())
        gameLog.replace(emptyList())
    }

    /**
     * Replaces the collection and decks with the backup's, all or nothing.
     * Cards that aren't in the catalog are skipped (and counted).
     */
    suspend fun restore(backup: Backup, now: Long = System.currentTimeMillis()): RestoreResult =
        restoreData(backup, now).also {
            binderArt.replace(backup.binderArt.orEmpty())
            gameLog.replace(backup.games.orEmpty())
        }

    private suspend fun restoreData(backup: Backup, now: Long): RestoreResult = database.withTransaction {
        val known = database.cardDao().getAll().map { it.id }.toSet()
        database.ownedCardDao().deleteAll()
        database.deckDao().deleteAll()

        var skipped = 0
        // One entry per (card, condition, printing, grading), like addOwnedCard.
        val merged = linkedMapOf<List<Any?>, OwnedCardEntity>()
        for (item in backup.collection) {
            if (item.quantity <= 0) continue
            val condition = CardCondition.entries.firstOrNull { it.label == item.condition }
            if (item.cardId !in known || condition == null) {
                skipped++
                continue
            }
            // Only an alternate printing of this card counts; anything else is the standard art.
            val printing = BackupCodec.alternatePrinting(item.cardId, item.printing)
            val key = listOf(item.cardId, condition, printing, item.grading?.key)
            val existing = merged[key]
            merged[key] = existing?.copy(quantity = existing.quantity + item.quantity)
                ?: OwnedCardEntity(cardId = item.cardId, quantity = item.quantity, condition = condition,
                                   dateAdded = BackupCodec.parseDate(item.dateAdded) ?: now, printing = printing)
                    .withGrading(item.grading)
        }
        merged.values.forEach { database.ownedCardDao().insert(it) }

        val usedIds = mutableSetOf<String>()
        for (dto in backup.decks) {
            // Website deck IDs are UUIDs except in very old browsers; give those (and duplicates) a new one.
            val id = dto.id.takeIf { runCatching { UUID.fromString(it) }.isSuccess && it !in usedIds } ?: UUID.randomUUID().toString()
            usedIds += id
            val created = BackupCodec.parseDate(dto.createdAt) ?: now
            val cards = dto.cards.filter { (cardId, count) ->
                (count > 0 && cardId in known).also { ok -> if (!ok && count > 0) skipped++ }
            }
            val leaderId = dto.leaderId?.takeIf { it in known }
            val art = dto.art.orEmpty().filterKeys { it == leaderId || it in cards }
            val artCopies = dto.artCopies.orEmpty().filter { (printing, copies) ->
                val cardId = Printings.baseId(printing)
                copies > 0 && (cardId == leaderId || cardId in cards)
            }
            database.deckDao().insert(
                DeckEntity(id, dto.name, leaderId, encodeArt(art), created, BackupCodec.parseDate(dto.updatedAt) ?: created,
                           encodeArtCopies(artCopies), DeckFormat.from(dto.format).raw),
            )
            database.deckDao().insertEntries(cards.map { (cardId, count) -> DeckEntryEntity(id, cardId, count) })
        }
        RestoreResult(collectionEntries = merged.size, decks = backup.decks.size, skippedCards = skipped)
    }
}
