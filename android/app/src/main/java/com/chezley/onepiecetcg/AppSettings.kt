package com.chezley.onepiecetcg

import android.content.Context
import com.chezley.onepiecetcg.domain.CollectionSort
import com.chezley.onepiecetcg.domain.Marketplace
import com.chezley.onepiecetcg.domain.PocketsPerPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App appearance. Same choices as the website and iOS theme setting. */
enum class ThemeSetting(val title: String) { SYSTEM("Match system"), LIGHT("Light"), DARK("Dark") }

/** How the Collection tab shows the collection. Same as the website and iOS. */
enum class CollectionViewMode(val title: String) { LIST("List"), BINDER("Binder"), GRADED("Graded") }

/** How the deck builder's Deck tab shows the deck. Same as the website and iOS. */
enum class DeckViewMode(val title: String) { GRID("Grid"), LIST("List") }

/** Small per-device preferences, persisted in SharedPreferences and observable as flows. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inline fun <reified E : Enum<E>> read(key: String, default: E?): E? =
        prefs.getString(key, null)?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

    private val _theme = MutableStateFlow(read("theme", ThemeSetting.SYSTEM)!!)
    val theme: StateFlow<ThemeSetting> = _theme.asStateFlow()
    fun setTheme(value: ThemeSetting) { prefs.edit().putString("theme", value.name).apply(); _theme.value = value }

    /** Marketplace for prices, buy buttons and Quick buy, chosen in Settings (Cardmarket until then). */
    private val _marketplace = MutableStateFlow(read("marketplace", Marketplace.DEFAULT)!!)
    val marketplace: StateFlow<Marketplace> = _marketplace.asStateFlow()
    fun setMarketplace(value: Marketplace) { prefs.edit().putString("marketplace", value.name).apply(); _marketplace.value = value }

    /** Settings → Keyboard: Ctrl+1 to Ctrl+7 switch tabs, Ctrl+/ shows every shortcut (domain/Shortcuts.kt). On by default. */
    private val _shortcutsEnabled = MutableStateFlow(prefs.getBoolean("shortcutsEnabled", true))
    val shortcutsEnabled: StateFlow<Boolean> = _shortcutsEnabled.asStateFlow()
    fun setShortcutsEnabled(value: Boolean) { prefs.edit().putBoolean("shortcutsEnabled", value).apply(); _shortcutsEnabled.value = value }

    /** Quick buy: "Only cards I don't own yet". */
    private val _quickBuyOnlyMissing = MutableStateFlow(prefs.getBoolean("quickBuyOnlyMissing", false))
    val quickBuyOnlyMissing: StateFlow<Boolean> = _quickBuyOnlyMissing.asStateFlow()
    fun setQuickBuyOnlyMissing(value: Boolean) { prefs.edit().putBoolean("quickBuyOnlyMissing", value).apply(); _quickBuyOnlyMissing.value = value }

    private val _collectionSort = MutableStateFlow(read("collectionSort", CollectionSort.RECENT)!!)
    val collectionSort: StateFlow<CollectionSort> = _collectionSort.asStateFlow()
    fun setCollectionSort(value: CollectionSort) { prefs.edit().putString("collectionSort", value.name).apply(); _collectionSort.value = value }

    /** Collection tab: list or binder. */
    private val _collectionView = MutableStateFlow(read("collectionView", CollectionViewMode.LIST)!!)
    val collectionView: StateFlow<CollectionViewMode> = _collectionView.asStateFlow()
    fun setCollectionView(value: CollectionViewMode) { prefs.edit().putString("collectionView", value.name).apply(); _collectionView.value = value }

    /** Deck builder: the deck as a grid of pictures (default) or as detailed rows. */
    private val _deckView = MutableStateFlow(read("deckView", DeckViewMode.GRID)!!)
    val deckView: StateFlow<DeckViewMode> = _deckView.asStateFlow()
    fun setDeckView(value: DeckViewMode) { prefs.edit().putString("deckView", value.name).apply(); _deckView.value = value }

    /** The binder's set code; empty means the default set (`Binder.defaultSet`). */
    private val _binderSet = MutableStateFlow(prefs.getString("binderSet", null) ?: "")
    val binderSet: StateFlow<String> = _binderSet.asStateFlow()
    fun setBinderSet(value: String) { prefs.edit().putString("binderSet", value).apply(); _binderSet.value = value }

    private val _binderPockets = MutableStateFlow(read("binderPockets", PocketsPerPage.NINE)!!)
    val binderPockets: StateFlow<PocketsPerPage> = _binderPockets.asStateFlow()
    fun setBinderPockets(value: PocketsPerPage) { prefs.edit().putString("binderPockets", value.name).apply(); _binderPockets.value = value }

    /** Binder: every alt art in a pocket of its own. */
    private val _binderAltArts = MutableStateFlow(prefs.getBoolean("binderAltArts", false))
    val binderAltArts: StateFlow<Boolean> = _binderAltArts.asStateFlow()
    fun setBinderAltArts(value: Boolean) { prefs.edit().putBoolean("binderAltArts", value).apply(); _binderAltArts.value = value }

    /** Binder: only the cards (or arts) the user owns. */
    private val _binderOwnedOnly = MutableStateFlow(prefs.getBoolean("binderOwnedOnly", false))
    val binderOwnedOnly: StateFlow<Boolean> = _binderOwnedOnly.asStateFlow()
    fun setBinderOwnedOnly(value: Boolean) { prefs.edit().putBoolean("binderOwnedOnly", value).apply(); _binderOwnedOnly.value = value }
}
