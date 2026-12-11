package com.chezley.onepiecetcg.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.db.OwnedCardEntity
import com.chezley.onepiecetcg.data.db.toEntity
import com.chezley.onepiecetcg.domain.CollectionList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomCardRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: CardRepository

    private val luffy = Card(
        id = "OP01-001",
        name = "Monkey D. Luffy",
        setCode = "OP01",
        cardNumber = "OP01-001",
        rarity = "L",
    )
    private val zoro = Card(
        id = "OP01-025",
        name = "Roronoa Zoro",
        setCode = "OP01",
        cardNumber = "OP01-025",
        rarity = "SR",
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomCardRepository(db.cardDao(), db.ownedCardDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun addingAnOwnedCardPersistsItWithTheGivenQuantityAndCondition() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.addOwnedCard(luffy, quantity = 2, condition = CardCondition.LIGHTLY_PLAYED)

        val owned = repository.fetchOwnedCards()
        assertEquals(1, owned.size)
        assertEquals(luffy.id, owned.first().card.id)
        assertEquals(2, owned.first().quantity)
        assertEquals(CardCondition.LIGHTLY_PLAYED, owned.first().condition)
    }

    @Test
    fun addingTheSameCardAgainIncrementsTheExistingEntryInsteadOfDuplicating() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.addOwnedCard(luffy, quantity = 1)
        repository.addOwnedCard(luffy, quantity = 3)

        val owned = repository.fetchOwnedCards()
        assertEquals(1, owned.size)
        assertEquals(4, owned.first().quantity)
    }

    @Test
    fun addingAZeroQuantityThrowsAndCreatesNoEntry() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        assertThrows(InvalidQuantityException::class.java) {
            runBlocking { repository.addOwnedCard(luffy, quantity = 0) }
        }

        assertTrue(repository.fetchOwnedCards().isEmpty())
    }

    @Test
    fun addingANegativeQuantityThrowsAndCreatesNoEntry() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        assertThrows(InvalidQuantityException::class.java) {
            runBlocking { repository.addOwnedCard(luffy, quantity = -1) }
        }

        assertTrue(repository.fetchOwnedCards().isEmpty())
    }

    @Test
    fun updatingAnOwnedCardChangesItsQuantity() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))
        val owned = repository.addOwnedCard(luffy, quantity = 1)

        repository.updateOwnedCard(owned, quantity = 5)

        assertEquals(5, repository.fetchOwnedCards().first().quantity)
    }

    @Test
    fun updatingAnOwnedCardToZeroQuantityRemovesIt() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))
        val owned = repository.addOwnedCard(luffy, quantity = 1)

        repository.updateOwnedCard(owned, quantity = 0)

        assertTrue(repository.fetchOwnedCards().isEmpty())
    }

    @Test
    fun removingAnOwnedCardDeletesIt() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))
        val owned = repository.addOwnedCard(luffy, quantity = 1)

        repository.removeOwnedCard(owned)

        assertTrue(repository.fetchOwnedCards().isEmpty())
        assertNull(db.ownedCardDao().getById(owned.id))
    }

    @Test
    fun fetchCardsBySetOnlyReturnsCardsInThatSet() = runBlocking {
        val otherSetCard = luffy.copy(id = "OP02-001", setCode = "OP02", cardNumber = "OP02-001")
        db.cardDao().insertAll(listOf(luffy.toEntity(), zoro.toEntity(), otherSetCard.toEntity()))

        val op01Cards = repository.fetchCards("OP01")

        assertEquals(setOf(luffy.id, zoro.id), op01Cards.map { it.id }.toSet())
    }

    @Test
    fun dataPersistsAcrossAppRelaunchAgainstTheSameUnderlyingDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileDb = Room.databaseBuilder(context, AppDatabase::class.java, "relaunch-test.db")
            .allowMainThreadQueries()
            .build()
        try {
            val fileRepository = RoomCardRepository(fileDb.cardDao(), fileDb.ownedCardDao())
            fileDb.cardDao().insertAll(listOf(luffy.toEntity()))
            fileRepository.addOwnedCard(luffy, quantity = 3)
        } finally {
            fileDb.close()
        }

        // Simulate an app relaunch: reopen a fresh AppDatabase instance backed
        // by the same on-disk file rather than reusing the same in-memory object.
        val reopened = Room.databaseBuilder(context, AppDatabase::class.java, "relaunch-test.db")
            .allowMainThreadQueries()
            .build()
        try {
            val reopenedRepository = RoomCardRepository(reopened.cardDao(), reopened.ownedCardDao())
            val owned = reopenedRepository.fetchOwnedCards()
            assertEquals(1, owned.size)
            assertEquals(3, owned.first().quantity)
        } finally {
            reopened.close()
            context.deleteDatabase("relaunch-test.db")
        }
    }

    @Test
    fun differentConditionsAreSeparateEntries() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.addOwnedCard(luffy, quantity = 2, condition = CardCondition.NEAR_MINT)
        repository.addOwnedCard(luffy, quantity = 1, condition = CardCondition.LIGHTLY_PLAYED)

        val owned = repository.fetchOwnedCards().associate { it.condition to it.quantity }
        assertEquals(mapOf(CardCondition.NEAR_MINT to 2, CardCondition.LIGHTLY_PLAYED to 1), owned)
    }

    // Same cases as "collection" in web/src/lib/collection.test.ts and CardRepositoryTests.swift.
    private suspend fun entries() =
        repository.fetchOwnedCards().map { "${it.printingId}|${it.condition.label}|${it.quantity}" }.toSet()

    @Test
    fun countsCopiesPerPrintingStandardArtByDefault() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.setOwnedQuantity(luffy, 2)
        repository.setOwnedQuantity(luffy, 3, printing = "OP01-001_p1")
        repository.setOwnedQuantity(luffy, 1, printing = "OP01-001") // the base ID means standard art

        assertEquals(setOf("OP01-001|Near Mint|1", "OP01-001_p1|Near Mint|3"), entries())
        val owned = repository.fetchOwnedCards()
        assertEquals(listOf(null, "OP01-001_p1"), owned.sortedBy { it.printingId }.map { it.printing })
        assertEquals(4, CollectionList.quantityOf(owned, luffy.id))
        assertEquals(1, CollectionList.quantityOf(owned, luffy.id, "OP01-001"))
        assertEquals(3, CollectionList.quantityOf(owned, luffy.id, "OP01-001_p1"))
        assertEquals(4, CollectionList.totalsByCard(owned)[luffy.id])
        assertEquals(mapOf("OP01-001" to 1, "OP01-001_p1" to 3), CollectionList.quantitiesByPrinting(owned, luffy.id))
    }

    @Test
    fun removesAPrintingWhenSetToZeroLeavingTheOthers() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.setOwnedQuantity(luffy, 2)
        repository.setOwnedQuantity(luffy, 4, printing = "OP01-001_p2")
        repository.adjustOwnedQuantity(luffy, -1, printing = "OP01-001_p2")
        assertEquals(setOf("OP01-001|Near Mint|2", "OP01-001_p2|Near Mint|3"), entries())
        repository.setOwnedQuantity(luffy, 0, printing = "OP01-001_p2")
        assertEquals(setOf("OP01-001|Near Mint|2"), entries())
        repository.setOwnedQuantity(luffy, -1)
        assertTrue(repository.fetchOwnedCards().isEmpty())
    }

    /** Browse's −4 / +4 (iOS CardRepositoryTests `addOwnedCopies`). */
    @Test
    fun addsAndRemovesCopiesInBulkWithoutGoingBelowZero() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.adjustOwnedQuantity(luffy, 4)
        repository.adjustOwnedQuantity(luffy, 4, printing = "OP01-001")
        repository.adjustOwnedQuantity(luffy, 1, printing = "OP01-001_p1")
        assertEquals(setOf("OP01-001|Near Mint|8", "OP01-001_p1|Near Mint|1"), entries())

        repository.adjustOwnedQuantity(luffy, -4)
        assertEquals(setOf("OP01-001|Near Mint|4", "OP01-001_p1|Near Mint|1"), entries())
        repository.adjustOwnedQuantity(luffy, -4)
        repository.adjustOwnedQuantity(luffy, -4) // nothing left to remove
        repository.adjustOwnedQuantity(luffy, 0)
        assertEquals(setOf("OP01-001_p1|Near Mint|1"), entries())
    }

    @Test
    fun addsTogetherAndMergesCopiesSavedInDifferentConditions() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity(), zoro.toEntity()))
        val dao = db.ownedCardDao()
        dao.insert(OwnedCardEntity(cardId = luffy.id, quantity = 2, condition = CardCondition.NEAR_MINT, dateAdded = 1))
        dao.insert(OwnedCardEntity(cardId = zoro.id, quantity = 1, condition = CardCondition.NEAR_MINT, dateAdded = 2))
        dao.insert(OwnedCardEntity(cardId = luffy.id, quantity = 1, condition = CardCondition.DAMAGED, dateAdded = 3))
        assertEquals(3, CollectionList.quantityOf(repository.fetchOwnedCards(), luffy.id, luffy.id))

        // Editing merges them into one Near Mint entry, keeping the latest date.
        repository.setOwnedQuantity(luffy, 4)
        val luffyEntries = repository.fetchOwnedCards().filter { it.card.id == luffy.id }
        assertEquals(listOf(Triple(CardCondition.NEAR_MINT, 4, 3L)), luffyEntries.map { Triple(it.condition, it.quantity, it.dateAdded) })
        assertEquals(1, repository.fetchOwnedCards().single { it.card.id == zoro.id }.quantity)
    }

    @Test
    fun addOwnedCardStillKeepsConditionsAndPrintingsApartForBackups() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        repository.addOwnedCard(luffy, quantity = 1, condition = CardCondition.DAMAGED, printing = "OP01-001_p1")
        repository.addOwnedCard(luffy, quantity = 1, condition = CardCondition.DAMAGED, printing = "OP01-001_p1")
        repository.addOwnedCard(luffy, quantity = 1, printing = "OP01-001_p1")
        assertEquals(setOf("OP01-001_p1|Damaged|2", "OP01-001_p1|Near Mint|1"), entries())
    }

    @Test
    fun updatingAnAlternateArtEntryKeepsItsPrinting() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))

        val owned = repository.addOwnedCard(luffy, quantity = 1, printing = "OP01-001_r1")
        repository.updateOwnedCard(owned, quantity = 3)
        assertEquals(setOf("OP01-001_r1|Near Mint|3"), entries())
        repository.removeOwnedCard(repository.fetchOwnedCards().single())
        assertTrue(repository.fetchOwnedCards().isEmpty())
    }

    @Test
    fun treatsEntriesSavedBeforePrintingsAsStandardArt() = runBlocking {
        db.cardDao().insertAll(listOf(luffy.toEntity()))
        db.ownedCardDao().insert(OwnedCardEntity(cardId = luffy.id, quantity = 1, condition = CardCondition.DAMAGED, dateAdded = 1))

        assertEquals("OP01-001", repository.fetchOwnedCards().single().printingId)
        repository.setOwnedQuantity(luffy, 3)
        assertEquals(setOf("OP01-001|Near Mint|3"), entries())
    }
}
