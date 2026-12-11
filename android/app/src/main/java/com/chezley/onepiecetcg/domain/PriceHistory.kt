package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.roundToLong

// Price history: a year of daily prices per printing, for the Stats tab's
// collection value chart and movers and the card page's price chart. Port of
// web/src/lib/priceHistory.ts and Prices/PriceHistory.swift — change them
// together (tests: PriceHistoryTest ↔ PriceHistoryTests.swift ↔ priceHistory.test.ts).
//
// Built by tools/fetch_prices.py into Prices/price-history.json. Per printing
// and marketplace it keeps only the days the price moved: a flat list
// [day, cents, day, cents, ...], `day` counting from the file's `start`. A
// price holds until the next point; 0 cents means no price from that day on.

@Serializable
data class MarketHistory(
    val currency: String,
    /** Printing ID → [day, cents, day, cents, ...]. */
    val prices: Map<String, List<Int>>,
)

@Serializable
data class PriceHistoryFile(
    /** YYYY-MM-DD of the last recorded day. */
    val updated: String,
    /** YYYY-MM-DD of day 0. */
    val start: String,
    val tcgplayer: MarketHistory? = null,
    val cardmarket: MarketHistory? = null,
) {
    companion object {
        val EMPTY = PriceHistoryFile(updated = "", start = "")
    }
}

data class HistoryRange(val id: String, val label: String, val days: Int)

/** Daily price of one printing (null on days it had none). */
data class PricePoint(/** YYYY-MM-DD. */ val date: String, val value: Double?)

data class PrintingHistory(
    val currency: String,
    /** Marketplace the prices are from (Cardmarket falls back to TCGplayer). */
    val market: Marketplace,
    val points: List<PricePoint>,
)

/** Collection value on one day (currency units). */
data class ValuePoint(val date: String, val value: Double)

data class ValueHistory(
    val currency: String,
    val points: List<ValuePoint>,
    /** Owned copies with no price on the last day (not counted). */
    val unpriced: Int,
)

data class Mover(
    val printing: String,
    val copies: Int,
    /** Price per copy at the start and end of the period. */
    val from: Double,
    val to: Double,
    /** to − from, per copy. */
    val change: Double,
    /** Change in percent of [from]. */
    val percent: Double,
)

data class Movers(
    val currency: String,
    /** Biggest rises per copy first. */
    val risers: List<Mover>,
    /** Biggest falls per copy first. */
    val fallers: List<Mover>,
)

object PriceHistory {
    val RANGES = listOf(
        HistoryRange("7d", "7d", 7),
        HistoryRange("30d", "30d", 30),
        HistoryRange("90d", "90d", 90),
        HistoryRange("1y", "1y", 365),
    )

    /** Days since 1970-01-01 of a YYYY-MM-DD date (proleptic Gregorian, no time zones). */
    fun dayNumber(iso: String): Int {
        val parts = iso.split("-").map { it.toIntOrNull() ?: 0 }
        if (parts.size != 3) return 0
        val (y0, m, d) = parts
        val y = if (m <= 2) y0 - 1 else y0
        val era = Math.floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** The YYYY-MM-DD date of a day number (inverse of [dayNumber]). */
    fun isoDate(day: Int): String {
        val z = day + 719468
        val era = Math.floorDiv(z, 146097)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return "%04d-%02d-%02d".format(y, m, d)
    }

    /** Price in cents on [day] (counted from the file's start); null when it had none. */
    fun centsOnDay(series: List<Int>?, day: Int): Int? {
        series ?: return null
        var cents = 0
        var i = 0
        while (i + 1 < series.size && series[i] <= day) {
            cents = series[i + 1]
            i += 2
        }
        return if (cents > 0) cents else null
    }

    private fun firstDay(market: MarketHistory?): Int? =
        market?.prices?.values?.filter { it.size >= 2 }?.minOfOrNull { it[0] }

    private fun market(file: PriceHistoryFile, market: Marketplace): MarketHistory? =
        if (market == Marketplace.CARDMARKET) file.cardmarket else file.tcgplayer

    /** The days a chart of the last [days] days shows, counted from the file's start; null without data. */
    private fun window(file: PriceHistoryFile, market: MarketHistory?, days: Int): IntRange? {
        if (file.updated.isEmpty() || file.start.isEmpty()) return null
        val first = firstDay(market) ?: return null
        val to = dayNumber(file.updated) - dayNumber(file.start)
        val from = maxOf(first, to - days + 1)
        return if (from <= to) from..to else null
    }

    /**
     * Daily prices of one printing over the last [days] days on [market]. A
     * printing Cardmarket has no history for falls back to TCGplayer's, like
     * the price lines. Null when it has no price in the range.
     */
    fun printingHistory(file: PriceHistoryFile, printingId: String, market: Marketplace, days: Int): PrintingHistory? {
        val order = if (market == Marketplace.CARDMARKET) listOf(Marketplace.CARDMARKET, Marketplace.TCGPLAYER) else listOf(Marketplace.TCGPLAYER)
        for (m in order) {
            val list = market(file, m) ?: continue
            val series = list.prices[printingId] ?: continue
            val range = window(file, list, days) ?: continue
            val start = dayNumber(file.start)
            val points = range.map { day -> PricePoint(isoDate(start + day), centsOnDay(series, day)?.let { it / 100.0 }) }
            if (points.any { it.value != null }) return PrintingHistory(list.currency, m, points)
        }
        return null
    }

    /**
     * The collection's value each day over the last [days] days: copies × that
     * day's price per printing, on [market] only (no fallback, so currencies
     * never mix). Before a printing's first recorded price it counts at that
     * first price. Null when the marketplace has no history.
     */
    fun collectionValue(file: PriceHistoryFile, ownedByPrinting: Map<String, Int>, market: Marketplace, days: Int): ValueHistory? {
        val list = market(file, market) ?: return null
        val range = window(file, list, days) ?: return null
        val totals = LongArray(range.count())
        var unpriced = 0
        for ((printing, copies) in ownedByPrinting) {
            if (copies <= 0) continue
            val series = list.prices[printing]
            val first = series?.takeIf { it.size >= 2 }
            for (day in range) {
                val cents = if (first != null && day < first[0]) first[1] else centsOnDay(series, day)
                totals[day - range.first] += (cents ?: 0).toLong() * copies
            }
            if (centsOnDay(series, range.last) == null) unpriced += copies
        }
        val start = dayNumber(file.start)
        return ValueHistory(list.currency, totals.mapIndexed { i, t -> ValuePoint(isoDate(start + range.first + i), t / 100.0) }, unpriced)
    }

    /**
     * The owned printings whose price moved most over the last [days] days on
     * [market]: up to [limit] risers and fallers, by the change per copy (ties:
     * bigger percentage, then printing ID). Null without history.
     */
    fun movers(file: PriceHistoryFile, ownedByPrinting: Map<String, Int>, market: Marketplace, days: Int = 7, limit: Int = 5): Movers? {
        val list = market(file, market) ?: return null
        val range = window(file, list, days + 1) ?: return null
        val all = ownedByPrinting.mapNotNull { (printing, copies) ->
            if (copies <= 0) return@mapNotNull null
            val series = list.prices[printing]
            val from = centsOnDay(series, range.first) ?: return@mapNotNull null
            val to = centsOnDay(series, range.last) ?: return@mapNotNull null
            if (from == to) return@mapNotNull null
            Mover(printing, copies, from / 100.0, to / 100.0, (to - from) / 100.0, (to - from).toDouble() / from * 100)
        }
        val byMove = compareByDescending<Mover> { abs(it.change) }.thenByDescending { abs(it.percent) }.thenBy { it.printing }
        return Movers(
            list.currency,
            all.filter { it.change > 0 }.sortedWith(byMove).take(limit),
            all.filter { it.change < 0 }.sortedWith(byMove).take(limit),
        )
    }

    /** "+12%", "-3%", "0%" (rounded half away from zero, the same on every platform). */
    fun formatPercent(percent: Double): String {
        // Swift's rounded() and the website's Math.round on abs: half away from zero.
        val rounded = abs(percent).roundToLong()
        if (rounded == 0L) return "0%"
        return "${if (percent < 0) "-" else "+"}$rounded%"
    }
}

/** The price history the app shows: the downloaded copy when it is newer than the bundled one. */
class PriceHistoryStore(val file: PriceHistoryFile) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): PriceHistoryFile? = runCatching { json.decodeFromString<PriceHistoryFile>(text) }.getOrNull()

        /** The newer of the downloaded and the bundled history (by `updated`). */
        fun preferred(cached: PriceHistoryFile?, bundled: PriceHistoryFile?): PriceHistoryFile = when {
            cached == null -> bundled ?: PriceHistoryFile.EMPTY
            bundled == null -> cached
            else -> if (cached.updated > bundled.updated) cached else bundled
        }

        fun from(cached: String?, bundled: String?): PriceHistoryStore =
            PriceHistoryStore(preferred(cached?.let(::decode), bundled?.let(::decode)))
    }
}
