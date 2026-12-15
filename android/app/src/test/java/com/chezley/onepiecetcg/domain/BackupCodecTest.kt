package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    /** A backup as the website writes it. */
    private val website = """
        {"app":"one-piece-tcg","version":"1.0.0","exportedAt":"2026-11-30T17:31:36.123Z",
         "collection":[{"cardId":"OP01-016","condition":"Near Mint","quantity":2,"dateAdded":"2026-11-01T10:00:00.000Z"}],
         "decks":[{"id":"6f1c7e1e-6d8b-4a4f-9d55-0f3a1d2b9c10","name":"Zoro","leaderId":"OP01-001",
                   "cards":{"OP01-016":4},"art":{"OP01-001":"OP01-001_p1"},
                   "createdAt":"2026-11-03T10:00:00.000Z","updatedAt":"2026-11-04T10:00:00Z"}]}
    """.trimIndent()

    @Test fun `decodes a website backup and round-trips`() {
        val backup = BackupCodec.decode(website)
        assertEquals("OP01-016", backup.collection.single().cardId)
        assertEquals(mapOf("OP01-001" to "OP01-001_p1"), backup.decks.single().art)
        assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup)))
    }

    /** Same case as "keeps the printing of alternate-art copies" in web/src/lib/backup.test.ts and BackupTests.swift. */
    @Test fun `keeps the printing of alternate-art copies`() {
        fun withCollection(entries: String) = website.replace(
            Regex(""""collection":\[.*?\],""", RegexOption.DOT_MATCHES_ALL), "\"collection\":[$entries],")
        val backup = BackupCodec.decode(withCollection("""
            {"cardId":"OP01-016","condition":"Near Mint","printing":"OP01-016_p1","quantity":1,"dateAdded":"2026-11-02T10:00:00.000Z"},
            {"cardId":"OP01-016","condition":"Damaged","printing":"OP01-016","quantity":1,"dateAdded":"2026-11-02T10:00:00.000Z"},
            {"cardId":"OP01-016","condition":"Lightly Played","printing":"OP01-025_p1","quantity":1,"dateAdded":"2026-11-02T10:00:00.000Z"},
            {"cardId":"OP01-016","condition":"Heavily Played","printing":null,"quantity":1,"dateAdded":"2026-11-02T10:00:00.000Z"}
        """))
        // Standard art spelled out, a printing of another card, and null: all standard art.
        assertEquals(listOf("OP01-016_p1", "-", "-", "-"), backup.collection.map { it.printing ?: "-" })
        val encoded = BackupCodec.encode(backup)
        assertEquals(backup, BackupCodec.decode(encoded))
        assertEquals(1, Regex("\"printing\"").findAll(encoded).count()) // left out for the standard art, like the website
        assertThrows(NotABackupException::class.java) {
            BackupCodec.decode(withCollection("""{"cardId":"OP01-016","condition":"Near Mint","printing":1,"quantity":1,"dateAdded":"2026-11-02T10:00:00.000Z"}"""))
        }
    }

    @Test fun `rejects other files`() {
        assertThrows(NotABackupException::class.java) { BackupCodec.decode("""{"app":"other","version":"1","exportedAt":"","collection":[],"decks":[]}""") }
        assertThrows(NotABackupException::class.java) { BackupCodec.decode("not json") }
    }

    @Test fun `dates match JavaScript toISOString`() {
        assertEquals("2026-11-30T17:31:36.123Z", BackupCodec.formatDate(BackupCodec.parseDate("2026-11-30T17:31:36.123Z")!!))
        assertEquals(BackupCodec.parseDate("2026-11-04T10:00:00.000Z"), BackupCodec.parseDate("2026-11-04T10:00:00Z"))
    }

    /** Same case as "keeps logged games…" in web/src/lib/backup.test.ts and BackupTests.swift. */
    @Test fun `keeps logged games and fails the file when one has the wrong shape`() {
        val game = """{"id":"g1","date":"2026-12-01","leaderId":"OP01-001","opponentId":"OP02-001","won":true,"wentFirst":true,"venue":"optcgsim","loggedAt":"2026-12-01T10:00:00.000Z"}"""
        fun withGames(value: String) = website.trimEnd().dropLast(1) + ",\"games\":$value}"
        assertEquals(null, BackupCodec.decode(website).games)
        val second = game.replace("\"g1\"", "\"g2\"").replace("\"optcgsim\"", "\"worlds\"").dropLast(1) + ",\"note\":\" close \"}"
        val backup = BackupCodec.decode(withGames("[$game,$second]"))
        assertEquals(listOf("g1", "g2"), backup.games?.map { it.id })
        assertEquals("other", backup.games?.get(1)?.venue)
        assertEquals("close", backup.games?.get(1)?.note)
        assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup)))
        assertEquals(null, BackupCodec.decode(withGames("null")).games)
        assertEquals(null, BackupCodec.decode(withGames("[]")).games)
        assertThrows(NotABackupException::class.java) { BackupCodec.decode(withGames("[${game.replace("\"won\":true", "\"won\":1")}]")) }
        assertThrows(NotABackupException::class.java) { BackupCodec.decode(withGames("{\"g1\":$game}")) }
        assertEquals(false, BackupCodec.encode(BackupCodec.decode(website)).contains("\"games\""))
    }
}
