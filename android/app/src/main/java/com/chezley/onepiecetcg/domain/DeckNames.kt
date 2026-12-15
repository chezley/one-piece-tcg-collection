package com.chezley.onepiecetcg.domain

/*
 * Deck names are unique (owner request, 2026-12-15, with ticket #191): a new deck named after
 * its Leader, or an imported one, gets " (2)", " (3)"… when the name is taken; renaming to a
 * name another deck has is refused. Names compare without case and extra spaces.
 * Port of web/src/lib/deckNames.ts ↔ iOS DeckBuilding/DeckNames.swift. Change them together;
 * DeckNamesTest mirrors deckNames.test.ts and DeckNamesTests.swift.
 *
 * Decks that already share a name (saved before this rule, or synced from two devices) keep it
 * until one is renamed.
 */
object DeckNames {
    /** A deck as far as names go: its ID and name. */
    data class Named(val id: String, val name: String)

    /** Spaces trimmed and runs of spaces made one. */
    fun clean(name: String): String = name.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun key(name: String) = clean(name).lowercase()

    /** Whether another deck (not [exceptId]) already has this name. */
    fun isTaken(decks: List<Named>, name: String, exceptId: String? = null): Boolean {
        val k = key(name)
        return decks.any { it.id != exceptId && key(it.name) == k }
    }

    /** [name], or the first of "name (2)", "name (3)"… no deck has yet. */
    fun unique(decks: List<Named>, name: String): String {
        val base = clean(name).ifEmpty { "Deck" }
        if (!isTaken(decks, base)) return base
        var n = 2
        while (isTaken(decks, "$base ($n)")) n++
        return "$base ($n)"
    }

    /** Why a deck can't be given this name (null: it can). */
    fun error(decks: List<Named>, name: String, exceptId: String? = null): String? {
        val cleaned = clean(name)
        if (cleaned.isEmpty()) return "Give the deck a name."
        if (isTaken(decks, cleaned, exceptId)) return "You already have a deck called “$cleaned”. Pick another name."
        return null
    }
}
