package com.chezley.onepiecetcg.domain

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate

/*
 * Personal matchup tracker (ticket #129): games the user logs by hand, their record per opposing
 * Leader, and how it compares with the meta's matchup win rates (Matchups.kt).
 * Port of web/src/lib/gameLog.ts ↔ iOS DeckBuilding/GameLog.swift. Change them together;
 * GameLogTest mirrors gameLog.test.ts and GameLogTests.swift.
 *
 * Games are saved in SharedPreferences (`GameLogStore`, like the website's `optcg.games.v1`) and
 * travel in the backup file (`games`, optional: older app versions ignore it). There's no
 * importer: OPTCGSim publishes no player data and Limitless has no per-player API (see #129).
 */

/** Where a game was played. */
enum class Venue(val raw: String, val label: String) {
    OPTCGSIM("optcgsim", "OPTCGSim"),
    LOCALS("locals", "Locals"),
    REGIONAL("regional", "Regional"),
    OTHER("other", "Other");

    companion object {
        /** An unknown venue is [OTHER]. */
        fun from(raw: String?): Venue = entries.firstOrNull { it.raw == raw } ?: OTHER
    }
}

/** One logged game, in the backup file's shape (`Backup.games`). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LoggedGame(
    val id: String,
    /** Day the game was played, YYYY-MM-DD. */
    val date: String,
    /** The user's Leader (kept even when the deck is deleted). */
    val leaderId: String,
    /** The saved deck the user played, when there was one. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val deckId: String? = null,
    /** The opponent's Leader. */
    val opponentId: String,
    val won: Boolean,
    val wentFirst: Boolean,
    /** Any text: an unknown venue reads as "other" ([Venue.from]). */
    val venue: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val note: String? = null,
    /** When it was logged (ISO): orders games of the same day. */
    val loggedAt: String,
    /** The opponent, when it was a friend (their account ID; ticket #191, Friends.kt). Last, so positional calls stay valid. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val friendId: String? = null,
)

enum class DateRange(val raw: String, val label: String) {
    ALL("all", "All time"),
    LAST_30("30d", "Last 30 days"),
    LAST_90("90d", "Last 90 days"),
    SET("set", "This set"),
}

enum class Verdict(val label: String) { BETTER("Better"), WORSE("Worse"), EVEN("Even") }

data class GameRecord(val overall: MatchupSplit, val first: MatchupSplit, val second: MatchupSplit)

data class MyMatchupRow(
    val leaderId: String,
    val opponentId: String,
    val record: GameRecord,
    /** The meta's record of [leaderId] against [opponentId] (null: no meta games). */
    val meta: MatchupSplit?,
    val verdict: Verdict?,
)

object GameLog {
    /** Longest note kept; longer ones are cut. */
    const val MAX_NOTE_LENGTH = 500
    /** The user needs this many games against a Leader before it's compared with the meta… */
    const val MIN_MY_GAMES = 3
    /** …the meta needs at least this many… */
    const val MIN_META_GAMES = Matchups.LOW_SAMPLE_GAMES
    /** …and the win rates must differ by at least this much to count as better or worse. */
    const val VERDICT_MARGIN = 0.1

    private val DAY = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val listSerializer = ListSerializer(LoggedGame.serializer())

    fun isDay(text: String): Boolean = DAY.matches(text)

    /** Only known values: an unknown venue is "other", an empty note, deck or friend is left out, a long note is cut. */
    fun normalize(game: LoggedGame): LoggedGame = game.copy(
        venue = Venue.from(game.venue).raw,
        deckId = game.deckId?.ifEmpty { null },
        friendId = game.friendId?.ifEmpty { null },
        note = game.note.orEmpty().trim().take(MAX_NOTE_LENGTH).ifEmpty { null },
    )

    /** Newest first: by date, then by when it was logged, then by ID. */
    fun sorted(games: List<LoggedGame>): List<LoggedGame> =
        games.sortedWith(compareByDescending<LoggedGame> { it.date }.thenByDescending { it.loggedAt }.thenBy { it.id })

    /**
     * Validates decoded games: null if any has the wrong shape (empty IDs or Leaders, a date that
     * isn't YYYY-MM-DD). Same IDs: the first one is kept. Normalized, newest first.
     */
    fun validated(games: List<LoggedGame>): List<LoggedGame>? {
        if (!games.all { it.id.isNotEmpty() && isDay(it.date) && it.leaderId.isNotEmpty() && it.opponentId.isNotEmpty() }) return null
        return sorted(games.distinctBy { it.id }.map(::normalize))
    }

    /** Decodes saved or imported games (JSON). Null when the text isn't a valid list. */
    fun parse(text: String): List<LoggedGame>? =
        runCatching { json.decodeFromString(listSerializer, text) }.getOrNull()?.let(::validated)

    fun encode(games: List<LoggedGame>): String = json.encodeToString(listSerializer, games)

    /** Games of one saved deck (null: all) between [from] and [to] (YYYY-MM-DD, both included; null: no limit). */
    fun filter(games: List<LoggedGame>, deckId: String? = null, from: String? = null, to: String? = null): List<LoggedGame> =
        games.filter { g ->
            (deckId == null || g.deckId == deckId) && (from == null || g.date >= from) && (to == null || g.date <= to)
        }

    /** Adds [days] to a YYYY-MM-DD day. */
    fun addDays(day: String, days: Int): String =
        runCatching { LocalDate.parse(day).plusDays(days.toLong()).toString() }.getOrDefault(day)

    /** First day of a range ending [today] (null: no limit). [DateRange.SET] starts on the meta data's first day ([setStart]), else no limit. */
    fun rangeStart(range: DateRange, today: String, setStart: String? = null): String? = when (range) {
        DateRange.ALL -> null
        DateRange.LAST_30 -> addDays(today, -29)
        DateRange.LAST_90 -> addDays(today, -89)
        DateRange.SET -> setStart?.takeIf { isDay(it) }
    }

    /** Wins and games, overall and by who went first. */
    fun record(games: List<LoggedGame>): GameRecord {
        fun split(gs: List<LoggedGame>) = MatchupSplit(games = gs.size, wins = gs.count { it.won })
        return GameRecord(split(games), split(games.filter { it.wentFirst }), split(games.filter { !it.wentFirst }))
    }

    /**
     * How the user's record compares with the meta's: null when either sample is too small
     * (under [MIN_MY_GAMES] or [MIN_META_GAMES] games), else better / worse by at least [VERDICT_MARGIN], or even.
     */
    fun verdict(mine: MatchupSplit, meta: MatchupSplit?): Verdict? {
        val myRate = mine.winRate ?: return null
        val metaRate = meta?.winRate ?: return null
        if (mine.games < MIN_MY_GAMES || meta.games < MIN_META_GAMES) return null
        val diff = myRate - metaRate
        // A little slack so 0.1 exactly (e.g. 0.6 vs 0.5) counts despite rounding.
        return when {
            diff >= VERDICT_MARGIN - 1e-9 -> Verdict.BETTER
            diff <= -VERDICT_MARGIN + 1e-9 -> Verdict.WORSE
            else -> Verdict.EVEN
        }
    }

    /**
     * The user's record per (own Leader, opposing Leader), most games first (then Leader and
     * opponent IDs), each next to the meta's record for the same matchup.
     */
    fun myMatchups(games: List<LoggedGame>, dataset: PlayRateDataset): List<MyMatchupRow> =
        games.groupBy { it.leaderId to it.opponentId }.map { (key, list) ->
            val (leaderId, opponentId) = key
            val meta = dataset.matchups?.get(leaderId)?.get(opponentId)?.takeIf { it.games > 0 }?.let { MatchupSplit(it.games, it.wins) }
            val record = record(list)
            MyMatchupRow(leaderId, opponentId, record, meta, verdict(record.overall, meta))
        }.sortedWith(compareByDescending<MyMatchupRow> { it.record.overall.games }.thenBy { it.leaderId }.thenBy { it.opponentId })

    /** Whether a game can be logged with a deck: complete ones only (a Leader and a full 50-card main deck). */
    fun isLoggable(leaderId: String?, mainDeckCount: Int): Boolean =
        !leaderId.isNullOrEmpty() && mainDeckCount == DeckRules.MAIN_DECK_SIZE

    /** How a deck is offered in Log a game: its name and whether it's Competitive or Casual. */
    fun deckChoiceLabel(name: String, format: DeckFormat): String = "$name (${format.title})"

    /** The game logged last (by when it was logged): the form starts from its deck and venue. */
    fun lastLogged(games: List<LoggedGame>): LoggedGame? {
        var last: LoggedGame? = null
        for (g in games) if (last == null || g.loggedAt > last.loggedAt) last = g
        return last
    }
}
