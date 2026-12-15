package com.chezley.onepiecetcg.data.repository

import android.content.SharedPreferences
import com.chezley.onepiecetcg.domain.Binder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The art picked for each card's binder pocket (base card ID -> printing ID),
 * kept in SharedPreferences rather than the database, so adding it needs no
 * database migration. Backups carry it (`Backup.binderArt`), like iOS's
 * `BinderArtStore` and the website's `optcg.binderArt.v1`. Without [prefs]
 * (tests) the picks only live in memory.
 */
class BinderArtStore(private val prefs: SharedPreferences? = null) {
    private val serializer = MapSerializer(String.serializer(), String.serializer())

    private val _art = MutableStateFlow(read())
    val art: StateFlow<Map<String, String>> = _art.asStateFlow()

    private fun read(): Map<String, String> {
        val text = prefs?.getString(KEY, null) ?: return emptyMap()
        return runCatching { Binder.validArt(Json.decodeFromString(serializer, text)) }.getOrDefault(emptyMap())
    }

    /** Picks the art a card's pocket shows; the standard art clears the pick. */
    fun set(printing: String, cardId: String) = replace(Binder.withArt(_art.value, cardId, printing))

    /** Replaces every pick (restoring a backup, deleting all data). */
    fun replace(art: Map<String, String>) {
        val valid = Binder.validArt(art)
        prefs?.edit()?.apply {
            if (valid.isEmpty()) remove(KEY) else putString(KEY, Json.encodeToString(serializer, valid))
        }?.apply()
        _art.value = valid
    }

    companion object {
        const val KEY = "binderArt"
    }
}
