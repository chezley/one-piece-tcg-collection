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
        card("OP02-004", "Kozuki Oden", rarity = "SR", colors = listOf("Green", "Purple"), cost = 7, traits = listOf("Land of Wano")),
    )

    private fun ids(f: CardFilters, owned: Map<String, Int> = emptyMap()) = CardSearch.filter(cards, f, owned).map { it.id }

    @Test fun `matches name, number, trait and effect text`() {
        assertEquals(listOf("OP01-001"), ids(CardFilters(query = "zoro")))
        assertEquals(listOf("ST03-001"), ids(CardFilters(query = "st03")))
        assertEquals(listOf("OP01-001", "OP01-016"), ids(CardFilters(query = "straw hat")))
        assertEquals(listOf("OP01-016"), ids(CardFilters(query = " on play ")))
        assertEquals(6, ids(CardFilters()).size)
    }

    @Test fun `combines filters`() {
        assertEquals(listOf("OP01-016", "OP01-120"), ids(CardFilters(setCodes = listOf("OP01"), categories = listOf("Character"))))
        assertEquals(listOf("ST03-001"), ids(CardFilters(colors = listOf("Blue"))))
        assertEquals(listOf("OP01-001", "ST03-001"), ids(CardFilters(rarities = listOf("L"))))
    }

    @Test fun `shows any of several picked rarities, all when none is picked`() {
        assertEquals(listOf("OP01-016", "OP01-120", "EB01-002"), ids(CardFilters(rarities = listOf("R", "SEC"))))
        assertEquals(emptyList<String>(), ids(CardFilters(setCodes = listOf("EB01"), rarities = listOf("SEC"))))
        assertEquals(6, ids(CardFilters(rarities = emptyList())).size)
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
        assertEquals(listOf("L", "R", "SR", "SEC"), CardSearch.raritiesIn(cards))

    @Test fun `shows any of several picked sets, colours and categories`() {
        assertEquals(listOf("ST03-001", "EB01-002"), ids(CardFilters(setCodes = listOf("ST03", "EB01"))))
        assertEquals(listOf("ST03-001", "OP02-004"), ids(CardFilters(colors = listOf("Blue", "Purple"))))
        assertEquals(listOf("OP02-004"), ids(CardFilters(colors = listOf("Green"))))
        assertEquals(6, ids(CardFilters(categories = listOf("Leader", "Character"))).size)
        assertEquals(
            listOf("OP01-016", "OP01-120", "OP02-004"),
            ids(CardFilters(setCodes = listOf("OP01", "OP02"), colors = listOf("Red", "Green"), categories = listOf("Character"))),
        )
    }

    @Test fun `filters a cost or life range, using life for Leaders`() {
        assertEquals(listOf("OP01-001", "ST03-001", "EB01-002"), ids(CardFilters(costMin = 5, costMax = 5)))
        assertEquals(listOf("OP01-120", "OP02-004"), ids(CardFilters(costMin = 7)))
        assertEquals(listOf("OP01-016"), ids(CardFilters(costMax = 1)))
        assertEquals(listOf("OP01-001", "ST03-001", "EB01-002", "OP02-004"), ids(CardFilters(costMin = 5, costMax = 7)))
        // A min above the max is read the other way round.
        assertEquals(listOf("OP01-001", "ST03-001", "EB01-002", "OP02-004"), ids(CardFilters(costMin = 7, costMax = 5)))
        assertEquals(true, CardSearch.matchesCost(null, null, null))
        assertEquals(false, CardSearch.matchesCost(null, 0, null))
        assertEquals(true, CardSearch.matchesCost(0, 0, 0))
    }

    @Test fun `reads cost or life fields as whole numbers, anything else as no limit`() {
        assertEquals(3, CardSearch.parseCostBound("3"))
        assertEquals(10, CardSearch.parseCostBound(" 10 "))
        assertEquals(0, CardSearch.parseCostBound("0"))
        assertEquals(null, CardSearch.parseCostBound(""))
        assertEquals(null, CardSearch.parseCostBound("-2"))
        assertEquals(null, CardSearch.parseCostBound("2.5"))
        assertEquals(null, CardSearch.parseCostBound("abc"))
        assertEquals(null, CardSearch.parseCostBound("100"))
    }

    @Test fun `toggles values`() {
        assertEquals(listOf("Red"), CardSearch.toggleValue(emptyList(), "Red"))
        assertEquals(listOf("Red", "Green"), CardSearch.toggleValue(listOf("Red"), "Green"))
        assertEquals(listOf("Green"), CardSearch.toggleValue(listOf("Red", "Green"), "Red"))
    }

    @Test fun `can show owned cards only`() =
        assertEquals(listOf("OP01-016"), ids(CardFilters(ownedOnly = true), mapOf("OP01-016" to 2, "OP01-120" to 0)))

    @Test fun `counts active filters and clears them`() {
        assertEquals(0, CardFilters().activeCount)
        assertEquals(4, CardFilters(query = "zoro", setCodes = listOf("OP01", "OP02"), colors = listOf("Red", "Green"), costMax = 3, ownedOnly = true).activeCount)
        assertEquals(3, CardFilters(categories = listOf("Leader"), rarities = listOf("L"), costMin = 0).activeCount)
        val f = CardFilters(query = "zoro", setCodes = listOf("OP01"), costMin = 0, ownedOnly = true)
        assertEquals(3, f.activeCount)
        assertEquals(CardFilters(query = "zoro"), f.cleared())
    }

    @Test fun `catalog order is set then number`() =
        assertEquals(listOf("EB01-002", "OP01-001", "OP01-016", "OP01-120", "OP02-004", "ST03-001"), CardSearch.catalogOrder(cards.reversed()).map { it.id })
}
