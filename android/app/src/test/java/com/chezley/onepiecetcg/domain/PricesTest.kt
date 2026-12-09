package com.chezley.onepiecetcg.domain

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/src/lib/prices.test.ts and PricesTests.swift: every platform shows the same prices. */
class PricesTest {
    private val dataset = PriceDataset(
        source = "TCGplayer", currency = "USD", updated = "2026-12-01", windowDays = 7,
        prices = mapOf(
            "EB01-006" to PrintingPrice(low = 13.25),
            "EB01-006_p1" to PrintingPrice(low = 28.0),
            "EB01-006_p2" to PrintingPrice(low = 1720.48),
            "EB01-006_p3" to PrintingPrice(),
        ),
        cardmarket = PriceList("Cardmarket", "EUR", mapOf(
            "EB01-006" to PrintingPrice(price = 10.82),
            "OP01-001" to PrintingPrice(price = 2.0),
            "EB01-006_p2" to PrintingPrice(low = 1499.0),
        )),
    )

    @Test fun `formats amounts with two decimals and thousands separators`() {
        assertEquals("$13.25", Prices.format(13.25, "USD"))
        assertEquals("$0.10", Prices.format(0.1, "USD"))
        assertEquals("$1,234,567.89", Prices.format(1234567.891, "USD"))
        assertEquals("€5.00", Prices.format(5.0, "EUR"))
        assertEquals("5.00 CHF", Prices.format(5.0, "CHF"))
    }

    @Test fun `looks prices up per printing`() {
        assertEquals(PrintingPrice(low = 13.25), Prices.price(dataset.tcgplayer, "EB01-006"))
        assertNull(Prices.price(dataset.tcgplayer, "EB01-006_p3"))
        assertNull(Prices.price(dataset.tcgplayer, "EB01-006_r1"))
        assertEquals(PrintingPrice(price = 10.82), Prices.price(dataset.cardmarket, "EB01-006"))
        assertNull(Prices.price(null, "EB01-006"))
    }

    @Test fun `lists only the TCGplayer lowest price`() {
        assertEquals(listOf("Low $13.25"), Prices.lines(dataset, "EB01-006"))
        assertEquals(listOf("Low $13.25"), Prices.lines(dataset, "EB01-006", Marketplace.TCGPLAYER))
        assertEquals(listOf("Low $28.00"), Prices.lines(dataset, "EB01-006_p1"))
        assertEquals(listOf("Low $1,720.48"), Prices.lines(dataset, "EB01-006_p2"))
        assertEquals(emptyList<String>(), Prices.lines(dataset, "EB01-006_r1"))
    }

    @Test fun `shows Cardmarket prices when Cardmarket is picked, else labelled TCGplayer ones`() {
        assertEquals(listOf("Price €10.82"), Prices.lines(dataset, "EB01-006", Marketplace.CARDMARKET))
        assertEquals(listOf("Price €2.00"), Prices.lines(dataset, "OP01-001", Marketplace.CARDMARKET))
        assertEquals(listOf("Low €1,499.00"), Prices.lines(dataset, "EB01-006_p2", Marketplace.CARDMARKET))
        assertEquals(listOf("Low $28.00", "TCGplayer"), Prices.lines(dataset, "EB01-006_p1", Marketplace.CARDMARKET))
        assertEquals(emptyList<String>(), Prices.lines(dataset, "EB01-006_r1", Marketplace.CARDMARKET))
        assertEquals(listOf("Low $13.25", "TCGplayer"), Prices.lines(dataset.copy(cardmarket = null), "EB01-006", Marketplace.CARDMARKET))
    }

    @Test fun `decodes the price file and prefers the newer copy`() {
        val json = """{"source":"TCGplayer","currency":"USD","updated":"2026-12-01","windowDays":7,"prices":{"OP01-120":{"low":1.5,"avg7":2}}}"""
        val store = PriceStore(PriceStore.decode(json)!!)
        assertEquals(listOf("Low $1.50"), store.lines("OP01-120"))
        assertNull(store.dataset.cardmarket)
        val withCardmarket = """{"source":"TCGplayer","currency":"USD","updated":"2026-12-01","windowDays":7,"prices":{},"cardmarket":{"source":"Cardmarket","currency":"EUR","prices":{"OP01-120":{"price":4.86,"avg7":4.9}}}}"""
        assertEquals(listOf("Price €4.86"), PriceStore(PriceStore.decode(withCardmarket)!!).lines("OP01-120", Marketplace.CARDMARKET))
        val older = store.dataset.copy(updated = "2026-11-30")
        assertEquals(store.dataset, PriceStore.preferred(older, store.dataset))
        assertEquals(store.dataset, PriceStore.preferred(store.dataset, older))
        assertEquals(older, PriceStore.preferred(null, older))
    }

    @Test fun `adds the buy links file to the prices`() {
        val json = """{"updated":"2026-12-02","links":{"OP15-118_p2":{"cardmarket":"Adventure-on-Kamis-Island/Enel-OP15-118-V3","tcgplayer":685479}}}"""
        val file = PriceStore.decodeLinks(json)!!
        val withFile = Prices.withLinks(dataset, file)
        assertEquals(PrintingLinks("Adventure-on-Kamis-Island/Enel-OP15-118-V3", 685479), withFile.links?.get("OP15-118_p2"))
        assertEquals("https://www.tcgplayer.com/product/685479", QuickBuy.productUrl(Marketplace.TCGPLAYER, "OP15-118_p2", withFile.links))
        assertEquals(dataset.prices, withFile.prices)
        assertEquals(dataset, Prices.withLinks(dataset, null))
        assertNull(PriceStore.decodeLinks("""{"updated":"2026-12-02"}"""))
        assertNull(dataset.links)
        val older = LinksFile("2026-12-01", emptyMap())
        assertEquals(file, PriceStore.preferredLinks(older, file))
        assertEquals(file, PriceStore.preferredLinks(file, older))
        assertEquals(older, PriceStore.preferredLinks(null, older))
    }

    @Test fun `downloads from the production website`() {
        assertEquals("https://logposedeck.com/data/prices.json", com.chezley.onepiecetcg.data.remote.RemoteData.url("prices.json"))
        assertEquals("https://logposedeck.com/data/links.json", com.chezley.onepiecetcg.data.remote.RemoteData.url("links.json"))
    }

    @Test fun `bundled prices load`() {
        // The same file the build copies into the APK's assets.
        val bundled = File("../../OnePieceTCG/OnePieceTCG/Prices/prices.json").readText()
        val store = PriceStore.from(null, bundled, null, File("../../OnePieceTCG/OnePieceTCG/Prices/links.json").readText())
        assertFalse(store.dataset.prices.isEmpty())
        assertNotNull(store.dataset.links)
    }
}
