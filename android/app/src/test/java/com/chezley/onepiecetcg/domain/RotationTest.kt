package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.BanViolation.Banned
import com.chezley.onepiecetcg.domain.BanViolation.Rotated
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Same cases as iOS RotationTests and web/src/lib/rotation.test.ts. */
class RotationTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private val today = day(2026, 12, 10)

    @Before
    fun setUp() = Rotation.setCardBlocks(
        mapOf(
            "OP01-001" to 1, // Roronoa Zoro
            "OP01-004" to 1,
            "OP01-016" to 1, // Super Parallel Rare: always legal
            "OP01-039" to 1, // Bandai counts it as block 4
            "OP03-040" to 1, // also banned
            "OP05-001" to 2,
            "OP06-116" to 2, // banned
        ),
    )

    @After
    fun tearDown() = Rotation.setCardBlocks(emptyMap())

    @Test
    fun movesTheOldestLegalBlockUpEveryAprilFrom2026() {
        assertEquals(1, Rotation.firstLegalBlock(day(2026, 3, 31)))
        assertEquals(2, Rotation.firstLegalBlock(day(2026, 4, 1)))
        assertEquals(2, Rotation.firstLegalBlock(day(2026, 12, 10)))
        assertEquals(2, Rotation.firstLegalBlock(day(2027, 3, 31)))
        assertEquals(3, Rotation.firstLegalBlock(day(2027, 4, 1)))
        assertEquals(1, Rotation.firstLegalBlock(day(2020, 6, 1)))
    }

    @Test
    fun namesTheDayABlockLeavesStandard() {
        assertEquals("April 1, 2026", Rotation.rotationDate(1))
        assertEquals("April 1, 2027", Rotation.rotationDate(2))
    }

    @Test
    fun usesBandaisFixedBlocksAndSuperParallelRaresOverThePrintedBlock() {
        assertEquals(1, Rotation.standardBlock("OP01-001"))
        assertEquals(4, Rotation.standardBlock("OP01-039"))
        assertNull(Rotation.standardBlock("OP01-016"))
        assertNull(Rotation.standardBlock("OP99-001"))
    }

    @Test
    fun knowsWhichCardsHaveRotatedOut() {
        assertTrue(Rotation.isRotatedOut("OP01-001", today))
        assertFalse(Rotation.isRotatedOut("OP05-001", today))
        assertFalse(Rotation.isRotatedOut("OP01-039", today))
        assertFalse(Rotation.isRotatedOut("OP01-016", today))
        assertFalse(Rotation.isRotatedOut("OP99-001", today))
        assertFalse(Rotation.isRotatedOut("OP01-001", day(2026, 3, 31)))
        assertTrue(Rotation.isRotatedOut("OP05-001", day(2027, 4, 1)))
        assertFalse(Rotation.isRotatedOut("OP01-039", day(2029, 3, 31)))
        assertTrue(Rotation.isRotatedOut("OP01-039", day(2029, 4, 1)))
    }

    @Test
    fun flagsRotatedOutCardsAfterBansLeaderFirstAndABannedCardOnlyAsBanned() {
        assertEquals(
            listOf(Banned("OP03-040"), Banned("OP06-116"), Rotated("OP01-001", 1), Rotated("OP01-004", 1)),
            BanList.violations("OP01-001", listOf("OP06-116", "OP05-001", "OP01-004", "OP03-040", "OP01-016"), today),
        )
        assertEquals(emptyList<BanViolation>(), BanList.violations("OP05-001", listOf("OP01-039", "OP01-016"), today))
        assertEquals(emptyList<BanViolation>(), BanList.violations("OP01-001", listOf("OP01-004"), day(2026, 3, 31)))
    }

    @Test
    fun tournamentDecksRefuseRotatedOutCardsCasualDecksAllowThem() {
        assertEquals(listOf(Rotated("OP01-004", 1)), BanList.bansAdded("OP01-004", "OP05-001", emptyList(), today))
        assertEquals(emptyList<BanViolation>(), BanList.bansAdded("OP01-004", "OP05-001", listOf("OP01-004"), today))
        assertEquals(Rotated("OP01-004", 1), BanList.refusal(DeckFormat.TOURNAMENT, "OP01-004", "OP05-001", emptyList(), today))
        assertEquals(Rotated("OP01-001", 1), BanList.refusal(DeckFormat.TOURNAMENT, "OP01-001", null, emptyList(), today))
        assertNull(BanList.refusal(DeckFormat.CASUAL, "OP01-004", "OP05-001", emptyList(), today))
    }

    @Test
    fun describesRotatedOutCards() {
        val v = Rotated("OP01-001", 1)
        assertEquals("Roronoa Zoro (OP01-001) is a block 1 card and left Standard on April 1, 2026.", BanList.describe(v) { "Roronoa Zoro" })
        assertEquals("OP01-001 is a block 1 card and left Standard on April 1, 2026.", BanList.describe(v))
        assertEquals(
            "OP01-001 is a block 1 card and left Standard on April 1, 2026. Competitive decks follow Standard rotation: make it a Casual deck to play it anyway.",
            BanList.describeRefusal(v),
        )
    }

    @Test
    fun labelsAListOfProblems() {
        assertNull(BanList.violationLabel(emptyList()))
        assertEquals("Rotated out", BanList.violationLabel(listOf(Rotated("OP01-001", 1))))
        assertEquals("Banned", BanList.violationLabel(listOf(Rotated("OP01-001", 1), Banned("OP06-116"))))
    }

    @Test
    fun onlyLetsAStandardLegalDeckBecomeATournamentDeck() {
        assertEquals(
            "This deck breaks Standard rotation (2 problems). Remove the rotated-out cards before making it a Competitive deck.",
            BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "OP01-001", listOf("OP01-004"), today),
        )
        assertEquals(
            "This deck breaks the ban list and Standard rotation (2 problems). Remove the banned and rotated-out cards before making it a Competitive deck.",
            BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "OP05-001", listOf("OP06-116", "OP01-004"), today),
        )
        assertEquals(
            "This deck breaks the ban list (1 problem). Remove the banned cards before making it a Competitive deck.",
            BanList.formatChangeRefusal(DeckFormat.TOURNAMENT, "OP05-001", listOf("OP06-116"), today),
        )
        assertNull(BanList.formatChangeRefusal(DeckFormat.CASUAL, "OP01-001", listOf("OP01-004"), today))
    }

    @Test
    fun importsListsWithRotatedOutCardsAsCasualDecks() {
        assertEquals(DeckFormat.CASUAL, BanList.importFormat("OP05-001", listOf("OP01-004"), today))
        assertEquals(DeckFormat.TOURNAMENT, BanList.importFormat("OP05-001", listOf("OP01-039"), today))
        assertEquals(
            "This list breaks Standard rotation (1 problem), so it can only be a Casual deck.",
            BanList.importRefusal(DeckFormat.TOURNAMENT, "OP05-001", listOf("OP01-004"), today),
        )
        assertNull(BanList.importRefusal(DeckFormat.CASUAL, "OP05-001", listOf("OP01-004"), today))
    }
}
