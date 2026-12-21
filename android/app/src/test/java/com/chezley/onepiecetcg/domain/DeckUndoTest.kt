package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.DeckUndo.History
import com.chezley.onepiecetcg.domain.DeckUndo.KeyAction
import com.chezley.onepiecetcg.domain.DeckUndo.snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/deckUndo.test.ts and OnePieceTCG/OnePieceTCGTests/DeckUndoTests.swift. */
class DeckUndoTest {
    private val empty = snapshot(emptyMap())
    private val one = snapshot(mapOf("OP01-016" to 1))
    private val four = snapshot(mapOf("OP01-016" to 4))

    @Test fun `snapshot leaves out zero counts`() {
        assertEquals(snapshot(mapOf("OP01-016" to 2)), snapshot(mapOf("OP01-016" to 2, "OP01-017" to 0)))
        assertEquals(
            DeckUndo.Snapshot(emptyMap(), mapOf("OP01-016" to "OP01-016_p1"), mapOf("OP01-016_p2" to 1)),
            snapshot(emptyMap(), mapOf("OP01-016" to "OP01-016_p1"), mapOf("OP01-016_p2" to 1, "OP01-016" to 0)),
        )
    }

    @Test fun `same snapshot compares cards, art and mixed arts`() {
        assertEquals(snapshot(mapOf("a" to 1, "b" to 2)), snapshot(mapOf("b" to 2, "a" to 1)))
        assertNotEquals(one, four)
        assertNotEquals(one, snapshot(mapOf("OP01-017" to 1)))
        assertNotEquals(one, snapshot(mapOf("OP01-016" to 1), mapOf("OP01-016" to "OP01-016_p1")))
        assertNotEquals(one, snapshot(mapOf("OP01-016" to 1), artCopies = mapOf("OP01-016_p1" to 1)))
    }

    @Test fun `starts with nothing to undo or redo`() {
        val h = History()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertNull(DeckUndo.undo(h, empty))
        assertNull(DeckUndo.redo(h, empty))
    }

    @Test fun `records what changed, and ignores a change that changed nothing`() {
        val h = DeckUndo.record(History(), empty, one)
        assertEquals(listOf(empty), h.undo)
        assertSame(h, DeckUndo.record(h, one, snapshot(mapOf("OP01-016" to 1))))
    }

    @Test fun `undoes to the snapshot before the change, even when the add was capped`() {
        // "+4" with 3 copies in the deck only adds 1: undo goes back to 3, not to −1.
        val three = snapshot(mapOf("OP01-016" to 3))
        val step = DeckUndo.undo(DeckUndo.record(History(), three, four), four)!!
        assertEquals(three, step.restore)
        assertFalse(step.history.canUndo)
        assertTrue(step.history.canRedo)
    }

    @Test fun `undo and redo walk back and forth`() {
        val h = DeckUndo.record(DeckUndo.record(History(), empty, one), one, four)
        val u1 = DeckUndo.undo(h, four)!!
        assertEquals(one, u1.restore)
        val u2 = DeckUndo.undo(u1.history, one)!!
        assertEquals(empty, u2.restore)
        assertNull(DeckUndo.undo(u2.history, empty))
        val r1 = DeckUndo.redo(u2.history, empty)!!
        assertEquals(one, r1.restore)
        val r2 = DeckUndo.redo(r1.history, one)!!
        assertEquals(four, r2.restore)
        assertNull(DeckUndo.redo(r2.history, four))
        assertEquals(History(listOf(empty, one), emptyList()), r2.history)
    }

    @Test fun `a new change after undo clears redo`() {
        val u = DeckUndo.undo(DeckUndo.record(History(), empty, one), one)!!
        assertEquals(History(listOf(empty), emptyList()), DeckUndo.record(u.history, empty, four))
    }

    @Test fun `records art changes`() {
        val art = snapshot(mapOf("OP01-016" to 1), mapOf("OP01-016" to "OP01-016_p1"))
        assertEquals(one, DeckUndo.undo(DeckUndo.record(History(), one, art), art)!!.restore)
    }

    @Test fun `keeps the last steps up to the limit`() {
        var h = History()
        repeat(DeckUndo.LIMIT + 5) { i -> h = DeckUndo.record(h, snapshot(mapOf("a" to i + 1000)), snapshot(mapOf("a" to i + 1001))) }
        assertEquals(DeckUndo.LIMIT, h.undo.size)
        assertEquals(snapshot(mapOf("a" to 1005)), h.undo.first())
    }

    @Test fun `Z undoes, Shift Z and Y redo`() {
        assertEquals(KeyAction.UNDO, DeckUndo.keyAction("z", command = true, shift = false, alt = false))
        assertEquals(KeyAction.REDO, DeckUndo.keyAction("Z", command = true, shift = true, alt = false))
        assertEquals(KeyAction.REDO, DeckUndo.keyAction("y", command = true, shift = false, alt = false))
    }

    @Test fun `needs the command key, without Alt`() {
        assertNull(DeckUndo.keyAction("z", command = false, shift = false, alt = false))
        assertNull(DeckUndo.keyAction("z", command = true, shift = false, alt = true))
        assertNull(DeckUndo.keyAction("y", command = true, shift = true, alt = false))
        assertNull(DeckUndo.keyAction("x", command = true, shift = false, alt = false))
    }
}
