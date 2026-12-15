package com.chezley.onepiecetcg.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.toEntity
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.BanViolation
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.DeckRuleViolation
import com.chezley.onepiecetcg.domain.Rotation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Same cases as DeckRepositoryTests.swift. */
@RunWith(RobolectricTestRunner::class)
class DeckRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: DeckRepository

    private fun card(id: String, type: String = "Character", colors: List<String> = listOf("Red"), variants: List<String> = emptyList()) =
        Card(id = id, name = id, setCode = "T", cardNumber = id, rarity = "C", type = type, colors = colors, variants = variants)

    private val redLeader = card("L-RED", "Leader")
    private val blueLeader = card("L-BLUE", "Leader", listOf("Blue"))

    @Before
    fun setUp() {
        Rotation.setCardBlocks(emptyMap()) // Rotation is covered by RotationTest; the app registers real blocks at launch.
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repository = DeckRepository(db)
        insert(redLeader, blueLeader)
    }

    @After
    fun tearDown() = db.close()

    private fun insert(vararg cards: Card) = runBlocking { db.cardDao().insertAll(cards.map { it.toEntity() }) }

    @Test
    fun eligibleCardsMatchLeaderColorsAndExcludeLeaders() = runBlocking {
        insert(card("RED-1"), card("RED-EVENT", "Event"), card("BLUE-1", colors = listOf("Blue")),
            card("RB-1", colors = listOf("Red", "Blue")), card("RED-STAGE", "Stage"))
        assertEquals(setOf("RED-1", "RED-EVENT", "RB-1", "RED-STAGE"), repository.eligibleCards(redLeader).map { it.id }.toSet())
    }

    @Test
    fun importDeckAddsTheListUnderTheRules() = runBlocking {
        insert(card("RED-1"), card("RED-2", "Event"), card("BLUE-1", colors = listOf("Blue")))
        val deck = repository.importDeck("Imported", redLeader, mapOf("RED-1" to 4, "RED-2" to 2, "BLUE-1" to 1, "MISSING" to 3))
        assertEquals("Imported", deck.name)
        assertEquals("L-RED", deck.leaderId)
        assertEquals(mapOf("RED-1" to 4, "RED-2" to 2), deck.cards)
        assertEquals(1, repository.observeDecks().first().size)
    }

    @Test
    fun createDeckRequiresALeader() = runBlocking {
        val character = card("RED-1").also { insert(it) }
        assertThrows(DeckRuleException::class.java) { runBlocking { repository.createDeck(character) } }
        val deck = repository.createDeck(redLeader)
        assertEquals("L-RED", deck.leaderId)
        assertEquals("L-RED", deck.name)
        assertEquals(deck.id, repository.deck(deck.id)?.id)
    }

    @Test
    fun addingEnforcesCopyLimitAndColors() = runBlocking {
        val red = card("RED-1")
        val blue = card("BLUE-1", colors = listOf("Blue"))
        insert(red, blue)
        val deck = repository.createDeck(redLeader)

        repeat(4) { repository.addCopy(deck.id, red) }
        val tooMany = assertThrows(DeckRuleException::class.java) { runBlocking { repository.addCopy(deck.id, red) } }
        assertEquals(DeckRuleViolation.TooManyCopies("RED-1", 4), tooMany.violation)
        val offColor = assertThrows(DeckRuleException::class.java) { runBlocking { repository.addCopy(deck.id, blue) } }
        assertEquals(DeckRuleViolation.ColorMismatch("BLUE-1"), offColor.violation)
        assertEquals(mapOf("RED-1" to 4), repository.deck(deck.id)?.cards)
    }

    @Test
    fun deckStopsAtFiftyCards() = runBlocking {
        val cards = (0 until 13).map { card("RED-$it") }.also { insert(*it.toTypedArray()) }
        val deck = repository.createDeck(redLeader)
        cards.take(12).forEach { c -> repeat(4) { repository.addCopy(deck.id, c) } }
        repeat(2) { repository.addCopy(deck.id, cards[12]) }

        assertEquals(50, repository.deck(deck.id)?.mainDeckCount)
        val full = assertThrows(DeckRuleException::class.java) { runBlocking { repository.addCopy(deck.id, cards[12]) } }
        assertEquals(DeckRuleViolation.DeckFull, full.violation)
    }

    @Test
    fun removingTheLastCopyDeletesTheEntry() = runBlocking {
        val red = card("RED-1").also { insert(it) }
        val deck = repository.createDeck(redLeader)
        repository.addCopy(deck.id, red)
        repository.removeCopy(deck.id, red)
        assertEquals(emptyMap<String, Int>(), repository.deck(deck.id)?.cards)
    }

    @Test
    fun changingLeaderDropsCardsAndArtOutsideItsColors() = runBlocking {
        val red = card("RED-1", variants = listOf("RED-1_p1"))
        val both = card("RB-1", colors = listOf("Red", "Blue"), variants = listOf("RB-1_p1"))
        insert(red, both)
        val deck = repository.createDeck(redLeader)
        repository.addCopy(deck.id, red)
        repository.addCopy(deck.id, both)
        repository.setArt(deck.id, red, "RED-1_p1")
        repository.setArt(deck.id, both, "RB-1_p1")

        repository.setLeader(deck.id, blueLeader)

        val updated = repository.deck(deck.id)!!
        assertEquals("L-BLUE", updated.leaderId)
        assertEquals(mapOf("RB-1" to 1), updated.cards)
        assertEquals(mapOf("RB-1" to "RB-1_p1"), updated.art)
    }

    @Test
    fun artChoiceIsValidatedAndStandardArtClearsIt() = runBlocking {
        val red = card("RED-1", variants = listOf("RED-1_p1", "RED-1_p2")).also { insert(it) }
        val deck = repository.createDeck(redLeader)
        repository.setArt(deck.id, red, "RED-1_p2")
        assertEquals(mapOf("RED-1" to "RED-1_p2"), repository.deck(deck.id)?.art)
        repository.setArt(deck.id, red, "RED-1_p9") // not a printing of this card: ignored
        assertEquals(mapOf("RED-1" to "RED-1_p2"), repository.deck(deck.id)?.art)
        repository.setArt(deck.id, red, "RED-1")
        assertEquals(emptyMap<String, String>(), repository.deck(deck.id)?.art)
    }

    @Test
    fun deletingADeckDeletesItsCards() = runBlocking {
        val red = card("RED-1").also { insert(it) }
        val deck = repository.createDeck(redLeader)
        repository.addCopy(deck.id, red)
        repository.deleteDeck(deck.id)
        assertNull(repository.deck(deck.id))
    }

    // Tournament (Competitive) / Casual decks and the ban list (same cases as iOS DeckRepositoryTests)

    @Test
    fun tournamentDecksRefuseBannedCardsAndPairs() = runBlocking {
        val reject = card("OP06-116") // banned
        val luffy = card("OP11-040", "Leader") // banned with OP11-067
        val katakuri = card("OP11-067")
        insert(redLeader, reject, luffy, katakuri)

        val deck = repository.createDeck(redLeader)
        assertEquals(DeckFormat.TOURNAMENT, deck.format)
        val error = assertThrows(DeckBanException::class.java) { runBlocking { repository.addCopies(deck.id, reject, 1) } }
        assertEquals(BanViolation.Banned("OP06-116"), error.violation)
        assertEquals(emptyMap<String, Int>(), repository.deck(deck.id)!!.cards)

        repository.addCopies(deck.id, katakuri, 2)
        val pair = assertThrows(DeckBanException::class.java) { runBlocking { repository.setLeader(deck.id, luffy) } }
        assertEquals(BanViolation.BannedPair("OP11-040", "OP11-067"), pair.violation)
        assertEquals("L-RED", repository.deck(deck.id)!!.leaderId)
    }

    @Test
    fun tournamentDecksRefuseABannedLeader() = runBlocking {
        val law = card("ST10-001", "Leader")
        insert(law)
        val error = assertThrows(DeckBanException::class.java) { runBlocking { repository.createDeck(law, DeckFormat.TOURNAMENT) } }
        assertEquals(BanViolation.Banned("ST10-001"), error.violation)
        val casual = repository.createDeck(law, DeckFormat.CASUAL)
        assertEquals(DeckFormat.CASUAL, repository.deck(casual.id)!!.format)
    }

    @Test
    fun casualDecksAcceptBannedCards() = runBlocking {
        val reject = card("OP06-116")
        insert(redLeader, reject)
        val deck = repository.createDeck(redLeader, DeckFormat.CASUAL)
        repository.addCopies(deck.id, reject, 4)
        assertEquals(mapOf("OP06-116" to 4), repository.deck(deck.id)!!.cards)

        // It can't become a tournament deck while it plays a banned card.
        assertThrows(DeckFormatException::class.java) { runBlocking { repository.setFormat(deck.id, DeckFormat.TOURNAMENT) } }
        assertEquals(DeckFormat.CASUAL, repository.deck(deck.id)!!.format)
        repository.removeCopies(deck.id, reject, 4)
        repository.setFormat(deck.id, DeckFormat.TOURNAMENT)
        assertEquals(DeckFormat.TOURNAMENT, repository.deck(deck.id)!!.format)
        repository.setFormat(deck.id, DeckFormat.CASUAL)
        assertEquals(DeckFormat.CASUAL, repository.deck(deck.id)!!.format)
    }

    @Test
    fun importedListsThatBreakTheBanListBecomeCasualDecks() = runBlocking {
        insert(redLeader, card("RED-1"), card("OP06-116"))
        val legal = repository.importDeck("Legal", redLeader, mapOf("RED-1" to 4))
        assertEquals(DeckFormat.TOURNAMENT, legal.format)
        val banned = repository.importDeck("Old list", redLeader, mapOf("RED-1" to 4, "OP06-116" to 2))
        assertEquals(DeckFormat.CASUAL, banned.format)
        assertEquals(mapOf("RED-1" to 4, "OP06-116" to 2), banned.cards)
    }

    @Test
    fun importedListsGoInTheChosenDecksTab() = runBlocking {
        insert(redLeader, card("RED-1"), card("OP06-116"))
        assertEquals(DeckFormat.CASUAL, repository.importDeck("Fun", redLeader, mapOf("RED-1" to 4), DeckFormat.CASUAL).format)
        assertEquals(DeckFormat.TOURNAMENT, repository.importDeck("Legal", redLeader, mapOf("RED-1" to 4), DeckFormat.TOURNAMENT).format)
        val bannedCasual = repository.importDeck("Old list", redLeader, mapOf("RED-1" to 4, "OP06-116" to 2), DeckFormat.CASUAL)
        assertEquals(mapOf("RED-1" to 4, "OP06-116" to 2), bannedCasual.cards)
        val before = repository.observeDecks().first().size
        assertThrows(DeckFormatException::class.java) {
            runBlocking { repository.importDeck("Old list", redLeader, mapOf("RED-1" to 4, "OP06-116" to 2), DeckFormat.TOURNAMENT) }
        }
        assertEquals(before, repository.observeDecks().first().size)
    }

    // unique names (DeckNames)

    @Test
    fun newDecksGetAUniqueName() = runBlocking {
        val first = repository.createDeck(redLeader, name = "Zoro")
        val second = repository.createDeck(redLeader, name = "zoro")
        val imported = repository.importDeck("Zoro", redLeader, emptyMap())
        assertEquals("Zoro", first.name)
        assertEquals("zoro (2)", second.name)
        assertEquals("Zoro (3)", imported.name)
    }

    @Test
    fun renameRefusesATakenOrEmptyName() = runBlocking {
        val zoro = repository.createDeck(redLeader, name = "Zoro")
        val nami = repository.createDeck(blueLeader, name = "Nami")
        val error = assertThrows(DeckNameException::class.java) { runBlocking { repository.rename(nami.id, " ZORO ") } }
        assertEquals("You already have a deck called “ZORO”. Pick another name.", error.message)
        assertThrows(DeckNameException::class.java) { runBlocking { repository.rename(nami.id, "  ") } }
        repository.rename(zoro.id, "  Zoro   Red ")
        assertEquals("Zoro Red", repository.deck(zoro.id)?.name)
        assertEquals("Nami", repository.deck(nami.id)?.name)
    }
}
