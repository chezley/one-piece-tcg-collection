package com.chezley.onepiecetcg.domain

import java.io.File
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/legal.test.ts and LegalTests.swift, plus: every string is the iOS app's word for word. */
class LegalTest {
    @Test fun `names the app and says it is unofficial and unaffiliated`() {
        assertEquals("LogPoseDeck", Legal.APP_NAME)
        assertTrue(Legal.DISCLAIMER.contains("unofficial, fan-made app"))
        for (owner in listOf("Bandai", "Bandai Namco", "Shueisha", "Toei Animation", "Eiichiro Oda")) assertTrue(owner, Legal.DISCLAIMER.contains(owner))
        assertEquals("©Eiichiro Oda/Shueisha, Toei Animation", Legal.COPYRIGHT)
    }

    @Test fun `lists every data source once with an https link`() {
        assertEquals(listOf("bandai", "bandai-tcg-plus", "card-kaizoku", "limitless", "optcg-gg", "optcgapi", "tcgplayer", "cardmarket", "x"),
            Legal.DATA_SOURCES.map { it.id })
        for (source in Legal.DATA_SOURCES) assertEquals(source.id, "https", URI(source.url).scheme)
    }

    @Test fun `credits the sources on the pages that show their data`() {
        assertTrue(Legal.Credits.TOURNAMENTS.contains("Limitless TCG"))
        assertTrue(Legal.Credits.PLAY_RATES.contains("Limitless TCG"))
        assertTrue(Legal.Credits.SPOILERS.contains("Card Kaizoku"))
        assertTrue(Legal.Credits.SPOILERS.contains("OPTCG.GG"))
        assertTrue(Legal.Credits.PRICES_TCGPLAYER.contains("TCGplayer"))
        assertTrue(Legal.Credits.PRICES_CARDMARKET.contains("Cardmarket"))
        assertTrue(Legal.Credits.CATALOG.contains(Legal.COPYRIGHT))
    }

    @Test fun `has a dated privacy policy that covers optional accounts`() {
        assertTrue(Regex("""^\d{4}-\d{2}-\d{2}$""").matches(Legal.PRIVACY_UPDATED))
        assertEquals("The short version", Legal.PRIVACY_POLICY.first().title)
        assertTrue(Legal.PRIVACY_POLICY.first().paragraphs.first().contains("Signing in is optional."))
        assertTrue(Legal.PRIVACY_POLICY.first().paragraphs.first().contains("we never sell or share your personal data."))
        val accounts = Legal.PRIVACY_POLICY.first { it.title == "Accounts" }.paragraphs.joinToString(" ")
        for (s in listOf("Apple, Google or Discord", "never see or store a password", "Export account data", "Delete account", "Cloudflare D1")) {
            assertTrue(s, accounts.contains(s))
        }
        assertTrue(Legal.PRIVACY_POLICY.map { it.title }.contains("Contact"))
        assertEquals("https", URI(Legal.CONTACT_URL).scheme)
    }

    @Test fun `every string is the iOS app's word for word`() {
        val swift = File("../../OnePieceTCG/OnePieceTCG/App/Legal.swift").readText()
        val strings = listOf(Legal.APP_NAME, Legal.DISCLAIMER, Legal.COPYRIGHT, Legal.CONTACT_URL, Legal.TAKEDOWN, Legal.PRIVACY_UPDATED,
            Legal.Credits.CATALOG, Legal.Credits.TOURNAMENTS, Legal.Credits.PLAY_RATES, Legal.Credits.SPOILERS,
            Legal.Credits.PRICES_TCGPLAYER, Legal.Credits.PRICES_CARDMARKET) +
            Legal.DATA_SOURCES.flatMap { listOf(it.id, it.name, it.url, it.provides) } +
            Legal.PRIVACY_POLICY.flatMap { listOf(it.title) + it.paragraphs }
        for (s in strings) assertTrue("Not in Legal.swift: $s", swift.contains("\"$s\""))
        // And nothing more: as many sources and policy paragraphs as iOS.
        assertEquals(Regex("""DataSource\(\s*id:""").findAll(swift).count(), Legal.DATA_SOURCES.size)
        assertEquals(Regex("""PolicySection\(title:""").findAll(swift).count(), Legal.PRIVACY_POLICY.size)
    }
}
