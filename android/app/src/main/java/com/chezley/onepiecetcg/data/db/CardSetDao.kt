package com.chezley.onepiecetcg.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CardSetDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(sets: List<CardSetEntity>): List<Long>

    @Query("SELECT * FROM card_sets ORDER BY code ASC")
    suspend fun getAll(): List<CardSetEntity>

    @Query("SELECT * FROM card_sets ORDER BY code ASC")
    fun observeAll(): Flow<List<CardSetEntity>>
}
