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

    @Test fun `rejects other files`() {
        assertThrows(NotABackupException::class.java) { BackupCodec.decode("""{"app":"other","version":"1","exportedAt":"","collection":[],"decks":[]}""") }
        assertThrows(NotABackupException::class.java) { BackupCodec.decode("not json") }
    }

    @Test fun `dates match JavaScript toISOString`() {
        assertEquals("2026-11-30T17:31:36.123Z", BackupCodec.formatDate(BackupCodec.parseDate("2026-11-30T17:31:36.123Z")!!))
        assertEquals(BackupCodec.parseDate("2026-11-04T10:00:00.000Z"), BackupCodec.parseDate("2026-11-04T10:00:00Z"))
    }
}
