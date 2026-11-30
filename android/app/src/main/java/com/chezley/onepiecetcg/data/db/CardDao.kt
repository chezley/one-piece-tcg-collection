package com.chezley.onepiecetcg.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CardDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(cards: List<CardEntity>): List<Long>

    /** Insert-or-update (never delete-and-reinsert, which would cascade to owned cards). */
    @Upsert
    suspend fun upsertAll(cards: List<CardEntity>)

    @Query("SELECT * FROM cards ORDER BY name ASC")
    suspend fun getAll(): List<CardEntity>

    /** The whole catalog in catalog order (set, then number); updates when seeding lands. */
    @Query("SELECT * FROM cards ORDER BY setCode ASC, id ASC")
    fun observeAll(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE setCode = :setCode ORDER BY cardNumber ASC")
    suspend fun getBySet(setCode: String): List<CardEntity>

    @Query("SELECT * FROM cards WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CardEntity?

    @Query("SELECT * FROM cards WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards WHERE type = 'Leader' ORDER BY id ASC")
    suspend fun getLeaders(): List<CardEntity>

    @Query("SELECT * FROM cards WHERE type IN ('Character', 'Event', 'Stage') ORDER BY id ASC")
    suspend fun getMainDeckCards(): List<CardEntity>
}
