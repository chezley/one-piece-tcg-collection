package com.chezley.onepiecetcg.domain

/** A keyboard shortcut as the cheat sheet lists it. [keys] are key caps in order; joining words ("then", "to", "or") are shown as text. */
data class Shortcut(val label: String, val keys: List<String>)

/** A group of shortcuts in the cheat sheet; [current] is the screen you're on (listed first, highlighted). */
data class ShortcutGroup(val id: String, val title: String, val shortcuts: List<Shortcut>, val current: Boolean = false)

/**
 * Keyboard shortcuts with a hardware keyboard (tablets, Chromebooks, a phone
 * with a keyboard): the cheat sheet's catalog, its filter and the key matching.
 *
 * Port of web/src/lib/shortcuts.ts (filterShortcutGroups, KEY_WORDS, the tab
 * order, nextItemIndex, adjacentCard, copyDelta) and
 * OnePieceTCG/OnePieceTCG/App/Shortcuts.swift, with the same tests
 * (ShortcutsTest). Each platform lists its own key combos: here Ctrl+1 to
 * Ctrl+7 switch tabs, Ctrl+F searches and Ctrl+/ opens the sheet (also listed
 * in Android's own keyboard shortcuts helper, Meta+/). The website's `g`
 * sequences and j / k have no Android equivalent.
 */
object Shortcuts {
    /** Words between keys ("g then b", "1 to 7"): shown as text, not key caps. */
    val KEY_WORDS = setOf("then", "to", "or")

    /** The tabs in order (OnePieceDestination), the same as the website and iOS. */
    val TABS = listOf("Browse", "Decks", "Practice", "Tournaments", "Collection", "Stats", "Settings")

    /** Every group of the cheat sheet, with the tabs named as the app's tab bar names them. */
    fun groups(tabLabels: List<String> = TABS): List<ShortcutGroup> = listOf(
        ShortcutGroup("anywhere", "Anywhere", listOf(
            Shortcut("Show shortcuts", listOf("Ctrl", "/")),
            Shortcut("Search", listOf("Ctrl", "F")),
            Shortcut("Close shortcuts", listOf("Esc")),
        )),
        ShortcutGroup("goto", "Go to", tabLabels.mapIndexed { index, tab -> Shortcut(tab, listOf("Ctrl", "${index + 1}")) }),
        ShortcutGroup("lists", "Card lists", listOf(
            Shortcut("Move around", listOf("←", "↑", "→", "↓")),
            Shortcut("Open card", listOf("Enter")),
            Shortcut("Add / remove a copy", listOf("+", "−")),
        )),
        ShortcutGroup("card", "Card details", listOf(
            Shortcut("Previous / next card", listOf("←", "→")),
            Shortcut("Add / remove a copy", listOf("+", "−")),
        )),
        ShortcutGroup("deck", "Deck builder", listOf(
            Shortcut("Move around", listOf("←", "↑", "→", "↓")),
            Shortcut("Add / remove a copy", listOf("+", "−")),
            Shortcut("Test hand", listOf("h")),
            Shortcut("New hand (in Test hand)", listOf("n")),
            Shortcut("Undo", listOf("Ctrl", "Z")),
            Shortcut("Redo", listOf("Ctrl", "Shift", "Z")),
        )),
        ShortcutGroup("binder", "Binder", listOf(
            Shortcut("Turn page", listOf("←", "→")),
            Shortcut("First / last page", listOf("Home", "End")),
        )),
    )

    /** The groups with only the shortcuts whose label (or group title) contains the query; empty groups left out. */
    fun filter(groups: List<ShortcutGroup>, query: String): List<ShortcutGroup> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return groups
        return groups.mapNotNull { group ->
            if (group.title.lowercase().contains(q)) group
            else group.copy(shortcuts = group.shortcuts.filter { it.label.lowercase().contains(q) }).takeIf { it.shortcuts.isNotEmpty() }
        }
    }

    /** What a key press does. */
    sealed interface Action {
        data object ShowShortcuts : Action
        data object Search : Action
        data class Tab(val index: Int) : Action
    }

    /**
     * The shortcut a key press triggers, if any: Ctrl+/ shows the sheet, Ctrl+F
     * searches, Ctrl+1 to Ctrl+7 go to a tab. Only with Ctrl alone (no Alt or Meta), so system and
     * text-field shortcuts are left alone. [char] is the key's character without
     * modifiers ('/', '1'…).
     */
    fun match(char: Char?, ctrl: Boolean, alt: Boolean, meta: Boolean): Action? {
        if (!ctrl || alt || meta || char == null) return null
        if (char == '/') return Action.ShowShortcuts
        if (char.lowercaseChar() == 'f') return Action.Search
        val index = char.digitToIntOrNull()?.minus(1) ?: return null
        return if (index in TABS.indices) Action.Tab(index) else null
    }

    // Keys of the screen you're on (no modifiers, never while typing)

    /** A key the visible screen may use: card lists, the card page, the deck builder and the binder. */
    enum class PageKey {
        UP, DOWN, LEFT, RIGHT, OPEN, ADD, REMOVE, HOME, END, TEST_HAND,

        /** Tab: the system's own focus takes over, so a list drops its marked card. */
        LEAVE,
    }

    /** The page key a key press is, by the website's key names ("ArrowUp", "Enter", "+"…). */
    fun pageKey(key: String, ctrl: Boolean, alt: Boolean, meta: Boolean): PageKey? {
        if (ctrl || alt || meta) return null
        when (copyDelta(key)) {
            1 -> return PageKey.ADD
            -1 -> return PageKey.REMOVE
        }
        return when (key) {
            "ArrowUp" -> PageKey.UP
            "ArrowDown" -> PageKey.DOWN
            "ArrowLeft" -> PageKey.LEFT
            "ArrowRight" -> PageKey.RIGHT
            "Enter" -> PageKey.OPEN
            "Home" -> PageKey.HOME
            "End" -> PageKey.END
            "Tab" -> PageKey.LEAVE
            "h" -> PageKey.TEST_HAND
            else -> null
        }
    }

    /**
     * The item to mark next in a list ([columns] 1) or grid of [count] items.
     * With nothing marked ([current] -1) every direction starts at the first
     * item. Up and down keep the column (or take the last item of a shorter last
     * row); left and right move one item in order. Returns [current] at the edges
     * and for keys that aren't a direction.
     */
    fun nextItemIndex(count: Int, columns: Int, current: Int, direction: PageKey): Int {
        if (count <= 0) return -1
        if (current !in 0 until count) return 0
        val perRow = maxOf(1, columns)
        return when (direction) {
            PageKey.RIGHT -> minOf(current + 1, count - 1)
            PageKey.LEFT -> maxOf(current - 1, 0)
            PageKey.UP -> if (current >= perRow) current - perRow else current
            PageKey.DOWN -> if (current / perRow < (count - 1) / perRow) minOf(current + perRow, count - 1) else current
            else -> current
        }
    }

    /** The card before (-1) / after (1) [id] in [list], or null at either end or when [id] isn't in it. */
    fun adjacentCard(list: List<String>, id: String, delta: Int): String? {
        val index = list.indexOf(id)
        return if (index < 0) null else list.getOrNull(index + delta)
    }

    /** A key that adds (+1) or removes (-1) a copy: + or = (same key without Shift), - or −. */
    fun copyDelta(key: String): Int? = when (key) {
        "+", "=" -> 1
        "-", "−", "_" -> -1
        else -> null
    }
}
