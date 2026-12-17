package com.chezley.onepiecetcg.domain

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/quickBuy.test.ts and QuickBuyTests.swift: every platform builds the same lists. */
class QuickBuyTest {
    private fun c(id: String, name: String, variants: List<String> = emptyList()) =
        card(id, name, setCode = "OP01", variants = variants)

    // Printings

    @Test fun `printings list standard then parallels then reprints`() {
        assertEquals(listOf("OP01-025", "OP01-025_p1", "OP01-025_p2", "OP01-025_r1"),
            Printings.printings("OP01-025", listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1")))
        assertEquals(listOf("X-1", "X-1_p2", "X-1_p10"), Printings.printings("X-1", listOf("X-1_p10", "X-1_p2")))
    }

    @Test fun `labels and base IDs`() {
        assertEquals("Standard", Printings.label("OP01-025"))
        assertEquals("Parallel 2", Printings.label("OP01-025_p2"))
        assertEquals("Reprint 1", Printings.label("OP01-025_r1"))
        assertEquals("OP01-025", Printings.baseId("OP01-025_p2"))
        assertEquals("OP01-025", Printings.baseId("OP01-025"))
    }

    @Test fun `alt arts are named by rarity, numbering repeats in printing order`() {
        val id = "OP01-120"
        val variants = listOf("OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_p4", "OP01-120_p5", "OP01-120_p6",
            "OP01-120_p7", "OP01-120_p8", "OP01-120_r1", "OP01-120_r2")
        val rarities = mapOf(
            "OP01-120_p1" to "SEC", "OP01-120_p2" to "SP", "OP01-120_p3" to "UP", "OP01-120_p4" to "STP",
            "OP01-120_p5" to "UP", "OP01-120_p6" to "JDG", "OP01-120_p7" to "TR", "OP01-120_p8" to "MR", "OP01-120_r2" to "MR",
        )
        val shanks = card(id, "Shanks", rarity = "SEC", variants = variants, variantRarities = rarities)
        assertEquals(rarities, Printings.decodeRarities(Printings.encodeRarities(rarities)))
        assertEquals("Standard", shanks.printingLabel("OP01-120"))
        assertEquals("SEC Alt Art", shanks.printingLabel("OP01-120_p1"))
        assertEquals("SP", shanks.printingLabel("OP01-120_p2"))
        assertEquals("UP", shanks.printingLabel("OP01-120_p3"))
        assertEquals("STP", shanks.printingLabel("OP01-120_p4"))
        assertEquals("UP 2", shanks.printingLabel("OP01-120_p5"))
        assertEquals("JDG", shanks.printingLabel("OP01-120_p6"))
        assertEquals("TR", shanks.printingLabel("OP01-120_p7"))
        assertEquals("Manga Rare", shanks.printingLabel("OP01-120_p8"))
        assertEquals("Reprint 1", shanks.printingLabel("OP01-120_r1"))
        assertEquals("Manga Rare 2", shanks.printingLabel("OP01-120_r2"))
        assertEquals("Manga Rare", shanks.printingTitle("OP01-120_p8"))
        assertEquals("Special Rare (SP)", shanks.printingTitle("OP01-120_p2"))
        assertEquals("Unnumbered Promo (UP 2)", shanks.printingTitle("OP01-120_p5"))
        assertEquals("SEC Alt Art", shanks.printingTitle("OP01-120_p1"))
        assertEquals("Standard", shanks.printingTitle("OP01-120"))
        // Older catalogs without rarities fall back to Bandai's numbering.
        val zoro = c("OP01-025", "Roronoa Zoro", listOf("OP01-025_p1", "OP01-025_p2"))
        assertEquals("Parallel 2", zoro.printingLabel("OP01-025_p2"))
        assertEquals("Parallel 2", zoro.printingTitle("OP01-025_p2"))
        val line = BuyLine("OP01-025", "Roronoa Zoro", "OP01", "OP01-025_p2", 1,
            variants = listOf("OP01-025_p1", "OP01-025_p2"), variantRarities = mapOf("OP01-025_p2" to "SP"))
        assertEquals("SP", line.artNote)
    }

    @Test fun `reprints are named after the product they were reprinted in`() {
        val id = "OP01-078"
        val variants = listOf("OP01-078_p1", "OP01-078_r1", "OP01-078_r2", "OP01-078_r3", "OP01-078_r4")
        val reprintSets = mapOf("OP01-078_r1" to "ST-23", "OP01-078_r2" to "PRB-01", "OP01-078_r3" to "PRB-01", "OP01-078_r4" to "PRB-02")
        val hancock = card(id, "Boa Hancock", rarity = "SR", variants = variants,
            variantRarities = mapOf("OP01-078_p1" to "SR", "OP01-078_r4" to "MR"), reprintSets = reprintSets)
        assertEquals("ST-23 Reprint", hancock.printingLabel("OP01-078_r1"))
        assertEquals("PRB-01 Reprint", hancock.printingLabel("OP01-078_r2"))
        assertEquals("PRB-01 Reprint 2", hancock.printingLabel("OP01-078_r3"))
        // A rarity wins over the product: manga reprints stay "Manga Rare".
        assertEquals("Manga Rare", hancock.printingLabel("OP01-078_r4"))
        assertEquals("PRB-01 Reprint", hancock.printingTitle("OP01-078_r2"))
        // Only reprints are named after a product.
        assertEquals("Parallel 1", Printings.label("OP01-078_p1", id, variants, reprintSets = mapOf("OP01-078_p1" to "PRB-01")))
    }

    @Test fun `chosen art only when the card has it`() {
        val variants = listOf("OP01-025_p1", "OP01-025_p2")
        assertEquals("OP01-025_p2", Printings.chosen(mapOf("OP01-025" to "OP01-025_p2"), "OP01-025", variants))
        assertEquals("OP01-025", Printings.chosen(mapOf("OP01-025" to "OP01-025_p9"), "OP01-025", variants))
        assertEquals("OP01-025", Printings.chosen(emptyMap(), "OP01-025", variants))
    }

    @Test fun `picking standard art drops the entry`() {
        assertEquals(mapOf("OP01-025" to "OP01-025_p1"), Printings.setting(emptyMap(), "OP01-025", "OP01-025_p1"))
        assertEquals(emptyMap<String, String>(), Printings.setting(mapOf("OP01-025" to "OP01-025_p1"), "OP01-025", "OP01-025"))
    }

    @Test fun `printing image URL`() {
        val standard = "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001.png"
        assertEquals(standard, Printings.imageUrl(standard, "OP01-001", "OP01-001"))
        assertEquals("https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001_p1.png",
            Printings.imageUrl(standard, "OP01-001", "OP01-001_p1"))
        assertNull(Printings.imageUrl(null, "OP01-001", "OP01-001_p1"))
    }

    // Cardmarket

    @Test fun `cardmarket versions`() {
        assertEquals(1, QuickBuy.cardmarketVersion("OP01-025"))
        assertEquals(2, QuickBuy.cardmarketVersion("OP01-025_p1"))
        assertEquals(4, QuickBuy.cardmarketVersion("OP01-025_p3"))
        assertNull(QuickBuy.cardmarketVersion("OP01-025_r1"))
    }

    @Test fun `cardmarket lines`() {
        fun line(printing: String, quantity: Int) = BuyLine("OP01-025", "Roronoa Zoro", "OP01", printing, quantity)
        assertEquals("4x Roronoa Zoro OP01-025 (V.2)", QuickBuy.cardmarketLine(line("OP01-025_p1", 4)))
        assertEquals("2x Roronoa Zoro OP01-025 (V.1)", QuickBuy.cardmarketLine(line("OP01-025", 2)))
        assertEquals("1x Roronoa Zoro OP01-025", QuickBuy.cardmarketLine(line("OP01-025_r1", 1)))
    }

    @Test fun `cardmarket product from link`() {
        assertEquals(QuickBuy.CardmarketProduct("Legacy of the Master", 2),
            QuickBuy.cardmarketProduct(PrintingLinks(cardmarket = "Legacy-of-the-Master/Sanji-OP12-070-V2")))
        assertEquals(QuickBuy.CardmarketProduct("The Best", 3),
            QuickBuy.cardmarketProduct(PrintingLinks(cardmarket = "The-Best/Roronoa-Zoro-OP01-025-V3")))
        assertEquals(QuickBuy.CardmarketProduct("Romance Dawn", 1),
            QuickBuy.cardmarketProduct(PrintingLinks(cardmarket = "Romance-Dawn/Roronoa-Zoro-OP01-025")))
        assertEquals(QuickBuy.CardmarketProduct("Adventure on Kami's Island", 3),
            QuickBuy.cardmarketProduct(PrintingLinks(cardmarket = "Adventure-on-Kamis-Island/Enel-OP15-118-V3")))
        assertEquals(QuickBuy.CardmarketProduct("The Azure Sea's Seven", 2),
            QuickBuy.cardmarketProduct(PrintingLinks(cardmarket = "The-Azure-Seas-Seven/Shanks-OP14-001-V2")))
        assertNull(QuickBuy.cardmarketProduct(PrintingLinks(tcgplayer = 1)))
        assertNull(QuickBuy.cardmarketProduct(null))
    }

    @Test fun `cardmarket lines with links`() {
        val links = mapOf(
            "OP01-025_p1" to PrintingLinks(cardmarket = "The-Best/Roronoa-Zoro-OP01-025-V3"),
            "OP01-016" to PrintingLinks(cardmarket = "Romance-Dawn/Nami-OP01-016-V1"),
        )
        fun zoro(printing: String, quantity: Int) = BuyLine("OP01-025", "Roronoa Zoro", "OP01", printing, quantity)
        val nami = BuyLine("OP01-016", "Nami", "OP01", "OP01-016", 2)
        assertEquals("4x Roronoa Zoro OP01-025 (V.3) (The Best)", QuickBuy.cardmarketLine(zoro("OP01-025_p1", 4), links))
        assertEquals("2x Nami OP01-016 (V.1) (Romance Dawn)", QuickBuy.cardmarketLine(nami, links))
        assertEquals("1x Roronoa Zoro OP01-025 (V.3)", QuickBuy.cardmarketLine(zoro("OP01-025_p2", 1), links))
        assertEquals("2x Nami OP01-016 (V.1) (Romance Dawn)", QuickBuy.wantsListText(Marketplace.CARDMARKET, listOf(nami), links))
    }

    // TCGplayer

    @Test fun `tcgplayer lines`() {
        assertEquals("4 Roronoa Zoro (Parallel) [OP01]", QuickBuy.tcgplayerLine(BuyLine("OP01-025", "Roronoa Zoro", "OP01", "OP01-025_p2", 4)))
        assertEquals("2 Nami [OP01]", QuickBuy.tcgplayerLine(BuyLine("OP01-016", "Nami", "OP01", "OP01-016", 2)))
    }

    @Test fun `tcgplayer mass entry URL`() {
        val lines = listOf(
            BuyLine("OP01-001", "Roronoa Zoro", "OP01", "OP01-001_p1", 1),
            BuyLine("EB01-003", "Kid & Killer", "EB01", "EB01-003", 4),
        )
        val url = URI(QuickBuy.tcgplayerMassEntryUrl(lines))
        assertEquals("www.tcgplayer.com", url.host)
        assertEquals("/massentry", url.path)
        val items = url.rawQuery.split("&").associate { pair ->
            val (k, v) = pair.split("=", limit = 2)
            k to URLDecoder.decode(v, "UTF-8")
        }
        assertEquals("One Piece Card Game", items["productline"])
        assertEquals("1 Roronoa Zoro (Parallel) [OP01]||4 Kid & Killer [EB01]", items["c"])
        assertFalse(url.toString().contains("+"))
    }

    // Quick buy

    @Test fun `quick buy opens the marketplace chosen in settings`() {
        val lines = listOf(BuyLine("OP01-016", "Nami", "OP01", "OP01-016", 4))
        assertEquals(QuickBuy.CARDMARKET_WANTS_URL, QuickBuy.url(Marketplace.CARDMARKET, lines))
        assertEquals(QuickBuy.tcgplayerMassEntryUrl(lines), QuickBuy.url(Marketplace.TCGPLAYER, lines))
        assertEquals(Marketplace.CARDMARKET, Marketplace.DEFAULT)
    }

    // Product links

    private val enelLinks = mapOf(
        "OP15-118_p2" to PrintingLinks(cardmarket = "Adventure-on-Kamis-Island/Enel-OP15-118-V3", tcgplayer = 685479),
        "OP15-118" to PrintingLinks(cardmarket = "Adventure-on-Kamis-Island/Enel-OP15-118-V1"),
    )

    @Test fun `product URL opens the art's own product page when the price data links it`() {
        assertEquals("https://www.cardmarket.com/en/OnePiece/Products/Singles/Adventure-on-Kamis-Island/Enel-OP15-118-V3",
            QuickBuy.productUrl(Marketplace.CARDMARKET, "OP15-118_p2", enelLinks))
        assertEquals("https://www.tcgplayer.com/product/685479", QuickBuy.productUrl(Marketplace.TCGPLAYER, "OP15-118_p2", enelLinks))
    }

    @Test fun `product URL searches for the card number otherwise`() {
        assertEquals("https://www.tcgplayer.com/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=OP15-118",
            QuickBuy.productUrl(Marketplace.TCGPLAYER, "OP15-118", enelLinks))
        assertEquals("https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP15-118",
            QuickBuy.productUrl(Marketplace.CARDMARKET, "OP15-118_p1", enelLinks))
        assertEquals("https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP01-025",
            QuickBuy.productUrl(Marketplace.CARDMARKET, "OP01-025_r1"))
    }

    // Lines

    @Test fun `lines include leader and chosen art`() {
        val leader = c("OP01-001", "Roronoa Zoro", listOf("OP01-001_p1"))
        val zoro = c("OP01-025", "Roronoa Zoro", listOf("OP01-025_p1"))
        val nami = c("OP01-016", "Nami")
        val art = mapOf("OP01-025" to "OP01-025_p1")
        fun w(card: com.chezley.onepiecetcg.data.model.Card, n: Int) = WantedCard(card, Printings.split(art, emptyMap(), card.id, card.variants, n))
        val lines = QuickBuy.lines(w(leader, 1), listOf(w(zoro, 4), w(nami, 2)))
        assertEquals("1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)",
            QuickBuy.wantsListText(Marketplace.CARDMARKET, lines))
    }

    @Test fun `lines subtract owned copies`() {
        val leader = c("OP01-001", "Roronoa Zoro")
        val zoro = c("OP01-025", "Roronoa Zoro", listOf("OP01-025_p1"))
        val nami = c("OP01-016", "Nami")
        val art = mapOf("OP01-025" to "OP01-025_p1")
        fun w(card: com.chezley.onepiecetcg.data.model.Card, n: Int) = WantedCard(card, Printings.split(art, emptyMap(), card.id, card.variants, n))
        val lines = QuickBuy.lines(w(leader, 1), listOf(w(zoro, 4), w(nami, 2)), mapOf("OP01-001" to 1, "OP01-025" to 1, "OP01-016" to 5))
        assertEquals(listOf("OP01-025"), lines.map { it.cardId })
        assertEquals(listOf(3), lines.map { it.quantity })
    }

    @Test fun `lines buy each art of a card mixing arts`() {
        val zoro = c("OP01-025", "Roronoa Zoro", listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1"))
        val split = Printings.split(emptyMap(), mapOf("OP01-025_p1" to 1, "OP01-025_r1" to 1), zoro.id, zoro.variants, 4)
        val lines = QuickBuy.lines(null, listOf(WantedCard(zoro, split)))
        assertEquals("2x Roronoa Zoro OP01-025 (V.1)\n1x Roronoa Zoro OP01-025 (V.2)\n1x Roronoa Zoro OP01-025",
            QuickBuy.wantsListText(Marketplace.CARDMARKET, lines))
        assertEquals(3, lines.map { it.id }.toSet().size)
    }

    @Test fun `lines count owned copies of the same art first, then any other art`() {
        val zoro = c("OP01-025", "Roronoa Zoro", listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1"))
        val split = Printings.split(emptyMap(), mapOf("OP01-025_p1" to 1, "OP01-025_p2" to 1), zoro.id, zoro.variants, 4)
        fun need(owned: Map<String, Int>) = QuickBuy.lines(null, listOf(WantedCard(zoro, split)), owned).map { "${it.printingId}=${it.quantity}" }
        assertEquals(listOf("OP01-025=2", "OP01-025_p2=1"), need(mapOf("OP01-025_p1" to 1)))
        assertEquals(listOf("OP01-025_p2=1"), need(mapOf("OP01-025" to 3)))
        assertEquals(listOf("OP01-025=1", "OP01-025_p1=1", "OP01-025_p2=1"), need(mapOf("OP01-025_r1" to 1)))
        assertEquals(emptyList<String>(), need(mapOf("OP01-025_r1" to 9)))
        assertEquals(listOf("OP01-025=2", "OP01-025_p1=1", "OP01-025_p2=1"), need(mapOf("OP01-016" to 4)))
    }

    // Mixing arts (same cases as web/src/lib/quickBuy.test.ts)

    private val newgateId = "OP17-040"
    private val newgateVariants = listOf("OP17-040_p1", "OP17-040_p2", "OP17-040_p3")
    private val mixed = mapOf("OP17-040_p2" to 1, "OP17-040_p3" to 1)

    private fun newgateSplit(artCopies: Map<String, Int>, count: Int, art: Map<String, String> = emptyMap()) =
        Printings.split(art, artCopies, newgateId, newgateVariants, count)

    private fun newgate() = card(newgateId, "Edward.Newgate", setCode = "OP17", rarity = "SR", variants = newgateVariants,
        variantRarities = mapOf("OP17-040_p1" to "SR", "OP17-040_p2" to "SP", "OP17-040_p3" to "TR"))

    @Test fun `splits copies across arts, the main art taking the rest`() {
        assertEquals(listOf(ArtCopies("OP17-040", 4)), newgateSplit(emptyMap(), 4))
        assertEquals(listOf(ArtCopies("OP17-040_p2", 4)), newgateSplit(emptyMap(), 4, mapOf("OP17-040" to "OP17-040_p2")))
        assertEquals(listOf(ArtCopies("OP17-040", 2), ArtCopies("OP17-040_p2", 1), ArtCopies("OP17-040_p3", 1)), newgateSplit(mixed, 4))
        assertEquals(listOf(ArtCopies("OP17-040", 1), ArtCopies("OP17-040_p3", 3)),
            newgateSplit(mapOf("OP17-040" to 1), 4, mapOf("OP17-040" to "OP17-040_p3")))
        assertEquals(emptyList<ArtCopies>(), newgateSplit(mixed, 0))
    }

    @Test fun `removed copies come from the main art first, then the last arts`() {
        assertEquals(listOf(ArtCopies("OP17-040_p2", 1), ArtCopies("OP17-040_p3", 1)), newgateSplit(mixed, 2))
        assertEquals(listOf(ArtCopies("OP17-040_p2", 1)), newgateSplit(mixed, 1))
    }

    @Test fun `split ignores arts the card does not have and the main art listed as another`() {
        assertEquals(listOf(ArtCopies("OP17-040", 4)), newgateSplit(mapOf("OP17-040_p9" to 2, "OP17-040" to 3, "OP01-001_p1" to 1), 4))
    }

    @Test fun `steps copies between the main art and another art`() {
        val card = newgate()
        fun step(copies: Map<String, Int>, printing: String, delta: Int) =
            Printings.stepped(emptyMap(), copies, newgateId, newgateVariants, 4, printing, delta)
        var copies = emptyMap<String, Int>()
        copies = step(copies, "OP17-040_p3", 1)
        copies = step(copies, "OP17-040_p2", 1)
        assertEquals(mixed, copies)
        assertEquals("2× Standard · 1× SP · 1× TR", Printings.summary(newgateSplit(copies, 4), newgateId, card::printingLabel))
        assertEquals(mapOf("OP17-040_p3" to 1), step(copies, "OP17-040_p2", -1))
    }

    @Test fun `steps only while there are copies to move`() {
        fun can(copies: Map<String, Int>, printing: String, delta: Int) =
            Printings.canStep(emptyMap(), copies, newgateId, newgateVariants, 4, printing, delta)
        val full = mapOf("OP17-040_p2" to 4)
        assertFalse(can(full, "OP17-040_p3", 1))
        assertEquals(full, Printings.stepped(emptyMap(), full, newgateId, newgateVariants, 4, "OP17-040_p3", 1))
        assertTrue(can(full, "OP17-040_p2", -1))
        assertFalse(can(full, "OP17-040_p3", -1))
        assertFalse(can(emptyMap(), "OP17-040", 1))
        assertFalse(can(emptyMap(), "OP17-040_p9", 1))
    }

    @Test fun `stepping rewrites copies dropped by removing cards`() {
        assertEquals(mapOf("OP17-040_p2" to 1),
            Printings.stepped(emptyMap(), mapOf("OP17-040_p2" to 2, "OP17-040_p3" to 2), newgateId, newgateVariants, 2, "OP17-040_p2", -1))
    }

    @Test fun `removing copies clears one card only`() {
        assertEquals(mapOf("OP01-025_p1" to 2), Printings.removingCopies(mapOf("OP17-040_p2" to 1, "OP17-040" to 1, "OP01-025_p1" to 2), "OP17-040"))
        assertEquals(emptyMap<String, Int>(), Printings.removingCopies(emptyMap(), "OP17-040"))
    }

    @Test fun `summary for the art button`() {
        val card = newgate()
        assertNull(Printings.summary(newgateSplit(emptyMap(), 4), newgateId, card::printingLabel))
        assertEquals("TR", Printings.summary(newgateSplit(emptyMap(), 4, mapOf("OP17-040" to "OP17-040_p3")), newgateId, card::printingLabel))
        assertNull(Printings.summary(emptyList(), newgateId, card::printingLabel))
    }
}
