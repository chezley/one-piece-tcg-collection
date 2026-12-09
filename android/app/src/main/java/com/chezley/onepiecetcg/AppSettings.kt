package com.chezley.onepiecetcg

import android.content.Context
import com.chezley.onepiecetcg.domain.CollectionSort
import com.chezley.onepiecetcg.domain.Marketplace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App appearance. Same choices as the website and iOS theme setting. */
enum class ThemeSetting(val title: String) { SYSTEM("Match system"), LIGHT("Light"), DARK("Dark") }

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

    /** Quick buy: "Only cards I don't own yet". */
    private val _quickBuyOnlyMissing = MutableStateFlow(prefs.getBoolean("quickBuyOnlyMissing", false))
    val quickBuyOnlyMissing: StateFlow<Boolean> = _quickBuyOnlyMissing.asStateFlow()
    fun setQuickBuyOnlyMissing(value: Boolean) { prefs.edit().putBoolean("quickBuyOnlyMissing", value).apply(); _quickBuyOnlyMissing.value = value }

    private val _collectionSort = MutableStateFlow(read("collectionSort", CollectionSort.RECENT)!!)
    val collectionSort: StateFlow<CollectionSort> = _collectionSort.asStateFlow()
    fun setCollectionSort(value: CollectionSort) { prefs.edit().putString("collectionSort", value.name).apply(); _collectionSort.value = value }
}
