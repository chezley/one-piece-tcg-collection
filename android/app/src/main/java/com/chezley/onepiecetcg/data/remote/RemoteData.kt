package com.chezley.onepiecetcg.data.remote

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's data files beyond the card catalog: play rates, prices, buy links,
 * price history, tournaments and spoilers. Each one is bundled in the APK
 * (copied from the iOS app's data at build time) and downloaded daily from the
 * production website, like on iOS (`PlayRateStore.refreshCache`,
 * `PriceStore.refreshCache`…). A download is used from the next launch on,
 * and only when it is newer than the bundled copy (each store decides).
 */
object RemoteData {
    /** The production website, where the daily data refresh publishes. Same as iOS. */
    const val BASE_URL = "https://logposedeck.com/data/"

    const val PLAY_RATES = "playrates.json"
    const val PRICES = "prices.json"
    const val LINKS = "links.json"
    const val PRICE_HISTORY = "price-history.json"
    const val TOURNAMENTS = "tournaments.json"
    const val SPOILERS = "spoilers.json"

    val ALL = listOf(PLAY_RATES, PRICES, LINKS, PRICE_HISTORY, TOURNAMENTS, SPOILERS)

    fun url(name: String): String = BASE_URL + name

    /** The copy bundled in the APK's assets; null if it's missing. */
    fun bundled(context: Context, name: String): String? =
        runCatching { context.assets.open(name).use { it.reader().readText() } }.getOrNull()

    private fun cacheFile(context: Context, name: String) = File(File(context.filesDir, "data"), name)

    /** The last downloaded copy; null before the first download. */
    fun cached(context: Context, name: String): String? =
        runCatching { cacheFile(context, name).takeIf { it.exists() }?.readText() }.getOrNull()

    /** Tests (Robolectric) never reach the network. */
    private val isTest: Boolean get() = Build.FINGERPRINT == "robolectric"

    /**
     * Downloads [name] for the next launch, keeping it only when it returns 200
     * and [isValid] accepts it. Failures are ignored: the app keeps the data it has.
     */
    suspend fun refresh(context: Context, name: String, isValid: (String) -> Boolean) {
        if (isTest) return
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url(name)).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                try {
                    if (connection.responseCode != 200) return@runCatching
                    val text = connection.inputStream.use { it.reader().readText() }
                    if (!isValid(text)) return@runCatching
                    val file = cacheFile(context, name)
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, "$name.tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                } finally {
                    connection.disconnect()
                }
            }.onFailure { Log.i("RemoteData", "Couldn't refresh $name: ${it.message}") }
        }
    }
}
