package com.chezley.onepiecetcg.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.chezley.onepiecetcg.domain.Friends

/**
 * Links from the website that open a screen of the app (verified App Links,
 * AndroidManifest.xml; the site serves /.well-known/assetlinks.json from
 * web/worker/appLinks.ts). Today: https://logposedeck.com/scan, the QR code on
 * the website's Collection → Scan, opens the scanner; https://logposedeck.com/friend/<CODE>,
 * an invite link or friend QR code (ticket #214), opens Add friend with the code filled in.
 * Same as the iOS app's Universal Links (App/AppLinks.swift).
 */
object AppLinks {
    /** Hosts the app handles links for. */
    val HOSTS = setOf("logposedeck.com", "www.logposedeck.com")

    /** Whether a link opens the scanner: https://logposedeck.com/scan (trailing slash and query allowed). */
    fun isScanLink(scheme: String?, host: String?, path: String?): Boolean =
        scheme == "https" && host?.lowercase() in HOSTS && path?.trimEnd('/') == "/scan"

    /** The friend code of a friend link (https://logposedeck.com/friend/<CODE>), else null. */
    fun friendCode(scheme: String?, host: String?, path: String?): String? {
        if (scheme != "https" || host?.lowercase() !in HOSTS) return null
        val parts = path.orEmpty().split('/').filter { it.isNotEmpty() }
        if (parts.size != 2 || parts[0] != "friend") return null
        return Friends.parseCode(parts[1])
    }

    private val friendRequests = MutableStateFlow<String?>(null)

    /** The code of a friend link, until My games opens Add friend with it. */
    val pendingFriendCode: StateFlow<String?> = friendRequests.asStateFlow()

    fun requestFriend(code: String) { friendRequests.value = code }

    fun consumeFriend() { friendRequests.value = null }

    private val scanRequests = MutableStateFlow(false)

    /** True while a scan link waits for the app's navigation to open the scanner. */
    val openScanner: StateFlow<Boolean> = scanRequests.asStateFlow()

    fun requestScanner() { scanRequests.value = true }

    fun consumeScanner() { scanRequests.value = false }
}
