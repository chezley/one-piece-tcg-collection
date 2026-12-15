package com.chezley.onepiecetcg.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Links from the website that open a screen of the app (verified App Links,
 * AndroidManifest.xml; the site serves /.well-known/assetlinks.json from
 * web/worker/appLinks.ts). Today: https://logposedeck.com/scan, the QR code on
 * the website's Collection → Scan, opens the scanner. Same as the iOS app's
 * Universal Links (OnePieceTCGApp.swift).
 */
object AppLinks {
    /** Hosts the app handles links for. */
    val HOSTS = setOf("logposedeck.com", "www.logposedeck.com")

    /** Whether a link opens the scanner: https://logposedeck.com/scan (trailing slash and query allowed). */
    fun isScanLink(scheme: String?, host: String?, path: String?): Boolean =
        scheme == "https" && host?.lowercase() in HOSTS && path?.trimEnd('/') == "/scan"

    private val scanRequests = MutableStateFlow(false)

    /** True while a scan link waits for the app's navigation to open the scanner. */
    val openScanner: StateFlow<Boolean> = scanRequests.asStateFlow()

    fun requestScanner() { scanRequests.value = true }

    fun consumeScanner() { scanRequests.value = false }
}
