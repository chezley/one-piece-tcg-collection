package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * Spoilers: the next sets Bandai has announced (release dates, contents,
 * product and feature art), their card list (cards from Bandai's card list
 * merged with the featured cards on Bandai's reveal site) and links to Bandai.
 * Built daily by tools/fetch_spoilers.py. Port of web/src/lib/spoilers.ts and
 * iOS Spoilers/Spoilers.swift; SpoilersTest mirrors their tests.
 */

@Serializable
data class SpoilerCard(
    val id: String,
    val name: String,
    val rarity: String,
    val category: String,
    val colors: List<String>,
    val cost: Int? = null,
    val life: Int? = null,
    val power: Int? = null,
    val counter: Int? = null,
    val attribute: String? = null,
    val traits: List<String> = emptyList(),
    val effect: String? = null,
    val trigger: String? = null,
    val imageURL: String? = null,
    /** Where an unofficial spoiler came from ("optcg.gg"); absent for Bandai's own card list. */
    val source: String? = null,
    /** The card's page at that source. */
    val sourceURL: String? = null,
)

@Serializable
data class SpoilerImage(/** Name the website mirrors it under; the app loads [url] directly. */ val id: String, val url: String)

/** A card featured on Bandai's reveal site for the set (before it has full card data). */
@Serializable
data class SpoilerReveal(
    val id: String,
    val name: String,
    /** Bandai's line about it ("Now Available as a Super Leader Alt-Art Card!"). */
    val caption: String? = null,
    val image: SpoilerImage? = null,
)

@Serializable
data class SpoilerSet(
    /** Card-ID prefix, `OP19`. */
    val id: String,
    /** Product code, `OP-19`. */
    val code: String,
    val name: String,
    /** "Booster Pack", "Extra Booster", "Starter Deck"… */
    val kind: String,
    /** `YYYY-MM-DD`. */
    val releaseDate: String,
    val preReleaseDate: String? = null,
    val price: String? = null,
    /** "126+1 types in total" (boosters) or the deck's contents. */
    val contents: String? = null,
    val description: String? = null,
    val highlights: List<String> = emptyList(),
    val images: List<SpoilerImage> = emptyList(),
    /** Official product page. */
    val url: String,
    /** Bandai's reveal site for the set, once it has one. */
    val revealURL: String? = null,
    /** The set on Bandai's card list, once it's listed. */
    val cardListURL: String? = null,
    /** OPTCG.GG's spoiler page, when [cards] includes its spoilers. */
    val communityURL: String? = null,
    /** Card Kaizoku's spoiler page for the set, when [cards] includes its spoilers. Absent in older data. */
    val kaizokuURL: String? = null,
    /** Cards from Bandai's card list not yet in the catalog, by card ID. */
    val cards: List<SpoilerCard> = emptyList(),
    /** Cards featured on the reveal site, in Bandai's order. Absent in older data. */
    val reveals: List<SpoilerReveal>? = null,
)

/** One row of a set's card list: full card data, a reveal-site feature, or both. */
data class SpoilerEntry(val id: String, val name: String, val card: SpoilerCard? = null, val reveal: SpoilerReveal? = null)

data class SpoilerLink(val label: String, val url: String)

@Serializable
data class SpoilerDataset(val generatedAt: String, val sets: List<SpoilerSet>) {
    companion object {
        val EMPTY = SpoilerDataset("", emptyList())
    }
}

object Spoilers {
    /** Today's date in the user's time zone, `YYYY-MM-DD`. */
    fun todayISO(zone: ZoneId = ZoneId.systemDefault(), now: java.time.Instant = java.time.Instant.now()): String =
        now.atZone(zone).toLocalDate().toString()

    private fun day(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    /** Whole days from [today] to [day] (both `YYYY-MM-DD`); negative once it's past. */
    fun daysUntil(day: String, today: String): Int {
        val d = day(day) ?: return 0
        val t = day(today) ?: return 0
        return ChronoUnit.DAYS.between(t, d).toInt()
    }

    /** "Out today", "Tomorrow", "In 16 days" or "Out now". */
    fun countdownLabel(day: String, today: String): String {
        val n = daysUntil(day, today)
        return when {
            n < 0 -> "Out now"
            n == 0 -> "Out today"
            n == 1 -> "Tomorrow"
            else -> "In $n days"
        }
    }

    /** Sets not released before [today], soonest first (ties by code). */
    fun upcomingSets(sets: List<SpoilerSet>, today: String): List<SpoilerSet> =
        sets.filter { it.releaseDate >= today }.sortedWith(compareBy({ it.releaseDate }, { it.code }))

    private val TYPES = Regex("""(\d+(?:\s*\+\s*\d+)*)\s*types""", RegexOption.IGNORE_CASE)

    /** Card types in a booster from its contents: "126+1 types in total" → 127; null if not stated. */
    fun totalTypes(contents: String?): Int? {
        val m = TYPES.find(contents ?: return null) ?: return null
        return m.groupValues[1].split("+").sumOf { it.trim().toIntOrNull() ?: 0 }
    }

    /**
     * The set's card list: every card from Bandai's card list plus every card
     * featured on its reveal site, one row per card number, sorted by number.
     */
    fun cardList(set: SpoilerSet): List<SpoilerEntry> {
        val byId = mutableMapOf<String, SpoilerEntry>()
        set.cards.forEach { byId[it.id] = SpoilerEntry(it.id, it.name, card = it) }
        set.reveals.orEmpty().forEach { r ->
            byId[r.id] = byId[r.id]?.copy(reveal = r) ?: SpoilerEntry(r.id, r.name, reveal = r)
        }
        return byId.values.sortedBy { it.id }
    }

    /** Display names of unofficial spoiler sources. */
    val SOURCE_NAMES = mapOf("cardkaizoku.com" to "Card Kaizoku", "optcg.gg" to "OPTCG.GG")

    /** "Card Kaizoku" or "OPTCG.GG" for a card from an unofficial source, null for Bandai's own data. */
    fun sourceName(card: SpoilerCard?): String? {
        val source = card?.source?.takeIf { it.isNotEmpty() } ?: return null
        return SOURCE_NAMES[source] ?: source
    }

    /**
     * Links for the set: Bandai's reveal site and card list when they exist, its
     * product page, and the community spoiler pages (Card Kaizoku, OPTCG.GG) whose cards are used.
     */
    fun setLinks(set: SpoilerSet): List<SpoilerLink> = buildList {
        set.revealURL?.takeIf { it.isNotEmpty() }?.let { add(SpoilerLink("Bandai's reveal site", it)) }
        set.cardListURL?.takeIf { it.isNotEmpty() }?.let { add(SpoilerLink("Bandai's card list", it)) }
        add(SpoilerLink("Official product page", set.url))
        set.kaizokuURL?.takeIf { it.isNotEmpty() }?.let { add(SpoilerLink("Spoilers on Card Kaizoku", it)) }
        set.communityURL?.takeIf { it.isNotEmpty() }?.let { add(SpoilerLink("Spoilers on OPTCG.GG", it)) }
    }

    /** "12 of 127 cards revealed", "3 cards revealed" or "No cards revealed yet". */
    fun revealLabel(set: SpoilerSet): String {
        val n = cardList(set).size
        if (n == 0) return "No cards revealed yet"
        val noun = if (n == 1) "card" else "cards"
        val total = totalTypes(set.contents)
        return if (total != null && total >= n) "$n of $total $noun revealed" else "$n $noun revealed"
    }

    private val ALL_COLORS = listOf("Red", "Green", "Blue", "Purple", "Black", "Yellow")

    /**
     * The colors to offer as card-list filters. A starter deck only holds cards
     * in its Leader's colors, so once its Leader is revealed only those are
     * offered; every other set offers all six. In the usual color order.
     */
    fun filterColors(set: SpoilerSet): List<String> {
        if (!set.kind.contains("starter", ignoreCase = true)) return ALL_COLORS
        val leaderColors = set.cards.filter { it.category == "Leader" }.flatMap { it.colors }.toSet()
        return if (leaderColors.isEmpty()) ALL_COLORS else ALL_COLORS.filter { it in leaderColors }
    }

    /**
     * Card-list rows matching every word of [query] (name, number, Bandai's
     * caption, and for full cards category, trait and effect; case-insensitive)
     * and, if given, a [color]. Reveal-only rows have no color, so a color
     * filter leaves them out. Keeps the list's order.
     */
    fun filterCardList(entries: List<SpoilerEntry>, query: String, color: String? = null): List<SpoilerEntry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return entries.filter { e ->
            if (color != null && e.card?.colors?.contains(color) != true) return@filter false
            if (words.isEmpty()) return@filter true
            val parts = mutableListOf(e.name, e.id, e.reveal?.caption ?: "")
            e.card?.let { c -> parts += listOf(c.category) + c.traits + listOf(c.effect ?: "", c.trigger ?: "") }
            val haystack = parts.joinToString(" ").lowercase()
            words.all { haystack.contains(it) }
        }
    }
}

/** The bundled spoilers, replaced by the daily download. Same pattern as [TournamentStore]. */
class SpoilerStore(val dataset: SpoilerDataset) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun decode(text: String): SpoilerDataset? = runCatching { json.decodeFromString<SpoilerDataset>(text) }.getOrNull()

        /** The newer of the downloaded and the bundled dataset (by `generatedAt`). */
        fun preferred(cached: SpoilerDataset?, bundled: SpoilerDataset): SpoilerDataset =
            if (cached != null && cached.generatedAt > bundled.generatedAt) cached else bundled

        fun from(cached: String?, bundled: String?): SpoilerStore =
            SpoilerStore(preferred(cached?.let(::decode), bundled?.let(::decode) ?: SpoilerDataset.EMPTY))
    }
}
