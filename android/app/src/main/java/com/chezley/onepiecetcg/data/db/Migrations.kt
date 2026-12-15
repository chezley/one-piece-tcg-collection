package com.chezley.onepiecetcg.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object Migrations {
    /**
     * v2: full card fields (colors, life, counter, traits, effect, trigger,
     * alternate-art variants, products) and decks. Owned cards are kept; the
     * next catalog seed fills in the new card fields.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            for (column in listOf("colors", "traits", "variants", "products")) {
                db.execSQL("ALTER TABLE `cards` ADD COLUMN `$column` TEXT NOT NULL DEFAULT ''")
            }
            for (column in listOf("life", "counter")) {
                db.execSQL("ALTER TABLE `cards` ADD COLUMN `$column` INTEGER")
            }
            for (column in listOf("effect", "trigger")) {
                db.execSQL("ALTER TABLE `cards` ADD COLUMN `$column` TEXT")
            }
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `decks` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `leaderId` TEXT, " +
                    "`art` TEXT NOT NULL DEFAULT '{}', `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `deck_entries` (`deckId` TEXT NOT NULL, `cardId` TEXT NOT NULL, " +
                    "`quantity` INTEGER NOT NULL, PRIMARY KEY(`deckId`, `cardId`), FOREIGN KEY(`deckId`) " +
                    "REFERENCES `decks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_deck_entries_deckId` ON `deck_entries` (`deckId`)")
        }
    }

    /**
     * v3: owned copies record their printing (standard vs. alternate art).
     * Existing copies keep a null printing, which means the standard art.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `printing` TEXT")
        }
    }

    /**
     * v4: alt arts named by rarity and reprints by product (cards'
     * `variantRarities` / `reprintSets`, filled in by the next catalog seed),
     * and decks that mix arts of a card (`artCopies`, a JSON object).
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `variantRarities` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `reprintSets` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `decks` ADD COLUMN `artCopies` TEXT NOT NULL DEFAULT '{}'")
        }
    }

    /**
     * v5: decks are Competitive ("tournament", which follow the ban list) or
     * Casual. Every existing deck is a tournament deck, as on the website and iOS.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `decks` ADD COLUMN `format` TEXT NOT NULL DEFAULT 'tournament'")
        }
    }

    /**
     * v6: graded copies (slabs): the grading company, its name for "Other",
     * the grade, certification number and BGS Black Label. Existing copies
     * keep them all null: raw copies.
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `gradingCompany` TEXT")
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `gradingCompanyName` TEXT")
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `grade` REAL")
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `certNumber` TEXT")
            db.execSQL("ALTER TABLE `owned_cards` ADD COLUMN `blackLabel` INTEGER")
        }
    }

    val ALL = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
}
