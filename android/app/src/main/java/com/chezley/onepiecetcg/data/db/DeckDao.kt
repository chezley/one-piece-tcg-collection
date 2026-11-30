package com.chezley.onepiecetcg.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DeckDao {
    @Transaction
    @Query("SELECT * FROM decks ORDER BY updatedAt DESC, name ASC")
    fun observeAll(): Flow<List<DeckWithEntries>>

    @Transaction
    @Query("SELECT * FROM decks ORDER BY createdAt ASC")
    suspend fun getAll(): List<DeckWithEntries>

    @Transaction
    @Query("SELECT * FROM decks WHERE id = :id LIMIT 1")
    fun observe(id: String): Flow<DeckWithEntries?>

    @Transaction
    @Query("SELECT * FROM decks WHERE id = :id LIMIT 1")
    suspend fun get(id: String): DeckWithEntries?

    @Insert
    suspend fun insert(deck: DeckEntity)

    @Update
    suspend fun update(deck: DeckEntity)

    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM decks")
    suspend fun deleteAll()

    @Upsert
    suspend fun upsertEntry(entry: DeckEntryEntity)

    @Insert
    suspend fun insertEntries(entries: List<DeckEntryEntity>)

    @Query("DELETE FROM deck_entries WHERE deckId = :deckId AND cardId = :cardId")
    suspend fun deleteEntry(deckId: String, cardId: String)

    @Query("DELETE FROM deck_entries WHERE deckId = :deckId AND cardId NOT IN (:keep)")
    suspend fun deleteEntriesExcept(deckId: String, keep: List<String>)
}
