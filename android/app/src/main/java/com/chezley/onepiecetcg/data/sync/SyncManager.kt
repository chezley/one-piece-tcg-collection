package com.chezley.onepiecetcg.data.sync

import androidx.room.withTransaction
import com.chezley.onepiecetcg.AppSettings
import com.chezley.onepiecetcg.data.account.AccountStore
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.DeckEntity
import com.chezley.onepiecetcg.data.db.DeckEntryEntity
import com.chezley.onepiecetcg.data.db.OwnedCardEntity
import com.chezley.onepiecetcg.data.db.encodeArt
import com.chezley.onepiecetcg.data.db.encodeArtCopies
import com.chezley.onepiecetcg.data.db.toDomain
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.repository.BackupRepository
import com.chezley.onepiecetcg.data.repository.BinderArtStore
import com.chezley.onepiecetcg.data.repository.GameLogStore
import com.chezley.onepiecetcg.domain.Backup
import com.chezley.onepiecetcg.domain.BackupCodec
import com.chezley.onepiecetcg.domain.Binder
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.GameLog
import com.chezley.onepiecetcg.domain.Marketplace
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.domain.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The app's side of sync across devices (ticket #133): talks to /api/sync/… (`web/worker/sync.ts`)
 * with the signed-in session ([AccountStore]) and runs the merge logic in [Sync].
 * Port of the website's `web/src/state/sync.ts` and iOS `Sync/SyncService.swift`.
 *
 * - Syncs while signed in: after signing in, when the app comes to the front, a few seconds after
 *   every change to the collection, decks, logged games, binder art or marketplace settings ([watch], run by MainActivity).
 * - Offline first: the data on this device is always the one shown; what differs from the last
 *   sync uploads next time ([Sync] keeps the last-synced copy of each document, in `sync-state.json`).
 * - The first sync with an account asks first when both the device and the account have data
 *   (they are merged, never overwritten) and keeps a backup of the device's data (`sync-backup.json`).
 */
class SyncManager(
    private val database: AppDatabase,
    private val settings: AppSettings,
    private val account: AccountStore,
    private val backups: BackupRepository,
    private val gameLog: GameLogStore,
    private val binderArt: BinderArtStore,
    private val storage: File,
    private val appVersion: () -> String,
) {
    sealed class Status {
        /** Signed out, or accounts are off. */
        data object Off : Status()
        data object Syncing : Status()
        data object Idle : Status()
        /** No connection: changes upload when it's back. */
        data object Offline : Status()
        data class Failed(val message: String) : Status()
        /** First sync: waiting for the user to agree to merge. */
        data class Confirm(val preview: Sync.FirstSyncPreview) : Status()
    }

    data class UiState(val status: Status = Status.Off, val syncedAt: Long? = null, val hasBackup: Boolean = false)

    private val stateFile get() = File(storage, "sync-state.json")
    /** The device's data from just before its first sync with an account. */
    val backupFile: File get() = File(storage, "sync-backup.json")

    private val _ui = MutableStateFlow(UiState(syncedAt = loadState().syncedAt, hasBackup = backupFile.exists()))
    val ui: StateFlow<UiState> = _ui

    private val mutex = Mutex()
    private var again = false
    private var declined = false
    private var lastApplied: Sync.SyncData? = null

    /** Syncs after signing in and a few seconds after each change made on this device. Runs until cancelled. */
    @OptIn(FlowPreview::class)
    suspend fun watch() = coroutineScope {
        launch {
            account.state.map { it.status }.distinctUntilChanged().collect { status ->
                when (status) {
                    AccountStore.Status.SIGNED_IN -> sync()
                    AccountStore.Status.SIGNED_OUT -> _ui.update { it.copy(status = Status.Off) }
                    else -> Unit
                }
            }
        }
        launch {
            combine(
                combine(
                    database.ownedCardDao().observeAll(), database.deckDao().observeAll(),
                    settings.marketplace, settings.quickBuyOnlyMissing, gameLog.games,
                ) { _, _, _, _, _ -> Unit },
                binderArt.art,
            ) { _, _ -> Unit }
                .drop(1)
                .debounce(CHANGE_DELAY)
                .collect {
                    if (account.state.value.status != AccountStore.Status.SIGNED_IN) return@collect
                    val applied = lastApplied
                    if (applied != null && Sync.sameData(applied, snapshot())) return@collect
                    sync()
                }
        }
    }

    fun declineFirstSync() {
        declined = true
        _ui.update { it.copy(status = Status.Failed("Sync is off on this device until you merge.")) }
    }

    suspend fun syncNow() {
        declined = false
        sync()
    }

    suspend fun confirmFirstSync() {
        declined = false
        sync(confirmed = true)
    }

    suspend fun sync(confirmed: Boolean = false) {
        val userId = account.state.value.account?.user?.id ?: return
        if (!account.hasSession || (declined && !confirmed)) return
        if (!mutex.tryLock()) {
            again = true
            return
        }
        try {
            runSync(userId, confirmed)
        } finally {
            mutex.unlock()
        }
        if (again) {
            again = false
            sync()
        }
    }

    private suspend fun runSync(userId: String, confirmed: Boolean) {
        // Cards can only be stored once the catalog is there.
        val catalog = database.cardDao().getAll().map { it.id }.toSet()
        if (catalog.isEmpty()) return
        val syncedBefore = _ui.value.syncedAt
        _ui.update { it.copy(status = Status.Syncing) }
        try {
            var state = loadState()
            val first = state.userId != userId
            if (first) state = Sync.State(userId = userId)
            var docs = state.docs
            var remote = pull(Sync.knownVersions(docs))
            var local = snapshot()
            if (first) {
                val preview = Sync.firstSyncPreview(local, remote)
                if (preview != null && !confirmed) {
                    _ui.update { it.copy(status = Status.Confirm(preview)) }
                    return
                }
                if (Sync.hasData(local)) saveBackup()
            }

            for (round in 0 until MAX_ROUNDS) {
                val skipped = state.skippedCards.toSet()
                val r = Sync.reconcile(local, docs, remote) { it in catalog && it !in skipped }
                val storable = storable(r.data, catalog)
                if (!Sync.sameData(storable, local)) {
                    apply(storable, local, catalog)
                    local = snapshot()
                    lastApplied = local
                }
                docs = r.docs
                state = state.copy(docs = docs, skippedCards = unknownCards(r.data, catalog).sorted())
                saveState(state)
                if (r.pushes.isEmpty()) break
                val after = Sync.applyPushResults(docs, r.pushes, push(r.pushes))
                docs = after.docs
                remote = after.conflicts
                state = state.copy(docs = docs)
                saveState(state)
                if (!after.retry) break
            }
            val now = System.currentTimeMillis()
            saveState(state.copy(syncedAt = now))
            _ui.update { it.copy(status = Status.Idle, syncedAt = now) }
        } catch (e: AccountStore.ApiError) {
            if (e.status == 401) {
                _ui.update { it.copy(status = Status.Off) }
                account.reload()
            } else {
                val message = if (e.code == "too_large" || e.code == "too_many_docs") "Your data is too large to sync." else "Sync didn’t work. It will try again."
                _ui.update { it.copy(status = Status.Failed(message), syncedAt = syncedBefore) }
            }
        } catch (e: IOException) {
            _ui.update { it.copy(status = Status.Offline) }
        }
    }

    // Network

    private suspend fun pull(known: Map<String, Int>): List<Sync.RemoteDoc> =
        Sync.parsePull(account.authorizedRequest("POST", "/api/sync/pull", Sync.pullRequest(known)))
            ?: throw AccountStore.ApiError("failed", 0)

    private suspend fun push(changes: List<Sync.PushChange>): List<Sync.PushResult> =
        Sync.parsePush(account.authorizedRequest("POST", "/api/sync/push", Sync.pushRequest(changes)))
            ?: throw AccountStore.ApiError("failed", 0)

    // The device's data

    /** The collection, decks, logged games, synced settings and binder art on this device. */
    suspend fun snapshot(): Sync.SyncData {
        val owned = database.ownedCardDao().getAll()
        val decks = database.deckDao().getAll().map { it.toDomain() }.sortedByDescending { it.createdAt }
        return Sync.SyncData(
            collection = owned.map {
                Backup.OwnedEntry(it.card.id, it.ownedCard.condition.label, it.ownedCard.quantity, Sync.isoString(it.ownedCard.dateAdded), it.ownedCard.printing,
                                  it.ownedCard.grading)
            },
            decks = decks.map {
                Backup.DeckEntry(
                    id = it.id, name = it.name, leaderId = it.leaderId, cards = it.cards, art = it.art, artCopies = it.artCopies,
                    format = if (it.format == DeckFormat.CASUAL) DeckFormat.CASUAL.raw else null,
                    createdAt = Sync.isoString(it.createdAt), updatedAt = Sync.isoString(it.updatedAt),
                )
            },
            settings = Sync.Settings(settings.marketplace.value.name.lowercase(), settings.quickBuyOnlyMissing.value),
            games = gameLog.games.value,
            binderArt = binderArt.art.value,
        )
    }

    /** Writes what changed between [current] (the device's data) and [next]. */
    private suspend fun apply(next: Sync.SyncData, current: Sync.SyncData, catalog: Set<String>) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val collection = Sync.normalizeCollection(next.collection)
            if (collection != Sync.normalizeCollection(current.collection)) {
                database.ownedCardDao().deleteAll()
                for (item in collection) {
                    val condition = CardCondition.entries.firstOrNull { it.label == item.condition } ?: continue
                    if (item.cardId !in catalog) continue
                    database.ownedCardDao().insert(
                        OwnedCardEntity(cardId = item.cardId, quantity = item.quantity, condition = condition,
                                        dateAdded = Sync.parseDate(item.dateAdded) ?: now, printing = item.printing)
                            .withGrading(item.grading),
                    )
                }
            }
            val before = current.decks.associate { it.id to Sync.normalizeDeck(it) }
            val after = next.decks.associate { it.id to Sync.normalizeDeck(it) }
            for (id in (before.keys + after.keys).filter { before[it] != after[it] }) {
                database.deckDao().delete(id)
                val dto = after[id] ?: continue
                val created = Sync.parseDate(dto.createdAt) ?: now
                database.deckDao().insert(
                    DeckEntity(id, dto.name, dto.leaderId, encodeArt(dto.art.orEmpty()), created, Sync.parseDate(dto.updatedAt) ?: created,
                               encodeArtCopies(dto.artCopies.orEmpty()), DeckFormat.from(dto.format).raw),
                )
                database.deckDao().insertEntries(dto.cards.map { (cardId, count) -> DeckEntryEntity(id, cardId, count) })
            }
        }
        if (next.games.map(GameLog::normalize) != current.games.map(GameLog::normalize)) gameLog.replace(next.games)
        if (Binder.validArt(next.binderArt) != Binder.validArt(current.binderArt)) binderArt.replace(next.binderArt)
        if (next.settings != current.settings) {
            Marketplace.entries.firstOrNull { it.name.lowercase() == next.settings.marketplace }?.let { settings.setMarketplace(it) }
            settings.setQuickBuyOnlyMissing(next.settings.quickBuyOnlyMissing)
        }
    }

    // Files

    private fun loadState(): Sync.State =
        runCatching { Sync.json.decodeFromString(Sync.State.serializer(), stateFile.readText()) }.getOrNull() ?: Sync.State()

    private suspend fun saveState(state: Sync.State) = withContext(Dispatchers.IO) {
        storage.mkdirs()
        val tmp = File(storage, "sync-state.json.tmp")
        tmp.writeText(Sync.json.encodeToString(Sync.State.serializer(), state))
        tmp.renameTo(stateFile)
    }

    private suspend fun saveBackup() {
        val text = BackupCodec.encode(backups.makeBackup(appVersion()))
        withContext(Dispatchers.IO) {
            storage.mkdirs()
            backupFile.writeText(text)
        }
        _ui.update { it.copy(hasBackup = true) }
    }

    companion object {
        private const val CHANGE_DELAY = 2_000L
        private const val MAX_ROUNDS = 4

        /**
         * [data] as this device can store it: only cards in its catalog, and art choices only for
         * cards the deck plays (as [BackupRepository.restore] stores them).
         */
        fun storable(data: Sync.SyncData, catalog: Set<String>): Sync.SyncData {
            val labels = CardCondition.entries.map { it.label }.toSet()
            return data.copy(
                collection = data.collection.filter { it.cardId in catalog && it.condition in labels },
                decks = data.decks.map { deck ->
                    val leader = deck.leaderId?.takeIf { it in catalog }
                    val cards = deck.cards.filter { (id, n) -> id in catalog && n > 0 }
                    val plays = { id: String -> id == leader || id in cards }
                    deck.copy(
                        leaderId = leader,
                        cards = cards,
                        art = deck.art.orEmpty().filterKeys(plays),
                        artCopies = deck.artCopies.orEmpty().filter { (printing, n) -> n > 0 && plays(Printings.baseId(printing)) },
                    )
                },
            )
        }

        /** Cards in [data] this device can't store (not in its catalog). */
        fun unknownCards(data: Sync.SyncData, catalog: Set<String>): Set<String> {
            val ids = data.collection.map { it.cardId }.toMutableSet()
            for (deck in data.decks) {
                ids += deck.cards.keys
                deck.leaderId?.let { ids += it }
            }
            return ids - catalog
        }
    }
}
