package com.chezley.onepiecetcg.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import java.time.Instant

@Database(
    entities = [CardEntity::class, CardSetEntity::class, OwnedCardEntity::class, DeckEntity::class, DeckEntryEntity::class],
    version = 4,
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
            recovery = null
        }

        /** Set when the saved database couldn't be opened at this launch (see [StoreRecovery]). */
        @Volatile
        var recovery: StoreRecovery? = null
            private set

        /** Returns the app-wide singleton [AppDatabase], creating it on first access. */
        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context).also { (db, rec) -> instance = db; recovery = rec }.first
            }

        /**
         * Opens the database. If the saved one can't be read (corrupt, or a migration fails),
         * its files are moved aside, never deleted, and a fresh database opens in its place;
         * if even that fails, a temporary in-memory one keeps the app usable. Mirrors iOS
         * `PersistenceController.open`.
         */
        fun open(context: Context, now: Instant = Instant.now()): Pair<AppDatabase, StoreRecovery?> {
            val app = context.applicationContext
            val file = app.getDatabasePath(DATABASE_NAME)
            fun build() = Room.databaseBuilder(app, AppDatabase::class.java, DATABASE_NAME).addMigrations(*Migrations.ALL).build()
            fun tryOpen(): Pair<AppDatabase?, String?> {
                val db = build()
                return try {
                    db.openHelper.writableDatabase // Room opens lazily: open now, so a failing migration shows up here.
                    db to null
                } catch (e: Exception) {
                    db.close()
                    null to e.toString()
                }
            }

            val reason = StoreRecovery.problem(file) ?: tryOpen().let { (db, error) -> db?.let { return it to null }; error }
            val moved = StoreRecovery.moveAside(file, now)
            tryOpen().first?.let { return it to StoreRecovery(moved, isTemporary = false, reason = reason.orEmpty()) }
            val temporary = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
            return temporary to StoreRecovery(moved, isTemporary = true, reason = reason.orEmpty())
        }
    }
}
