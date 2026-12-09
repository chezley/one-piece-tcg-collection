package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors iOS `AccountTests` and `web/src/lib/account.test.ts`. */
class AccountTest {
    private fun id(provider: AuthProvider) = LinkedIdentity(provider, null, "2026-12-08T00:00:00.000Z")

    @Test
    fun offersAppleGoogleAndDiscordInThatOrder() {
        assertEquals(listOf("apple", "google", "discord"), AuthProvider.entries.map { it.raw })
        assertEquals("Google", Account.providerName("google"))
        assertEquals("github", Account.providerName("github"))
    }

    @Test
    fun labelsSignInButtonsAndButtonsThatAddASignInMethod() {
        assertEquals("Sign in with Google", Account.signInLabel(AuthProvider.GOOGLE))
        assertEquals("Sign in with Discord", Account.signInLabel(AuthProvider.DISCORD))
        assertEquals("Continue with Apple", Account.signInLabel(AuthProvider.APPLE, linking = true))
        assertEquals("Continue with Discord", Account.signInLabel(AuthProvider.DISCORD, linking = true))
    }

    @Test
    fun readsSignInResultsFromTheWebsiteAndTheAppCallback() {
        assertEquals(AuthResult.SignedIn(AuthProvider.GOOGLE), Account.parseAuthResult("?signed_in=google"))
        assertEquals(AuthResult.Linked(AuthProvider.DISCORD), Account.parseAuthResult("linked=discord"))
        assertEquals(AuthResult.Code("abc-123"), Account.parseAuthResult("code=abc-123"))
        assertEquals(AuthResult.Error("cancelled", "Sign-in was cancelled."), Account.parseAuthResult("auth_error=cancelled"))
        assertEquals(
            AuthResult.Error("identity_in_use", "That sign-in method already belongs to another account."),
            Account.parseAuthResult("error=identity_in_use"),
        )
        assertNull(Account.parseAuthResult("signed_in=github"))
        assertNull(Account.parseAuthResult("tab=decks"))
        assertNull(Account.parseAuthResult(""))
    }

    @Test
    fun explainsEveryErrorWithAFallback() {
        assertTrue(Account.authErrorMessage("last_identity").contains("only sign-in method"))
        assertTrue(Account.authErrorMessage("rate_limited").contains("Too many attempts"))
        assertEquals(Account.AUTH_ERROR_FALLBACK, Account.authErrorMessage("something_new"))
    }

    @Test
    fun buildsSignInStartPaths() {
        assertEquals("/api/auth/google/start", Account.startPath(AuthProvider.GOOGLE))
        assertEquals("/api/auth/discord/start?ticket=t1", Account.startPath(AuthProvider.DISCORD, ticket = "t1"))
        assertEquals(
            "/api/auth/apple/start?platform=ios&challenge=ch&ticket=t2",
            Account.startPath(AuthProvider.APPLE, platform = "ios", challenge = "ch", ticket = "t2"),
        )
    }

    @Test
    fun neverLetsTheLastSignInMethodBeRemoved() {
        assertFalse(Account.canRemoveIdentity(listOf(id(AuthProvider.GOOGLE)), AuthProvider.GOOGLE))
        assertTrue(Account.canRemoveIdentity(listOf(id(AuthProvider.GOOGLE), id(AuthProvider.APPLE)), AuthProvider.GOOGLE))
        assertFalse(Account.canRemoveIdentity(listOf(id(AuthProvider.GOOGLE), id(AuthProvider.APPLE)), AuthProvider.DISCORD))
    }

    @Test
    fun offersToAddTheMethodsTheAccountDoesNotHaveYet() {
        assertEquals(
            listOf(AuthProvider.APPLE, AuthProvider.DISCORD),
            Account.linkableProviders(listOf(AuthProvider.DISCORD, AuthProvider.GOOGLE, AuthProvider.APPLE), listOf(id(AuthProvider.GOOGLE))),
        )
        assertEquals(emptyList<AuthProvider>(), Account.linkableProviders(listOf(AuthProvider.GOOGLE), listOf(id(AuthProvider.GOOGLE))))
    }

    @Test
    fun namesTheAccountByNameThenEmail() {
        fun account(name: String?, email: String?) = AccountInfo(AccountInfo.User("u", name, email, ""), emptyList())
        assertEquals("Nami", Account.accountTitle(account("Nami", "nami@example.com")))
        assertEquals("nami@example.com", Account.accountTitle(account(" ", "nami@example.com")))
        assertEquals("Your account", Account.accountTitle(account(null, null)))
    }

    @Test
    fun hashesLikeThePKCESpec() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Account.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Account.sha256Hex("abc"))
        val verifier = Account.makeVerifier()
        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(verifier))
        assertNotEquals(verifier, Account.makeVerifier())
    }

    @Test
    fun decodesTheServersAccountResponse() {
        val json = """{"user":{"id":"u1","displayName":"Nami","email":"nami@example.com","createdAt":"2026-12-08T00:00:00.000Z"},"identities":[{"provider":"google","email":"nami@example.com","createdAt":"2026-12-08T00:00:00.000Z"}],"session":{"platform":"ios","expiresAt":1}}"""
        val account = Account.json.decodeFromString(AccountInfo.serializer(), json)
        assertEquals("Nami", account.user.displayName)
        assertEquals(listOf(AuthProvider.GOOGLE), account.identities.map { it.provider })
    }
}
