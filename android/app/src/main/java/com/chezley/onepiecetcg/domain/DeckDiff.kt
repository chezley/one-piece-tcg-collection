package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Deck diff: compares a deck with the published tournament decklists for the
 * same Leader. Finds the closest lists by card overlap (sum over cards of the
 * smaller copy count), lists the changes that turn the deck into one of them
 * ("+2 Card A, −3 Card B") and the staples of the Leader's top lists that the
 * deck doesn't run. Built from tournaments.json, which the app already loads.
 * Port of web/src/lib/deckDiff.ts and iOS DeckBuilding/DeckDiff.swift — keep
 * them in step. DeckDiffTest mirrors their tests.
 */
object DeckDiff {
    /** A card is a staple when at least this share of the Leader's top lists play it. */
    const val STAPLE_SHARE = 0.8

    /** A published list the deck can be compared with. */
    data class ReferenceList(
        val event: TournamentEvent,
        val standing: TournamentStanding,
        /** Cards the deck and the list share: sum over cards of the smaller copy count. */
        val overlap: Int,
    )

    /** One change that moves the deck toward a list: add (delta > 0) or cut copies. */
    data class Line(
        val id: String,
        /** Copies to add (positive) or cut (negative). */
        val delta: Int,
        /** Copies in the deck now. */
        val ours: Int,
        /** Copies in the list. */
        val theirs: Int,
    )

    data class Staple(
        val id: String,
        /** Share of the top lists that play it, 0…1. */
        val share: Double,
        /** Copies to add: the average copies in the lists that play it, rounded, 1…4. */
        val copies: Int,
    )

    /** Sum over cards of min(copies in a, copies in b). */
    fun overlap(a: Map<String, Int>, b: Map<String, Int>): Int =
        a.entries.sumOf { (id, n) -> max(0, min(n, b[id] ?: 0)) }

    /** Every placing with a published list for [leaderId]. */
    private fun lists(events: List<TournamentEvent>, leaderId: String): List<Pair<TournamentEvent, TournamentStanding>> =
        events.flatMap { e -> e.standings.filter { it.leader == leaderId && it.hasList }.map { e to it } }

    /**
     * The Leader's published lists, closest to the deck first: most overlap,
     * then the newer event, then the better placing, then event ID.
     */
    fun closestLists(events: List<TournamentEvent>, leaderId: String, cards: Map<String, Int>): List<ReferenceList> =
        lists(events, leaderId)
            .map { (e, s) -> ReferenceList(e, s, overlap(cards, s.cards.orEmpty())) }
            .sortedWith(
                compareByDescending<ReferenceList> { it.overlap }
                    .thenByDescending { it.event.date }
                    .thenBy { it.standing.place }
                    .thenBy { it.event.id },
            )

    /**
     * Changes that turn [cards] into [list]: additions first, then cuts, each
     * biggest change first, ties by card ID. Empty when they match.
     */
    fun diff(cards: Map<String, Int>, list: Map<String, Int>): List<Line> {
        val lines = (cards.keys + list.keys).mapNotNull { id ->
            val ours = max(0, cards[id] ?: 0)
            val theirs = max(0, list[id] ?: 0)
            if (theirs == ours) null else Line(id, theirs - ours, ours, theirs)
        }
        val adds = lines.filter { it.delta > 0 }.sortedWith(compareByDescending<Line> { it.delta }.thenBy { it.id })
        val cuts = lines.filter { it.delta < 0 }.sortedWith(compareBy<Line> { it.delta }.thenBy { it.id })
        return adds + cuts
    }

    /** The Leader's top lists: its top-8 lists when there are any, else every list (as the health check). */
    fun topLists(events: List<TournamentEvent>, leaderId: String): List<TournamentStanding> {
        val all = lists(events, leaderId).map { it.second }
        val top = all.filter { it.place in 1..DeckHealth.TOP_CUT }
        return top.ifEmpty { all }
    }

    /**
     * Cards played in at least [share] of the Leader's top lists, most played
     * first, ties by card ID. Empty when the Leader has no lists.
     */
    fun staples(events: List<TournamentEvent>, leaderId: String, share: Double = STAPLE_SHARE): List<Staple> {
        val top = topLists(events, leaderId)
        if (top.isEmpty()) return emptyList()
        val lists = mutableMapOf<String, Int>()
        val copies = mutableMapOf<String, Int>()
        for (standing in top) {
            for ((id, n) in standing.cards.orEmpty()) {
                if (n <= 0) continue
                lists[id] = (lists[id] ?: 0) + 1
                copies[id] = (copies[id] ?: 0) + n
            }
        }
        // Compare whole lists (with a little slack) so 4 of 5 counts as 80% despite floating point.
        val needed = share * top.size - 1e-9
        return lists.filter { it.value >= needed }
            .map { (id, n) ->
                val average = roundHalfAway(copies.getValue(id).toDouble() / n)
                Staple(id, n.toDouble() / top.size, min(4, max(1, average.toInt())))
            }
            .sortedWith(compareByDescending<Staple> { it.share }.thenBy { it.id })
    }

    /** Staples of the Leader's top lists that the deck doesn't run at all. */
    fun missingStaples(events: List<TournamentEvent>, leaderId: String, cards: Map<String, Int>, share: Double = STAPLE_SHARE): List<Staple> =
        staples(events, leaderId, share).filter { (cards[it.id] ?: 0) <= 0 }

    /** "+2 Name" or "−3 Name" (with a real minus sign). */
    fun changeLabel(delta: Int, name: String): String = "${if (delta > 0) "+" else "−"}${abs(delta)} $name"

    /**
     * How many copies applying the change would actually move under the deck
     * rules: for an addition, as many as fit (copy limit, 50 cards, colors; 0
     * when none can be added or the card is unknown); for a cut, up to the
     * copies in the deck.
     */
    fun applicableCopies(id: String, delta: Int, card: Card?, counts: Map<String, Int>, leader: Card?): Int {
        if (delta < 0) return min(-delta, counts[id] ?: 0)
        if (card == null || delta == 0) return 0
        return DeckRules.addableCopies(card, counts, leader, delta)
    }

    /** "Treasure Cup Sofia · 1st · 2026-11-01": which list a diff is against. */
    fun listLabel(event: TournamentEvent, standing: TournamentStanding): String =
        "${event.name} · ${Tournaments.placeLabel(standing.place)} · ${event.date}"
}
