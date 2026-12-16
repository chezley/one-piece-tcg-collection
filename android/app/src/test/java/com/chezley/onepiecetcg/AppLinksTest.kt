package com.chezley.onepiecetcg

import com.chezley.onepiecetcg.domain.Friends
import com.chezley.onepiecetcg.navigation.AppLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertFalse(AppLinks.isScanLink("https", "logposedeck.com", "/friend/K7QM2XPA"))
    }

    @Test
    fun readsTheCodeOfAFriendLink() {
        assertEquals("K7QM2XPA", AppLinks.friendCode("https", "logposedeck.com", "/friend/K7QM2XPA"))
        assertEquals("K7QM2XPA", AppLinks.friendCode("https", "www.logposedeck.com", "/friend/k7qm-2xpa/"))
        val invite = java.net.URI(Friends.inviteLink("K7QM2XPA"))
        assertEquals("K7QM2XPA", AppLinks.friendCode(invite.scheme, invite.host, invite.path))
        assertNull(AppLinks.friendCode("https", "logposedeck.com", "/friend/NOPE"))
        assertNull(AppLinks.friendCode("https", "logposedeck.com", "/friend/"))
        assertNull(AppLinks.friendCode("https", "example.com", "/friend/K7QM2XPA"))
        assertNull(AppLinks.friendCode("http", "logposedeck.com", "/friend/K7QM2XPA"))
        assertNull(AppLinks.friendCode("https", "logposedeck.com", "/scan"))
    }
}
