package com.chezley.onepiecetcg.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.toEntity
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.BackupCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import com.chezley.onepiecetcg.domain.NotABackupException
import org.junit.Assert.assertNotEquals
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.domain.Rotation
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The backup must stay compatible with the website and iOS (same cases as BackupTests.swift). */
@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var backups: BackupRepository
    private lateinit var binderArt: BinderArtStore

    /** A backup as the website writes it (JavaScript toISOString dates, a non-UUID deck ID). */
    private val websiteBackup = """
        {
          "app": "one-piece-tcg", "version": "1.0.0", "exportedAt": "2026-11-30T17:31:36.123Z",
          "collection": [
            { "cardId": "OP01-016", "condition": "Near Mint", "quantity": 2, "dateAdded": "2026-11-01T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Damaged", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" },
            { "cardId": "NOT-A-CARD", "condition": "Near Mint", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" }
          ],
          "decks": [
            { "id": "lq2x9k-abc123", "name": "Zoro", "leaderId": "OP01-001",
              "cards": { "OP01-016": 4, "OP01-025": 2, "NOT-A-CARD": 1 },
              "art": { "OP01-001": "OP01-001_p1", "OP01-025": "OP01-025_p1" },
              "createdAt": "2026-11-03T10:00:00.000Z", "updatedAt": "2026-11-04T10:00:00Z" }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        Rotation.setCardBlocks(emptyMap()) // Rotation is covered by RotationTest; the app registers real blocks at launch.
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        binderArt = BinderArtStore()
        backups = BackupRepository(db, binderArt)
        runBlocking {
            db.cardDao().insertAll(listOf("OP01-001" to "Leader", "OP01-016" to "Character", "OP01-025" to "Character").map { (id, type) ->
                Card(id = id, name = id, setCode = "OP01", cardNumber = id, rarity = "C", type = type, colors = listOf("Red"),
                    variants = listOf("${id}_p1")).toEntity()
            })
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun restoresAWebsiteBackup() = runBlocking {
        val result = backups.restore(BackupCodec.decode(websiteBackup))
        assertEquals(BackupRepository.RestoreResult(collectionEntries = 2, decks = 1, skippedCards = 2), result)

        val owned = db.ownedCardDao().getAll().map { "${it.card.id}|${it.ownedCard.condition.label}|${it.ownedCard.quantity}" }.toSet()
        assertEquals(setOf("OP01-016|Near Mint|2", "OP01-016|Damaged|1"), owned)

        val deck = DeckRepository(db).observeDecksOnce().single()
        assertEquals("Zoro", deck.name)
        assertEquals("OP01-001", deck.leaderId)
        assertNotEquals("lq2x9k-abc123", deck.id) // not a UUID: replaced
        assertEquals(mapOf("OP01-016" to 4, "OP01-025" to 2), deck.cards)
        assertEquals(mapOf("OP01-001" to "OP01-001_p1", "OP01-025" to "OP01-025_p1"), deck.art)
        assertEquals(BackupCodec.parseDate("2026-11-04T10:00:00Z"), deck.updatedAt)
    }

    @Test
    fun exportRoundTripsAndReplacesExistingData() = runBlocking {
        backups.restore(BackupCodec.decode(websiteBackup))
        val exported = backups.makeBackup("1.0.0")
        assertEquals("one-piece-tcg", exported.app)
        assertEquals(2, exported.collection.size)
        assertEquals(mapOf("OP01-016" to 4, "OP01-025" to 2), exported.decks.single().cards)

        // Restoring our own backup (same deck IDs) replaces rather than duplicates.
        val decoded = BackupCodec.decode(BackupCodec.encode(exported))
        assertEquals(exported, decoded)
        backups.restore(decoded)
        assertEquals(1, db.deckDao().getAll().size)
        assertEquals(exported.decks.single().id, db.deckDao().getAll().single().deck.id)
        assertEquals(2, db.ownedCardDao().getAll().size)
    }

    /** A web/iOS backup with alternate-art copies must keep them apart from the standard ones. */
    @Test
    fun restoresAndExportsAlternateArtCopies() = runBlocking {
        val withPrintings = websiteBackup.replace(
            """{ "cardId": "NOT-A-CARD",""",
            """{ "cardId": "OP01-016", "condition": "Near Mint", "printing": "OP01-016_p1", "quantity": 1, "dateAdded": "2026-11-05T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Near Mint", "printing": "OP01-016_p1", "quantity": 2, "dateAdded": "2026-11-06T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Near Mint", "printing": "OP01-016", "quantity": 1, "dateAdded": "2026-11-06T10:00:00.000Z" },
            { "cardId": "NOT-A-CARD",""",
        )
        val result = backups.restore(BackupCodec.decode(withPrintings))
        assertEquals(3, result.collectionEntries)

        val owned = db.ownedCardDao().getAll()
            .map { "${it.card.id}|${it.ownedCard.printing ?: "-"}|${it.ownedCard.condition.label}|${it.ownedCard.quantity}" }.toSet()
        assertEquals(setOf("OP01-016|-|Near Mint|3", "OP01-016|-|Damaged|1", "OP01-016|OP01-016_p1|Near Mint|3"), owned)

        val exported = backups.makeBackup("1.0.0")
        assertEquals(listOf("OP01-016_p1"), exported.collection.mapNotNull { it.printing })
        backups.restore(BackupCodec.decode(BackupCodec.encode(exported)))
        assertEquals(owned, db.ownedCardDao().getAll()
            .map { "${it.card.id}|${it.ownedCard.printing ?: "-"}|${it.ownedCard.condition.label}|${it.ownedCard.quantity}" }.toSet())
    }

    /** Same case as "keeps the binder art…" in web/src/lib/backup.test.ts and BackupTests.swift. */
    @Test
    fun keepsTheBinderArtDroppingPicksThatAreNotAnAltArtOfTheirCard() = runBlocking {
        assertNull(BackupCodec.decode(websiteBackup).binderArt)
        fun withBinderArt(value: String) = websiteBackup.replace("\"exportedAt\":", "\"binderArt\": $value, \"exportedAt\":")
        val backup = BackupCodec.decode(withBinderArt(
            """{ "OP01-016": "OP01-016_p1", "OP01-025": "OP01-025", "OP01-001": "OP01-002_p1" }"""))
        assertEquals(mapOf("OP01-016" to "OP01-016_p1"), backup.binderArt)
        assertNull(BackupCodec.decode(withBinderArt("null")).binderArt)
        assertNull(BackupCodec.decode(withBinderArt("{}")).binderArt)
        assertThrows(NotABackupException::class.java) { BackupCodec.decode(withBinderArt("""{ "OP01-016": 1 }""")) }
        assertThrows(NotABackupException::class.java) { BackupCodec.decode(withBinderArt("""[ "OP01-016_p1" ]""")) }

        backups.restore(backup)
        assertEquals(mapOf("OP01-016" to "OP01-016_p1"), binderArt.art.value)
        val exported = backups.makeBackup("1.0.0")
        assertEquals(mapOf("OP01-016" to "OP01-016_p1"), exported.binderArt)
        assertEquals(exported, BackupCodec.decode(BackupCodec.encode(exported)))

        // Restoring a backup without picks clears them; so does deleting everything.
        backups.restore(BackupCodec.decode(websiteBackup))
        assertEquals(emptyMap<String, String>(), binderArt.art.value)
        val plain = BackupCodec.encode(backups.makeBackup("1.0.0"))
        assertFalse(plain.contains("binderArt")) // left out when empty, like the website
        binderArt.replace(mapOf("OP01-016" to "OP01-016_p1"))
        backups.deleteAll()
        assertEquals(emptyMap<String, String>(), binderArt.art.value)
    }

    @Test
    fun deleteAllKeepsTheCatalog() = runBlocking {
        backups.restore(BackupCodec.decode(websiteBackup))
        backups.deleteAll()
        assertEquals(0, db.ownedCardDao().getAll().size)
        assertEquals(0, db.deckDao().getAll().size)
        assertEquals(3, db.cardDao().getAll().size)
    }

    // Same cases as "keeps casual decks; anything else is a tournament deck" (web backup.test.ts, iOS BackupTests).
    @Test
    fun deckFormatCasualIsKeptAnythingElseIsTournament() = runBlocking {
        for ((value, expected) in listOf("casual" to DeckFormat.CASUAL, "tournament" to DeckFormat.TOURNAMENT, "something new" to DeckFormat.TOURNAMENT)) {
            backups.deleteAll()
            backups.restore(BackupCodec.decode(websiteBackup.replace("\"name\": \"Zoro\",", "\"name\": \"Zoro\", \"format\": \"$value\",")))
            val deck = db.deckDao().getAll().single().toDomain()
            assertEquals(value, expected, deck.format)
            val exported = backups.makeBackup("1.0.0")
            assertEquals(value, if (expected == DeckFormat.CASUAL) "casual" else null, exported.decks.single().format)
        }
        backups.deleteAll()
        backups.restore(BackupCodec.decode(websiteBackup))
        assertEquals(DeckFormat.TOURNAMENT, db.deckDao().getAll().single().toDomain().format)
        assertThrows(Exception::class.java) { BackupCodec.decode(websiteBackup.replace("\"name\": \"Zoro\",", "\"name\": \"Zoro\", \"format\": 1,")) }
        Unit
    }

    private suspend fun DeckRepository.observeDecksOnce() = db.deckDao().getAll().map { it.deck.id }.mapNotNull { deck(it) }
}
