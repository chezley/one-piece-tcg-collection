package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.repository.BinderArtStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as the website's `web/src/lib/binder.test.ts` and iOS's `BinderTests.swift`. */
class BinderTest {
    private fun card(id: String, set: String, variants: List<String> = emptyList()) = Binder.CardRef(id, set, variants)

    private val a = card("OP01-001", "OP01", listOf("OP01-001_r1", "OP01-001_p1"))
    private val b = card("OP01-002", "OP01")
    private val c = card("OP01-003", "OP01", listOf("OP01-003_p1", "OP01-003_p2"))
    private val x = card("OP02-001", "OP02")
    private val cards = listOf(c, x, a, b)

    @Test fun `lays pages out 3x3, 4x3 and 4x4`() {
        assertEquals(3, Binder.columns(PocketsPerPage.NINE))
        assertEquals(4, Binder.columns(PocketsPerPage.TWELVE))
        assertEquals(4, Binder.columns(PocketsPerPage.SIXTEEN))
        assertEquals(PocketsPerPage.TWELVE, PocketsPerPage.of(12))
    }

    @Test fun `takes a set's cards in card-number order`() {
        assertEquals(listOf("OP01-001", "OP01-002", "OP01-003"), Binder.cards(cards, "OP01").map { it.id })
        assertEquals(listOf("OP02-001"), Binder.cards(cards, "OP02").map { it.id })
        assertEquals(emptyList<Binder.CardRef>(), Binder.cards(cards, "EB01"))
    }

    @Test fun `lists owned printings in printing order`() {
        val owned = mapOf("OP01-001_r1" to 1, "OP01-001_p1" to 2, "OP01-001" to 0)
        assertEquals(listOf("OP01-001_p1", "OP01-001_r1"), Binder.ownedPrintings(a.id, a.variants, owned))
    }

    @Test fun `fills a pocket with the picked art, else the first owned, else the standard art`() {
        val owned = mapOf("OP01-003" to 1, "OP01-003_p2" to 1)
        fun pocket(owned: Map<String, Int>, art: Map<String, String>) = Binder.pocketPrinting(c.id, c.variants, owned, art)
        assertEquals("OP01-003", pocket(owned, emptyMap()))
        assertEquals("OP01-003_p2", pocket(owned, mapOf("OP01-003" to "OP01-003_p2")))
        // A picked art the user no longer owns falls back.
        assertEquals("OP01-003", pocket(owned, mapOf("OP01-003" to "OP01-003_p1")))
        assertEquals("OP01-003_p2", pocket(mapOf("OP01-003_p2" to 1), emptyMap()))
        assertEquals("OP01-003", pocket(emptyMap(), mapOf("OP01-003" to "OP01-003_p1")))
    }

    @Test fun `makes one pocket per card, empty when missing`() {
        val owned = mapOf("OP01-001_p1" to 2, "OP01-001" to 1, "OP01-003_p2" to 1)
        val setCards = Binder.cards(cards, "OP01")
        assertEquals(
            listOf(
                BinderPocket("OP01-001", "OP01-001_p1", 3, listOf("OP01-001", "OP01-001_p1")),
                BinderPocket("OP01-002", "OP01-002", 0, emptyList()),
                BinderPocket("OP01-003", "OP01-003_p2", 1, listOf("OP01-003_p2")),
            ),
            Binder.pockets(setCards, owned, mapOf("OP01-001" to "OP01-001_p1"), altArts = false, ownedOnly = false),
        )
        assertEquals(listOf("OP01-001", "OP01-003"),
            Binder.pockets(setCards, owned, emptyMap(), altArts = false, ownedOnly = true).map { it.cardId })
    }

    @Test fun `gives every art its own pocket with alt arts on`() {
        val owned = mapOf("OP01-001_r1" to 1, "OP01-003" to 2)
        val setCards = Binder.cards(cards, "OP01")
        val pockets = Binder.pockets(setCards, owned, mapOf("OP01-003" to "OP01-003_p1"), altArts = true, ownedOnly = false)
        assertEquals(
            listOf("OP01-001" to 0, "OP01-001_p1" to 0, "OP01-001_r1" to 1, "OP01-002" to 0,
                "OP01-003" to 2, "OP01-003_p1" to 0, "OP01-003_p2" to 0),
            pockets.map { it.printing to it.owned },
        )
        assertTrue(pockets.all { it.choices.isEmpty() })
        assertEquals(listOf("OP01-001_r1", "OP01-003"),
            Binder.pockets(setCards, owned, emptyMap(), altArts = true, ownedOnly = true).map { it.printing })
        assertEquals(Binder.Progress(filled = 2, total = 7), Binder.progress(pockets))
    }

    @Test fun `splits pockets into pages, always at least one`() {
        val items = (0 until 20).toList()
        assertEquals(listOf(9, 9, 2), Binder.pages(items, 9).map { it.size })
        assertEquals(listOf(12, 8), Binder.pages(items, 12).map { it.size })
        assertEquals(listOf(16, 4), Binder.pages(items, 16).map { it.size })
        assertEquals(listOf(9), Binder.pages(items.take(9), 9).map { it.size })
        assertEquals(listOf(emptyList<Int>()), Binder.pages(emptyList<Int>(), 9))
    }

    @Test fun `keeps the page in range`() {
        assertEquals(0, Binder.clampPage(-1, 3))
        assertEquals(1, Binder.clampPage(1, 3))
        assertEquals(2, Binder.clampPage(5, 3))
        assertEquals(0, Binder.clampPage(2, 0))
    }

    @Test fun `stores only real art choices`() {
        var art = Binder.withArt(emptyMap(), "OP01-001", "OP01-001_p1")
        assertEquals(mapOf("OP01-001" to "OP01-001_p1"), art)
        art = Binder.withArt(art, "OP01-003", "OP01-003_p2")
        art = Binder.withArt(art, "OP01-001", "OP01-001")
        assertEquals(mapOf("OP01-003" to "OP01-003_p2"), art)
    }

    @Test fun `reads saved art choices, dropping the ones that are not an alt art of their card`() {
        assertEquals(
            mapOf("OP01-001" to "OP01-001_p1", "OP01-005" to "OP01-005_r2"),
            Binder.validArt(mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002", "OP01-003" to "OP01-004_p1", "OP01-005" to "OP01-005_r2")),
        )
        assertEquals(emptyMap<String, String>(), Binder.validArt(emptyMap()))
    }

    @Test fun `opens on the first set with an owned card`() {
        val sets = listOf("EB01", "OP01", "OP02")
        assertEquals("OP02", Binder.defaultSet(sets, cards, mapOf("OP02-001" to 1)))
        assertEquals("OP01", Binder.defaultSet(sets, cards, mapOf("OP02-001" to 1, "OP01-002" to 2)))
        assertEquals("EB01", Binder.defaultSet(sets, cards, emptyMap()))
        assertEquals("", Binder.defaultSet(emptyList(), cards, emptyMap()))
    }

    @Test fun `art store keeps only real picks`() {
        val store = BinderArtStore()
        store.set("OP01-001_p1", "OP01-001")
        assertEquals(mapOf("OP01-001" to "OP01-001_p1"), store.art.value)
        store.set("OP01-001", "OP01-001")
        assertEquals(emptyMap<String, String>(), store.art.value)
        store.replace(mapOf("OP01-002" to "OP01-003_p1", "OP01-004" to "OP01-004_p2"))
        assertEquals(mapOf("OP01-004" to "OP01-004_p2"), store.art.value)
    }
}
