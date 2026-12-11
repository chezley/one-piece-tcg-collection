package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

// Per-leader card play rates computed by tools/fetch_playrates.py from
// tournament decklists, split into OPTCGSim-hosted events and all other
// events, and decklists posted on X; plus head-to-head matchups. Port of DeckBuilding/PlayRates.swift and web/src/lib/playRates.ts.

@Serializable
data class CardPlayRate(
    /** Share (0..1) of this leader's decklists running at least one copy. */
    val rate: Double,
    /** Average copies in the decklists that run it. */
    val avgCopies: Double,
    val tournamentRate: Double? = null,
    val simRate: Double? = null,
    /** Rate among decklists posted on X (null if none for this leader). */
    val xRate: Double? = null,
)

@Serializable
data class LeaderPlayRates(
    /** Full decklists: the only data card play rates come from. */
    val decks: Int,
    val tournamentDecks: Int,
    val simDecks: Int,
    /** Full decklists posted on X. */
    val xDecks: Int? = null,
    /** Every appearance, including events that publish only the Leader. */
    val entries: Int? = null,
    val tournamentEntries: Int? = null,
    val simEntries: Int? = null,
    val xEntries: Int? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val ties: Int? = null,
    val cards: Map<String, CardPlayRate> = emptyMap(),
) {
    /** How often this Leader was played, counting leader-only events too. */
    val appearances: Int get() = entries ?: decks

    /** Share of games won (ties count as games), or null without a record. */
    val winRate: Double?
        get() {
            val games = (wins ?: 0) + (losses ?: 0) + (ties ?: 0)
            return if (games > 0) (wins ?: 0).toDouble() / games else null
        }
}

/**
 * One Leader's games against one opponent. The turn-order split is only
 * present when a source records who went first.
 */
@Serializable
data class MatchupRecord(
    val games: Int,
    val wins: Int,
    val firstGames: Int? = null,
    val firstWins: Int? = null,
    val secondGames: Int? = null,
    val secondWins: Int? = null,
)

@Serializable
data class PlayRateDataset(
    val generatedAt: String = "",
    val windowDays: Int = 0,
    val from: String = "",
    val to: String = "",
    /** The newest set the window covers (e.g. "OP-13"); null in older files. */
    val set: String? = null,
    val leaders: Map<String, LeaderPlayRates> = emptyMap(),
    /** Leader -> opponent -> that Leader's games against it. */
    val matchups: Map<String, Map<String, MatchupRecord>>? = null,
) {
    companion object {
        val EMPTY = PlayRateDataset()
    }
}

/** Read-only lookup over a [PlayRateDataset]. */
class PlayRateStore(val dataset: PlayRateDataset) {

    /** Everything known about a Leader, including leader-only appearances. */
    fun leader(leaderId: String): LeaderPlayRates? = dataset.leaders[leaderId]

    /** The Leader's stats only if it has full decklists, i.e. card play rates. */
    fun cardPlayRates(leaderId: String): LeaderPlayRates? = dataset.leaders[leaderId]?.takeIf { it.decks > 0 }

    /** Number of full decklists for a leader (0 if none). */
    fun sampleSize(leaderId: String): Int = dataset.leaders[leaderId]?.decks ?: 0

    fun appearances(leaderId: String): Int = dataset.leaders[leaderId]?.appearances ?: 0

    /** Leader IDs, most-played first (all appearances), then by ID. */
    fun sortedLeaders(leaderIds: List<String>): List<String> =
        leaderIds.sortedWith(compareByDescending<String> { appearances(it) }.thenBy { it })

    fun playRate(cardId: String, leaderId: String): CardPlayRate? = dataset.leaders[leaderId]?.cards?.get(cardId)

    /**
     * Sorts card IDs by play rate with [leaderId], highest first. Cards without
     * data sort last; ties break on average copies, then card ID.
     */
    fun sortedByPlayRate(cardIds: List<String>, leaderId: String): List<String> {
        val cards = dataset.leaders[leaderId]?.cards.orEmpty()
        return cardIds.sortedWith(
            compareByDescending<String> { cards[it]?.rate ?: -1.0 }
                .thenByDescending { cards[it]?.avgCopies ?: 0.0 }
                .thenBy { it },
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): PlayRateDataset? = runCatching { json.decodeFromString<PlayRateDataset>(text) }.getOrNull()

        /** An empty store if [text] can't be parsed, so the deck builder still works without stats. */
        fun parse(text: String): PlayRateStore = PlayRateStore(decode(text) ?: PlayRateDataset.EMPTY)

        /** The newer of the downloaded and the bundled dataset (by `generatedAt`). */
        fun preferred(cached: PlayRateDataset?, bundled: PlayRateDataset): PlayRateDataset =
            if (cached != null && cached.generatedAt > bundled.generatedAt) cached else bundled

        /** The downloaded dataset if it is newer than the bundled one. */
        fun from(cached: String?, bundled: String?): PlayRateStore =
            PlayRateStore(preferred(cached?.let(::decode), bundled?.let(::decode) ?: PlayRateDataset.EMPTY))
    }
}

fun percent(value: Double): String = "${(value * 100).roundToInt()}%"
