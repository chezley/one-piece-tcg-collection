package com.chezley.onepiecetcg

import com.chezley.onepiecetcg.navigation.AppLinks
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as OnePieceTCGTests/CardScanTests.swift (AppLinksTests). */
class AppLinksTest {
    @Test
    fun opensTheScannerForTheScanLink() {
        assertTrue(AppLinks.isScanLink("https", "logposedeck.com", "/scan"))
        assertTrue(AppLinks.isScanLink("https", "www.logposedeck.com", "/scan/"))
        assertTrue(AppLinks.isScanLink("https", "LogPoseDeck.com", "/scan"))
    }

    @Test
    fun ignoresOtherLinks() {
        assertFalse(AppLinks.isScanLink("http", "logposedeck.com", "/scan"))
        assertFalse(AppLinks.isScanLink("https", "example.com", "/scan"))
        assertFalse(AppLinks.isScanLink("https", "logposedeck.com", "/"))
        assertFalse(AppLinks.isScanLink("https", "logposedeck.com", "/scanner"))
        assertFalse(AppLinks.isScanLink("logposedeck", "auth", null))
    }
}
