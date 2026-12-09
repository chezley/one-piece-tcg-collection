package com.chezley.onepiecetcg.data.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.model.CardCondition
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant

/** Mirrors iOS MigrationTests' recovery cases: an unreadable database is moved aside, never deleted. */
@RunWith(RobolectricTestRunner::class)
class StoreRecoveryTest {
    private lateinit var context: Context
    private lateinit var file: File
    private val now = Instant.parse("2026-12-03T13:45:00Z")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppDatabase.resetForTests()
        context.deleteDatabase("one_piece_tcg.db")
        file = context.getDatabasePath("one_piece_tcg.db")
        file.parentFile?.listFiles()?.filter { "corrupt" in it.name }?.forEach { it.delete() }
    }

    @After
    fun tearDown() = AppDatabase.resetForTests()

    @Test
    fun startsEmptyOnFirstLaunch() {
        val (db, recovery) = AppDatabase.open(context, now)
        assertNull(recovery)
        assertEquals(0, runBlocking { db.ownedCardDao().getAll().size })
        db.close()
    }

    @Test
    fun reopensTheSavedDatabaseWithoutLosingAnything() {
        AppDatabase.open(context, now).first.apply { saveOneCard(this); close() }
        val (db, recovery) = AppDatabase.open(context, now)
        assertNull(recovery)
        assertEquals(1, runBlocking { db.ownedCardDao().getAll().size })
        db.close()
    }

    @Test
    fun unopenableDatabaseIsMovedAsideAndAFreshOneOpens() {
        file.parentFile?.mkdirs()
        val garbage = "this is not a SQLite database. ".repeat(64).toByteArray()
        file.writeBytes(garbage)

        val (db, recovery) = AppDatabase.open(context, now)

        assertNotNull(recovery)
        assertFalse(recovery!!.isTemporary)
        val moved = File(file.parentFile, "one_piece_tcg.corrupt-2026-12-03T13-45-00-000Z.db")
        assertEquals(moved.name, recovery.movedFiles.first().name)
        assertArrayEquals(garbage, moved.readBytes())
        assertTrue(recovery.message.contains("Nothing was deleted"))

        // The fresh database works and persists.
        saveOneCard(db)
        db.close()
        val (reopened, again) = AppDatabase.open(context, now)
        assertNull(again)
        assertEquals(1, runBlocking { reopened.ownedCardDao().getAll().size })
        reopened.close()
        // The moved-aside file is still there.
        assertArrayEquals(garbage, moved.readBytes())
    }

    @Test
    fun recoveryFileNames() {
        assertEquals("2026-12-03T13-45-00-000Z", StoreRecovery.stamp(now))
        val db = File("/data/one_piece_tcg.db")
        assertEquals("/data/one_piece_tcg.corrupt-S.db", StoreRecovery.recoveryFile(db, "", "S").path)
        assertEquals("/data/one_piece_tcg.corrupt-S.db-shm", StoreRecovery.recoveryFile(db, "-shm", "S").path)
    }

    @Test
    fun messageMatchesTheWebsite() {
        val empty = StoreRecovery(emptyList(), isTemporary = true, reason = "x")
        assertEquals(
            "We couldn't read your saved collection and decks, so the app started empty. " +
                "Nothing was deleted: your saved data was left where it was. Changes won't be saved until the app is restarted.",
            empty.message,
        )
    }

    private fun saveOneCard(db: AppDatabase) = runBlocking {
        db.cardDao().insertAll(listOf(CardEntity(id = "OP01-001", name = "Roronoa Zoro", setCode = "OP01", cardNumber = "OP01-001", rarity = "L", cost = null, power = null, attribute = null, type = null, imageUrl = null)))
        db.ownedCardDao().insert(OwnedCardEntity(cardId = "OP01-001", quantity = 3, condition = CardCondition.NEAR_MINT, dateAdded = 0))
    }
}
