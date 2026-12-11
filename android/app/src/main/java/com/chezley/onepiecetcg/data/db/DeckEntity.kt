package com.chezley.onepiecetcg.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.DeckFormat
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * A user-built deck (schema version 2). Cards are referenced by catalog ID
 * without a foreign key, like on iOS, so decks survive catalog re-seeding.
 */
@Entity(tableName = "decks")
data class DeckEntity(
    /** UUID string, the same IDs the website and the iOS app use (shared backups). */
    @PrimaryKey val id: String,
    val name: String,
    val leaderId: String?,
    /** Alternate art chosen per card, as a JSON object (card ID -> print ID). */
    @ColumnInfo(defaultValue = "{}") val art: String = "{}",
    val createdAt: Long,
    val updatedAt: Long,
    /** Copies per alt art when a deck mixes arts (printing ID -> copies), as a JSON object. Schema v4. */
    @ColumnInfo(defaultValue = "{}") val artCopies: String = "{}",
    /** "tournament" (Competitive) or "casual": the Decks tab it's in ([DeckFormat]). Schema v5. */
    @ColumnInfo(defaultValue = "tournament") val format: String = "tournament",
)

/** `quantity` copies of one card in a deck's main deck. */
@Entity(
    tableName = "deck_entries",
    primaryKeys = ["deckId", "cardId"],
    foreignKeys = [
        ForeignKey(entity = DeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("deckId")],
)
data class DeckEntryEntity(
    val deckId: String,
    val cardId: String,
    val quantity: Int,
)

data class DeckWithEntries(
    @Embedded val deck: DeckEntity,
    @Relation(parentColumn = "id", entityColumn = "deckId") val entries: List<DeckEntryEntity>,
)

private val artJson = Json { ignoreUnknownKeys = true }
private val artSerializer = MapSerializer(String.serializer(), String.serializer())

private val copiesSerializer = MapSerializer(String.serializer(), Int.serializer())

internal fun encodeArtCopies(copies: Map<String, Int>): String = artJson.encodeToString(copiesSerializer, copies)
internal fun decodeArtCopies(text: String): Map<String, Int> =
    runCatching { artJson.decodeFromString(copiesSerializer, text) }.getOrDefault(emptyMap())

internal fun encodeArt(art: Map<String, String>): String = artJson.encodeToString(artSerializer, art)
internal fun decodeArt(text: String): Map<String, String> =
    runCatching { artJson.decodeFromString(artSerializer, text) }.getOrDefault(emptyMap())

fun DeckWithEntries.toDomain(): Deck = Deck(
    id = deck.id,
    name = deck.name,
    leaderId = deck.leaderId,
    cards = entries.filter { it.quantity > 0 }.associate { it.cardId to it.quantity },
    art = decodeArt(deck.art),
    createdAt = deck.createdAt,
    updatedAt = deck.updatedAt,
    artCopies = decodeArtCopies(deck.artCopies),
    format = DeckFormat.from(deck.format),
)
