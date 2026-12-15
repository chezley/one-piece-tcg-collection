package com.chezley.onepiecetcg.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.OwnedCardEntity
import com.chezley.onepiecetcg.data.db.toEntity
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.data.repository.RoomCardRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Same cases as web/src/lib/grading.test.ts and OnePieceTCGTests/GradingTests.swift. */
@RunWith(RobolectricTestRunner::class)
class GradingTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: CardRepository
    private val zoro = Card(id = "A", name = "Zoro", setCode = "OP01", cardNumber = "A", rarity = "L", variants = listOf("A_p1"))
    private val luffy = Card(id = "B", name = "Luffy", setCode = "OP01", cardNumber = "B", rarity = "L")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repository = RoomCardRepository(db.cardDao(), db.ownedCardDao())
        runBlocking { db.cardDao().insertAll(listOf(zoro.toEntity(), luffy.toEntity())) }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun owned(): List<OwnedCard> = repository.fetchOwnedCards()
    private suspend fun total(card: Card) = CollectionList.totalsByCard(owned())[card.id] ?: 0
    private suspend fun raw(card: Card, printing: String? = null) = GradedCollection.rawQuantity(owned(), card.id, printing)
    private fun day(d: Int) = 1_767_225_600_000L + d * 86_400_000L

    @Test
    fun parsesGradesInHalvesFrom1To10() {
        assertEquals(10.0, Grading.parseGrade("10"))
        assertEquals(9.5, Grading.parseGrade(" 9.5 "))
        assertEquals(9.5, Grading.parseGrade("9,5"))
        assertEquals(1.0, Grading.parseGrade("1"))
        assertNull(Grading.parseGrade("9.3"))
        assertNull(Grading.parseGrade("11"))
        assertNull(Grading.parseGrade("0.5"))
        assertNull(Grading.parseGrade("ten"))
        assertNull(Grading.parseGrade(""))
    }

    @Test
    fun formatsTheBadgeAndTheGradeName() {
        assertEquals("PSA 10", Grading(GradingCompany.PSA, grade = 10.0).badge)
        assertEquals("BGS 9.5", Grading(GradingCompany.BGS, grade = 9.5).badge)
        assertEquals("SGC 8", Grading(GradingCompany.OTHER, companyName = " SGC ", grade = 8.0).badge)
        assertEquals("Other 7", Grading(GradingCompany.OTHER, grade = 7.0).badge)
        assertEquals("Gem Mint", Grading(GradingCompany.PSA, grade = 10.0).label)
        assertEquals("Pristine", Grading(GradingCompany.BGS, grade = 10.0).label)
        assertEquals("Black Label", Grading(GradingCompany.BGS, grade = 10.0, blackLabel = true).label)
        assertEquals("Pristine", Grading(GradingCompany.CGC, grade = 10.0).label)
        assertNull(Grading(GradingCompany.TAG, grade = 10.0).label)
    }

    @Test
    fun keepsGradedAndRawCopiesApartAndCountsBothInTotals() = runBlocking {
        repository.setOwnedQuantity(zoro, 2)
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 10.0))
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 10.0)) // same slab kind, no cert: joins
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 9.0))
        repository.addGradedCopy(zoro, Grading(GradingCompany.BGS, grade = 9.5, certNumber = "123"), "A_p1")
        assertFalse(repository.addGradedCopy(zoro, Grading(GradingCompany.BGS, grade = 9.5, certNumber = "123"), "A_p1"))
        assertEquals(4, owned().size)
        assertEquals(6, total(zoro))
        assertEquals(2, raw(zoro))
        // Raw edits never touch graded copies.
        repository.setOwnedQuantity(zoro, 3)
        assertEquals(3, raw(zoro))
        assertEquals(7, total(zoro))
        repository.setOwnedQuantity(zoro, 0)
        assertEquals(4, total(zoro))
        assertTrue(owned().all { it.isGraded })
    }

    @Test
    fun listsGradedEntriesAsTheirOwnCollectionRows() = runBlocking {
        repository.setOwnedQuantity(zoro, 2)
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 9.0))
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 10.0))
        val rows = CollectionList.rows(owned(), "", CollectionSort.NUMBER)
        assertEquals(listOf("2 raw", "1 PSA 10", "1 PSA 9"), rows.map { "${it.quantity} ${it.grading?.badge ?: "raw"}" })
    }

    @Test
    fun gradesARawCopyEditsAndRemovesGradedEntries() = runBlocking {
        repository.setOwnedQuantity(zoro, 2)
        assertTrue(repository.gradeRawCopy(zoro, Grading(GradingCompany.CGC, grade = 9.0)))
        assertEquals(1, raw(zoro))
        assertEquals(2, total(zoro))
        assertFalse(repository.gradeRawCopy(zoro, Grading(GradingCompany.CGC, grade = 9.0), "A_p1")) // no raw copy of that printing
        val cgc = owned().first { it.isGraded }
        repository.editGrading(cgc, Grading(GradingCompany.CGC, grade = 9.5, certNumber = " 42 "))
        val edited = owned().first { it.id == cgc.id }
        assertEquals(Grading(GradingCompany.CGC, grade = 9.5, certNumber = "42"), edited.grading)
        assertEquals(cgc.dateAdded, edited.dateAdded)
        // Editing into an identical slab without a cert joins it.
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 8.0))
        repository.addGradedCopy(zoro, Grading(GradingCompany.PSA, grade = 7.0))
        repository.editGrading(owned().first { it.grading?.grade == 7.0 }, Grading(GradingCompany.PSA, grade = 8.0))
        assertEquals(2, owned().first { it.grading?.grade == 8.0 }.quantity)
        repository.updateOwnedCard(edited, 0)
        assertEquals(1, owned().count { it.isGraded })
    }

    @Test
    fun sortsAndFiltersTheGradedSection() = runBlocking {
        fun slab(card: Card, d: Int, g: Grading?, quantity: Int = 1) =
            OwnedCardEntity(cardId = card.id, quantity = quantity, condition = CardCondition.NEAR_MINT, dateAdded = day(d)).withGrading(g)
        listOf(
            slab(zoro, 1, Grading(GradingCompany.PSA, grade = 9.0)),
            slab(luffy, 2, Grading(GradingCompany.BGS, grade = 10.0, blackLabel = true)),
            slab(luffy, 3, Grading(GradingCompany.BGS, grade = 10.0)),
            slab(zoro, 4, Grading(GradingCompany.CGC, grade = 9.5)),
            slab(zoro, 5, null, quantity = 3), // raw: not listed
        ).forEach { db.ownedCardDao().insert(it) }
        fun show(rows: List<GradedCollection.Row>) = rows.map { "${it.card.id} ${it.grading.badge}${if (it.grading.blackLabel) " BL" else ""}" }
        val all = owned()
        assertEquals(listOf("B BGS 10 BL", "B BGS 10", "A CGC 9.5", "A PSA 9"), show(GradedCollection.rows(all, "", GradedCollection.Sort.GRADE)))
        assertEquals(listOf("B BGS 10", "B BGS 10 BL", "A CGC 9.5", "A PSA 9"), show(GradedCollection.rows(all, "", GradedCollection.Sort.COMPANY)))
        assertEquals(listOf("A CGC 9.5", "B BGS 10", "B BGS 10 BL", "A PSA 9"), show(GradedCollection.rows(all, "", GradedCollection.Sort.RECENT)))
        assertEquals(listOf("B BGS 10", "B BGS 10 BL", "A CGC 9.5", "A PSA 9"), show(GradedCollection.rows(all, "", GradedCollection.Sort.NAME)))
        assertEquals(listOf("A PSA 9"), show(GradedCollection.rows(all, "", GradedCollection.Sort.NUMBER, GradingCompany.PSA)))
        assertEquals(2, GradedCollection.rows(all, "luffy", GradedCollection.Sort.NUMBER).size)
    }

    @Test
    fun carriesGradingThroughABackupAndSync() {
        val entries = listOf(
            Backup.OwnedEntry("A", "Near Mint", 1, "2026-01-01T00:00:00.000Z"),
            Backup.OwnedEntry("A", "Near Mint", 1, "2026-01-02T00:00:00.000Z",
                grading = Grading(GradingCompany.PSA, grade = 10.0, certNumber = "99")),
            Backup.OwnedEntry("A", "Near Mint", 1, "2026-01-03T00:00:00.000Z", printing = "A_p1",
                grading = Grading(GradingCompany.OTHER, companyName = "SGC", grade = 8.5)),
        )
        val backup = Backup(version = "5.0.0", exportedAt = "now", collection = entries, decks = emptyList())
        val text = BackupCodec.encode(backup)
        assertFalse(text.contains("blackLabel")) // left out when false, like the website
        assertEquals(entries, BackupCodec.decode(text).collection)
        // A grading with the wrong shape fails the file, as in the website.
        val bad = """{"app":"one-piece-tcg","version":"5.0.0","exportedAt":"now","decks":[],"collection":[{"cardId":"A","condition":"Near Mint","quantity":1,"dateAdded":"x","grading":{"company":"PSA","grade":"10"}}]}"""
        assertThrows(NotABackupException::class.java) { BackupCodec.decode(bad) }
        // Sync keeps graded and raw entries apart.
        assertEquals(3, Sync.normalizeCollection(entries).size)
        val remote = entries + Backup.OwnedEntry("A", "Near Mint", 1, "2026-01-04T00:00:00.000Z", grading = Grading(GradingCompany.PSA, grade = 9.0))
        val merged = Sync.mergeCollection(entries, entries, remote)
        assertEquals(3, merged.count { it.grading != null })
        assertEquals(listOf(1), merged.filter { it.grading == null }.map { it.quantity })
    }
}
