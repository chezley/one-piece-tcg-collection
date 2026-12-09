package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as web/src/lib/priceHistory.test.ts and PriceHistoryTests.swift. Day 0 is 2026-11-30, the last day 2026-12-09. */
class PriceHistoryTest {
    private val file = PriceHistoryFile(
        updated = "2026-12-09", start = "2026-11-30",
        tcgplayer = MarketHistory("USD", mapOf(
            "A" to listOf(0, 1000, 3, 1200, 8, 1500),
            "B" to listOf(0, 200, 5, 100),
            "C" to listOf(2, 50, 6, 0),
            "D" to listOf(0, 300),
        )),
        cardmarket = MarketHistory("EUR", mapOf("A" to listOf(1, 900, 9, 800))),
    )

    @Test fun `converts dates to day numbers and back`() {
        assertEquals(0, PriceHistory.dayNumber("1970-01-01"))
        assertEquals(20787, PriceHistory.dayNumber("2026-11-30"))
        assertEquals(2, PriceHistory.dayNumber("2024-03-01") - PriceHistory.dayNumber("2024-02-28"))
        assertEquals("2026-11-30", PriceHistory.isoDate(20787))
        assertEquals("2026-12-31", PriceHistory.isoDate(PriceHistory.dayNumber("2027-01-01") - 1))
        assertEquals("2000-02-29", PriceHistory.isoDate(PriceHistory.dayNumber("2000-02-29")))
    }

    @Test fun `reads the price on a day`() {
        val a = file.tcgplayer!!.prices["A"]
        assertEquals(1000, PriceHistory.centsOnDay(a, 0))
        assertEquals(1000, PriceHistory.centsOnDay(a, 2))
        assertEquals(1200, PriceHistory.centsOnDay(a, 3))
        assertEquals(1500, PriceHistory.centsOnDay(a, 9))
        val c = file.tcgplayer!!.prices["C"]
        assertNull(PriceHistory.centsOnDay(c, 1))
        assertEquals(50, PriceHistory.centsOnDay(c, 2))
        assertNull(PriceHistory.centsOnDay(c, 6))
        assertNull(PriceHistory.centsOnDay(null, 3))
    }

    @Test fun `charts one printing over a range`() {
        val h = PriceHistory.printingHistory(file, "A", Marketplace.TCGPLAYER, 7)!!
        assertEquals("USD", h.currency)
        assertEquals(Marketplace.TCGPLAYER, h.market)
        assertEquals(listOf("2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09"), h.points.map { it.date })
        assertEquals(listOf(12.0, 12.0, 12.0, 12.0, 12.0, 15.0, 15.0), h.points.map { it.value })
        assertEquals(10, PriceHistory.printingHistory(file, "A", Marketplace.TCGPLAYER, 365)?.points?.size)
        assertEquals(listOf(null, null, 0.5, 0.5, 0.5, 0.5, null, null, null, null),
            PriceHistory.printingHistory(file, "C", Marketplace.TCGPLAYER, 365)?.points?.map { it.value })
        assertNull(PriceHistory.printingHistory(file, "C", Marketplace.TCGPLAYER, 3))
        assertNull(PriceHistory.printingHistory(file, "Z", Marketplace.TCGPLAYER, 30))
    }

    @Test fun `uses Cardmarket from its own first day, falling back to TCGplayer`() {
        val cm = PriceHistory.printingHistory(file, "A", Marketplace.CARDMARKET, 365)!!
        assertEquals("EUR", cm.currency)
        assertEquals(Marketplace.CARDMARKET, cm.market)
        assertEquals(PricePoint("2026-12-01", 9.0), cm.points.first())
        assertEquals(PricePoint("2026-12-09", 8.0), cm.points.last())
        val fallback = PriceHistory.printingHistory(file, "B", Marketplace.CARDMARKET, 7)!!
        assertEquals(Marketplace.TCGPLAYER, fallback.market)
        assertEquals("USD", fallback.currency)
    }

    @Test fun `sums the collection value per day`() {
        val v = PriceHistory.collectionValue(file, mapOf("A" to 2, "B" to 3, "C" to 1, "X" to 4, "D" to 0), Marketplace.TCGPLAYER, 7)!!
        assertEquals("USD", v.currency)
        assertEquals(listOf(30.5, 30.5, 27.5, 27.0, 27.0, 33.0, 33.0), v.points.map { it.value })
        assertEquals("2026-12-03", v.points.first().date)
        assertEquals(5, v.unpriced)
    }

    @Test fun `counts a printing at its first price before its history starts`() {
        val late = PriceHistoryFile("2026-12-05", "2026-11-30", tcgplayer = MarketHistory("USD", mapOf("A" to listOf(0, 100), "E" to listOf(3, 400, 4, 500))))
        assertEquals(listOf(5.0, 5.0, 5.0, 5.0, 6.0, 6.0),
            PriceHistory.collectionValue(late, mapOf("A" to 1, "E" to 1), Marketplace.TCGPLAYER, 365)?.points?.map { it.value })
        assertEquals(listOf(null, null, null, 4.0, 5.0, 5.0), PriceHistory.printingHistory(late, "E", Marketplace.TCGPLAYER, 365)?.points?.map { it.value })
    }

    @Test fun `never mixes currencies`() {
        val v = PriceHistory.collectionValue(file, mapOf("A" to 1, "B" to 1), Marketplace.CARDMARKET, 30)!!
        assertEquals("EUR", v.currency)
        assertEquals(9, v.points.size)
        assertEquals(listOf(9.0, 9.0, 9.0, 9.0, 9.0, 9.0, 9.0, 9.0, 8.0), v.points.map { it.value })
        assertEquals(1, v.unpriced)
    }

    @Test fun `has no chart without history`() {
        assertNull(PriceHistory.collectionValue(PriceHistoryFile.EMPTY, mapOf("A" to 1), Marketplace.TCGPLAYER, 7))
        assertNull(PriceHistory.collectionValue(file.copy(cardmarket = null), mapOf("A" to 1), Marketplace.CARDMARKET, 7))
        assertNull(PriceHistory.printingHistory(PriceHistoryFile.EMPTY, "A", Marketplace.TCGPLAYER, 7))
    }

    @Test fun `finds the week's biggest risers and fallers among owned cards`() {
        val m = PriceHistory.movers(file, mapOf("A" to 2, "B" to 3, "C" to 1, "D" to 1, "X" to 1), Marketplace.TCGPLAYER)!!
        assertEquals("USD", m.currency)
        assertEquals(listOf(Mover("A", 2, 10.0, 15.0, 5.0, 50.0)), m.risers)
        assertEquals(listOf(Mover("B", 3, 2.0, 1.0, -1.0, -50.0)), m.fallers)
        val tied = PriceHistoryFile("2026-12-07", "2026-11-30", tcgplayer = MarketHistory("USD", mapOf(
            "P" to listOf(0, 100, 7, 200), "Q" to listOf(0, 1000, 7, 1100), "R" to listOf(0, 300, 7, 600), "S" to listOf(0, 50, 7, 150),
        )))
        val ranked = PriceHistory.movers(tied, mapOf("P" to 1, "Q" to 1, "R" to 1, "S" to 1), Marketplace.TCGPLAYER, 7, 3)!!
        assertEquals(listOf("R", "S", "P"), ranked.risers.map { it.printing })
        assertEquals(emptyList<Mover>(), ranked.fallers)
    }

    @Test fun `formats percentages`() {
        assertEquals("+50%", PriceHistory.formatPercent(50.0))
        assertEquals("-3%", PriceHistory.formatPercent(-2.5))
        assertEquals("+3%", PriceHistory.formatPercent(2.5))
        assertEquals("0%", PriceHistory.formatPercent(0.4))
        assertEquals("0%", PriceHistory.formatPercent(-0.4))
    }

    @Test fun `decodes the bundled format`() {
        val json = """{"updated":"2026-12-06","start":"2026-11-30","tcgplayer":{"currency":"USD","prices":{"A":[0,15,5,24]}}}"""
        val decoded = PriceHistoryStore.decode(json)!!
        assertEquals(listOf(0, 15, 5, 24), decoded.tcgplayer?.prices?.get("A"))
        assertNull(decoded.cardmarket)
        assertEquals(decoded, PriceHistoryStore.preferred(decoded, null))
        assertEquals(PriceHistoryFile.EMPTY, PriceHistoryStore.preferred(null, null))
    }
}
