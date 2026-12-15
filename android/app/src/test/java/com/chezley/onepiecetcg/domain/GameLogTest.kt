package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.repository.GameLogStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/src/lib/gameLog.test.ts and OnePieceTCGTests/GameLogTests.swift. */
class GameLogTest {
    private fun game(
        id: String, date: String = "2026-12-01", leaderId: String = "OP01-001", deckId: String? = null,
        opponentId: String = "OP02-001", won: Boolean = true, wentFirst: Boolean = true, venue: String = "locals",
        note: String? = null, loggedAt: String = "2026-12-01T10:00:00.000Z",
    ) = LoggedGame(id, date, leaderId, deckId, opponentId, won, wentFirst, venue, note, loggedAt)

    private fun json(id: String, extra: String = "") =
        """{"id":"$id","date":"2026-12-01","leaderId":"OP01-001","opponentId":"OP02-001","won":true,"wentFirst":true,"venue":"locals","loggedAt":"2026-12-01T10:00:00.000Z"$extra}"""

    /** [json] with one field replaced (or added). */
    private fun patched(id: String, field: String, value: String) =
        json(id).replace(Regex(""""$field":(".*?"|true|false|null|\d+)"""), "\"$field\":$value")
            .let { if (it.contains("\"$field\":")) it else it.dropLast(1) + ",\"$field\":$value}" }

    // parse

    @Test fun `parse keeps valid games newest first`() {
        val games = GameLog.parse("[${patched("a", "date", "\"2026-11-01\"")},${patched("b", "date", "\"2026-12-02\"")}]")
        assertEquals(listOf("b", "a"), games?.map { it.id })
    }

    @Test fun `parse rejects the whole list when one game has the wrong shape`() {
        assertNull(GameLog.parse("[${json("a")},${patched("b", "won", "\"yes\"")}]"))
        assertNull(GameLog.parse("[${patched("a", "date", "\"1 Dec 2026\"")}]"))
        assertNull(GameLog.parse("[${patched("a", "opponentId", "\"\"")}]"))
        assertNull(GameLog.parse("[${patched("a", "note", "5")}]"))
        assertNull(GameLog.parse("""{"a":${json("a")}}"""))
        assertNull(GameLog.parse("null"))
    }

    @Test fun `parse accepts null for the optional fields`() {
        assertEquals(listOf(game("a")), GameLog.parse("[${json("a", ",\"deckId\":null,\"note\":null,\"friendId\":null")}]"))
    }

    @Test fun `parse keeps the friend a game was against and rejects one of the wrong type`() {
        assertEquals("user-2", GameLog.parse("[${json("a", ",\"friendId\":\"user-2\"")}]")?.first()?.friendId)
        assertEquals(game("a"), GameLog.parse("[${json("a", ",\"friendId\":\"\"")}]")?.first())
        assertNull(GameLog.parse("[${json("a", ",\"friendId\":7")}]"))
    }

    @Test fun `parse keeps the first of two games with the same id`() {
        assertEquals(listOf(game("a", won = true)), GameLog.parse("[${json("a")},${patched("a", "won", "false")}]"))
    }

    @Test fun `parse reads an unknown venue as other`() {
        assertEquals("other", GameLog.parse("[${patched("a", "venue", "\"worlds\"")}]")?.first()?.venue)
    }

    // normalize

    @Test fun `normalize drops empty notes and decks, trims and cuts long notes`() {
        assertEquals(game("a"), GameLog.normalize(game("a", deckId = "", note = "   ")))
        assertEquals("close one", GameLog.normalize(game("a", note = "  close one ")).note)
        assertEquals(GameLog.MAX_NOTE_LENGTH, GameLog.normalize(game("a", note = "x".repeat(600))).note?.length)
    }

    // sort

    @Test fun `sort orders by date, then logged time, then id`() {
        val sorted = GameLog.sorted(listOf(
            game("c", date = "2026-12-01", loggedAt = "2026-12-01T09:00:00.000Z"),
            game("b", date = "2026-12-01", loggedAt = "2026-12-01T11:00:00.000Z"),
            game("a", date = "2026-12-01", loggedAt = "2026-12-01T09:00:00.000Z"),
            game("d", date = "2026-12-03"),
        ))
        assertEquals(listOf("d", "b", "a", "c"), sorted.map { it.id })
    }

    // filter

    @Test fun `filter by deck and by date range, both ends included`() {
        val games = listOf(game("a", deckId = "d1", date = "2026-11-30"), game("b", deckId = "d2", date = "2026-12-01"), game("c", date = "2026-12-05"))
        assertEquals(listOf("a"), GameLog.filter(games, deckId = "d1").map { it.id })
        assertEquals(listOf("b", "c"), GameLog.filter(games, from = "2026-12-01").map { it.id })
        assertEquals(listOf("a", "b"), GameLog.filter(games, to = "2026-12-01").map { it.id })
        assertEquals(listOf("b"), GameLog.filter(games, from = "2026-12-01", to = "2026-12-01").map { it.id })
        assertEquals(3, GameLog.filter(games).size)
    }

    // date ranges

    @Test fun `adds days across months and years`() {
        assertEquals("2026-11-15", GameLog.addDays("2026-12-14", -29))
        assertEquals("2025-12-31", GameLog.addDays("2026-01-01", -1))
        assertEquals("2024-02-29", GameLog.addDays("2024-02-28", 1))
    }

    @Test fun `starts each range on the right day`() {
        assertNull(GameLog.rangeStart(DateRange.ALL, "2026-12-14"))
        assertEquals("2026-11-15", GameLog.rangeStart(DateRange.LAST_30, "2026-12-14"))
        assertEquals("2026-09-16", GameLog.rangeStart(DateRange.LAST_90, "2026-12-14"))
        assertEquals("2026-11-16", GameLog.rangeStart(DateRange.SET, "2026-12-14", "2026-11-16"))
        assertNull(GameLog.rangeStart(DateRange.SET, "2026-12-14", ""))
        assertNull(GameLog.rangeStart(DateRange.SET, "2026-12-14", null))
    }

    // record

    @Test fun `record counts wins overall and by turn order`() {
        val r = GameLog.record(listOf(game("a", won = true, wentFirst = true), game("b", won = false, wentFirst = true), game("c", won = true, wentFirst = false)))
        assertEquals(MatchupSplit(3, 2), r.overall)
        assertEquals(MatchupSplit(2, 1), r.first)
        assertEquals(MatchupSplit(1, 1), r.second)
        assertEquals(0.5, r.first.winRate!!, 1e-9)
    }

    @Test fun `record has no win rate without games`() {
        assertNull(GameLog.record(emptyList()).overall.winRate)
    }

    // verdict

    private val meta = MatchupSplit(100, 50)

    @Test fun `verdict compares once both samples are big enough`() {
        assertEquals(Verdict.BETTER, GameLog.verdict(MatchupSplit(10, 6), meta)) // +10 points exactly
        assertEquals(Verdict.WORSE, GameLog.verdict(MatchupSplit(10, 4), meta))
        assertEquals(Verdict.EVEN, GameLog.verdict(MatchupSplit(10, 5), meta))
        assertEquals(Verdict.EVEN, GameLog.verdict(MatchupSplit(20, 11), meta)) // +5 points
    }

    @Test fun `verdict says nothing about small samples or missing meta data`() {
        assertNull(GameLog.verdict(MatchupSplit(2, 2), meta))
        assertNull(GameLog.verdict(MatchupSplit(10, 10), MatchupSplit(9, 0)))
        assertNull(GameLog.verdict(MatchupSplit(10, 10), null))
        assertNull(GameLog.verdict(MatchupSplit(0, 0), meta))
    }

    // myMatchups

    private val dataset = PlayRateDataset(
        matchups = mapOf("OP01-001" to mapOf("OP02-001" to MatchupRecord(40, 20), "OP03-001" to MatchupRecord(5, 1))),
    )

    @Test fun `my matchups groups by own and opposing leader, most games first, with the meta`() {
        val rows = GameLog.myMatchups(listOf(
            game("a", opponentId = "OP02-001", won = true),
            game("b", opponentId = "OP02-001", won = true),
            game("c", opponentId = "OP02-001", won = true, wentFirst = false),
            game("d", opponentId = "OP03-001", won = false),
            game("e", leaderId = "OP05-001", opponentId = "OP02-001", won = false),
        ), dataset)
        assertEquals(listOf("OP01-001>OP02-001", "OP01-001>OP03-001", "OP05-001>OP02-001"), rows.map { "${it.leaderId}>${it.opponentId}" })
        assertEquals(MatchupSplit(3, 3), rows[0].record.overall)
        assertEquals(MatchupSplit(1, 1), rows[0].record.second)
        assertEquals(MatchupSplit(40, 20), rows[0].meta)
        assertEquals(Verdict.BETTER, rows[0].verdict)
        assertEquals(MatchupSplit(5, 1), rows[1].meta)
        assertNull(rows[1].verdict) // one game, and only 5 meta games
        assertNull(rows[2].meta)
        assertNull(rows[2].verdict)
    }

    @Test fun `my matchups is empty without games`() {
        assertEquals(emptyList<MyMatchupRow>(), GameLog.myMatchups(emptyList(), dataset))
    }

    // lastLogged

    @Test fun `last logged finds the game logged last, whatever its date`() {
        val games = listOf(game("a", date = "2026-12-05", loggedAt = "2026-12-05T10:00:00.000Z"), game("b", date = "2026-11-01", loggedAt = "2026-12-06T10:00:00.000Z"))
        assertEquals("b", GameLog.lastLogged(games)?.id)
        assertNull(GameLog.lastLogged(emptyList()))
    }

    // GameLogStore (Android only: how the games are kept)

    @Test fun `store logs, normalizes and deletes games`() {
        val store = GameLogStore()
        store.log("2026-12-01", "OP01-001", null, "OP02-001", won = true, wentFirst = false, venue = Venue.OPTCGSIM, note = " gg ", now = 0)
        assertEquals(listOf("gg"), store.games.value.map { it.note })
        assertEquals("optcgsim", store.games.value.single().venue)
        assertEquals("1970-01-01T00:00:00Z", store.games.value.single().loggedAt)
        store.delete(store.games.value.single().id)
        assertEquals(emptyList<LoggedGame>(), store.games.value)
    }

    @Test fun `encodes without empty optional fields, like the website`() {
        val text = GameLog.encode(listOf(game("a")))
        assertEquals(false, text.contains("deckId") || text.contains("note"))
        assertEquals(listOf(game("a")), GameLog.parse(text))
    }

    // decks in Log a game

    @Test fun `offers only complete decks a Leader and 50 cards`() {
        assertEquals(true, GameLog.isLoggable("OP01-001", 50))
        assertEquals(false, GameLog.isLoggable("OP01-001", 49))
        assertEquals(false, GameLog.isLoggable("OP01-001", 51))
        assertEquals(false, GameLog.isLoggable(null, 50))
    }

    @Test fun `says whether a deck is Competitive or Casual`() {
        assertEquals("Red Zoro (Competitive)", GameLog.deckChoiceLabel("Red Zoro", DeckFormat.TOURNAMENT))
        assertEquals("Fun Uta (Casual)", GameLog.deckChoiceLabel("Fun Uta", DeckFormat.CASUAL))
    }
}
