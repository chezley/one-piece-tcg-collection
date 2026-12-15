package com.chezley.onepiecetcg.data.repository

import android.content.SharedPreferences
import com.chezley.onepiecetcg.domain.BackupCodec
import com.chezley.onepiecetcg.domain.GameLog
import com.chezley.onepiecetcg.domain.LoggedGame
import com.chezley.onepiecetcg.domain.Venue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * The games logged in My games (ticket #129), kept in SharedPreferences rather than the database,
 * so adding them needs no database migration, like [BinderArtStore] and iOS's `GameLogStore`.
 * Backups carry them (`Backup.games`). Text that can't be read is copied to [UNREADABLE_KEY]
 * before anything overwrites it, so nothing is lost. Without [prefs] (tests) the games only live
 * in memory.
 */
class GameLogStore(private val prefs: SharedPreferences? = null) {
    private val _games = MutableStateFlow(read())
    /** Newest first. */
    val games: StateFlow<List<LoggedGame>> = _games.asStateFlow()

    private fun read(): List<LoggedGame> {
        val text = prefs?.getString(KEY, null) ?: return emptyList()
        GameLog.parse(text)?.let { return it }
        if (prefs.getString(UNREADABLE_KEY, null) == null) prefs.edit().putString(UNREADABLE_KEY, text).apply()
        return emptyList()
    }

    /** Logs a game: the ID and logged time are filled in. */
    fun log(
        date: String, leaderId: String, deckId: String?, opponentId: String, won: Boolean, wentFirst: Boolean,
        venue: Venue, note: String?, now: Long = System.currentTimeMillis(), friendId: String? = null,
    ) {
        val game = GameLog.normalize(
            LoggedGame(
                id = UUID.randomUUID().toString(), date = date, leaderId = leaderId, deckId = deckId, opponentId = opponentId,
                won = won, wentFirst = wentFirst, venue = venue.raw, note = note, loggedAt = BackupCodec.formatDate(now),
                friendId = friendId,
            ),
        )
        replace(listOf(game) + _games.value)
    }

    fun delete(id: String) = replace(_games.value.filter { it.id != id })

    /** Replaces every game (restoring a backup, deleting all data). */
    fun replace(games: List<LoggedGame>) {
        val valid = GameLog.validated(games).orEmpty()
        prefs?.edit()?.apply {
            if (valid.isEmpty()) remove(KEY) else putString(KEY, GameLog.encode(valid))
        }?.apply()
        _games.value = valid
    }

    companion object {
        const val KEY = "gameLog"
        const val UNREADABLE_KEY = "gameLog.unreadable"
    }
}
