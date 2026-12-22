package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Same cases as web/src/lib/shortcuts.test.ts (filterShortcutGroups) and ShortcutsTests.swift, plus Android's key matching. */
class ShortcutsTest {
    private val groups = listOf(
        ShortcutGroup("anywhere", "Anywhere", listOf(Shortcut("Show shortcuts", listOf("?")), Shortcut("Search", listOf("/")))),
        ShortcutGroup("binder", "Binder", listOf(Shortcut("Turn page", listOf("←", "→")), Shortcut("First / last page", listOf("Home", "End")))),
    )

    @Test fun `returns everything for an empty query`() {
        assertSame(groups, Shortcuts.filter(groups, "  "))
    }

    @Test fun `keeps matching shortcuts, case-insensitively, and drops empty groups`() {
        assertEquals(listOf(groups[0].copy(shortcuts = listOf(Shortcut("Search", listOf("/"))))), Shortcuts.filter(groups, "SEARCH"))
    }

    @Test fun `keeps a whole group when its title matches`() {
        assertEquals(listOf(groups[1]), Shortcuts.filter(groups, "binder"))
    }

    @Test fun `matches across groups`() {
        assertEquals(listOf(listOf("Turn page", "First / last page")), Shortcuts.filter(groups, "page").map { g -> g.shortcuts.map { it.label } })
    }

    @Test fun `returns nothing when nothing matches`() {
        assertEquals(emptyList<ShortcutGroup>(), Shortcuts.filter(groups, "zzz"))
    }

    @Test fun `tabs are in the same order as the website`() {
        assertEquals(listOf("Browse", "Decks", "Practice", "Tournaments", "Collection", "Stats", "Settings"), Shortcuts.TABS)
    }

    @Test fun `catalog lists Ctrl and a number for every tab, with the tab bar's names`() {
        val goTo = Shortcuts.groups().first { it.id == "goto" }
        assertEquals(Shortcuts.TABS, goTo.shortcuts.map { it.label })
        assertEquals(listOf("Ctrl", "1"), goTo.shortcuts.first().keys)
        assertEquals(listOf("Ctrl", "7"), goTo.shortcuts.last().keys)
        val renamed = Shortcuts.groups(listOf("A", "B")).first { it.id == "goto" }
        assertEquals(listOf("A", "B"), renamed.shortcuts.map { it.label })
    }

    @Test fun `catalog opens the sheet with Ctrl slash`() {
        assertEquals(Shortcut("Show shortcuts", listOf("Ctrl", "/")), Shortcuts.groups().first { it.id == "anywhere" }.shortcuts.first())
        assertFalse(Shortcuts.groups().any { it.current })
    }

    @Test fun `catalog lists undo and redo in the deck builder`() {
        assertEquals(
            listOf(Shortcut("Undo", listOf("Ctrl", "Z")), Shortcut("Redo", listOf("Ctrl", "Shift", "Z"))),
            Shortcuts.groups().first { it.id == "deck" }.shortcuts,
        )
    }

    @Test fun `key words are the same as the website`() {
        assertEquals(setOf("then", "to", "or"), Shortcuts.KEY_WORDS)
    }

    @Test fun `Ctrl slash shows the shortcuts and Ctrl and a number goes to a tab`() {
        assertEquals(Shortcuts.Action.ShowShortcuts, Shortcuts.match('/', ctrl = true, alt = false, meta = false))
        assertEquals(Shortcuts.Action.Tab(0), Shortcuts.match('1', ctrl = true, alt = false, meta = false))
        assertEquals(Shortcuts.Action.Tab(6), Shortcuts.match('7', ctrl = true, alt = false, meta = false))
    }

    @Test fun `other keys and modifiers are left alone`() {
        assertNull(Shortcuts.match('8', ctrl = true, alt = false, meta = false))
        assertNull(Shortcuts.match('0', ctrl = true, alt = false, meta = false))
        assertNull(Shortcuts.match('c', ctrl = true, alt = false, meta = false))
        assertNull(Shortcuts.match('1', ctrl = false, alt = false, meta = false))
        assertNull(Shortcuts.match('1', ctrl = true, alt = true, meta = false))
        assertNull(Shortcuts.match('/', ctrl = true, alt = false, meta = true))
        assertNull(Shortcuts.match(null, ctrl = true, alt = false, meta = false))
    }
}
