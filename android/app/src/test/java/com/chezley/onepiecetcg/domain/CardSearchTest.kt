package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** Same cases as web/src/lib/search.test.ts and CardSearchTests.swift. */
class CardSearchTest {
    private val cards = listOf(
        card("OP01-001", "Roronoa Zoro", type = "Leader", rarity = "L", life = 5, traits = listOf("Supernovas", "Straw Hat Crew")),
        card("OP01-016", "Nami", rarity = "R", cost = 1, traits = listOf("Straw Hat Crew"), effect = "[On Play] Look at 5 cards"),
        card("OP01-120", "Shanks", rarity = "SEC", cost = 10, traits = listOf("Red-Haired Pirates")),
        card("ST03-001", "Crocodile", type = "Leader", rarity = "L", colors = listOf("Blue"), life = 5, traits = listOf("Baroque Works")),
        card("EB01-002", "Izo", rarity = "R", cost = 5, traits = listOf("Land of Wano")),
    )

    private fun ids(f: CardFilters, owned: Map<String, Int> = emptyMap()) = CardSearch.filter(cards, f, owned).map { it.id }

    @Test fun `matches name, number, trait and effect text`() {
        assertEquals(listOf("OP01-001"), ids(CardFilters(query = "zoro")))
        assertEquals(listOf("ST03-001"), ids(CardFilters(query = "st03")))
        assertEquals(listOf("OP01-001", "OP01-016"), ids(CardFilters(query = "straw hat")))
        assertEquals(listOf("OP01-016"), ids(CardFilters(query = " on play ")))
        assertEquals(5, ids(CardFilters()).size)
    }

    @Test fun `combines filters`() {
        assertEquals(listOf("OP01-016", "OP01-120"), ids(CardFilters(setCode = "OP01", category = "Character")))
        assertEquals(listOf("ST03-001"), ids(CardFilters(color = "Blue")))
        assertEquals(listOf("OP01-001", "ST03-001"), ids(CardFilters(rarities = listOf("L"))))
    }

    @Test fun `shows any of several picked rarities, all when none is picked`() {
        assertEquals(listOf("OP01-016", "OP01-120", "EB01-002"), ids(CardFilters(rarities = listOf("R", "SEC"))))
        assertEquals(emptyList<String>(), ids(CardFilters(setCode = "EB01", rarities = listOf("SEC"))))
        assertEquals(5, ids(CardFilters(rarities = emptyList())).size)
        assertEquals(true, CardSearch.matchesRarities("SR", emptyList()))
        assertEquals(false, CardSearch.matchesRarities("SR", listOf("R")))
    }

    @Test fun `toggles rarities, keeping display order`() {
        assertEquals(listOf("SEC"), CardSearch.toggleRarity(emptyList(), "SEC"))
        assertEquals(listOf("C", "SEC"), CardSearch.toggleRarity(listOf("SEC"), "C"))
        assertEquals(listOf("SEC"), CardSearch.toggleRarity(listOf("C", "SEC"), "C"))
        assertEquals(listOf("L", "P", "AA", "ZZ"), CardSearch.sortRarities(listOf("ZZ", "P", "L", "AA")))
    }

    @Test fun `lists the rarities present, in display order`() =
        assertEquals(listOf("L", "R", "SEC"), CardSearch.raritiesIn(cards))

    @Test fun `uses life for Leaders, and 10 means 10 or more`() {
        assertEquals(listOf("OP01-001", "ST03-001", "EB01-002"), ids(CardFilters(cost = 5)))
        assertEquals(listOf("OP01-120"), ids(CardFilters(cost = 10)))
    }

    @Test fun `can show owned cards only`() =
        assertEquals(listOf("OP01-016"), ids(CardFilters(ownedOnly = true), mapOf("OP01-016" to 2, "OP01-120" to 0)))

    @Test fun `counts active filters and clears them`() {
        val f = CardFilters(query = "zoro", setCode = "OP01", cost = 0, ownedOnly = true)
        assertEquals(3, f.activeCount)
        assertEquals(CardFilters(query = "zoro"), f.cleared())
    }

    @Test fun `catalog order is set then number`() =
        assertEquals(listOf("EB01-002", "OP01-001", "OP01-016", "OP01-120", "ST03-001"), CardSearch.catalogOrder(cards.reversed()).map { it.id })
}
