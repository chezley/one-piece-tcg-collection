package com.chezley.onepiecetcg.domain

/**
 * Deck builder undo / redo: a history of what each change actually did to the
 * deck (its cards and arts before and after), not of what was asked for. An
 * add can be refused or capped by the deck rules (4 copies, 50 cards, bans,
 * rotation), so undo restores the snapshot from before the change instead of
 * replaying the inverse of the request.
 *
 * Port of web/src/lib/deckUndo.ts and
 * OnePieceTCG/OnePieceTCG/DeckBuilding/DeckUndo.swift, with the same tests
 * (DeckUndoTest).
 */
object DeckUndo {
    /** What undo restores: the deck's main-deck cards and its art choices. Build it with [snapshot] (zero counts left out). */
    data class Snapshot(
        /** Card ID -> copies. */
        val cards: Map<String, Int>,
        /** Card ID -> main printing (Deck.art). */
        val art: Map<String, String> = emptyMap(),
        /** Printing ID -> copies in a mixed art (Deck.artCopies). */
        val artCopies: Map<String, Int> = emptyMap(),
    )

    /** Undo and redo stacks, oldest first: the last entry is the next one to restore. */
    data class History(val undo: List<Snapshot> = emptyList(), val redo: List<Snapshot> = emptyList()) {
        val canUndo: Boolean get() = undo.isNotEmpty()
        val canRedo: Boolean get() = redo.isNotEmpty()
    }

    /** Steps kept; the oldest is dropped past this. */
    const val LIMIT = 100

    /** A snapshot with zero counts left out. */
    fun snapshot(cards: Map<String, Int>, art: Map<String, String> = emptyMap(), artCopies: Map<String, Int> = emptyMap()): Snapshot =
        Snapshot(cards.filterValues { it > 0 }, art, artCopies.filterValues { it > 0 })

    /**
     * The history after a change took the deck from [before] to [after]: [before]
     * goes on the undo stack and the redo stack is cleared. A change that changed
     * nothing (a refused add) leaves the history as it is.
     */
    fun record(history: History, before: Snapshot, after: Snapshot): History =
        if (before == after) history else History((history.undo + before).takeLast(LIMIT), emptyList())

    /** [restore] is the snapshot to put the deck back to. */
    data class Step(val history: History, val restore: Snapshot)

    /** Undo the last change from [current], or null with nothing to undo. [current] goes on the redo stack. */
    fun undo(history: History, current: Snapshot): Step? {
        val restore = history.undo.lastOrNull() ?: return null
        return Step(History(history.undo.dropLast(1), history.redo + current), restore)
    }

    /** Redo the last undone change from [current], or null with nothing to redo. [current] goes back on the undo stack. */
    fun redo(history: History, current: Snapshot): Step? {
        val restore = history.redo.lastOrNull() ?: return null
        return Step(History((history.undo + current).takeLast(LIMIT), history.redo.dropLast(1)), restore)
    }

    enum class KeyAction { UNDO, REDO }

    /**
     * The undo key a key press is: Ctrl+Z undoes; Ctrl+Shift+Z and Ctrl+Y redo.
     * [command] is the platform's command key (Ctrl here) held without Meta; Alt
     * makes it no shortcut. [key] is the key's character without modifiers.
     */
    fun keyAction(key: String, command: Boolean, shift: Boolean, alt: Boolean): KeyAction? {
        if (!command || alt) return null
        return when (key.lowercase()) {
            "z" -> if (shift) KeyAction.REDO else KeyAction.UNDO
            "y" -> if (shift) null else KeyAction.REDO
            else -> null
        }
    }
}
