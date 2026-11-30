package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/src/lib/playRates.test.ts and PlayRateStoreTests.swift. */
class PlayRateStoreTest {
    private val store = PlayRateStore(
        PlayRateDataset(
            leaders = mapOf(
                "L" to LeaderPlayRates(
                    decks = 10, tournamentDecks = 5, simDecks = 5,
                    cards = mapOf("a" to CardPlayRate(0.5, 2.0), "b" to CardPlayRate(0.9, 4.0), "c" to CardPlayRate(0.5, 3.0)),
                ),
            ),
        ),
    )

    @Test fun `sorts by rate, then copies, then id, unplayed last`() =
        assertEquals(listOf("b", "c", "a", "y", "z"), store.sortedByPlayRate(listOf("z", "a", "y", "c", "b"), "L"))

    @Test fun `falls back to id order for unknown leaders`() =
        assertEquals(listOf("a", "b"), store.sortedByPlayRate(listOf("b", "a"), "nope"))

    private val mixed = PlayRateStore(
        PlayRateDataset(
            leaders = mapOf(
                "A" to LeaderPlayRates(2, 2, 0, entries = 50, tournamentEntries = 2, simEntries = 48, wins = 30, losses = 10, ties = 0,
                    cards = mapOf("x" to CardPlayRate(1.0, 4.0, 1.0, null))),
                "B" to LeaderPlayRates(0, 0, 0, entries = 20, tournamentEntries = 0, simEntries = 20, wins = 5, losses = 5, ties = 0),
                "C" to LeaderPlayRates(10, 5, 5),
            ),
        ),
    )

    @Test fun `orders leaders by all appearances`() {
        assertEquals(listOf("A", "B", "C", "D"), mixed.sortedLeaders(listOf("C", "B", "D", "A")))
        assertEquals(10, mixed.appearances("C"))
        assertEquals(0, mixed.appearances("D"))
    }

    @Test fun `only offers card play rates for leaders with full decklists`() {
        assertEquals(2, mixed.cardPlayRates("A")?.decks)
        assertNull(mixed.cardPlayRates("B"))
    }

    @Test fun `computes a game win rate`() {
        assertEquals(0.75, mixed.leader("A")!!.winRate!!, 1e-9)
        assertNull(mixed.leader("C")!!.winRate)
    }

    @Test fun `parses the bundled format and survives garbage`() {
        val parsed = PlayRateStore.parse(
            """{"generatedAt":"x","windowDays":90,"from":"2026-09-01","to":"2026-11-30","sources":{"optcgsim":{"events":1,"decks":2}},
               "leaders":{"L":{"decks":1,"tournamentDecks":1,"simDecks":0,"cards":{"a":{"rate":1,"avgCopies":4,"tournamentRate":1,"simRate":null}}}}}""",
        )
        assertEquals("2026-09-01", parsed.dataset.from)
        assertEquals(1.0, parsed.playRate("a", "L")!!.rate, 0.0)
        assertEquals(PlayRateDataset.EMPTY, PlayRateStore.parse("not json").dataset)
    }
}
