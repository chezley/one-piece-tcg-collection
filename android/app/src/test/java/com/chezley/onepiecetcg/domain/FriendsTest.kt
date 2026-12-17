package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Same cases as web/src/lib/friends.test.ts and OnePieceTCGTests/FriendsTests.swift. */
class FriendsTest {
    private fun mine(
        id: String, date: String = "2026-12-01", leaderId: String = "OP01-001", opponentId: String = "OP02-001",
        friendId: String? = "friend", won: Boolean = true, wentFirst: Boolean = true, loggedAt: String = "2026-12-01T10:00:00.000Z",
    ) = LoggedGame(id = id, date = date, leaderId = leaderId, opponentId = opponentId, won = won, wentFirst = wentFirst,
        venue = "locals", loggedAt = loggedAt, friendId = friendId)

    /** The friend's log of the same game as mine(): their Leader OP02-001, they lost, went second. */
    private fun theirs(
        id: String, date: String = "2026-12-01", leaderId: String = "OP02-001", opponentId: String = "OP01-001",
        won: Boolean = false, wentFirst: Boolean = false, loggedAt: String = "2026-12-01T10:05:00.000Z",
    ) = FriendGame(id, date, leaderId, opponentId, won, wentFirst, loggedAt)

    // friend codes

    @Test fun `matches the server`() {
        // Run from android/app: web/worker/friends.ts is three folders up (friends.test.ts checks the web side).
        val server = File("../../web/worker/friends.ts").takeIf { it.exists() }?.readText()
        if (server != null) {
            assertTrue(server.contains("CODE_ALPHABET = '${Friends.CODE_ALPHABET}'"))
            assertTrue(server.contains("CODE_LENGTH = ${Friends.CODE_LENGTH}"))
            assertTrue(server.contains("MAX_NAME_LENGTH = ${Friends.MAX_FRIEND_NAME}"))
        }
        assertEquals("ABCDEFGHJKMNPQRSTUVWXYZ23456789", Friends.CODE_ALPHABET)
        assertEquals(8, Friends.CODE_LENGTH)
        assertEquals(30, Friends.MAX_FRIEND_NAME)
    }

    @Test fun `reads a code typed in any case with spaces or a dash`() {
        assertEquals("K7QM2XPA", Friends.parseCode("K7QM2XPA"))
        assertEquals("K7QM2XPA", Friends.parseCode(" k7qm-2xpa "))
        assertEquals("K7QM2XPA", Friends.parseCode("k7qm 2xpa"))
    }

    @Test fun `reads the code in an invite link`() {
        assertEquals("K7QM2XPA", Friends.parseCode("https://logposedeck.com/#/games?friend=K7QM2XPA"))
        assertEquals("K7QM2XPA", Friends.parseCode("https://logposedeck.com/friend/K7QM2XPA"))
        assertEquals("K7QM2XPA", Friends.parseCode("https://optcg-develop.chezley-1997.workers.dev/friend/k7qm-2xpa/"))
        assertEquals("K7QM2XPA", Friends.parseCode(Friends.inviteLink("K7QM2XPA")))
    }

    @Test fun `rejects wrong lengths and look-alike characters`() {
        assertNull(Friends.parseCode("K7QM2XP"))
        assertNull(Friends.parseCode("K7QM2XPAB"))
        assertNull(Friends.parseCode("K7QM2XP0"))
        assertNull(Friends.parseCode("K7QM2XPI"))
        assertNull(Friends.parseCode(""))
        assertNull(Friends.parseCode("https://logposedeck.com/#/games"))
        assertNull(Friends.parseCode("https://logposedeck.com/scan"))
        assertNull(Friends.parseCode("https://logposedeck.com/friend/"))
        assertNull(Friends.parseCode("https://example.com/K7QM2XPA"))
    }

    @Test fun `formats a code in two halves`() {
        assertEquals("K7QM-2XPA", Friends.formatCode("K7QM2XPA"))
        assertEquals("ABC", Friends.formatCode("ABC"))
    }

    @Test fun `makes invite links to My games`() {
        assertEquals("https://logposedeck.com/friend/K7QM2XPA", Friends.inviteLink("K7QM2XPA"))
        assertEquals("https://example.dev/friend/K7QM2XPA", Friends.inviteLink("K7QM2XPA", "https://example.dev"))
    }

    // names and errors

    @Test fun `names a friend without a name`() {
        assertEquals("Nami", Friends.name(Friend("a", "Nami", "")))
        assertEquals("Unnamed friend", Friends.name(Friend("a", "  ", "")))
        assertEquals("Unnamed friend", Friends.name(Friend("a", null, "")))
        assertEquals("Unnamed friend", Friends.name(null as Friend?))
    }

    @Test fun `explains error codes`() {
        assertEquals("That’s your own friend code.", Friends.errorMessage("self"))
        assertEquals("That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.", Friends.errorMessage("not_a_friend_code"))
        assertEquals("That didn’t work. Please try again.", Friends.errorMessage("whatever"))
    }

    // gamesAgainst

    @Test fun `keeps only games against that friend`() {
        val games = listOf(mine("a"), mine("b", friendId = "other"), mine("c", friendId = null))
        assertEquals(listOf("a"), Friends.gamesAgainst(games, "friend").map { it.id })
    }

    // matchGames

    @Test fun `counts a game both players logged once from my side`() {
        assertEquals(
            listOf(H2HGame("2026-12-01", "OP01-001", "OP02-001", true, true, "2026-12-01T10:00:00.000Z", H2HSource.BOTH, false)),
            Friends.matchGames(listOf(mine("a")), listOf(theirs("x"))),
        )
    }

    @Test fun `turns a game only the friend logged round to my side`() {
        assertEquals(
            listOf(H2HGame("2026-12-01", "OP01-001", "OP02-001", false, false, "2026-12-01T10:05:00.000Z", H2HSource.THEIRS, false)),
            Friends.matchGames(emptyList(), listOf(theirs("x", won = true, wentFirst = true))),
        )
    }

    @Test fun `keeps games only I logged`() {
        assertEquals(listOf(H2HSource.MINE), Friends.matchGames(listOf(mine("a")), emptyList()).map { it.source })
    }

    @Test fun `does not match games on other days or with other Leaders`() {
        val out = Friends.matchGames(listOf(mine("a")), listOf(theirs("x", date = "2026-12-02"), theirs("y", leaderId = "OP03-001")))
        assertEquals(listOf("mine", "theirs", "theirs"), out.map { it.source.name.lowercase() }.sorted())
    }

    @Test fun `pairs several games of one day in the order they were logged`() {
        val out = Friends.matchGames(
            listOf(mine("a", won = true, loggedAt = "2026-12-01T10:00:00.000Z"), mine("b", won = false, loggedAt = "2026-12-01T11:00:00.000Z")),
            listOf(theirs("x", won = false, loggedAt = "2026-12-01T10:30:00.000Z"), theirs("y", won = true, loggedAt = "2026-12-01T11:30:00.000Z")),
        )
        assertEquals(listOf(Triple(false, H2HSource.BOTH, false), Triple(true, H2HSource.BOTH, false)), out.map { Triple(it.won, it.source, it.disputed) })
    }

    @Test fun `marks a game disputed when both logged the same result`() {
        assertTrue(Friends.matchGames(listOf(mine("a", won = true)), listOf(theirs("x", won = true)))[0].disputed)
        assertTrue(Friends.matchGames(listOf(mine("a", won = false)), listOf(theirs("x", won = false)))[0].disputed)
    }

    @Test fun `lists newest first`() {
        val out = Friends.matchGames(listOf(mine("a", date = "2026-11-01"), mine("b", date = "2026-12-03")), listOf(theirs("x", date = "2026-11-15")))
        assertEquals(listOf("2026-12-03", "2026-11-15", "2026-11-01"), out.map { it.date })
    }

    // headToHead

    @Test fun `scores overall and per Leader matchup most games first leaving out disputed games`() {
        val games = Friends.matchGames(
            listOf(
                mine("a", won = true),
                mine("b", won = false, loggedAt = "2026-12-01T12:00:00.000Z"),
                mine("c", leaderId = "OP05-001", won = true, date = "2026-12-02"),
                mine("d", won = true, date = "2026-12-03"),
            ),
            listOf(theirs("x", won = true, date = "2026-12-03")),
        )
        val h = Friends.headToHead(games)
        assertEquals(MatchupSplit(3, 2), h.overall)
        assertEquals(1, h.disputed)
        assertEquals(
            listOf(H2HMatchup("OP01-001", "OP02-001", MatchupSplit(2, 1)), H2HMatchup("OP05-001", "OP02-001", MatchupSplit(1, 1))),
            h.matchups,
        )
    }

    @Test fun `is empty without games`() {
        assertEquals(HeadToHead(MatchupSplit(0, 0), 0, emptyList()), Friends.headToHead(emptyList()))
    }

    @Test fun `writes the score as my wins then theirs`() {
        assertEquals("3–1", Friends.scoreLine(MatchupSplit(4, 3)))
    }
}
