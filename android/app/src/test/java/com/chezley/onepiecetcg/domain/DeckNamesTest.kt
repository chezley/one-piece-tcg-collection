package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/deckNames.test.ts and OnePieceTCGTests/DeckNamesTests.swift. */
class DeckNamesTest {
    private val decks = listOf(
        DeckNames.Named("1", "Red Zoro"),
        DeckNames.Named("2", "Red Zoro (2)"),
        DeckNames.Named("3", "Blue  Doffy "),
    )

    @Test fun `cleans spaces`() {
        assertEquals("Red Zoro", DeckNames.clean("  Red   Zoro "))
    }

    @Test fun `compares without case and extra spaces`() {
        assertTrue(DeckNames.isTaken(decks, "red zoro"))
        assertTrue(DeckNames.isTaken(decks, "Blue Doffy"))
        assertFalse(DeckNames.isTaken(decks, "Green Uta"))
    }

    @Test fun `ignores the deck being renamed`() {
        assertFalse(DeckNames.isTaken(decks, "Red Zoro", "1"))
        assertTrue(DeckNames.isTaken(decks, "Red Zoro", "3"))
    }

    @Test fun `numbers a taken name`() {
        assertEquals("Red Zoro (3)", DeckNames.unique(decks, "Red Zoro"))
        assertEquals("Blue Doffy (2)", DeckNames.unique(decks, "Blue Doffy"))
        assertEquals("Green Uta", DeckNames.unique(decks, " Green  Uta "))
        assertEquals("Deck", DeckNames.unique(emptyList(), "   "))
    }

    @Test fun `explains why a name is refused`() {
        assertEquals("Give the deck a name.", DeckNames.error(decks, "  "))
        assertEquals("You already have a deck called “RED ZORO”. Pick another name.", DeckNames.error(decks, "RED ZORO"))
        assertNull(DeckNames.error(decks, "Red Zoro", "1"))
        assertNull(DeckNames.error(decks, "Green Uta"))
    }
}
