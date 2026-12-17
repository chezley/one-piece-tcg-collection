package com.chezley.onepiecetcg.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.text.NumberFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Sync across devices (ticket #133): what a device uploads, how it merges what another device
 * changed, and what it shows before the first sync. Pure logic; the network and Room side is
 * `data/sync/SyncManager.kt`. The server (`web/worker/sync.ts`) stores documents and refuses
 * stale writes. Port of the website's `web/src/lib/sync.ts` and iOS `Sync/Sync.swift`: change
 * them together; `SyncTest`, `sync.test.ts` and `SyncTests.swift` have the same cases.
 *
 * Documents: "collection" (every owned printing), "settings" (marketplace and Quick buy's "only
 * missing"), "deck:<id>" per deck, "game:<id>" per logged game (ticket #190) and "binder" (the art picked for each
 * binder pocket, ticket #186), in the backup file's shapes ([Backup]). Each device keeps,
 * per document, the version and body it last synced (the base). Whatever differs from the base is
 * waiting to upload, so changes made offline simply upload on the next sync.
 *
 * Conflicts (another device changed the same document since the base):
 * - collection: merged per card (base + this device's change + the other device's change), so no
 *   copies are lost when two devices edit at once; without a base (first sync) the larger count of
 *   each card wins;
 * - decks: last writer wins by `updatedAt`; an edit beats a deletion (no lost decks);
 * - settings: this device wins (it wrote last); on the first sync the account's settings win;
 * - games: never edited once logged, only added or deleted, so a deletion wins (tombstone);
 * - binder art: merged per card (the pick this device changed since the base, else the other
 *   device's); without a base (first sync) the account's pick wins for cards both have.
 *
 * Older apps don't know the "binder" document: they leave it alone on the server (unreadable
 * documents they don't hold are never uploaded), so it keeps working next to them.
 */
object Sync {
    @Serializable
    data class Settings(val marketplace: String, val quickBuyOnlyMissing: Boolean = false)

    /**
     * What syncs: the device's collection, decks, settings, logged games (newest first) and binder
     * art (card ID -> printing ID, `BinderArtStore`).
     */
    data class SyncData(
        val collection: List<Backup.OwnedEntry>,
        val decks: List<Backup.DeckEntry>,
        val settings: Settings,
        val games: List<LoggedGame> = emptyList(),
        val binderArt: Map<String, String> = emptyMap(),
    )

    @Serializable
    sealed class DocBody {
        @Serializable @SerialName("collection") data class Collection(val entries: List<Backup.OwnedEntry>) : DocBody()
        @Serializable @SerialName("deck") data class Deck(val deck: Backup.DeckEntry) : DocBody()
        @Serializable @SerialName("settings") data class Prefs(val settings: Settings) : DocBody()
        @Serializable @SerialName("game") data class Game(val game: LoggedGame) : DocBody()
        @Serializable @SerialName("binder") data class BinderArt(val art: Map<String, String>) : DocBody()
    }

    /** A document as the device last synced it. [body] null: a deleted deck or game. */
    @Serializable
    data class BaseDoc(val version: Int, val body: DocBody? = null)

    /**
     * What a device remembers between syncs. [userId] is the account it last synced with;
     * [skippedCards] the cards it was sent but couldn't store (not in its catalog yet).
     */
    @Serializable
    data class State(
        val userId: String? = null,
        val docs: Map<String, BaseDoc> = emptyMap(),
        val skippedCards: List<String> = emptyList(),
        val syncedAt: Long? = null,
    )

    /** A document from the server. [body] is its JSON (null when deleted). */
    data class RemoteDoc(val id: String, val version: Int, val body: JsonElement?, val deleted: Boolean = false)

    /** One write for POST /api/sync/push. */
    data class PushChange(val id: String, val baseVersion: Int, val body: DocBody?) {
        val deleted: Boolean get() = body == null
    }

    data class PushResult(val id: String, val ok: Boolean, val version: Int? = null, val current: RemoteDoc? = null)

    const val COLLECTION_ID = "collection"
    const val SETTINGS_ID = "settings"
    const val BINDER_ID = "binder"
    private const val DECK_PREFIX = "deck:"
    fun deckDocId(deckId: String) = DECK_PREFIX + deckId
    private const val GAME_PREFIX = "game:"
    fun gameDocId(gameId: String) = GAME_PREFIX + gameId
    private val SYNCABLE_ID = Regex("^[A-Za-z0-9_-]{1,100}$")

    /**
     * IDs the server accepts in a document ID (`web/worker/sync.ts` DOC_ID). A game with any other
     * ID (only a hand-made backup has one) stays on the device.
     */
    fun isSyncableGame(game: LoggedGame) = SYNCABLE_ID.matches(game.id)

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // Normal forms
    // Every platform writes the same data a little differently (key order, `art: {}` vs none,
    // "…31Z" vs "…31.000Z"). Documents are compared and uploaded in one normal form so that such
    // differences never count as changes.

    private val isoFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /** A time as JavaScript's toISOString writes it ("2026-12-01T10:00:00.000Z"). */
    fun isoString(epochMillis: Long): String = isoFormat.format(Instant.ofEpochMilli(epochMillis))

    fun parseDate(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant().truncatedTo(ChronoUnit.MILLIS).toEpochMilli() }.getOrNull()

    /** An ISO date in toISOString form; unparsable text as is. */
    fun normalizeDate(value: String): String = parseDate(value)?.let(::isoString) ?: value

    private fun entryKey(o: Backup.OwnedEntry) = "${o.cardId}|${o.condition}|${o.printing ?: ""}" + (o.grading?.let { "|${it.key}" } ?: "")

    /** One entry per card, condition, printing and grading (copies added up, earliest date), sorted, no empty ones. */
    fun normalizeCollection(collection: List<Backup.OwnedEntry>): List<Backup.OwnedEntry> {
        val byKey = HashMap<String, Backup.OwnedEntry>()
        for (o in collection) {
            if (o.quantity <= 0) continue
            val key = entryKey(o)
            val date = normalizeDate(o.dateAdded)
            val seen = byKey[key]
            byKey[key] = if (seen != null) {
                seen.copy(quantity = seen.quantity + o.quantity, dateAdded = minOf(seen.dateAdded, date))
            } else {
                Backup.OwnedEntry(o.cardId, o.condition, o.quantity, date, o.printing?.takeIf { it.isNotEmpty() }, o.grading)
            }
        }
        return byKey.keys.sorted().map { byKey.getValue(it) }
    }

    /** The deck with no empty maps or zero counts, `format` only when casual, normal dates. */
    fun normalizeDeck(deck: Backup.DeckEntry): Backup.DeckEntry {
        val art = deck.art.orEmpty()
        val artCopies = deck.artCopies.orEmpty().filterValues { it > 0 }
        return Backup.DeckEntry(
            id = deck.id,
            name = deck.name,
            leaderId = deck.leaderId,
            cards = deck.cards.filterValues { it > 0 },
            art = art.ifEmpty { null },
            artCopies = artCopies.ifEmpty { null },
            format = if (deck.format == DeckFormat.CASUAL.raw) DeckFormat.CASUAL.raw else null,
            createdAt = normalizeDate(deck.createdAt),
            updatedAt = normalizeDate(deck.updatedAt),
        )
    }

    /** The device's data as documents, in normal form. */
    fun toDocs(data: SyncData): Map<String, DocBody> {
        val docs = linkedMapOf<String, DocBody>(
            COLLECTION_ID to DocBody.Collection(normalizeCollection(data.collection)),
            SETTINGS_ID to DocBody.Prefs(data.settings),
            BINDER_ID to DocBody.BinderArt(Binder.validArt(data.binderArt)),
        )
        for (deck in data.decks) docs[deckDocId(deck.id)] = DocBody.Deck(normalizeDeck(deck))
        for (game in data.games) if (isSyncableGame(game)) docs[gameDocId(game.id)] = DocBody.Game(GameLog.normalize(game))
        return docs
    }

    /** Whether two data sets hold the same documents. */
    fun sameData(a: SyncData, b: SyncData) = toDocs(a) == toDocs(b)

    sealed class RemoteBody {
        data class Value(val body: DocBody) : RemoteBody()
        data object Deleted : RemoteBody()
        /** Can't be read: this device's copy wins and replaces it. */
        data object Unreadable : RemoteBody()
    }

    /** Reads a document from the server, which another (maybe newer or older) app wrote. */
    fun parseRemoteBody(id: String, body: JsonElement?, deleted: Boolean): RemoteBody {
        val present = body?.takeIf { it !is JsonNull }
        if (id.startsWith(DECK_PREFIX)) {
            if (deleted || present == null) return RemoteBody.Deleted
            val deck = runCatching { json.decodeFromJsonElement(Backup.DeckEntry.serializer(), present) }.getOrNull()
            return if (deck != null && present is JsonObject && "cards" in present && deckDocId(deck.id) == id) {
                RemoteBody.Value(DocBody.Deck(normalizeDeck(deck)))
            } else RemoteBody.Unreadable
        }
        if (id.startsWith(GAME_PREFIX)) {
            if (deleted || present == null) return RemoteBody.Deleted
            val decoded = runCatching { json.decodeFromJsonElement(LoggedGame.serializer(), present) }.getOrNull()
            val game = decoded?.let { GameLog.validated(listOf(it)) }?.firstOrNull()
            return if (game != null && gameDocId(game.id) == id) RemoteBody.Value(DocBody.Game(game)) else RemoteBody.Unreadable
        }
        if (deleted || present == null) return RemoteBody.Unreadable
        return when (id) {
            COLLECTION_ID -> {
                val entries = runCatching { json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(Backup.OwnedEntry.serializer()), present) }.getOrNull()
                    ?: return RemoteBody.Unreadable
                val labels = com.chezley.onepiecetcg.data.model.CardCondition.entries.map { it.label }.toSet()
                // Like the website: a grading that isn't valid makes the document unreadable.
                if (entries.any { it.grading != null && it.grading.normalized() == null }) return RemoteBody.Unreadable
                val kept = entries
                    .map { it.copy(grading = it.grading?.normalized()) }
                    .filter { it.quantity > 0 && it.condition in labels }
                    // Only an alternate printing of this card counts; anything else is the standard art.
                    .map { it.copy(printing = BackupCodec.alternatePrinting(it.cardId, it.printing)) }
                RemoteBody.Value(DocBody.Collection(normalizeCollection(kept)))
            }
            SETTINGS_ID -> {
                val o = present as? JsonObject ?: return RemoteBody.Unreadable
                val market = (o["marketplace"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return RemoteBody.Unreadable
                val onlyMissing = (o["quickBuyOnlyMissing"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true
                RemoteBody.Value(DocBody.Prefs(Settings(market, onlyMissing)))
            }
            BINDER_ID -> {
                val o = present as? JsonObject ?: return RemoteBody.Unreadable
                val art = o.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return RemoteBody.Unreadable }
                RemoteBody.Value(DocBody.BinderArt(Binder.validArt(art)))
            }
            else -> RemoteBody.Unreadable
        }
    }

    // Merging

    /**
     * The collection after two devices changed it: per card, the base count plus both changes
     * (never below zero). Without a base (first sync), the larger count of each card.
     * The earliest date added wins.
     */
    fun mergeCollection(base: List<Backup.OwnedEntry>?, local: List<Backup.OwnedEntry>, remote: List<Backup.OwnedEntry>): List<Backup.OwnedEntry> {
        fun index(list: List<Backup.OwnedEntry>) = normalizeCollection(list).associateBy(::entryKey)
        val b = base?.let(::index)
        val l = index(local)
        val r = index(remote)
        val out = mutableListOf<Backup.OwnedEntry>()
        for (key in l.keys + r.keys) {
            val lo = l[key]
            val ro = r[key]
            val quantity = if (b != null) {
                maxOf(0, (lo?.quantity ?: 0) + (ro?.quantity ?: 0) - (b[key]?.quantity ?: 0))
            } else {
                maxOf(lo?.quantity ?: 0, ro?.quantity ?: 0)
            }
            if (quantity <= 0) continue
            val from = lo ?: ro!!
            val date = listOfNotNull(lo?.dateAdded, ro?.dateAdded).min()
            out += from.copy(quantity = quantity, dateAdded = date)
        }
        return normalizeCollection(out)
    }

    /** A deck both devices changed: the later `updatedAt` wins (the other device's on a tie); an edit beats a deletion. */
    fun mergeDeck(local: Backup.DeckEntry?, remote: Backup.DeckEntry?): Backup.DeckEntry? {
        if (local == null || remote == null) return local ?: remote
        val l = parseDate(local.updatedAt)
        val r = parseDate(remote.updatedAt)
        return if (l != null && r != null && l > r) local else remote
    }

    /** Settings both devices changed: this device's, except on the first sync (no base), where the account's win. */
    fun mergeSettings(hasBase: Boolean, local: Settings, remote: Settings) = if (hasBase) local else remote

    /**
     * Binder art both devices changed, per card: the pick this device changed since the base (a
     * cleared pick included), else the other device's. Without a base (first sync), both devices'
     * picks are kept and the account's wins for a card both picked differently.
     */
    fun mergeBinderArt(base: Map<String, String>?, local: Map<String, String>, remote: Map<String, String>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (cardId in local.keys + remote.keys) {
            val mine = local[cardId]
            val theirs = remote[cardId]
            val pick = if (base != null) (if (mine != base[cardId]) mine else theirs) else theirs ?: mine
            if (pick != null) out[cardId] = pick
        }
        return Binder.validArt(out)
    }

    /** A game both devices changed: games are never edited, so only a deletion can differ, and it wins. */
    fun mergeGame(local: LoggedGame?, remote: LoggedGame?): LoggedGame? = if (local != null && remote != null) remote else null

    private fun mergeBodies(id: String, base: BaseDoc?, local: DocBody?, remote: DocBody?): DocBody? = when {
        local is DocBody.Collection && remote is DocBody.Collection ->
            DocBody.Collection(mergeCollection((base?.body as? DocBody.Collection)?.entries, local.entries, remote.entries))
        local is DocBody.Prefs && remote is DocBody.Prefs -> DocBody.Prefs(mergeSettings(base != null, local.settings, remote.settings))
        local is DocBody.BinderArt && remote is DocBody.BinderArt ->
            DocBody.BinderArt(mergeBinderArt((base?.body as? DocBody.BinderArt)?.art, local.art, remote.art))
        id.startsWith(GAME_PREFIX) -> mergeGame((local as? DocBody.Game)?.game, (remote as? DocBody.Game)?.game)?.let { DocBody.Game(it) }
        else -> mergeDeck((local as? DocBody.Deck)?.deck, (remote as? DocBody.Deck)?.deck)?.let { DocBody.Deck(it) }
    }

    /**
     * The apps store only cards in their own catalog, so a card added on a device with a newer
     * catalog would look deleted on one with an older catalog. This puts the base's cards that
     * this device doesn't know back into its documents, so they are kept rather than deleted.
     */
    fun keepUnknownCards(localDocs: Map<String, DocBody>, base: Map<String, BaseDoc>, isKnownCard: (String) -> Boolean): Map<String, DocBody> {
        val out = localDocs.toMutableMap()
        val baseEntries = (base[COLLECTION_ID]?.body as? DocBody.Collection)?.entries
        val local = (localDocs[COLLECTION_ID] as? DocBody.Collection)?.entries
        if (baseEntries != null && local != null) {
            val unknown = baseEntries.filter { !isKnownCard(it.cardId) }
            if (unknown.isNotEmpty()) out[COLLECTION_ID] = DocBody.Collection(normalizeCollection(local.filter { isKnownCard(it.cardId) } + unknown))
        }
        for ((id, doc) in localDocs) {
            if (!id.startsWith(DECK_PREFIX)) continue
            val deck = (doc as? DocBody.Deck)?.deck ?: continue
            val baseDeck = (base[id]?.body as? DocBody.Deck)?.deck ?: continue
            val cards = deck.cards + baseDeck.cards.filterKeys { !isKnownCard(it) }
            val leader = deck.leaderId ?: baseDeck.leaderId?.takeIf { !isKnownCard(it) }
            val art = baseDeck.art.orEmpty().filterKeys { !isKnownCard(it) } + deck.art.orEmpty()
            val artCopies = baseDeck.artCopies.orEmpty().filterKeys { !isKnownCard(Printings.baseId(it)) } + deck.artCopies.orEmpty()
            out[id] = DocBody.Deck(normalizeDeck(deck.copy(leaderId = leader, cards = cards, art = art, artCopies = artCopies)))
        }
        return out
    }

    // One sync round

    data class Reconciled(
        /** What the device should hold now. */
        val data: SyncData,
        /** The new bases (documents taken from the server become the base). */
        val docs: Map<String, BaseDoc>,
        /** What to upload. */
        val pushes: List<PushChange>,
    )

    /**
     * Brings the device's data and the server's newer documents together. Documents only this
     * device changed are uploaded; documents only the server changed are taken; documents both
     * changed are merged, taken, and the merge uploaded.
     */
    fun reconcile(
        local: SyncData,
        base: Map<String, BaseDoc>,
        remote: List<RemoteDoc>,
        isKnownCard: ((String) -> Boolean)? = null,
    ): Reconciled {
        val plain = toDocs(local)
        val localDocs = if (isKnownCard != null) keepUnknownCards(plain, base, isKnownCard) else plain
        val docs = base.toMutableMap()
        val remoteById = remote.filter { it.version > (base[it.id]?.version ?: 0) }.associateBy { it.id }
        val result = HashMap<String, DocBody?>()
        val pushes = mutableListOf<PushChange>()
        val ids = (localDocs.keys + base.keys + remoteById.keys).sorted()

        for (id in ids) {
            val baseDoc = base[id]
            val mine = localDocs[id]
            val changed = mine != baseDoc?.body
            var body = mine
            var baseVersion = baseDoc?.version ?: 0
            var upload = changed
            val theirs = remoteById[id]
            if (theirs != null) {
                baseVersion = theirs.version
                when (val parsed = parseRemoteBody(id, theirs.body, theirs.deleted)) {
                    RemoteBody.Unreadable -> {
                        upload = mine != null || baseDoc != null
                        docs[id] = BaseDoc(theirs.version, baseDoc?.body)
                    }
                    RemoteBody.Deleted -> {
                        docs[id] = BaseDoc(theirs.version, null)
                        body = if (changed) mergeBodies(id, baseDoc, mine, null) else null
                        upload = body != null
                    }
                    is RemoteBody.Value -> {
                        docs[id] = BaseDoc(theirs.version, parsed.body)
                        body = if (changed) mergeBodies(id, baseDoc, mine, parsed.body) else parsed.body
                        upload = body != parsed.body
                    }
                }
            }
            result[id] = body
            if (upload && !(body == null && baseVersion == 0)) pushes += PushChange(id, baseVersion, body)
        }

        // Decks keep this device's order; new ones from the other devices go first, newest first.
        val localOrder = local.decks.map { it.id }
        val decks = result.filterKeys { it.startsWith(DECK_PREFIX) }.values.mapNotNull { (it as? DocBody.Deck)?.deck }
        val known = decks.filter { it.id in localOrder }.sortedBy { localOrder.indexOf(it.id) }
        val added = decks.filter { it.id !in localOrder }
            .sortedWith(compareByDescending<Backup.DeckEntry> { it.createdAt }.thenBy { it.id })

        return Reconciled(
            data = SyncData(
                collection = (result[COLLECTION_ID] as? DocBody.Collection)?.entries ?: emptyList(),
                decks = added + known,
                settings = (result[SETTINGS_ID] as? DocBody.Prefs)?.settings ?: local.settings,
                binderArt = (result[BINDER_ID] as? DocBody.BinderArt)?.art ?: local.binderArt,
                games = GameLog.sorted(
                    result.filterKeys { it.startsWith(GAME_PREFIX) }.values.mapNotNull { (it as? DocBody.Game)?.game } +
                        local.games.filterNot(::isSyncableGame),
                ),
            ),
            docs = docs,
            pushes = pushes,
        )
    }

    data class AfterPush(val docs: Map<String, BaseDoc>, val conflicts: List<RemoteDoc>, val retry: Boolean)

    /**
     * Records what the server said about an upload: written documents become the base; for
     * refused ones, `conflicts` holds the server's copy to merge with in the next round. A
     * document the server no longer has loses its base, so the next round creates it again.
     */
    fun applyPushResults(docs: Map<String, BaseDoc>, pushes: List<PushChange>, results: List<PushResult>): AfterPush {
        val next = docs.toMutableMap()
        val conflicts = mutableListOf<RemoteDoc>()
        var retry = false
        for (r in results) {
            val push = pushes.firstOrNull { it.id == r.id } ?: continue
            if (r.ok && r.version != null) {
                next[r.id] = BaseDoc(r.version, push.body)
            } else {
                retry = true
                if (r.current != null) conflicts += r.current else next.remove(r.id)
            }
        }
        return AfterPush(next, conflicts, retry)
    }

    /** The `known` versions for POST /api/sync/pull. */
    fun knownVersions(docs: Map<String, BaseDoc>): Map<String, Int> = docs.mapValues { it.value.version }

    // Wire format

    private fun bodyJson(body: DocBody): JsonElement = when (body) {
        is DocBody.Collection -> json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(Backup.OwnedEntry.serializer()), body.entries)
        is DocBody.Deck -> json.encodeToJsonElement(Backup.DeckEntry.serializer(), body.deck)
        is DocBody.Prefs -> json.encodeToJsonElement(Settings.serializer(), body.settings)
        is DocBody.Game -> json.encodeToJsonElement(LoggedGame.serializer(), body.game)
        is DocBody.BinderArt -> JsonObject(body.art.toSortedMap().mapValues { JsonPrimitive(it.value) })
    }

    /** The body of POST /api/sync/pull. */
    fun pullRequest(known: Map<String, Int>): String =
        buildJsonObject { put("known", JsonObject(known.mapValues { JsonPrimitive(it.value) })) }.toString()

    /** The body of POST /api/sync/push. */
    fun pushRequest(changes: List<PushChange>): String = buildJsonObject {
        put("changes", JsonArray(changes.map { c ->
            buildJsonObject {
                put("id", c.id)
                put("baseVersion", c.baseVersion)
                put("deleted", c.deleted)
                c.body?.let { put("body", bodyJson(it)) }
            }
        }))
    }.toString()

    private fun remoteDoc(element: JsonElement?): RemoteDoc? {
        val o = element as? JsonObject ?: return null
        val id = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val version = (o["version"] as? JsonPrimitive)?.intOrNull ?: return null
        return RemoteDoc(id, version, o["body"]?.takeIf { it !is JsonNull }, (o["deleted"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    /** The documents in a pull response (`{ "docs": [...] }`). */
    fun parsePull(text: String): List<RemoteDoc>? = runCatching {
        ((json.parseToJsonElement(text) as JsonObject)["docs"] as JsonArray).mapNotNull(::remoteDoc)
    }.getOrNull()

    /** The results in a push response (`{ "results": [...] }`). */
    fun parsePush(text: String): List<PushResult>? = runCatching {
        ((json.parseToJsonElement(text) as JsonObject)["results"] as JsonArray).mapNotNull { item ->
            val r = item as? JsonObject ?: return@mapNotNull null
            val id = (r["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            PushResult(id, (r["ok"] as? JsonPrimitive)?.booleanOrNull == true, (r["version"] as? JsonPrimitive)?.intOrNull, remoteDoc(r["current"]))
        }
    }.getOrNull()

    // First sync

    /** Whether there's anything to lose: any copies, deck or logged game. */
    fun hasData(data: SyncData) = data.collection.any { it.quantity > 0 } || data.decks.isNotEmpty() || data.games.isNotEmpty()

    data class Summary(val cards: Int, val decks: Int, val games: Int = 0)

    fun summarize(data: SyncData) = Summary(data.collection.sumOf { maxOf(0, it.quantity) }, data.decks.size, data.games.size)

    data class FirstSyncPreview(val device: Summary, val account: Summary, val merged: Summary)

    /** The data the account holds, from a full pull (deleted decks left out). */
    fun remoteData(remote: List<RemoteDoc>, fallbackSettings: Settings): SyncData =
        reconcile(SyncData(emptyList(), emptyList(), fallbackSettings), emptyMap(), remote).data

    /**
     * What the first sync on this device will do, to show before it happens, or null when there's
     * nothing to ask (the device or the account has no data, so nothing can be lost).
     */
    fun firstSyncPreview(local: SyncData, remote: List<RemoteDoc>): FirstSyncPreview? {
        val account = remoteData(remote, local.settings)
        if (!hasData(local) || !hasData(account)) return null
        val merged = reconcile(local, emptyMap(), remote).data
        return FirstSyncPreview(summarize(local), summarize(account), summarize(merged))
    }

    /** "12 cards and 3 decks", or "12 cards, 3 decks and 5 logged games" when there are games. */
    fun describe(s: Summary): String {
        val f = NumberFormat.getIntegerInstance(Locale.US)
        fun plural(n: Int, word: String) = "${f.format(n)} $word${if (n == 1) "" else "s"}"
        if (s.games > 0) return "${plural(s.cards, "card")}, ${plural(s.decks, "deck")} and ${plural(s.games, "logged game")}"
        return "${plural(s.cards, "card")} and ${plural(s.decks, "deck")}"
    }

    /** The explanation shown before the first sync of a device that has data, when the account has data too. */
    fun firstSyncMessage(p: FirstSyncPreview, device: String = "This device"): String =
        "$device has ${describe(p.device)}; your account has ${describe(p.account)}. " +
            "They will be merged into ${describe(p.merged)}: nothing is deleted, and for cards in both the larger count is kept. " +
            "A backup of this device’s data is saved first."

    /** "Synced just now", "Synced 5 min ago"… for the status line. */
    fun lastSyncedText(syncedAt: Long?, now: Long): String {
        if (syncedAt == null) return "Not synced yet"
        val minutes = Math.floorDiv(now - syncedAt, 60_000L)
        if (minutes < 1) return "Synced just now"
        if (minutes < 60) return "Synced $minutes min ago"
        val hours = minutes / 60
        if (hours < 24) return "Synced $hours h ago"
        return "Synced ${hours / 24} d ago"
    }
}
