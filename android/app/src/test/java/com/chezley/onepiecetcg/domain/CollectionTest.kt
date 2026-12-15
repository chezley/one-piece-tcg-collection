package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.OwnedCard
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Same cases as the collection / collectionRows tests in
 * web/src/lib/collection.test.ts and CollectionListTests.swift, and the
 * collectionStats tests. Setting quantities is tested in RoomCardRepositoryTest.
 */
class CollectionTest {
    private val nami = card("OP01-016", "Nami", traits = listOf("Straw Hat Crew"))
    private val zoro = card("OP01-001", "Zoro", rarity = "L")
    private val izo = card("EB01-002", "Izo")
    private fun day(d: Int) = 1_767_225_600_000L + d * 86_400_000L // day(1) = 2026-01-01

    // The website's case also has an entry whose card left the catalog; Android
    // entries always join a catalog card, so there is nothing to skip.
    private val owned = listOf(
        OwnedCard(1, nami, 2, CardCondition.NEAR_MINT, day(2)),
        OwnedCard(2, zoro, 1, CardCondition.NEAR_MINT, day(3), printing = "OP01-001_p2"),
        OwnedCard(3, nami, 1, CardCondition.DAMAGED, day(1)),
        OwnedCard(4, izo, 3, CardCondition.LIGHTLY_PLAYED, day(4)),
        OwnedCard(5, nami, 1, CardCondition.NEAR_MINT, day(6), printing = "OP01-016_r1"),
        OwnedCard(6, nami, 1, CardCondition.NEAR_MINT, day(0), printing = "OP01-016_p1"),
    )

    private fun keys(query: String = "", sort: CollectionSort, filter: PrintingFilter = PrintingFilter.ALL, rarities: List<String> = emptyList()) =
        CollectionList.rows(owned, query, sort, filter, rarities).map { "${it.printing}/${it.quantity}" }

    @Test fun `adds conditions together - one row per card and printing`() {
        val rows = CollectionList.rows(owned, "nami", CollectionSort.NUMBER)
        assertEquals(listOf("OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"), rows.map { "${it.printing}/${it.quantity}" })
        assertEquals(day(2), rows[0].dateAdded) // the most recent of its copies
    }

    @Test fun `sorts by most recently added`() =
        assertEquals(listOf("OP01-016_r1/1", "EB01-002/3", "OP01-001_p2/1", "OP01-016/3", "OP01-016_p1/1"), keys(sort = CollectionSort.RECENT))

    @Test fun `sorts by card number, then printing (standard, parallels, reprints)`() =
        assertEquals(listOf("EB01-002/3", "OP01-001_p2/1", "OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"), keys(sort = CollectionSort.NUMBER))

    @Test fun `sorts by name, then number`() =
        assertEquals(listOf("EB01-002/3", "OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1", "OP01-001_p2/1"), keys(sort = CollectionSort.NAME))

    @Test fun `searches like Browse`() =
        assertEquals(listOf("OP01-016/3", "OP01-016_p1/1", "OP01-016_r1/1"), keys("straw hat", CollectionSort.NUMBER))

    @Test fun `filters standard or alternate art`() {
        assertEquals(listOf("EB01-002/3", "OP01-016/3"), keys(sort = CollectionSort.NUMBER, filter = PrintingFilter.STANDARD))
        assertEquals(listOf("OP01-001_p2/1", "OP01-016_p1/1", "OP01-016_r1/1"), keys(sort = CollectionSort.NUMBER, filter = PrintingFilter.ALTERNATE))
    }

    @Test fun `filters by the card's rarity, any of several`() {
        assertEquals(listOf("OP01-001_p2/1"), keys(sort = CollectionSort.NUMBER, rarities = listOf("L")))
        assertEquals(listOf("EB01-002/3", "OP01-016/3"), keys(sort = CollectionSort.NUMBER, filter = PrintingFilter.STANDARD, rarities = listOf("L", "C")))
        assertEquals(emptyList<String>(), keys(sort = CollectionSort.NUMBER, rarities = listOf("SEC")))
        assertEquals(5, keys(sort = CollectionSort.NUMBER, rarities = emptyList()).size)
    }

    @Test fun `counts copies per printing, adding conditions together`() {
        assertEquals(5, CollectionList.quantityOf(owned, nami.id))
        assertEquals(3, CollectionList.quantityOf(owned, nami.id, "OP01-016"))
        assertEquals(1, CollectionList.quantityOf(owned, nami.id, "OP01-016_p1"))
        assertEquals(mapOf("OP01-016" to 3, "OP01-016_r1" to 1, "OP01-016_p1" to 1), CollectionList.quantitiesByPrinting(owned, nami.id))
        assertEquals(3, CollectionList.alternateArtCopies(owned))
    }

    @Test fun `treats entries saved before printings as standard art`() {
        val legacy = OwnedCard(1, nami, 1, CardCondition.DAMAGED, day(1))
        assertEquals("OP01-016", legacy.printingId)
        assertEquals(false, legacy.isAlternateArt)
    }

    @Test fun `totals standard and alternate art per card`() {
        val a = card("A")
        val b = card("B")
        val splits = CollectionList.printingSplits(listOf(
            OwnedCard(1, a, 1, CardCondition.NEAR_MINT, 0),
            OwnedCard(2, a, 1, CardCondition.DAMAGED, 0),
            OwnedCard(3, a, 2, CardCondition.NEAR_MINT, 0, printing = "A_p1"),
            OwnedCard(4, a, 1, CardCondition.NEAR_MINT, 0, printing = "A_r1"),
            OwnedCard(5, b, 4, CardCondition.NEAR_MINT, 0),
        ))
        assertEquals(PrintingSplit(standard = 2, alternate = 3), splits["A"])
        assertEquals(5, splits.getValue("A").total)
        assertEquals(PrintingSplit(standard = 4, alternate = 0), splits["B"])
        assertEquals("Total 5 · 2 standard · 3 alt art", splits.getValue("A").summary)
    }

    @Test fun `totals unique cards and copies`() {
        assertEquals(3 to 9, CollectionList.totals(owned))
        assertEquals(mapOf("OP01-016" to 5, "OP01-001" to 1, "EB01-002" to 3), CollectionList.totalsByCard(owned))
    }

    @Test fun `counts collected cards per set, color, category and rarity`() {
        val cards = listOf(
            card("OP01-001", type = "Leader", rarity = "L", colors = listOf("Red", "Green")),
            card("OP01-016", rarity = "R"),
            card("OP01-120", rarity = "SEC"),
            card("ST03-001", type = "Leader", rarity = "L", colors = listOf("Blue")),
        )
        val s = CollectionStats.of(cards, mapOf("OP01-001" to 2, "OP01-120" to 1, "ST03-001" to 0))
        assertEquals(CollectionStats.Completion(3, 2), s.bySet["OP01"])
        assertEquals(CollectionStats.Completion(1, 0), s.bySet["ST03"])
        assertEquals(CollectionStats.Completion(3, 2), s.byColor["Red"])
        assertEquals(CollectionStats.Completion(1, 1), s.byColor["Green"])
        assertEquals(CollectionStats.Completion(2, 1), s.byCategory["Leader"])
        assertEquals(CollectionStats.Completion(1, 1), s.byRarity["SEC"])
        assertEquals(2, s.unique)
        assertEquals(3, s.copies)
        assertEquals(50, s.completion)
        assertEquals(0, CollectionStats.of(emptyList(), emptyMap()).completion)
    }
}
