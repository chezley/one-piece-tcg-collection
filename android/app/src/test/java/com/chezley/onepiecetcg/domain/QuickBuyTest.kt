package com.chezley.onepiecetcg.domain

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/src/lib/quickBuy.test.ts and QuickBuyTests.swift. */
class QuickBuyTest {
    private val zoro = card("OP01-025", "Roronoa Zoro", variants = listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1"))
    private val nami = card("OP01-016", "Nami")
    private val leader = card("OP01-001", "Roronoa Zoro", type = "Leader", variants = listOf("OP01-001_p1"))

    @Test fun `lists the standard art first, then parallels, then reprints`() {
        assertEquals(listOf("OP01-025", "OP01-025_p1", "OP01-025_p2", "OP01-025_r1"), zoro.printings)
        assertEquals(listOf("X-1", "X-1_p2", "X-1_p10"), Printings.printings("X-1", listOf("X-1_p10", "X-1_p2")))
    }

    @Test fun `labels and resolves printings`() {
        assertEquals("Standard", Printings.label("OP01-025"))
        assertEquals("Parallel 2", Printings.label("OP01-025_p2"))
        assertEquals("Reprint 1", Printings.label("OP01-025_r1"))
        assertEquals("OP01-025", Printings.baseId("OP01-025_p2"))
    }

    @Test fun `uses the chosen art only when the card has it`() {
        assertEquals("OP01-025_p2", Printings.chosen(mapOf("OP01-025" to "OP01-025_p2"), zoro.id, zoro.variants))
        assertEquals("OP01-025", Printings.chosen(mapOf("OP01-025" to "OP01-025_p9"), zoro.id, zoro.variants))
        assertEquals("OP01-025", Printings.chosen(emptyMap(), zoro.id, zoro.variants))
    }

    @Test fun `drops the entry when the standard art is picked`() {
        assertEquals(mapOf("OP01-025" to "OP01-025_p1"), Printings.setting(emptyMap(), "OP01-025", "OP01-025_p1"))
        assertEquals(emptyMap<String, String>(), Printings.setting(mapOf("OP01-025" to "OP01-025_p1"), "OP01-025", "OP01-025"))
    }

    @Test fun `builds Bandai image URLs for printings`() {
        val standard = "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001.png"
        assertEquals(standard, Printings.imageUrl(standard, "OP01-001", "OP01-001"))
        assertEquals("https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001_p1.png", Printings.imageUrl(standard, "OP01-001", "OP01-001_p1"))
        assertNull(Printings.imageUrl(null, "OP01-001", "OP01-001_p1"))
    }

    @Test fun `maps printings to Cardmarket versions`() {
        assertEquals(1, QuickBuy.cardmarketVersion("OP01-025"))
        assertEquals(2, QuickBuy.cardmarketVersion("OP01-025_p1"))
        assertEquals(4, QuickBuy.cardmarketVersion("OP01-025_p3"))
        assertNull(QuickBuy.cardmarketVersion("OP01-025_r1"))
    }

    private fun line(card: com.chezley.onepiecetcg.data.model.Card, printing: String, quantity: Int) =
        BuyLine(card.id, card.name, card.setCode, printing, quantity)

    @Test fun `writes Cardmarket Add deck list lines`() {
        assertEquals("4x Roronoa Zoro OP01-025 (V.2)", QuickBuy.cardmarketLine(line(zoro, "OP01-025_p1", 4)))
        assertEquals("2x Nami OP01-016 (V.1)", QuickBuy.cardmarketLine(line(nami, "OP01-016", 2)))
        assertEquals("1x Roronoa Zoro OP01-025", QuickBuy.cardmarketLine(line(zoro, "OP01-025_r1", 1)))
    }

    @Test fun `marks TCGplayer parallels and adds the set code`() {
        assertEquals("4 Roronoa Zoro (Parallel) [OP01]", QuickBuy.tcgplayerLine(line(zoro, "OP01-025_p2", 4)))
        assertEquals("2 Nami [OP01]", QuickBuy.tcgplayerLine(line(nami, "OP01-016", 2)))
    }

    @Test fun `pre-fills TCGplayer Mass Entry from the URL`() {
        val kid = card("EB01-003", "Kid & Killer")
        val url = QuickBuy.tcgplayerMassEntryUrl(listOf(line(leader, "OP01-001_p1", 1), line(nami, "OP01-016", 4), line(kid, "EB01-003", 1)))
        val uri = URI(url)
        assertEquals("www.tcgplayer.com", uri.host)
        assertEquals("/massentry", uri.path)
        val params = uri.rawQuery.split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }
        assertEquals("One Piece Card Game", params["productline"])
        assertEquals("1 Roronoa Zoro (Parallel) [OP01]||4 Nami [OP01]||1 Kid & Killer [EB01]", params["c"])
        assertFalse(url.contains("+"))
    }

    @Test fun `includes the Leader and every card in its chosen art`() {
        val lines = QuickBuy.lines(leader to "OP01-001", listOf(Triple(zoro, 4, "OP01-025_p1"), Triple(nami, 2, "OP01-016")))
        assertEquals("1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)",
            QuickBuy.wantsListText(Marketplace.CARDMARKET, lines))
    }

    @Test fun `subtracts owned copies and drops complete cards`() {
        val owned = mapOf("OP01-001" to 1, "OP01-025" to 1, "OP01-016" to 5)
        val lines = QuickBuy.lines(leader to "OP01-001", listOf(Triple(zoro, 4, "OP01-025"), Triple(nami, 2, "OP01-016")), owned)
        assertEquals(listOf("OP01-025" to 3), lines.map { it.cardId to it.quantity })
    }
}
