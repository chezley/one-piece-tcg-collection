package com.chezley.onepiecetcg.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.model.CardCondition
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Older installs (schema v1, v2) must open on the current schema with their
 * owned cards intact. Room validates the migrated schema against the entities
 * and throws if Migrations doesn't produce exactly the same tables.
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
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            createVersion1 { db.execSQL(it) }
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
            assertNull(owned.ownedCard.printing) // standard art
            assertEquals(0, migrated.deckDao().getAll().size)
        } finally {
            migrated.close()
        }
    }

    /** An install from before printings were tracked (schema v2) keeps its copies, as standard art. */
    @Test
    fun migratesVersion2KeepingOwnedCardsAsStandardArt() = runBlocking {
        // Build exactly the v2 schema: v1 plus MIGRATION_1_2.
        val config = SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createVersion1 { db.execSQL(it) }
                    Migrations.MIGRATION_1_2.migrate(db)
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).use { it.writableDatabase }

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val owned = migrated.ownedCardDao().getAll().single()
            assertEquals(3, owned.ownedCard.quantity)
            assertNull(owned.ownedCard.printing)
            assertEquals(3, migrated.ownedCardDao().getEntry("OP01-001", CardCondition.NEAR_MINT.name, null)?.quantity)
        } finally {
            migrated.close()
        }
    }

    /** An install from before graded copies (schema v5) keeps its copies as raw copies, and can then save slabs. */
    @Test
    fun migratesVersion5KeepingOwnedCardsRaw() = runBlocking {
        // Build exactly the v5 schema: v1 plus MIGRATION_1_2 … MIGRATION_4_5.
        val config = SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createVersion1 { db.execSQL(it) }
                    listOf(Migrations.MIGRATION_1_2, Migrations.MIGRATION_2_3, Migrations.MIGRATION_3_4, Migrations.MIGRATION_4_5)
                        .forEach { it.migrate(db) }
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).use { it.writableDatabase }

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val owned = migrated.ownedCardDao().getAll().single()
            assertEquals(3, owned.ownedCard.quantity)
            assertNull(owned.ownedCard.grading)
            assertEquals(3, migrated.ownedCardDao().getPrintingEntries("OP01-001", null).single().quantity)
            val slab = owned.ownedCard.copy(id = 0, quantity = 1).withGrading(com.chezley.onepiecetcg.domain.Grading(com.chezley.onepiecetcg.domain.GradingCompany.PSA, grade = 10.0))
            migrated.ownedCardDao().insert(slab)
            assertEquals("PSA 10", migrated.ownedCardDao().getGradedEntries("OP01-001").single().grading?.badge)
            assertEquals(3, migrated.ownedCardDao().getPrintingEntries("OP01-001", null).single().quantity)
        } finally {
            migrated.close()
        }
    }

    /** The v1 schema exactly as Room 2.6 created it for the first Android release, with one owned card. */
    private fun createVersion1(execSQL: (String) -> Unit) {
        execSQL("CREATE TABLE IF NOT EXISTS `cards` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `setCode` TEXT NOT NULL, `cardNumber` TEXT NOT NULL, `rarity` TEXT NOT NULL, `cost` INTEGER, `power` INTEGER, `attribute` TEXT, `type` TEXT, `imageUrl` TEXT, PRIMARY KEY(`id`))")
        execSQL("CREATE TABLE IF NOT EXISTS `card_sets` (`code` TEXT NOT NULL, `name` TEXT NOT NULL, `releaseDate` INTEGER, PRIMARY KEY(`code`))")
        execSQL("CREATE TABLE IF NOT EXISTS `owned_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `condition` TEXT NOT NULL, `dateAdded` INTEGER NOT NULL, FOREIGN KEY(`cardId`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        execSQL("CREATE INDEX IF NOT EXISTS `index_owned_cards_cardId` ON `owned_cards` (`cardId`)")
        execSQL("INSERT INTO `cards` VALUES ('OP01-001', 'Roronoa Zoro', 'OP01', 'OP01-001', 'L', 5, 5000, 'Slash', 'Leader', NULL)")
        execSQL("INSERT INTO `owned_cards` (`cardId`, `quantity`, `condition`, `dateAdded`) VALUES ('OP01-001', 3, 'NEAR_MINT', 1)")
    }
}
