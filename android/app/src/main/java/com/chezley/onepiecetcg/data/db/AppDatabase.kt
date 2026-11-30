package com.chezley.onepiecetcg.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [CardEntity::class, CardSetEntity::class, OwnedCardEntity::class, DeckEntity::class, DeckEntryEntity::class],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun cardSetDao(): CardSetDao
    abstract fun ownedCardDao(): OwnedCardDao
    abstract fun deckDao(): DeckDao

    companion object {
        private const val DATABASE_NAME = "one_piece_tcg.db"

        @Volatile
        private var instance: AppDatabase? = null

        /** Closes and forgets the singleton (tests start each case with a fresh app). */
        @androidx.annotation.VisibleForTesting
        fun resetForTests() = synchronized(this) {
            instance?.close()
            instance = null
        }

        /** Returns the app-wide singleton [AppDatabase], creating it on first access. */
        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(*Migrations.ALL).build().also { instance = it }
            }
    }
}
