package com.chezley.onepiecetcg.data.account

import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.domain.Friend
import com.chezley.onepiecetcg.domain.FriendGame
import com.chezley.onepiecetcg.domain.Friends
import com.chezley.onepiecetcg.domain.FriendsOverview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * The app's side of Friends (ticket #191): talks to /api/friends/… (`web/worker/friends.ts`) with
 * the account's session token ([AccountStore.authorizedRequest]). Port of the website's
 * `web/src/state/friends.ts` and iOS `Account/FriendsService.swift`; the logic is domain/Friends.kt.
 * The friends list is also kept in [storage] (`friends.json`) so My games can name friends offline.
 */
class FriendsClient(private val account: AccountStore, private val storage: File) {
    sealed interface Status {
        data object Loading : Status
        /** Signed out, or accounts are off: Friends needs an account. */
        data object SignedOut : Status
        data class Ready(val overview: FriendsOverview) : Status
        data class Failed(val code: String) : Status
    }

    data class State(
        val status: Status = Status.Loading,
        /** The server's list, else the last one seen (offline). */
        val friends: List<Friend> = emptyList(),
    ) {
        val overview: FriendsOverview? get() = (status as? Status.Ready)?.overview
    }

    @Serializable private data class Added(val friend: Friend)
    @Serializable private data class Games(val games: List<FriendGame>)

    private val cacheFile get() = File(storage, "friends.json")
    private val listSerializer = ListSerializer(Friend.serializer())

    private val _state = MutableStateFlow(State(friends = readCache()))
    val state: StateFlow<State> = _state

    suspend fun reload() {
        if (!account.hasSession) { setSignedOut(); return }
        try {
            val overview = Account.json.decodeFromString(FriendsOverview.serializer(), account.authorizedRequest("GET", "/api/friends"))
            _state.update { it.copy(status = Status.Ready(overview), friends = overview.friends) }
            writeCache(overview.friends)
        } catch (e: AccountStore.ApiError) {
            if (e.status == 401 || e.code == "unavailable") setSignedOut()
            else _state.update { it.copy(status = Status.Failed(e.code)) }
        } catch (e: Exception) {
            _state.update { it.copy(status = Status.Failed("offline")) }
        }
    }

    /** Adds the player whose code this is. Returns a message to show. */
    suspend fun add(code: String): String = run {
        val body = JsonObject(mapOf("code" to JsonPrimitive(code))).toString()
        val added = Account.json.decodeFromString(Added.serializer(), account.authorizedRequest("POST", "/api/friends", body))
        "${Friends.name(added.friend)} is now your friend."
    }

    /** Removes a friend (both ways). Returns an error message, or null when it worked. */
    suspend fun remove(friend: Friend): String? = try {
        account.authorizedRequest("DELETE", "/api/friends/${friend.id}")
        reload()
        null
    } catch (e: Exception) {
        message(e)
    }

    suspend fun setName(name: String): String = run {
        val trimmed = name.trim()
        val body = JsonObject(mapOf("name" to if (trimmed.isEmpty()) JsonNull else JsonPrimitive(trimmed))).toString()
        account.authorizedRequest("PUT", "/api/friends/name", body)
        "Name saved."
    }

    suspend fun newCode(): String = run {
        account.authorizedRequest("POST", "/api/friends/code")
        "You have a new friend code."
    }

    /** The friend's synced games against you. */
    suspend fun games(friend: Friend): List<FriendGame> =
        Account.json.decodeFromString(Games.serializer(), account.authorizedRequest("GET", "/api/friends/${friend.id}/games")).games

    private suspend fun run(action: suspend () -> String): String = try {
        val text = action()
        reload()
        text
    } catch (e: Exception) {
        message(e)
    }

    private fun setSignedOut() {
        _state.update { State(status = Status.SignedOut, friends = emptyList()) }
        writeCache(emptyList())
    }

    private fun readCache(): List<Friend> =
        runCatching { Account.json.decodeFromString(listSerializer, cacheFile.readText()) }.getOrDefault(emptyList())

    private fun writeCache(list: List<Friend>) {
        runCatching { storage.mkdirs(); cacheFile.writeText(Account.json.encodeToString(listSerializer, list)) }
    }

    companion object {
        fun message(e: Exception): String = Friends.errorMessage((e as? AccountStore.ApiError)?.code ?: "failed")
    }
}
