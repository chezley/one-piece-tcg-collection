package com.chezley.onepiecetcg.domain

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * The backup file shared with the website and the iOS app (Settings → Export /
 * Import backup): the same JSON, so a backup made on one platform restores on
 * the others. Matches `Backup` in web/src/lib/backup.ts and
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
    /**
     * The art picked for each card's binder pocket (`BinderArtStore`): card ID
     * -> printing ID. Optional: left out when empty (null), and absent in
     * backups from before the binder. Older versions of the apps ignore it.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val binderArt: Map<String, String>? = null,
    /**
     * Games logged in My games (`GameLogStore`). Optional: left out when empty (null), and absent
     * in backups from before the game log. Older versions of the apps ignore it.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val games: List<LoggedGame>? = null,
) {
    @Serializable
    data class OwnedEntry(
        val cardId: String,
        val condition: String,
        val quantity: Int,
        val dateAdded: String,
        /**
         * Printing ID of alternate-art copies (`OP01-001_p1`); absent for the
         * standard art and in backups made before printings were tracked.
         * Left out of the file when null, like the website.
         */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val printing: String? = null,
        /** Set for a graded copy (a slab), Grading.kt. Older app versions ignore it. Left out when null. */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val grading: Grading? = null,
    )

    @Serializable
    data class DeckEntry(
        val id: String,
        val name: String,
        val leaderId: String? = null,
        /** Card ID -> copies in the main deck. */
        val cards: Map<String, Int> = emptyMap(),
        /** Card ID -> chosen alternate-art print ID. Optional, like on the website. */
        val art: Map<String, String>? = null,
        /** Printing ID -> copies played in an art other than the card's main art. Optional, like on the website. */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val artCopies: Map<String, Int>? = null,
        /** "casual" for a Casual deck; absent (or anything else) means a Competitive deck. Optional, like on the website. */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val format: String? = null,
        val createdAt: String,
        val updatedAt: String,
    )

    companion object {
        /** Kept from before the app was renamed LogPoseDeck: older backups and app versions rely on it. Never change it. */
        const val APP_ID = "one-piece-tcg"
    }
}

class NotABackupException : IllegalArgumentException("That file isn't a ${Legal.APP_NAME} backup.")

object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(backup: Backup): String = json.encodeToString(Backup.serializer(), backup)

    /**
     * Decodes a backup. A collection entry's `printing` is kept only when it
     * is an alternate printing of that entry's card (`OP01-001_p1` for
     * `OP01-001`); anything else means the standard art, as on the website.
     *
     * @throws NotABackupException for anything that isn't a backup from one of the apps.
     */
    fun decode(text: String): Backup {
        val backup = runCatching { json.decodeFromString(Backup.serializer(), text) }.getOrNull()
        if (backup == null || backup.app != Backup.APP_ID) throw NotABackupException()
        // Like the website: binder picks that aren't an alt art of their card are dropped.
        val binderArt = Binder.validArt(backup.binderArt.orEmpty()).ifEmpty { null }
        // Like the website: a game with the wrong shape fails the whole file.
        val games = backup.games?.let { GameLog.validated(it) ?: throw NotABackupException() }?.ifEmpty { null }
        // Like the website: a grading that isn't valid fails the whole file.
        val collection = backup.collection.map {
            it.copy(printing = alternatePrinting(it.cardId, it.printing), grading = it.grading?.let { g -> g.normalized() ?: throw NotABackupException() })
        }
        return backup.copy(
            collection = collection,
            binderArt = binderArt,
            games = games,
        )
    }

    /** [printing] if it is an alternate printing of [cardId], else null (the standard art). */
    fun alternatePrinting(cardId: String, printing: String?): String? =
        printing?.takeIf { it != cardId && Printings.baseId(it) == cardId }

    /** Same format as JavaScript's toISOString / the iOS app. */
    fun formatDate(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    fun parseDate(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
}
