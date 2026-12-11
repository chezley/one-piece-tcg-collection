package com.chezley.onepiecetcg.data.account

import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.domain.AuthProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The app's sign-in flow against a fake server: start, swap the one-time code, sign out on 401. */
class AccountStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val accountJson = """{"user":{"id":"u1","displayName":"Nami","email":null,"createdAt":"2026-12-08T00:00:00.000Z"},"identities":[{"provider":"google","createdAt":"x"}]}"""
    private val calls = mutableListOf<String>()
    private var accountStatus = 200

    private val server = AccountStore.Transport { method, path, body, token ->
        calls += "$method $path${body?.let { " $it" } ?: ""}${token?.let { " [$it]" } ?: ""}"
        when {
            path == "/api/auth/config" -> 200 to """{"accounts":true,"providers":["google","discord"]}"""
            path == "/api/auth/token" -> 200 to """{"token":"tok","expiresAt":1}"""
            path == "/api/account" && method == "GET" -> accountStatus to (if (accountStatus == 200) accountJson else """{"error":"unauthorized"}""")
            path.startsWith("/api/auth/signout") -> 200 to """{"ok":true}"""
            else -> 404 to """{"error":"failed"}"""
        }
    }

    @Test
    fun signsInWithTheOneTimeCodeAndTheVerifier() = runBlocking {
        val store = AccountStore(folder.root, server)
        store.reload()
        assertEquals(AccountStore.Status.SIGNED_OUT, store.state.value.status)
        assertEquals(listOf(AuthProvider.GOOGLE, AuthProvider.DISCORD), store.state.value.providers)

        val url = store.startSignIn(AuthProvider.GOOGLE)!!
        assertTrue(url.startsWith("https://logposedeck.com/api/auth/google/start?platform=ios&challenge="))
        val verifier = java.io.File(folder.root, "account_pending_verifier").readText()
        assertTrue(url.endsWith(Account.challenge(verifier)))

        store.handleCallback("code=abc")
        assertTrue(calls.contains("POST /api/auth/token {\"code\":\"abc\",\"verifier\":\"$verifier\"}"))
        assertTrue(calls.contains("GET /api/account [tok]"))
        assertEquals(AccountStore.Status.SIGNED_IN, store.state.value.status)
        assertEquals("Nami", store.state.value.account?.user?.displayName)
        assertEquals("Signed in.", store.state.value.message)

        // The token survives a relaunch.
        val relaunched = AccountStore(folder.root, server)
        relaunched.reload()
        assertEquals(AccountStore.Status.SIGNED_IN, relaunched.state.value.status)

        relaunched.signOut()
        assertEquals(AccountStore.Status.SIGNED_OUT, relaunched.state.value.status)
        assertEquals("Signed out.", relaunched.state.value.message)
    }

    @Test
    fun showsTheServersErrorAndARevokedSessionSignsOut() = runBlocking {
        val store = AccountStore(folder.root, server)
        store.reload()
        store.handleCallback("auth_error=cancelled")
        assertEquals("Sign-in was cancelled.", store.state.value.errorMessage)

        store.startSignIn(AuthProvider.DISCORD)
        store.handleCallback("code=abc")
        accountStatus = 401
        store.reload()
        assertEquals(AccountStore.Status.SIGNED_OUT, store.state.value.status)
        assertNull(store.state.value.account)
    }

    @Test
    fun aCodeWithoutAPendingSignInIsRejected() = runBlocking {
        val store = AccountStore(folder.root, server)
        store.handleCallback("code=abc")
        assertEquals(Account.authErrorMessage("expired"), store.state.value.errorMessage)
    }

    @Test
    fun unreachableServerMeansAccountsAreUnavailable() = runBlocking {
        val store = AccountStore(folder.root) { _, _, _, _ -> throw java.io.IOException("offline") }
        store.reload()
        assertEquals(AccountStore.Status.UNAVAILABLE, store.state.value.status)
    }
}
