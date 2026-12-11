package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Tournament results for the Tournaments tab: official Bandai events (World
 * Finals, Championships, Regionals, Treasure Cups), ChinoizeCups, big online
 * events, community events and Japan's official events, built by
 * tools/fetch_tournaments.py from Limitless TCG, OPTCG.GG and Bandai TCG+.
 * Port of web/src/lib/tournaments.ts and iOS Tournaments/Tournaments.swift;
 * TournamentsTest mirrors their tests.
 */

@Serializable
data class TournamentRecord(val wins: Int, val losses: Int, val ties: Int)

@Serializable
data class TournamentStanding(
    val place: Int,
    val player: String,
    /** Leader card ID. */
    val leader: String,
    /** Swiss record, when the event publishes it. */
    val record: TournamentRecord? = null,
    /** Main deck (card ID -> copies), when the event publishes lists. */
    val cards: Map<String, Int>? = null,
) {
    val hasList: Boolean get() = !cards.isNullOrEmpty()
}

@Serializable
data class TournamentEvent(
    val id: String,
    val name: String,
    /** Day of the event, `YYYY-MM-DD`. */
    val date: String,
    /** worlds | championship | regional | treasure | qualifier | chinoize | online | community */
    val kind: String,
    /** ISO country code; null for online events. */
    val country: String? = null,
    /** Set the event was played in (`OP16`). */
    val format: String? = null,
    val players: Int? = null,
    val url: String,
    /** Top placings, best first. */
    val standings: List<TournamentStanding>,
)

@Serializable
data class TournamentDataset(val generatedAt: String, /** Newest first. */ val events: List<TournamentEvent>) {
    companion object {
        val EMPTY = TournamentDataset("", emptyList())
    }
}

/** The filter chips at the top of the tab. */
enum class TournamentGroup(val label: String) {
    ALL("All"), OFFICIAL("Official"), CHINOIZE("ChinoizeCup"), ONLINE("Community")
}

/** A published decklist turned into a deck the app can save. */
data class DeckImport(
    val leaderId: String,
    /** Main-deck copies that can go in a deck (rules applied). */
    val cards: Map<String, Int>,
    /** Copies left out: cards missing from the catalog or breaking a deck rule. */
    val skipped: Map<String, Int>,
)

object Tournaments {
    val KIND_LABELS = mapOf(
        "worlds" to "World Finals",
        "championship" to "Championship",
        "regional" to "Regional",
        "treasure" to "Treasure Cup",
        "qualifier" to "ChinoizeCup Qualifier",
        "chinoize" to "ChinoizeCup",
        "online" to "Online",
        "community" to "Community",
    )

    fun kindLabel(kind: String): String = KIND_LABELS[kind] ?: kind

    /**
     * Which chip an event belongs to: Bandai's own events, ChinoizeCups (incl.
     * their qualifiers) or other online and community events (the "Community"
     * chip; its id stays `online` so it matches the web app's links).
     */
    fun group(kind: String): TournamentGroup = when (kind) {
        "chinoize", "qualifier" -> TournamentGroup.CHINOIZE
        "online", "community" -> TournamentGroup.ONLINE
        else -> TournamentGroup.OFFICIAL
    }

    private val ORIGIN = Regex("^https?://([^/?#]+)", RegexOption.IGNORE_CASE)

    /** The site an event's results come from, for its "Full results on …" link. */
    fun sourceName(url: String): String {
        val host = ORIGIN.find(url)?.groupValues?.get(1)?.lowercase() ?: return ""
        return when {
            host.endsWith("limitlesstcg.com") -> "Limitless TCG"
            host.endsWith("optcg.gg") -> "OPTCG.GG"
            host.endsWith("bandai-tcg-plus.com") -> "Bandai TCG+"
            else -> host.removePrefix("www.")
        }
    }

    /** "1st", "2nd", "3rd", "4th", "11th", "21st"… */
    fun placeLabel(place: Int): String {
        if (place % 100 in 11..13) return "${place}th"
        return when (place % 10) {
            1 -> "${place}st"
            2 -> "${place}nd"
            3 -> "${place}rd"
            else -> "${place}th"
        }
    }

    /** "5-1" or "4-2-1" (with ties). */
    fun recordLabel(r: TournamentRecord): String =
        if (r.ties > 0) "${r.wins}-${r.losses}-${r.ties}" else "${r.wins}-${r.losses}"

    /** Flag emoji of an ISO country code ("BG" → 🇧🇬); empty for online events or odd codes. */
    fun flagEmoji(country: String?): String {
        if (country == null || country.length != 2 || !country.all { it in 'A'..'Z' || it in 'a'..'z' }) return ""
        return buildString { country.uppercase().forEach { appendCodePoint(0x1F1E6 + (it - 'A')) } }
    }

    /** Placings in the event that published a full decklist. */
    fun listCount(event: TournamentEvent): Int = event.standings.count { it.hasList }

    /** The event's winner, if its standings are known. */
    fun winner(event: TournamentEvent): TournamentStanding? = event.standings.firstOrNull { it.place == 1 }

    /**
     * Events in a group whose name, country, set, a player or a Leader (ID or
     * name, via [leaderName]) matches every word of [query]. Case-insensitive.
     */
    fun filter(
        events: List<TournamentEvent>,
        group: TournamentGroup,
        query: String,
        leaderName: (String) -> String? = { null },
    ): List<TournamentEvent> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return events.filter { e ->
            if (group != TournamentGroup.ALL && group(e.kind) != group) return@filter false
            if (words.isEmpty()) return@filter true
            val haystack = (listOf(e.name, e.country ?: "", e.format ?: "", kindLabel(e.kind)) +
                e.standings.flatMap { listOf(it.player, it.leader, leaderName(it.leader) ?: "") })
                .joinToString(" ").lowercase()
            words.all { haystack.contains(it) }
        }
    }

    private val OP_FORMAT = Regex("^[Oo][Pp]\\d+(\\.\\d+)?$")

    /** Set number of an `OPnn` / `OPnn.5` format, or null for anything else. */
    private fun formatNumber(format: String?): Double? =
        format?.takeIf { OP_FORMAT.matches(it) }?.drop(2)?.toDoubleOrNull()

    /** The newest format in the data (`OP18`), the one the tab shows; null when no event has one. */
    fun currentFormat(events: List<TournamentEvent>): String? {
        var best: Pair<String, Double>? = null
        for (e in events) {
            val n = formatNumber(e.format) ?: continue
            if (best == null || n > best.second) best = e.format!!.uppercase() to n
        }
        return best?.first
    }

    /** Events played in [format] (case-insensitive); every event when [format] is null. */
    fun eventsInFormat(events: List<TournamentEvent>, format: String?): List<TournamentEvent> =
        if (format == null) events else events.filter { (it.format ?: "").uppercase() == format.uppercase() }

    /**
     * Turns a published decklist into a deck the app can save. Cards are added
     * in ID order under the normal deck rules (colors, 4 copies, 50 cards);
     * anything unknown or illegal is reported in `skipped` instead. Null when
     * the standing has no list or its Leader isn't a known Leader card.
     */
    fun deckImport(standing: TournamentStanding, lookup: (String) -> Card?): DeckImport? {
        val list = standing.cards ?: return null
        val leader = lookup(standing.leader)?.takeIf { it.isLeader } ?: return null
        val cards = mutableMapOf<String, Int>()
        val skipped = mutableMapOf<String, Int>()
        for (id in list.keys.sorted()) {
            val wanted = list[id] ?: 0
            val card = lookup(id)
            var added = 0
            while (card != null && added < wanted && DeckRules.additionViolation(card, cards, leader) == null) {
                cards[id] = (cards[id] ?: 0) + 1
                added++
            }
            if (added < wanted) skipped[id] = wanted - added
        }
        return DeckImport(leader.id, cards, skipped)
    }

    /** Name of a deck imported from a tournament: "Monkey.D.Luffy · 1st Treasure Cup Sofia". */
    fun importedDeckName(event: TournamentEvent, standing: TournamentStanding, leaderName: String): String =
        "$leaderName · ${placeLabel(standing.place)} ${event.name}"
}

/** The bundled results, replaced by the daily download. Same pattern as [PlayRateStore]. */
class TournamentStore(val dataset: TournamentDataset) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): TournamentDataset? = runCatching { json.decodeFromString<TournamentDataset>(text) }.getOrNull()

        /** The newer of the downloaded and the bundled dataset (by `generatedAt`). */
        fun preferred(cached: TournamentDataset?, bundled: TournamentDataset): TournamentDataset =
            if (cached != null && cached.generatedAt > bundled.generatedAt) cached else bundled

        fun from(cached: String?, bundled: String?): TournamentStore =
            TournamentStore(preferred(cached?.let(::decode), bundled?.let(::decode) ?: TournamentDataset.EMPTY))
    }
}
