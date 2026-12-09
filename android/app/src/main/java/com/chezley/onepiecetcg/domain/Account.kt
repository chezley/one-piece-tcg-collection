package com.chezley.onepiecetcg.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Accounts on the client: sign-in methods, results of a sign-in, error messages, and which
 * sign-in methods can be added or removed. The server is `web/worker/api.ts`.
 * Port of `web/src/lib/account.ts` and iOS `OnePieceTCG/Account/Account.swift`. Change them
 * together; `AccountTest`, iOS `AccountTests` and `web/src/lib/account.test.ts` have the same cases.
 */
@Serializable
enum class AuthProvider(val title: String) {
    @SerialName("apple") APPLE("Apple"),
    @SerialName("google") GOOGLE("Google"),
    @SerialName("discord") DISCORD("Discord");

    val raw: String get() = name.lowercase()

    companion object {
        fun from(raw: String?): AuthProvider? = entries.firstOrNull { it.raw == raw }
    }
}

@Serializable
data class LinkedIdentity(val provider: AuthProvider, val email: String? = null, val createdAt: String = "")

@Serializable
data class AccountInfo(val user: User, val identities: List<LinkedIdentity> = emptyList()) {
    @Serializable
    data class User(val id: String, val displayName: String? = null, val email: String? = null, val createdAt: String = "")
}

/** What the server told the app at the end of a sign-in. */
sealed interface AuthResult {
    data class SignedIn(val provider: AuthProvider) : AuthResult
    data class Linked(val provider: AuthProvider) : AuthResult
    data class Code(val code: String) : AuthResult
    data class Error(val code: String, val message: String) : AuthResult
}

object Account {
    /** Where the app reaches the API: the production website. */
    const val API_ORIGIN = "https://logposedeck.com"
    /** The sign-in callback, logposedeck://auth?… (caught by MainActivity's intent filter). */
    const val CALLBACK_SCHEME = "logposedeck"
    /**
     * The server's app flow is named "ios" (web/worker/api.ts): it returns to logposedeck://auth
     * with a one-time code instead of setting a website cookie. Android uses the same flow.
     */
    const val APP_PLATFORM = "ios"

    val authErrors = mapOf(
        "cancelled" to "Sign-in was cancelled.",
        "expired" to "That sign-in took too long or was already used. Please try again.",
        "identity_in_use" to "That sign-in method already belongs to another account.",
        "last_identity" to "You can’t remove your only sign-in method. Add another one first, or delete your account.",
        "rate_limited" to "Too many attempts. Please wait a few minutes and try again.",
        "unavailable" to "Accounts aren’t available right now. Everything else keeps working without one.",
        "unauthorized" to "You’ve been signed out. Please sign in again.",
    )
    const val AUTH_ERROR_FALLBACK = "Sign-in didn’t work. Please try again."

    val json = Json { ignoreUnknownKeys = true }

    fun authErrorMessage(code: String): String = authErrors[code] ?: AUTH_ERROR_FALLBACK

    /**
     * A sign-in button's label: "Sign in with Google", or "Continue with Google" when adding a
     * sign-in method to an account (the wordings Google's and Apple's button guidelines allow).
     */
    fun signInLabel(provider: AuthProvider, linking: Boolean = false): String =
        "${if (linking) "Continue" else "Sign in"} with ${provider.title}"

    fun providerName(provider: String): String = AuthProvider.from(provider)?.title ?: provider

    /**
     * Reads the result of a sign-in from the query the server returned with: the website's
     * `#/settings?signed_in=google`, or the app's `logposedeck://auth?code=…`. Null when the
     * query is about something else.
     */
    fun parseAuthResult(query: String): AuthResult? {
        val trimmed = query.removePrefix("?")
        val values = linkedMapOf<String, String>()
        for (part in trimmed.split('&')) {
            if (part.isEmpty()) continue
            val name = decode(part.substringBefore('='))
            val value = if ('=' in part) decode(part.substringAfter('=')) else ""
            values.putIfAbsent(name, value)
        }
        val error = values["auth_error"] ?: values["error"]
        if (!error.isNullOrEmpty()) return AuthResult.Error(error, authErrorMessage(error))
        AuthProvider.from(values["linked"])?.let { return AuthResult.Linked(it) }
        AuthProvider.from(values["signed_in"])?.let { return AuthResult.SignedIn(it) }
        values["code"]?.takeIf { it.isNotEmpty() }?.let { return AuthResult.Code(it) }
        return null
    }

    /** The path that starts a sign-in (or, with a ticket, links another method to the account). */
    fun startPath(provider: AuthProvider, platform: String? = null, challenge: String? = null, ticket: String? = null): String {
        val items = buildList {
            if (platform == "ios") add("platform=ios")
            challenge?.let { add("challenge=${encode(it)}") }
            ticket?.let { add("ticket=${encode(it)}") }
        }
        return "/api/auth/${provider.raw}/start" + if (items.isEmpty()) "" else "?" + items.joinToString("&")
    }

    /** A sign-in method can be removed only while another one is left. */
    fun canRemoveIdentity(identities: List<LinkedIdentity>, provider: AuthProvider): Boolean =
        identities.size > 1 && identities.any { it.provider == provider }

    /** Methods the server offers that the account doesn't have yet, in display order. */
    fun linkableProviders(available: List<AuthProvider>, identities: List<LinkedIdentity>): List<AuthProvider> =
        AuthProvider.entries.filter { p -> p in available && identities.none { it.provider == p } }

    /** How the account is named in Settings: its name, else its email, else a plain label. */
    fun accountTitle(account: AccountInfo): String =
        account.user.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: account.user.email ?: "Your account"

    // Proof keys (app side only)

    /** A random PKCE-style verifier: the app proves it started the sign-in when it swaps the code for a token. */
    fun makeVerifier(): String = base64url(ByteArray(32).also { SecureRandom().nextBytes(it) })

    /** base64url(SHA-256(verifier)), the S256 challenge (RFC 7636). */
    fun challenge(verifier: String): String = base64url(sha256(verifier))

    fun sha256Hex(text: String): String = sha256(text).joinToString("") { "%02x".format(it) }

    fun base64url(data: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(data)

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    private fun decode(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
