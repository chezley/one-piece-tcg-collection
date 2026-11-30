package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * The backup file shared with the website and the iOS app (Settings → Export /
 * Import backup): the same JSON, so a backup made on one platform restores on
 * the others. Matches `Backup` in web/src/pages/SettingsPage.tsx and
 * Persistence/Backup.swift — change them together. Dates are ISO 8601
 * strings, card conditions their display names ("Near Mint").
 */
@Serializable
data class Backup(
    val app: String = APP_ID,
    val version: String,
    val exportedAt: String,
    val collection: List<OwnedEntry>,
    val decks: List<DeckEntry>,
) {
    @Serializable
    data class OwnedEntry(val cardId: String, val condition: String, val quantity: Int, val dateAdded: String)

    @Serializable
    data class DeckEntry(
        val id: String,
        val name: String,
        val leaderId: String? = null,
        /** Card ID -> copies in the main deck. */
        val cards: Map<String, Int> = emptyMap(),
        /** Card ID -> chosen alternate-art print ID. Optional, like on the website. */
        val art: Map<String, String>? = null,
        val createdAt: String,
        val updatedAt: String,
    )

    companion object {
        const val APP_ID = "one-piece-tcg"
    }
}

class NotABackupException : IllegalArgumentException("That file isn't a One Piece TCG backup.")

object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(backup: Backup): String = json.encodeToString(Backup.serializer(), backup)

    /** @throws NotABackupException for anything that isn't a backup from one of the apps. */
    fun decode(text: String): Backup {
        val backup = runCatching { json.decodeFromString(Backup.serializer(), text) }.getOrNull()
        if (backup == null || backup.app != Backup.APP_ID) throw NotABackupException()
        return backup
    }

    /** Same format as JavaScript's toISOString / the iOS app. */
    fun formatDate(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    fun parseDate(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
}
