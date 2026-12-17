package com.chezley.onepiecetcg

import android.content.Context
import com.chezley.onepiecetcg.data.account.AccountStore
import com.chezley.onepiecetcg.data.account.FriendsClient
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.repository.BackupRepository
import com.chezley.onepiecetcg.data.repository.BinderArtStore
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.data.repository.DeckRepository
import com.chezley.onepiecetcg.data.repository.GameLogStore
import com.chezley.onepiecetcg.data.repository.RoomCardRepository
import com.chezley.onepiecetcg.data.remote.RemoteData
import com.chezley.onepiecetcg.data.sync.SyncManager
import com.chezley.onepiecetcg.domain.PlayRateStore
import com.chezley.onepiecetcg.domain.PriceHistoryStore
import com.chezley.onepiecetcg.domain.PriceStore
import com.chezley.onepiecetcg.domain.SpoilerStore
import com.chezley.onepiecetcg.domain.TournamentStore

/** App-wide singletons: the database, repositories, bundled play rates and settings. */
class AppGraph private constructor(context: Context) {
    val database: AppDatabase = AppDatabase.getInstance(context)
    val cards: CardRepository = RoomCardRepository(database.cardDao(), database.ownedCardDao(), database.cardSetDao())
    val decks: DeckRepository = DeckRepository(database)
    /** The art picked for each card's binder pocket (Collection → Binder); in the backup. */
    val binderArt: BinderArtStore = BinderArtStore(context.getSharedPreferences("binder", Context.MODE_PRIVATE))
    /** Games logged in My games (Decks → My games); in the backup. */
    val gameLog: GameLogStore = GameLogStore(context.getSharedPreferences("games", Context.MODE_PRIVATE))
    val backups: BackupRepository = BackupRepository(database, binderArt, gameLog)
    val settings: AppSettings = AppSettings(context)
    /** The optional account (sign-in); its session token is kept out of backups. */
    val account: AccountStore = AccountStore(context.noBackupFilesDir)

    /** Friends and head-to-head scores (ticket #191); needs the account. */
    val friends: FriendsClient = FriendsClient(account, context.noBackupFilesDir)

    private val appContext = context.applicationContext

    /** Sync across devices while signed in; its state is kept out of backups like the session. */
    val sync: SyncManager = SyncManager(database, settings, account, backups, gameLog, binderArt, context.noBackupFilesDir) {
        runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    /** Play rates: the downloaded copy when it is newer than the bundled one, loaded once per launch. */
    val playRates: PlayRateStore by lazy {
        PlayRateStore.from(RemoteData.cached(appContext, RemoteData.PLAY_RATES), RemoteData.bundled(appContext, RemoteData.PLAY_RATES))
    }

    /** Prices and buy links: the downloaded copies when newer than the bundled ones. */
    val prices: PriceStore by lazy {
        PriceStore.from(
            RemoteData.cached(appContext, RemoteData.PRICES), RemoteData.bundled(appContext, RemoteData.PRICES),
            RemoteData.cached(appContext, RemoteData.LINKS), RemoteData.bundled(appContext, RemoteData.LINKS),
        )
    }

    /** A year of daily prices per printing: the downloaded copy when newer than the bundled one. */
    val priceHistory: PriceHistoryStore by lazy {
        PriceHistoryStore.from(RemoteData.cached(appContext, RemoteData.PRICE_HISTORY), RemoteData.bundled(appContext, RemoteData.PRICE_HISTORY))
    }

    /** Recent tournament results: the downloaded copy when newer than the bundled one. */
    val tournaments: TournamentStore by lazy {
        TournamentStore.from(RemoteData.cached(appContext, RemoteData.TOURNAMENTS), RemoteData.bundled(appContext, RemoteData.TOURNAMENTS))
    }

    /** Announced sets and their revealed cards: the downloaded copy when newer than the bundled one. */
    val spoilers: SpoilerStore by lazy {
        SpoilerStore.from(RemoteData.cached(appContext, RemoteData.SPOILERS), RemoteData.bundled(appContext, RemoteData.SPOILERS))
    }

    /** Downloads every data file for the next launch, like iOS's `refreshCache`s. Failures are ignored. */
    suspend fun refreshRemoteData() {
        RemoteData.refresh(appContext, RemoteData.PLAY_RATES) { PlayRateStore.decode(it) != null }
        RemoteData.refresh(appContext, RemoteData.PRICES) { PriceStore.decode(it) != null }
        RemoteData.refresh(appContext, RemoteData.LINKS) { PriceStore.decodeLinks(it) != null }
        RemoteData.refresh(appContext, RemoteData.PRICE_HISTORY) { PriceHistoryStore.decode(it) != null }
        RemoteData.refresh(appContext, RemoteData.TOURNAMENTS) { TournamentStore.decode(it) != null }
        RemoteData.refresh(appContext, RemoteData.SPOILERS) { SpoilerStore.decode(it) != null }
    }

    companion object {
        @Volatile private var instance: AppGraph? = null

        /** Forgets the singletons so the next test gets a fresh database. */
        @androidx.annotation.VisibleForTesting
        fun resetForTests() = synchronized(this) {
            instance = null
            AppDatabase.resetForTests()
        }

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) { instance ?: AppGraph(context.applicationContext).also { instance = it } }
    }
}

/** A card's name for display, or its ID if it isn't in the catalog. */
suspend fun AppGraph.cardName(id: String): String = cards.fetchCard(id)?.name ?: id
