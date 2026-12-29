package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.Shortcuts.PageKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Same cases as web/src/lib/shortcuts.test.ts (filterShortcutGroups, nextItemIndex, adjacentCard, copyDelta) and ShortcutsTests.swift, plus Android's key matching. */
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
            Shortcuts.groups().first { it.id == "deck" }.shortcuts.takeLast(2),
        )
    }

    @Test fun `catalog lists search and the keys of lists, card page, deck builder and binder`() {
        val groups = Shortcuts.groups()
        assertEquals(listOf("anywhere", "goto", "lists", "card", "deck", "binder"), groups.map { it.id })
        fun keys(group: String, label: String) = groups.first { it.id == group }.shortcuts.first { it.label == label }.keys
        assertEquals(listOf("Ctrl", "F"), keys("anywhere", "Search"))
        assertEquals(listOf("←", "↑", "→", "↓"), keys("lists", "Move around"))
        assertEquals(listOf("Enter"), keys("lists", "Open card"))
        assertEquals(listOf("+", "−"), keys("lists", "Add / remove a copy"))
        assertEquals(listOf("←", "→"), keys("card", "Previous / next card"))
        assertEquals(listOf("h"), keys("deck", "Test hand"))
        assertEquals(listOf("n"), keys("deck", "New hand (in Test hand)"))
        assertEquals(listOf("Home", "End"), keys("binder", "First / last page"))
    }

    @Test fun `key words are the same as the website`() {
        assertEquals(setOf("then", "to", "or"), Shortcuts.KEY_WORDS)
    }

    @Test fun `Ctrl slash shows the shortcuts and Ctrl and a number goes to a tab`() {
        assertEquals(Shortcuts.Action.ShowShortcuts, Shortcuts.match('/', ctrl = true, alt = false, meta = false))
        assertEquals(Shortcuts.Action.Tab(0), Shortcuts.match('1', ctrl = true, alt = false, meta = false))
        assertEquals(Shortcuts.Action.Tab(6), Shortcuts.match('7', ctrl = true, alt = false, meta = false))
    }

    @Test fun `Ctrl F searches`() {
        assertEquals(Shortcuts.Action.Search, Shortcuts.match('f', ctrl = true, alt = false, meta = false))
        assertNull(Shortcuts.match('f', ctrl = false, alt = false, meta = false))
        assertNull(Shortcuts.match('f', ctrl = true, alt = false, meta = true))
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

    // Page keys

    private fun pageKey(key: String, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false) = Shortcuts.pageKey(key, ctrl, alt, meta)

    @Test fun `reads the keys of the screen you are on`() {
        assertEquals(PageKey.UP, pageKey("ArrowUp"))
        assertEquals(PageKey.DOWN, pageKey("ArrowDown"))
        assertEquals(PageKey.LEFT, pageKey("ArrowLeft"))
        assertEquals(PageKey.RIGHT, pageKey("ArrowRight"))
        assertEquals(PageKey.OPEN, pageKey("Enter"))
        assertEquals(PageKey.ADD, pageKey("="))
        assertEquals(PageKey.REMOVE, pageKey("-"))
        assertEquals(PageKey.HOME, pageKey("Home"))
        assertEquals(PageKey.END, pageKey("End"))
        assertEquals(PageKey.TEST_HAND, pageKey("h"))
        assertEquals(PageKey.LEAVE, pageKey("Tab"))
        assertNull(pageKey("a"))
        assertNull(pageKey(""))
    }

    @Test fun `page keys never fire with a modifier`() {
        assertNull(pageKey("h", ctrl = true))
        assertNull(pageKey("ArrowLeft", alt = true))
        assertNull(pageKey("+", meta = true))
    }

    // Moving around a list or grid: 3 columns, 0 1 2 / 3 4 5 / 6 7.

    private fun next(current: Int, direction: PageKey, count: Int = 8, columns: Int = 3) =
        Shortcuts.nextItemIndex(count, columns, current, direction)

    @Test fun `starts at the first item when nothing is marked`() {
        assertEquals(0, next(-1, PageKey.DOWN))
        assertEquals(0, next(-1, PageKey.LEFT))
        assertEquals(0, next(8, PageKey.DOWN))
        assertEquals(-1, next(-1, PageKey.DOWN, count = 0))
    }

    @Test fun `moves by one item left and right`() {
        assertEquals(5, next(4, PageKey.RIGHT))
        assertEquals(3, next(4, PageKey.LEFT))
        assertEquals(3, next(2, PageKey.RIGHT))
        assertEquals(2, next(3, PageKey.LEFT))
    }

    @Test fun `moves by a row up and down, keeping the column`() {
        assertEquals(4, next(1, PageKey.DOWN))
        assertEquals(7, next(4, PageKey.DOWN))
        assertEquals(4, next(7, PageKey.UP))
    }

    @Test fun `goes to the nearest item of a shorter last row`() {
        assertEquals(7, next(5, PageKey.DOWN))
    }

    @Test fun `stays put at the edges`() {
        assertEquals(0, next(0, PageKey.UP))
        assertEquals(0, next(0, PageKey.LEFT))
        assertEquals(7, next(7, PageKey.RIGHT))
        assertEquals(6, next(6, PageKey.DOWN))
    }

    @Test fun `works as a plain list`() {
        assertEquals(1, next(0, PageKey.DOWN, count = 3, columns = 1))
        assertEquals(1, next(2, PageKey.UP, count = 3, columns = 1))
        assertEquals(1, next(0, PageKey.DOWN, count = 3, columns = 0))
    }

    @Test fun `steps through the list a card was opened from`() {
        val list = listOf("OP01-001", "OP01-002", "OP01-003")
        assertEquals("OP01-003", Shortcuts.adjacentCard(list, "OP01-002", 1))
        assertEquals("OP01-001", Shortcuts.adjacentCard(list, "OP01-002", -1))
        assertNull(Shortcuts.adjacentCard(list, "OP01-003", 1))
        assertNull(Shortcuts.adjacentCard(list, "OP01-001", -1))
        assertNull(Shortcuts.adjacentCard(list, "ST01-001", 1))
    }

    @Test fun `reads plus and equals as add and minus as remove`() {
        assertEquals(1, Shortcuts.copyDelta("+"))
        assertEquals(1, Shortcuts.copyDelta("="))
        assertEquals(-1, Shortcuts.copyDelta("-"))
        assertEquals(-1, Shortcuts.copyDelta("−"))
        assertNull(Shortcuts.copyDelta("a"))
    }
}
