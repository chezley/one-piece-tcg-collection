package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.roundToLong

// Card prices: per printing, the current minimum price on the marketplace
// picked in Settings. Port of web/src/lib/prices.ts and Catalog/Prices.swift
// — change them together (tests: PricesTest ↔ PricesTests.swift ↔ prices.test.ts).
//
// Built daily by tools/fetch_prices.py into Prices/prices.json, which the app
// bundles and downloads from the website. Keyed by printing ID (`OP01-120`,
// `OP01-120_p2`, `OP01-120_r1`): every art has its own price.
// - TCGplayer (top level, US dollars): every printing; "Low" is the lowest listing.
// - Cardmarket (`cardmarket`, euros): "Low" of every art matched to a Cardmarket
//   product. Other arts fall back to TCGplayer, labelled as such. Older files
//   had "Price" (Cardmarket's trend) instead.
// - Buy links: per printing, its Cardmarket product page and TCGplayer
//   product, from their own file Prices/links.json (Prices.withLinks).

@Serializable
data class PrintingPrice(
    /** Lowest price the printing is listed for. */
    val low: Double? = null,
    /** Cardmarket trend price, in files built before Cardmarket had `low`. */
    val price: Double? = null,
)

/** Where one printing is sold. */
@Serializable
data class PrintingLinks(
    /** Cardmarket product page after `/Products/Singles/`, e.g. "Adventure-on-Kamis-Island/Enel-OP15-118-V3". */
    val cardmarket: String? = null,
    /** TCGplayer product ID. */
    val tcgplayer: Int? = null,
)

/** `Prices/links.json`: buy links per printing ID. */
@Serializable
data class LinksFile(
    /** YYYY-MM-DD of the last refresh. */
    val updated: String,
    val links: Map<String, PrintingLinks>,
)

/** One marketplace's prices. */
@Serializable
data class PriceList(val source: String, val currency: String, val prices: Map<String, PrintingPrice>)

@Serializable
data class PriceDataset(
    val source: String,
    val currency: String,
    /** YYYY-MM-DD of the last refresh. */
    val updated: String,
    /** Days a price is kept when its source stops listing it. */
    val windowDays: Int,
    val prices: Map<String, PrintingPrice>,
    /** Cardmarket prices; null in older files. */
    val cardmarket: PriceList? = null,
    /** Buy links per printing ID; null in older files. */
    val links: Map<String, PrintingLinks>? = null,
) {
    /** The top-level (TCGplayer) prices as a list. */
    val tcgplayer: PriceList get() = PriceList(source, currency, prices)

    companion object {
        val EMPTY = PriceDataset(source = "", currency = "USD", updated = "", windowDays = 7, prices = emptyMap())
    }
}

object Prices {
    private val SYMBOLS = mapOf("USD" to "$", "EUR" to "€", "GBP" to "£", "JPY" to "¥")

    /** "$1,234.50" (fixed format, so every platform prints the same). */
    fun format(value: Double, currency: String): String {
        val cents = (abs(value) * 100).roundToLong()
        val whole = (cents / 100).toString().reversed().chunked(3).joinToString(",").reversed()
        val amount = "$whole.${(cents % 100).toString().padStart(2, '0')}"
        val sign = if (value < 0) "-" else ""
        val symbol = SYMBOLS[currency] ?: return "$sign$amount $currency"
        return "$sign$symbol$amount"
    }

    /** The prices with the buy links of [file] (kept as they are when it has none). */
    fun withLinks(dataset: PriceDataset, file: LinksFile?): PriceDataset =
        if (file == null) dataset else dataset.copy(links = file.links)

    /** The price of one printing in a list; null when there is none. */
    fun price(list: PriceList?, printingId: String): PrintingPrice? =
        list?.prices?.get(printingId)?.takeIf { it.low != null || it.price != null }

    private fun linesOf(p: PrintingPrice, currency: String): List<String> = buildList {
        p.low?.let { add("Low ${format(it, currency)}") }
        p.price?.let { add("Price ${format(it, currency)}") }
    }

    /**
     * The lines shown under an art: ["Low $13.25"] on TCGplayer, ["Low €10.82"]
     * on Cardmarket. A printing Cardmarket has no price for shows TCGplayer's,
     * ending in "TCGplayer".
     */
    fun lines(dataset: PriceDataset, printingId: String, market: Marketplace = Marketplace.TCGPLAYER): List<String> {
        if (market == Marketplace.CARDMARKET) {
            val cardmarket = dataset.cardmarket
            price(cardmarket, printingId)?.let { return linesOf(it, cardmarket!!.currency) }
        }
        val p = price(dataset.tcgplayer, printingId) ?: return emptyList()
        val out = linesOf(p, dataset.currency)
        return if (market == Marketplace.CARDMARKET) out + dataset.source.ifEmpty { "TCGplayer" } else out
    }
}

/** The prices the app shows: the downloaded copy when it is newer than the bundled one. Refreshed daily. */
class PriceStore(val dataset: PriceDataset) {
    /** Lines shown under an art on [market] ("Low €10.82"). */
    fun lines(printingId: String, market: Marketplace = Marketplace.TCGPLAYER): List<String> =
        Prices.lines(dataset, printingId, market)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): PriceDataset? = runCatching { json.decodeFromString<PriceDataset>(text) }.getOrNull()

        fun decodeLinks(text: String): LinksFile? = runCatching { json.decodeFromString<LinksFile>(text) }.getOrNull()

        /** The newer of the downloaded and the bundled prices (by `updated`). */
        fun preferred(cached: PriceDataset?, bundled: PriceDataset): PriceDataset =
            if (cached != null && cached.updated > bundled.updated) cached else bundled

        /** The newer of the downloaded and the bundled buy links (by `updated`). */
        fun preferredLinks(cached: LinksFile?, bundled: LinksFile?): LinksFile? = when {
            cached == null -> bundled
            bundled == null -> cached
            else -> if (cached.updated > bundled.updated) cached else bundled
        }

        /** Prices and links from their downloaded / bundled texts. */
        fun from(cached: String?, bundled: String?, cachedLinks: String?, bundledLinks: String?): PriceStore {
            val prices = preferred(cached?.let(::decode), bundled?.let(::decode) ?: PriceDataset.EMPTY)
            val links = preferredLinks(cachedLinks?.let(::decodeLinks), bundledLinks?.let(::decodeLinks))
            return PriceStore(Prices.withLinks(prices, links))
        }
    }
}
