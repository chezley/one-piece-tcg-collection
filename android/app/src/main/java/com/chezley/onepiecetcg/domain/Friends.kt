package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable

/*
 * Friends and head-to-head scores (ticket #191): friend codes and invite links, how friends are
 * named, and the head-to-head score with a friend, from your games against them and theirs
 * against you (a game both of you logged counts once).
 * Port of web/src/lib/friends.ts ↔ iOS DeckBuilding/Friends.swift. Change them together;
 * FriendsTest mirrors friends.test.ts and FriendsTests.swift.
 * Server: web/worker/friends.ts (/api/friends/…); network side: data/account/FriendsClient.kt.
 */

/** A friend. [name] null: they haven't chosen a name for Friends yet. */
@Serializable
data class Friend(val id: String, val name: String? = null, /** When you became friends (ISO). */ val since: String)

/** GET /api/friends */
@Serializable
data class FriendsOverview(
    /** Your code, for friends to add you with. */
    val code: String,
    /** Your name as friends see it. */
    val name: String? = null,
    val friends: List<Friend>,
)

/** One of a friend's games against you, as they logged it: their Leader, their result. */
@Serializable
data class FriendGame(
    val id: String,
    val date: String,
    val leaderId: String,
    val opponentId: String,
    val won: Boolean,
    val wentFirst: Boolean,
    val loggedAt: String,
)

/** Who logged a head-to-head game. */
enum class H2HSource { BOTH, MINE, THEIRS }

/** A game between you and a friend, from your side: your Leader, your result. */
data class H2HGame(
    val date: String,
    val leaderId: String,
    val opponentId: String,
    val won: Boolean,
    val wentFirst: Boolean,
    /** When it was logged (yours when you both did): orders games of the same day. */
    val loggedAt: String,
    val source: H2HSource,
    /** You both logged it and both said you won (or both lost): it counts for neither. */
    val disputed: Boolean,
)

data class H2HMatchup(
    /** Your Leader. */
    val leaderId: String,
    /** Your friend's Leader. */
    val opponentId: String,
    val record: MatchupSplit,
)

data class HeadToHead(
    /** Your wins and games against the friend (disputed games left out). */
    val overall: MatchupSplit,
    /** Games you both logged with the same result for both of you. */
    val disputed: Int,
    /** Per Leader matchup, most games first (then your Leader and theirs). */
    val matchups: List<H2HMatchup>,
)

object Friends {
    /** Friend codes: 8 characters without look-alikes (no 0/O, 1/I/L). Same as web/worker/friends.ts. */
    const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val CODE_LENGTH = 8
    /** Longest name shown to friends (the server cuts longer ones). */
    const val MAX_FRIEND_NAME = 30

    val ERRORS: Map<String, String> = mapOf(
        "not_found" to "No player has that friend code. Check it and try again.",
        "self" to "That’s your own friend code.",
        "already_friends" to "You’re already friends.",
        "too_many_friends" to "You (or they) have reached the limit of 200 friends.",
        "rate_limited" to "Too many attempts. Please wait a few minutes and try again.",
        "unauthorized" to "You’ve been signed out. Please sign in again.",
        "unavailable" to "Friends aren’t available right now. Please try again later.",
        "not_a_friend_code" to "That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.",
    )
    const val ERROR_FALLBACK = "That didn’t work. Please try again."

    fun errorMessage(code: String): String = ERRORS[code] ?: ERROR_FALLBACK

    private val LINK = Regex("""(?:[?&]friend=|/friend/)([A-Za-z0-9-]+)""")

    /**
     * The friend code in what the user typed, pasted or scanned (a friend QR code holds the invite
     * link): the code itself in any case, with spaces or dashes ("k7qm-2xpa"), or an invite link
     * (…/friend/K7QM2XPA, or the older …?friend=K7QM2XPA). Null when there's none.
     */
    fun parseCode(input: String): String? {
        val text = input.trim()
        val raw = LINK.find(text)?.groupValues?.get(1) ?: text
        val code = raw.uppercase().filter { !it.isWhitespace() && it != '-' }
        return code.takeIf { it.length == CODE_LENGTH && it.all { c -> c in CODE_ALPHABET } }
    }

    /** "K7QM-2XPA": easier to read out. */
    fun formatCode(code: String): String = if (code.length == CODE_LENGTH) "${code.take(4)}-${code.drop(4)}" else code

    /** The link that opens My games on the website and offers to add the code's owner. */
    fun inviteLink(code: String, origin: String = Account.API_ORIGIN): String = "$origin/friend/$code"

    /** How a friend is named in the apps. */
    fun name(friend: Friend?): String = name(friend?.name)

    fun name(name: String?): String = name?.trim()?.ifEmpty { null } ?: "Unnamed friend"

    /** Your logged games against this friend. */
    fun gamesAgainst(games: List<LoggedGame>, friendId: String): List<LoggedGame> = games.filter { it.friendId == friendId }

    /**
     * Puts your games against a friend and theirs against you together. Two logs are the same game
     * when they're on the same day with the same two Leaders the other way round; several such games
     * on one day pair up in the order they were logged. A game in both logs counts once (your copy);
     * a game only they logged is turned round to your side. Newest first.
     */
    fun matchGames(mine: List<LoggedGame>, theirs: List<FriendGame>): List<H2HGame> {
        fun key(date: String, leaderId: String, opponentId: String) = "$date|$leaderId|$opponentId"
        val waiting = LinkedHashMap<String, ArrayDeque<FriendGame>>()
        for (t in theirs.sortedWith(compareBy<FriendGame> { it.loggedAt }.thenBy { it.id })) {
            waiting.getOrPut(key(t.date, t.opponentId, t.leaderId)) { ArrayDeque() }.addLast(t)
        }
        val out = mutableListOf<H2HGame>()
        for (m in mine.sortedWith(compareBy<LoggedGame> { it.loggedAt }.thenBy { it.id })) {
            val match = waiting[key(m.date, m.leaderId, m.opponentId)]?.removeFirstOrNull()
            out += H2HGame(
                m.date, m.leaderId, m.opponentId, m.won, m.wentFirst, m.loggedAt,
                if (match == null) H2HSource.MINE else H2HSource.BOTH,
                match != null && match.won == m.won,
            )
        }
        for (list in waiting.values) for (t in list) {
            out += H2HGame(t.date, t.opponentId, t.leaderId, !t.won, !t.wentFirst, t.loggedAt, H2HSource.THEIRS, false)
        }
        return out.sortedWith(
            compareByDescending<H2HGame> { it.date }.thenByDescending { it.loggedAt }.thenBy { it.leaderId }.thenBy { it.opponentId },
        )
    }

    fun headToHead(games: List<H2HGame>): HeadToHead {
        val counted = games.filter { !it.disputed }
        val matchups = counted.groupBy { it.leaderId to it.opponentId }.map { (key, gs) ->
            H2HMatchup(key.first, key.second, MatchupSplit(gs.size, gs.count { it.won }))
        }.sortedWith(compareByDescending<H2HMatchup> { it.record.games }.thenBy { it.leaderId }.thenBy { it.opponentId })
        return HeadToHead(MatchupSplit(counted.size, counted.count { it.won }), games.size - counted.size, matchups)
    }

    /** "3–1": your wins, then theirs. */
    fun scoreLine(record: MatchupSplit): String = "${record.wins}–${record.games - record.wins}"
}
