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
 * order) and OnePieceTCG/OnePieceTCG/App/Shortcuts.swift, with the same tests
 * (ShortcutsTest). Each platform lists its own key combos: here Ctrl+1 to
 * Ctrl+7 switch tabs and Ctrl+/ opens the sheet (also listed in Android's own
 * keyboard shortcuts helper, Meta+/). The website also has `g` sequences and
 * keys for card lists, which have no Android equivalent.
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
            Shortcut("Close shortcuts", listOf("Esc")),
        )),
        ShortcutGroup("goto", "Go to", tabLabels.mapIndexed { index, tab -> Shortcut(tab, listOf("Ctrl", "${index + 1}")) }),
        ShortcutGroup("deck", "Deck builder", listOf(
            Shortcut("Undo", listOf("Ctrl", "Z")),
            Shortcut("Redo", listOf("Ctrl", "Shift", "Z")),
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
        data class Tab(val index: Int) : Action
    }

    /**
     * The shortcut a key press triggers, if any: Ctrl+/ shows the sheet, Ctrl+1 to
     * Ctrl+7 go to a tab. Only with Ctrl alone (no Alt or Meta), so system and
     * text-field shortcuts are left alone. [char] is the key's character without
     * modifiers ('/', '1'…).
     */
    fun match(char: Char?, ctrl: Boolean, alt: Boolean, meta: Boolean): Action? {
        if (!ctrl || alt || meta || char == null) return null
        if (char == '/') return Action.ShowShortcuts
        val index = char.digitToIntOrNull()?.minus(1) ?: return null
        return if (index in TABS.indices) Action.Tab(index) else null
    }
}
