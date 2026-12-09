package com.chezley.onepiecetcg.domain

/*
 * Meta Leaders and head-to-head matchups from the play-rate dataset.
 * Port of web/src/lib/matchups.ts and iOS DeckBuilding/Matchups.swift;
 * MatchupsTest mirrors their tests.
 */

data class MetaLeader(
    val id: String,
    /** Times played, including leader-only events. */
    val entries: Int,
    /** Share (0..1) of all Leader appearances in the dataset. */
    val playShare: Double,
    val games: Int,
    /** Raw win rate (ties count as games). */
    val winRate: Double,
    /** Win rate adjusted for sample size: the ranking key. */
    val score: Double,
)

data class MatchupSplit(val games: Int, val wins: Int) {
    /** Null without games. */
    val winRate: Double? get() = if (games > 0) wins.toDouble() / games else null
}

data class MatchupRow(
    val opponent: String,
    val overall: MatchupSplit,
    /** Null when no source recorded who went first. */
    val first: MatchupSplit?,
    val second: MatchupSplit?,
)

object Matchups {
    /** How many Leaders the matchup chart shows. */
    const val META_SIZE = 20
    /** A Leader needs at least this share of all appearances to be ranked. */
    const val MIN_PLAY_SHARE = 0.01
    /** ...and at least this many games on record. */
    const val MIN_GAMES = 20
    /**
     * Win rates are pulled towards 50% as if every Leader had also played this
     * many extra games at exactly 50%, so a Leader that went 3-0 doesn't
     * outrank one that went 300-200.
     */
    const val PRIOR_GAMES = 100
    /** Matchups with fewer games than this are shown as unreliable. */
    const val LOW_SAMPLE_GAMES = 10

    fun gamesPlayed(stats: LeaderPlayRates): Int = (stats.wins ?: 0) + (stats.losses ?: 0) + (stats.ties ?: 0)

    fun adjustedWinRate(wins: Int, games: Int, prior: Int = PRIOR_GAMES): Double =
        (wins + prior / 2.0) / (games + prior)

    /**
     * The [count] best Leaders of the meta: among Leaders with at least
     * MIN_PLAY_SHARE of appearances and MIN_GAMES games, highest adjusted win
     * rate first (ties: more played, then card ID).
     */
    fun metaLeaders(dataset: PlayRateDataset, count: Int = META_SIZE): List<MetaLeader> {
        val total = dataset.leaders.values.sumOf { it.appearances }
        if (total <= 0) return emptyList()
        return dataset.leaders.map { (id, stats) ->
            val games = gamesPlayed(stats)
            val wins = stats.wins ?: 0
            MetaLeader(
                id = id,
                entries = stats.appearances,
                playShare = stats.appearances.toDouble() / total,
                games = games,
                winRate = if (games > 0) wins.toDouble() / games else 0.0,
                score = adjustedWinRate(wins, games),
            )
        }
            .filter { it.playShare >= MIN_PLAY_SHARE && it.games >= MIN_GAMES }
            .sortedWith(compareByDescending<MetaLeader> { it.score }.thenByDescending { it.entries }.thenBy { it.id })
            .take(count)
    }

    /** [leaderId]'s record against each of [opponents] (itself skipped), in the given order. */
    fun rows(dataset: PlayRateDataset, leaderId: String, opponents: List<String>): List<MatchupRow> {
        val versus = dataset.matchups?.get(leaderId).orEmpty()
        return opponents.filter { it != leaderId }.map { opponent ->
            val record = versus[opponent]
            MatchupRow(
                opponent = opponent,
                overall = MatchupSplit(record?.games ?: 0, record?.wins ?: 0),
                first = record?.firstGames?.let { MatchupSplit(it, record.firstWins ?: 0) },
                second = record?.secondGames?.let { MatchupSplit(it, record.secondWins ?: 0) },
            )
        }
    }

    /** Whether any matchup in the dataset records who went first. */
    fun hasTurnOrderData(dataset: PlayRateDataset): Boolean =
        dataset.matchups.orEmpty().values.any { versus -> versus.values.any { it.firstGames != null } }
}
