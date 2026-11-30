package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.OwnedCard
import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as the collectionRows / collectionStats tests on the website and iOS. */
class CollectionTest {
    private val nami = card("OP01-016", "Nami", traits = listOf("Straw Hat Crew"))
    private val zoro = card("OP01-001", "Zoro")
    private val izo = card("EB01-002", "Izo")
    private fun day(d: Int) = 1_767_225_600_000L + d * 86_400_000L
    private val owned = listOf(
        OwnedCard(1, nami, 2, CardCondition.NEAR_MINT, day(2)),
        OwnedCard(2, zoro, 1, CardCondition.NEAR_MINT, day(3)),
        OwnedCard(3, nami, 1, CardCondition.DAMAGED, day(1)),
        OwnedCard(4, izo, 3, CardCondition.LIGHTLY_PLAYED, day(4)),
    )

    private fun keys(query: String = "", sort: CollectionSort) =
        CollectionList.rows(owned, query, sort).map { "${it.card.id}/${it.condition.label}" }

    @Test fun `sorts by most recently added`() =
        assertEquals(listOf("EB01-002/Lightly Played", "OP01-001/Near Mint", "OP01-016/Near Mint", "OP01-016/Damaged"), keys(sort = CollectionSort.RECENT))

    @Test fun `sorts by card number, then condition`() =
        assertEquals(listOf("EB01-002/Lightly Played", "OP01-001/Near Mint", "OP01-016/Damaged", "OP01-016/Near Mint"), keys(sort = CollectionSort.NUMBER))

    @Test fun `sorts by name, then number`() =
        assertEquals(listOf("EB01-002/Lightly Played", "OP01-016/Near Mint", "OP01-016/Damaged", "OP01-001/Near Mint"), keys(sort = CollectionSort.NAME))

    @Test fun `searches like Browse`() =
        assertEquals(listOf("OP01-016/Damaged", "OP01-016/Near Mint"), keys("straw hat", CollectionSort.NUMBER))

    @Test fun `totals unique cards and copies`() {
        assertEquals(3 to 7, CollectionList.totals(owned))
        assertEquals(mapOf("OP01-016" to 3, "OP01-001" to 1, "EB01-002" to 3), CollectionList.totalsByCard(owned))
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
