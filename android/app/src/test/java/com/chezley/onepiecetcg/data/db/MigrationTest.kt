package com.chezley.onepiecetcg.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.model.CardCondition
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * An install from before decks (schema v1) must open on v2 with its owned
 * cards intact. Room validates the migrated schema against the entities and
 * throws if Migrations.MIGRATION_1_2 doesn't produce exactly the same tables.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val name = "migration-test.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(name)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    @Test
    fun migratesVersion1KeepingOwnedCards() = runBlocking {
        // The v1 schema exactly as Room 2.6 created it for the first Android release.
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `cards` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `setCode` TEXT NOT NULL, `cardNumber` TEXT NOT NULL, `rarity` TEXT NOT NULL, `cost` INTEGER, `power` INTEGER, `attribute` TEXT, `type` TEXT, `imageUrl` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `card_sets` (`code` TEXT NOT NULL, `name` TEXT NOT NULL, `releaseDate` INTEGER, PRIMARY KEY(`code`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `owned_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `condition` TEXT NOT NULL, `dateAdded` INTEGER NOT NULL, FOREIGN KEY(`cardId`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_owned_cards_cardId` ON `owned_cards` (`cardId`)")
            db.execSQL("INSERT INTO `cards` VALUES ('OP01-001', 'Roronoa Zoro', 'OP01', 'OP01-001', 'L', 5, 5000, 'Slash', 'Leader', NULL)")
            db.execSQL("INSERT INTO `owned_cards` (`cardId`, `quantity`, `condition`, `dateAdded`) VALUES ('OP01-001', 3, 'NEAR_MINT', 1)")
            db.version = 1
        }

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val owned = migrated.ownedCardDao().getAll().single()
            assertEquals(3, owned.ownedCard.quantity)
            assertEquals(CardCondition.NEAR_MINT, owned.ownedCard.condition)
            assertEquals("", owned.card.colors) // filled in by the next catalog seed
            assertEquals(0, migrated.deckDao().getAll().size)
        } finally {
            migrated.close()
        }
    }
}
