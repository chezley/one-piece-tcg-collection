package com.chezley.onepiecetcg.data.account

import android.os.Build
import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.domain.AccountInfo
import com.chezley.onepiecetcg.domain.AuthProvider
import com.chezley.onepiecetcg.domain.AuthResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's side of the accounts API (`web/worker/api.ts`). Port of iOS `AccountStore`
 * (OnePieceTCG/Account/AccountService.swift) and the website's `web/src/state/account.ts`:
 * - every sign-in method opens in the browser; the server returns to `logposedeck://auth?code=…`
 *   (MainActivity catches it) and the app swaps that one-time code, with the verifier only it
 *   knows, for a session token. (iOS has native Sign in with Apple; Android uses the web flow.)
 * - the session token lives in the app's private no-backup storage, never in the backup file.
 * Signing in is optional: everything else in the app works signed out.
 */
class AccountStore(
    private val storage: File,
    private val transport: Transport = HttpTransport(Account.API_ORIGIN),
) {
    /** One HTTP request: returns the status code and the body. */
    fun interface Transport {
        suspend fun send(method: String, path: String, body: String?, token: String?): Pair<Int, String>
    }

    enum class Status { LOADING, UNAVAILABLE, SIGNED_OUT, SIGNED_IN }

    data class State(
        val status: Status = Status.LOADING,
        val account: AccountInfo? = null,
        val providers: List<AuthProvider> = emptyList(),
        val isWorking: Boolean = false,
        /** Last outcome: success ([message]) or failure ([errorMessage]). */
        val message: String? = null,
        val errorMessage: String? = null,
    )

    class ApiError(val code: String, val status: Int) : Exception(code) {
        override val message: String get() = Account.authErrorMessage(code)
    }

    @Serializable private data class Config(val accounts: Boolean = false, val providers: List<String> = emptyList())
    @Serializable private data class TokenResponse(val token: String, val expiresAt: Double = 0.0)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val tokenFile get() = File(storage, "account_session")
    private val verifierFile get() = File(storage, "account_pending_verifier")

    private var token: String?
        get() = tokenFile.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
        set(value) { if (value == null) tokenFile.delete() else { storage.mkdirs(); tokenFile.writeText(value) } }

    // Loading

    suspend fun reload() {
        val config = try {
            Account.json.decodeFromString(Config.serializer(), request("GET", "/api/auth/config", auth = false))
        } catch (e: Exception) {
            _state.update { it.copy(status = Status.UNAVAILABLE) }
            return
        }
        val providers = AuthProvider.entries.filter { it.raw in config.providers }
        _state.update { it.copy(providers = providers) }
        if (!config.accounts || providers.isEmpty()) { _state.update { it.copy(status = Status.UNAVAILABLE) }; return }
        if (token == null) { _state.update { it.copy(status = Status.SIGNED_OUT, account = null) }; return }
        try {
            val account = Account.json.decodeFromString(AccountInfo.serializer(), request("GET", "/api/account"))
            _state.update { it.copy(status = Status.SIGNED_IN, account = account) }
        } catch (e: ApiError) {
            if (e.status == 401) { token = null; _state.update { it.copy(status = Status.SIGNED_OUT, account = null) } }
            else _state.update { it.copy(status = Status.UNAVAILABLE) }
        } catch (e: Exception) {
            // Offline or a server hiccup: keep the token and try again next time.
            _state.update { it.copy(status = Status.UNAVAILABLE) }
        }
    }

    // Signing in and linking

    /**
     * Starts a sign-in (or, when signed in, adds the method): returns the page to open in the
     * browser, or null on failure. The verifier is kept on disk in case Android stops the app
     * while the browser is open.
     */
    suspend fun startSignIn(provider: AuthProvider): String? {
        var url: String? = null
        perform {
            val verifier = Account.makeVerifier()
            val ticket = if (state.value.account != null) {
                Account.json.parseToJsonElement(request("POST", "/api/auth/link-ticket")).let { (it as JsonObject)["ticket"]?.jsonPrimitive?.content }
            } else null
            storage.mkdirs()
            verifierFile.writeText(verifier)
            url = Account.API_ORIGIN + Account.startPath(provider, Account.APP_PLATFORM, Account.challenge(verifier), ticket)
        }
        return url
    }

    /** Finishes a sign-in from the `logposedeck://auth?…` callback's query. */
    suspend fun handleCallback(query: String) {
        val verifier = verifierFile.takeIf { it.exists() }?.readText()
        verifierFile.delete()
        perform {
            when (val result = Account.parseAuthResult(query)) {
                is AuthResult.Code -> {
                    if (verifier == null) throw ApiError("expired", 0)
                    val body = encodeBody(mapOf("code" to result.code, "verifier" to verifier))
                    token = Account.json.decodeFromString(TokenResponse.serializer(), request("POST", "/api/auth/token", body, auth = false)).token
                    reload()
                    setMessage("Signed in.")
                }
                is AuthResult.Linked -> { reload(); setMessage("${result.provider.title} sign-in added.") }
                is AuthResult.SignedIn -> { reload(); setMessage("Signed in with ${result.provider.title}.") }
                is AuthResult.Error -> throw ApiError(result.code, 0)
                null -> throw ApiError("failed", 0)
            }
        }
    }

    // Account management

    suspend fun removeIdentity(provider: AuthProvider) = perform {
        request("DELETE", "/api/account/identities/${provider.raw}")
        setMessage("${provider.title} sign-in removed.")
        reload()
    }

    /** Everything the server stores about the account, as the JSON file the website downloads. */
    suspend fun exportData(): String? {
        var data: String? = null
        perform { data = request("GET", "/api/account/export") }
        return data
    }

    suspend fun signOut(everywhere: Boolean = false) = perform {
        runCatching { request("POST", if (everywhere) "/api/auth/signout?all=1" else "/api/auth/signout") }
        token = null
        _state.update { it.copy(status = Status.SIGNED_OUT, account = null) }
        setMessage("Signed out.")
    }

    suspend fun deleteAccount() = perform {
        request("DELETE", "/api/account")
        token = null
        _state.update { it.copy(status = Status.SIGNED_OUT, account = null) }
        setMessage("Your account and its data were deleted.")
    }

    // For sync (data/sync/SyncManager.kt)

    /** Whether a session token is stored (signed in, or was until the server says otherwise). */
    val hasSession: Boolean get() = token != null

    /** A request with the session token. Throws [ApiError] (401: signed out) or an IOException when offline. */
    suspend fun authorizedRequest(method: String, path: String, body: String? = null): String = request(method, path, body)

    // Plumbing

    private fun setMessage(text: String) = _state.update { it.copy(message = text) }

    private suspend fun perform(action: suspend () -> Unit) {
        _state.update { it.copy(isWorking = true, message = null, errorMessage = null) }
        try {
            action()
        } catch (e: ApiError) {
            _state.update { it.copy(errorMessage = e.message) }
            if (e.status == 401) { token = null; _state.update { it.copy(status = Status.SIGNED_OUT, account = null) } }
        } catch (e: Exception) {
            _state.update { it.copy(errorMessage = Account.AUTH_ERROR_FALLBACK) }
        } finally {
            _state.update { it.copy(isWorking = false) }
        }
    }

    private suspend fun request(method: String, path: String, body: String? = null, auth: Boolean = true): String {
        val (status, text) = transport.send(method, path, body, if (auth) token else null)
        if (status !in 200..299) {
            val code = runCatching { (Account.json.parseToJsonElement(text) as JsonObject)["error"]?.jsonPrimitive?.content }.getOrNull()
            throw ApiError(code ?: "failed", status)
        }
        return text
    }

    private fun encodeBody(values: Map<String, String>) =
        Account.json.encodeToString(MapSerializer(String.serializer(), String.serializer()), values)
}

/**
 * [AccountStore.Transport] over HttpURLConnection. Under Robolectric it never
 * reaches the network, like [com.chezley.onepiecetcg.data.remote.RemoteData]:
 * every request fails as if offline, so app tests behave the same with or
 * without network access (ticket #203).
 */
class HttpTransport(private val origin: String) : AccountStore.Transport {
    override suspend fun send(method: String, path: String, body: String?, token: String?): Pair<Int, String> = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric") throw IOException("No network in tests")
        val connection = URL(origin + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
