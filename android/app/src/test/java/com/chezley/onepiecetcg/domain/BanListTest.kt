package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.BanViolation.Banned
import com.chezley.onepiecetcg.domain.BanViolation.BannedPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Same cases as iOS BanListTests and web/src/lib/banList.test.ts. */
class BanListTest {
    /** No card has rotated out unless a test says so (see RotationTest). */
    @Before
    fun noRotation() = Rotation.setCardBlocks(emptyMap())

    @Test
    fun knowsBannedCards() {
        assertTrue(BanList.isBanned("OP06-116"))
        assertTrue(BanList.isBanned("ST10-001"))
        assertFalse(BanList.isBanned("OP01-001"))
    }

    @Test
    fun acceptsADeckWithoutBannedCards() {
        assertEquals(emptyList<BanViolation>(), BanList.violations("OP01-001", listOf("OP01-004", "OP01-016")))
        assertEquals(emptyList<BanViolation>(), BanList.violations(null, emptyList()))
    }

    @Test
    fun flagsABannedLeaderFirstThenBannedCardsByNumber() {
        assertEquals(listOf(Banned("ST10-001"), Banned("OP03-040"), Banned("OP06-116")),
            BanList.violations("ST10-001", listOf("OP06-116", "OP03-040", "OP01-004")))
    }

    @Test
    fun flagsBannedPairsWithEitherCardAsTheLeader() {
        assertEquals(listOf(BannedPair("EB05-001", "OP13-001")), BanList.violations("EB05-001", listOf("OP13-001")))
        assertEquals(listOf(BannedPair("OP11-040", "OP11-067"), BannedPair("OP11-040", "OP08-069")),
            BanList.violations("OP11-040", listOf("OP11-067", "OP08-069")))
        assertEquals(listOf(BannedPair("EB04-058", "OP07-115")), BanList.violations("OP01-001", listOf("OP07-115", "EB04-058")))
        assertEquals(emptyList<BanViolation>(), BanList.violations("OP01-001", listOf("OP07-115")))
    }

    @Test
    fun warnsOnlyAboutBansAnAdditionNewlyBreaks() {
        assertEquals(listOf(Banned("OP06-116")), BanList.bansAdded("OP06-116", "OP01-001", emptyList()))
        assertEquals(emptyList<BanViolation>(), BanList.bansAdded("OP06-116", "OP01-001", listOf("OP06-116")))
        assertEquals(listOf(BannedPair("OP11-040", "OP11-067")), BanList.bansAdded("OP11-067", "OP11-040", emptyList()))
        assertEquals(2, BanList.bansAdded("OP11-040", null, listOf("OP11-067", "OP08-069")).size)
        assertEquals(emptyList<BanViolation>(), BanList.bansAdded("OP01-004", "OP11-040", listOf("OP11-067")))
    }

    @Test
    fun describesBansWithCardNames() {
        assertEquals("Reject (OP06-116) is banned and can't be played in official events.", BanList.describe(Banned("OP06-116")))
        val names = mapOf("EB05-001" to "Jewelry Bonney", "OP13-001" to "Monkey.D.Luffy")
        assertEquals("Jewelry Bonney (EB05-001) and Monkey.D.Luffy (OP13-001) are banned together and can't be in the same deck.",
            BanList.describe(BannedPair("EB05-001", "OP13-001")) { names[it] })
        assertEquals("X-1 and X-2 are banned together and can't be in the same deck.", BanList.describe(BannedPair("X-1", "X-2")))
    }

    @Test
    fun deckFormatNames() {
        assertEquals(listOf(DeckFormat.TOURNAMENT, DeckFormat.CASUAL), DeckFormat.entries)
        assertEquals("Competitive", DeckFormat.TOURNAMENT.title)
        assertEquals("Casual", DeckFormat.CASUAL.title)
    }

    @Test
    fun tournamentDecksRefuseWhatTheBanListForbidsCasualDecksAllowIt() {
        assertEquals(Banned("OP06-116"), BanList.refusal(DeckFormat.TOURNAMENT, "OP06-116", "OP01-001", emptyList()))
        assertEquals(BannedPair("OP11-040", "OP11-067"), BanList.refusal(DeckFormat.TOURNAMENT, "OP11-067", "OP11-040", emptyList()))
        assertEquals(Banned("ST10-001"), BanList.refusal(DeckFormat.TOURNAMENT, "ST10-001", null, emptyList()))
        assertNull(BanList.refusal(DeckFormat.TOURNAMENT, "OP01-004", "OP01-001", emptyList()))
        assertNull(BanList.refusal(DeckFormat.CASUAL, "OP06-116", "OP01-001", emptyList()))
        assertNull(BanList.refusal(DeckFormat.CASUAL, "ST10-001", null, emptyList()))
    }

    @Test
    fun explainsARefusal() {
        assertEquals(
            "Reject (OP06-116) is banned and can't be played in official events. Competitive decks follow the ban list: make it a Casual deck to play it anyway.",
            BanList.describeRefusal(Banned("OP06-116")),
        )
    }

    @Test
    fun onlyLetsADeckThatBreaksNoBanBecomeATournamentDeck() {
        assertNull(BanList.formatChangeRefusal(DeckFormat.CASUAL, "ST10-001", listOf("OP06-116")))
        assertNull(BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "OP01-001", listOf("OP01-004")))
        assertEquals("This deck breaks the ban list (1 problem). Remove the banned cards before making it a Competitive deck.",
            BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "OP01-001", listOf("OP06-116")))
        assertTrue(BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "ST10-001", listOf("OP06-116"))!!.contains("(2 problems)"))
    }

    @Test
    fun importsListsThatBreakTheBanListAsCasualDecks() {
        assertEquals(DeckFormat.TOURNAMENT, BanList.importFormat("OP01-001", listOf("OP01-004")))
        assertEquals(DeckFormat.CASUAL, BanList.importFormat("OP01-001", listOf("OP06-116")))
        assertEquals(DeckFormat.CASUAL, BanList.importFormat("EB05-001", listOf("OP13-001")))
    }

    @Test
    fun listsCanBeImportedAsEitherDeckTypeUnlessTheyBreakTheBanList() {
        assertNull(BanList.importRefusal(DeckFormat.TOURNAMENT, "OP01-001", listOf("OP01-004")))
        assertNull(BanList.importRefusal(DeckFormat.CASUAL, "OP01-001", listOf("OP01-004")))
        assertNull(BanList.importRefusal(DeckFormat.CASUAL, "OP01-001", listOf("OP06-116")))
        assertEquals(
            "This list breaks the ban list (1 problem), so it can only be a Casual deck.",
            BanList.importRefusal(DeckFormat.TOURNAMENT, "OP01-001", listOf("OP06-116")),
        )
    }
}
