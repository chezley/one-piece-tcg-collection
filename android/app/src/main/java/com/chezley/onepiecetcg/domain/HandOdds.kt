package com.chezley.onepiecetcg.domain

import java.util.Locale
import kotlin.math.min
import kotlin.math.max

/*
 * Test hand: deal sample opening hands from a deck, and the exact odds of
 * seeing a card (or a group of cards) by a given turn.
 * Port of web/src/lib/handOdds.ts and iOS DeckBuilding/HandOdds.swift — keep
 * them in step. HandOddsTest mirrors their tests.
 *
 * Rules used (official One Piece Card Game rules):
 *  - each player draws 5 cards and may mulligan once: the whole hand goes
 *    back, the deck is shuffled and 5 new cards are drawn;
 *  - then Life cards (the Leader's life, usually 5) are placed from the top
 *    of the deck, face down;
 *  - the player going first doesn't draw on their first turn; afterwards each
 *    player draws 1 card at the start of each of their turns.
 *
 * The odds are exact (hypergeometric), not simulated. Life cards are a random
 * part of the deck nobody sees, so they don't change the chance of seeing a
 * card among the cards you do see.
 *
 * The simulator uses a seeded shuffle (mulberry32 + Fisher–Yates) so tests on
 * every platform get the same hands from the same seed.
 */
object HandOdds {
    const val OPENING_HAND_SIZE = 5
    /** The last turn the simulator and the odds table go to. */
    const val LAST_TURN = 3
    /** Life cards set aside when the Leader's life isn't known. */
    const val DEFAULT_LIFE = 5

    /** Binomial coefficient C(n, k) as a Double (exact up to 2^53, plenty for a 50-card deck). */
    fun choose(n: Int, k: Int): Double {
        if (k < 0 || n < 0 || k > n) return 0.0
        val m = min(k, n - k)
        var r = 1.0
        for (i in 1..m) r = r * (n - m + i) / i
        return Math.round(r).toDouble()
    }

    /**
     * Chance of at least one of [hits] copies among [seen] cards drawn from a
     * deck of [deckSize]: 1 − C(N−K, n) / C(N, n). [seen] is capped at the deck size.
     */
    fun chanceAtLeastOne(deckSize: Int, hits: Int, seen: Int): Double {
        if (deckSize <= 0 || hits <= 0 || seen <= 0) return 0.0
        val n = min(seen, deckSize)
        val k = min(hits, deckSize)
        // C(N−K, n) / C(N, n) as a product, which stays exact for small decks.
        var miss = 1.0
        for (i in 0 until n) miss *= max(0, deckSize - k - i).toDouble() / (deckSize - i)
        return 1 - miss
    }

    /**
     * Same, when the player mulligans any opening hand without a hit: a hit in
     * the first 5 cards, or else a hit in the [seen] cards after the redraw.
     */
    fun chanceWithMulligan(deckSize: Int, hits: Int, seen: Int): Double {
        val opening = chanceAtLeastOne(deckSize, hits, OPENING_HAND_SIZE)
        return opening + (1 - opening) * chanceAtLeastOne(deckSize, hits, seen)
    }

    /**
     * Cards in hand (not counting cards played) by [turn]: 0 is the opening
     * hand, 1–3 are the player's own turns. Going first skips the turn-1 draw.
     */
    fun cardsSeen(turn: Int, goingFirst: Boolean): Int =
        OPENING_HAND_SIZE + if (goingFirst) max(0, turn - 1) else max(0, turn)

    data class OddsRow(
        /** 0 = opening hand, then turns 1–3. */
        val turn: Int,
        val label: String,
        val seen: Int,
        val noMulligan: Double,
        val withMulligan: Double,
    )

    /** Odds of at least one hit in the opening hand and by turns 1–3. */
    fun oddsTable(deckSize: Int, hits: Int, goingFirst: Boolean): List<OddsRow> =
        (0..LAST_TURN).map { turn ->
            val seen = cardsSeen(turn, goingFirst)
            OddsRow(
                turn = turn,
                label = if (turn == 0) "Opening hand" else "By turn $turn",
                seen = seen,
                noMulligan = chanceAtLeastOne(deckSize, hits, seen),
                withMulligan = chanceWithMulligan(deckSize, hits, seen),
            )
        }

    /** "35.3%": one decimal, so close odds are told apart; "0%" and "100%" exactly. */
    fun formatOdds(chance: Double): String = when {
        chance <= 0 -> "0%"
        chance >= 1 -> "100%"
        else -> String.format(Locale.ROOT, "%.1f%%", Math.round(chance * 1000) / 10.0)
    }

    // Groups

    /** What the groups read from a card. */
    data class OddsCard(val id: String, val cost: Int?, val effect: String?)

    enum class Group(val title: String) {
        COST2("Any 2-cost"), COST1TO2("Any 1–2 cost"), SEARCHER("Any searcher")
    }

    private val SEARCHER = Regex("""look at (up to )?\d+ cards? from the top of your deck""", RegexOption.IGNORE_CASE)

    /** "Look at 5 cards from the top of your deck…": the card digs for others. */
    fun isSearcher(effect: String?): Boolean = effect != null && SEARCHER.containsMatchIn(effect)

    fun inGroup(group: Group, card: OddsCard): Boolean = when (group) {
        Group.COST2 -> card.cost == 2
        Group.COST1TO2 -> card.cost == 1 || card.cost == 2
        Group.SEARCHER -> isSearcher(card.effect)
    }

    /** Copies in the deck of the cards that pass [test]. */
    fun <C> copiesWhere(lines: List<Pair<C, Int>>, test: (C) -> Boolean): Int =
        lines.sumOf { (card, count) -> if (test(card)) count else 0 }

    // Simulator

    /** Seeded random numbers in [0, 1) (mulberry32). Same sequence as the website's `seededRandom`. */
    class SeededRandom(seed: UInt) {
        private var state: UInt = seed

        fun next(): Double {
            state += 0x6D2B79F5u
            var t = state
            t = (t xor (t shr 15)) * (t or 1u)
            t = t xor (t + ((t xor (t shr 7)) * (t or 61u)))
            return (t xor (t shr 14)).toDouble() / 4_294_967_296.0
        }
    }

    /** A shuffled copy (Fisher–Yates). */
    fun <T> shuffled(items: List<T>, random: SeededRandom): List<T> {
        val out = items.toMutableList()
        var i = out.size - 1
        while (i > 0) {
            val j = Math.floor(random.next() * (i + 1)).toInt()
            val tmp = out[i]; out[i] = out[j]; out[j] = tmp
            i--
        }
        return out
    }

    /** One entry per copy, card IDs sorted, so a seed always gives the same deck order. */
    fun expandDeck(cards: Map<String, Int>): List<String> =
        cards.keys.sorted().flatMap { id -> List(max(0, cards[id] ?: 0)) { id } }

    data class TestHand(
        /** The shuffled deck, top first. */
        val order: List<String>,
        val goingFirst: Boolean,
        /** Life cards set aside after the opening hand. */
        val life: Int,
        val mulliganed: Boolean = false,
        /** 0 = opening hand, then turns 1–3. */
        val turn: Int = 0,
    ) {
        /** The one mulligan: only before the first turn. */
        val canMulligan: Boolean get() = !mulliganed && turn == 0
        val canDraw: Boolean get() = turn < LAST_TURN

        /** Cards drawn so far: the opening hand, then the draws, which come after the Life cards. */
        val opening: List<String> get() = order.take(OPENING_HAND_SIZE)
        val drawn: List<String>
            get() {
                val draws = cardsSeen(turn, goingFirst) - OPENING_HAND_SIZE
                val start = min(order.size, OPENING_HAND_SIZE + life)
                return order.subList(start, min(order.size, start + draws))
            }
    }

    fun dealHand(cards: Map<String, Int>, random: SeededRandom, goingFirst: Boolean, life: Int = DEFAULT_LIFE): TestHand =
        TestHand(shuffled(expandDeck(cards), random), goingFirst, life)

    /** Puts the hand back, shuffles the whole deck and draws 5 new cards. */
    fun mulligan(hand: TestHand, random: SeededRandom): TestHand =
        if (!hand.canMulligan) hand else hand.copy(order = shuffled(hand.order, random), mulliganed = true)

    /** Moves to the next turn (going first, turn 1 draws nothing). */
    fun nextTurn(hand: TestHand): TestHand = if (!hand.canDraw) hand else hand.copy(turn = hand.turn + 1)
}
