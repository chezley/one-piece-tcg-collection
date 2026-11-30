package com.chezley.onepiecetcg.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OwnedCardDao {
    @Insert
    suspend fun insert(ownedCard: OwnedCardEntity): Long

    @Update
    suspend fun update(ownedCard: OwnedCardEntity)

    @Delete
    suspend fun delete(ownedCard: OwnedCardEntity)

    @Transaction
    @Query("SELECT * FROM owned_cards ORDER BY dateAdded ASC")
    suspend fun getAll(): List<OwnedCardWithCard>

    /** Every owned entry; emits again whenever the collection changes. */
    @Transaction
    @Query("SELECT * FROM owned_cards ORDER BY dateAdded ASC, id ASC")
    fun observeAll(): Flow<List<OwnedCardWithCard>>

    @Transaction
    @Query("SELECT * FROM owned_cards WHERE cardId = :cardId ORDER BY id ASC LIMIT 1")
    suspend fun getByCardId(cardId: String): OwnedCardWithCard?

    @Query("SELECT * FROM owned_cards WHERE cardId = :cardId AND condition = :condition LIMIT 1")
    suspend fun getByCardIdAndCondition(cardId: String, condition: String): OwnedCardEntity?

    @Query("SELECT * FROM owned_cards WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): OwnedCardEntity?

    @Query("DELETE FROM owned_cards")
    suspend fun deleteAll()
}
