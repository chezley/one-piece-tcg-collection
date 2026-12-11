package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * Deck health check: grades a deck's shape (cost curve, counters, Triggers,
 * Blockers, card types) and compares it with the average published tournament
 * decklist for the same Leader (top-8 lists when there are any). The benchmark
 * is built from tournaments.json, which the app already downloads for the
 * Tournaments tab. Port of web/src/lib/deckHealth.ts and iOS
 * DeckBuilding/DeckHealth.swift — keep them in step. DeckHealthTest mirrors their tests.
 */

/** Rounds half away from zero, like Swift's and JavaScript's `Math.round` for positives. */
internal fun roundHalfAway(x: Double): Double = if (x < 0) -floor(-x + 0.5) else floor(x + 0.5)

object DeckHealth {
    /** The card fields the health check reads. */
    data class HealthCard(
        val id: String,
        val category: CardCategory? = null,
        val cost: Int? = null,
        val counter: Int? = null,
        val trigger: String? = null,
        val effect: String? = null,
    )

    /** Highest cost with its own bar; dearer cards count in this last bar ("10+"). */
    const val CURVE_MAX = 10
    /** A list counts as "top 8" when it placed this high or better. */
    const val TOP_CUT = 8

    /** How far the deck may be from the benchmark before a note is shown (same values on every platform). */
    object Thresholds {
        /** Total counter value, in counter points. */
        const val COUNTER_TOTAL = 3000.0
        /** Copies of +1000 or of +2000 counter cards. */
        const val COUNTER_CARDS = 3.0
        /** Copies of cards without a counter. */
        const val NO_COUNTER = 4.0
        const val TRIGGERS = 3.0
        const val BLOCKERS = 3.0
        const val CHARACTERS = 4.0
        const val EVENTS = 4.0
        const val STAGES = 2.0
        /** Average cost of the main deck. */
        const val AVERAGE_COST = 0.5
    }

    enum class Metric { CARDS, AVERAGE_COST, COUNTER_TOTAL, COUNTER_1000, COUNTER_2000, NO_COUNTER, TRIGGERS, BLOCKERS, CHARACTERS, EVENTS, STAGES }

    data class Metrics(
        /** The single-number metrics. */
        val values: Map<Metric, Double> = Metric.entries.associateWith { 0.0 },
        /** Copies per cost, index 0…CURVE_MAX (the last holds CURVE_MAX and up). */
        val curve: List<Double> = List(CURVE_MAX + 1) { 0.0 },
    ) {
        operator fun get(metric: Metric): Double = values[metric] ?: 0.0
        /** Main-deck cards counted (cards missing from the catalog are skipped). */
        val cards get() = this[Metric.CARDS]
        /** Average cost of cards that have one; 0 for an empty deck. */
        val averageCost get() = this[Metric.AVERAGE_COST]
        val counterTotal get() = this[Metric.COUNTER_TOTAL]
        val counter1000 get() = this[Metric.COUNTER_1000]
        val counter2000 get() = this[Metric.COUNTER_2000]
        val noCounter get() = this[Metric.NO_COUNTER]
        val triggers get() = this[Metric.TRIGGERS]
        val blockers get() = this[Metric.BLOCKERS]
        val characters get() = this[Metric.CHARACTERS]
        val events get() = this[Metric.EVENTS]
        val stages get() = this[Metric.STAGES]
    }

    private val BLOCKER = Regex("""(^|\n)\s*\[Blocker\]""")

    /** Whether the card has the [Blocker] keyword itself (not "gains [Blocker]"). */
    fun isBlocker(card: HealthCard): Boolean = BLOCKER.containsMatchIn(card.effect ?: "")

    fun hasTrigger(card: HealthCard): Boolean = !card.trigger.isNullOrBlank()

    /** Metrics of one main deck (card ID → copies). Unknown cards are skipped. */
    fun metrics(cards: Map<String, Int>, lookup: (String) -> HealthCard?): Metrics {
        val v = Metric.entries.associateWith { 0.0 }.toMutableMap()
        fun add(m: Metric, n: Double) { v[m] = v.getValue(m) + n }
        val curve = MutableList(CURVE_MAX + 1) { 0.0 }
        var costSum = 0.0
        var costed = 0.0
        for (id in cards.keys.sorted()) {
            val n = (cards[id] ?: 0).toDouble()
            if (n <= 0) continue
            val card = lookup(id) ?: continue
            add(Metric.CARDS, n)
            card.cost?.let { cost ->
                curve[min(max(cost, 0), CURVE_MAX)] += n
                costSum += cost * n
                costed += n
            }
            val counter = card.counter ?: 0
            add(Metric.COUNTER_TOTAL, counter * n)
            when (counter) {
                1000 -> add(Metric.COUNTER_1000, n)
                2000 -> add(Metric.COUNTER_2000, n)
                0 -> add(Metric.NO_COUNTER, n)
            }
            if (hasTrigger(card)) add(Metric.TRIGGERS, n)
            if (isBlocker(card)) add(Metric.BLOCKERS, n)
            when (card.category) {
                CardCategory.CHARACTER -> add(Metric.CHARACTERS, n)
                CardCategory.EVENT -> add(Metric.EVENTS, n)
                CardCategory.STAGE -> add(Metric.STAGES, n)
                else -> {}
            }
        }
        v[Metric.AVERAGE_COST] = if (costed > 0) costSum / costed else 0.0
        return Metrics(v, curve)
    }

    /** Field-by-field mean of several decks' metrics; null when there are none. */
    fun average(all: List<Metrics>): Metrics? {
        if (all.isEmpty()) return null
        val count = all.size.toDouble()
        return Metrics(
            Metric.entries.associateWith { m -> all.sumOf { it[m] } / count },
            (0..CURVE_MAX).map { i -> all.sumOf { it.curve[i] } / count },
        )
    }

    data class Benchmark(
        val metrics: Metrics,
        /** Decklists averaged. */
        val lists: Int,
        /** True when only top-8 lists were used; false when the Leader has none and every list was. */
        val topCut: Boolean,
    )

    /**
     * Average metrics of the published decklists for [leaderId]: the top-8
     * lists when there are any, else every list. Null when the Leader has no lists.
     */
    fun benchmark(events: List<TournamentEvent>, leaderId: String, lookup: (String) -> HealthCard?): Benchmark? {
        val lists = events.flatMap { it.standings }.filter { it.leader == leaderId && it.hasList }
        if (lists.isEmpty()) return null
        val top = lists.filter { it.place in 1..TOP_CUT }
        val used = top.ifEmpty { lists }
        val metrics = average(used.map { metrics(it.cards.orEmpty(), lookup) }) ?: return null
        return Benchmark(metrics, used.size, top.isNotEmpty())
    }

    // Formatting

    /** Rounds to one decimal and drops a trailing ".0": 8.5, 9. */
    fun formatOne(x: Double): String {
        val r = roundHalfAway(x * 10) / 10
        return if (r == roundHalfAway(r)) r.toLong().toString() else String.format(Locale.ROOT, "%.1f", r)
    }

    /** Whole number with thousands separators: 14,000. */
    fun formatThousands(x: Double): String {
        val r = roundHalfAway(abs(x)).toLong()
        val digits = String.format(Locale.ROOT, "%,d", r)
        return if (x < 0 && r > 0) "-$digits" else digits
    }

    private data class NoteSpec(val metric: Metric, val threshold: Double, /** What is counted. */ val noun: String)

    private val NOTE_SPECS = listOf(
        NoteSpec(Metric.COUNTER_1000, Thresholds.COUNTER_CARDS, "+1000 counter cards"),
        NoteSpec(Metric.COUNTER_2000, Thresholds.COUNTER_CARDS, "+2000 counter cards"),
        NoteSpec(Metric.NO_COUNTER, Thresholds.NO_COUNTER, "cards without a counter"),
        NoteSpec(Metric.TRIGGERS, Thresholds.TRIGGERS, "Trigger cards"),
        NoteSpec(Metric.BLOCKERS, Thresholds.BLOCKERS, "Blockers"),
        NoteSpec(Metric.CHARACTERS, Thresholds.CHARACTERS, "Characters"),
        NoteSpec(Metric.EVENTS, Thresholds.EVENTS, "Events"),
        NoteSpec(Metric.STAGES, Thresholds.STAGES, "Stages"),
    )

    /**
     * Plain-language notes where the deck is far from the benchmark: counter
     * first, then the curve, then the order of NOTE_SPECS. Empty when the deck
     * is close everywhere.
     */
    fun notes(deck: Metrics, benchmark: Benchmark): List<String> {
        val avg = benchmark.metrics
        val ref = if (benchmark.topCut) "the average top-8 list" else "the average tournament list"
        val notes = mutableListOf<String>()
        val counterGap = deck.counterTotal - avg.counterTotal
        if (abs(counterGap) >= Thresholds.COUNTER_TOTAL) {
            val avgCounter = roundHalfAway(avg.counterTotal / 100) * 100
            notes += "You run ${formatThousands(abs(counterGap))} ${if (counterGap < 0) "less" else "more"} counter than $ref (avg ${formatThousands(avgCounter)})."
        }
        val costGap = deck.averageCost - avg.averageCost
        if (deck.cards > 0 && abs(costGap) >= Thresholds.AVERAGE_COST) {
            notes += "Your curve is ${if (costGap > 0) "higher" else "lower"} than $ref: average cost ${formatOne(deck.averageCost)} vs ${formatOne(avg.averageCost)}."
        }
        for (spec in NOTE_SPECS) {
            val gap = deck[spec.metric] - avg[spec.metric]
            if (abs(gap) < spec.threshold) continue
            notes += "You run ${roundHalfAway(abs(gap)).toLong()} ${if (gap < 0) "fewer" else "more"} ${spec.noun} than $ref (avg ${formatOne(avg[spec.metric])})."
        }
        return notes
    }

    /** Label of a curve bar: "0" … "9", "10+". */
    fun curveLabel(index: Int): String = if (index == CURVE_MAX) "$CURVE_MAX+" else index.toString()

    /** Rows of the metrics table, in display order. */
    val METRIC_ROWS: List<Pair<Metric, String>> = listOf(
        Metric.COUNTER_TOTAL to "Total counter",
        Metric.COUNTER_1000 to "+1000 counter cards",
        Metric.COUNTER_2000 to "+2000 counter cards",
        Metric.NO_COUNTER to "No-counter cards",
        Metric.TRIGGERS to "Trigger cards",
        Metric.BLOCKERS to "Blockers",
        Metric.CHARACTERS to "Characters",
        Metric.EVENTS to "Events",
        Metric.STAGES to "Stages",
        Metric.AVERAGE_COST to "Average cost",
    )

    /** A metric's value as the table shows it. */
    fun format(metric: Metric, value: Double): String =
        if (metric == Metric.COUNTER_TOTAL) formatThousands(value) else formatOne(value)
}

/** The fields the health check reads. */
val Card.healthCard: DeckHealth.HealthCard
    get() = DeckHealth.HealthCard(id, category, cost, counter, trigger, effect)
