package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.domain.DeckImage.Badge
import com.chezley.onepiecetcg.domain.DeckImage.Grid
import com.chezley.onepiecetcg.domain.DeckImage.Layout
import com.chezley.onepiecetcg.domain.DeckImage.Line
import com.chezley.onepiecetcg.domain.DeckImage.Rect
import com.chezley.onepiecetcg.domain.DeckImage.TextSpot
import com.chezley.onepiecetcg.domain.DeckImage.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/deckImage.test.ts and DeckImageTests.swift: every platform lays the picture out the same way. */
class DeckImageTest {
    private fun line(id: String, category: String, cost: Int?, count: Int, variants: List<String> = emptyList()) =
        Line(id, category, cost, variants, count)

    // Tiles

    @Test fun `sorts Characters, Events, Stages by cost then number, one tile per art`() {
        val lines = listOf(
            line("OP01-026", "Event", 2, 2),
            line("OP01-025", "Character", 3, 4, listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1")),
            line("OP02-001", "Character", null, 1),
            line("OP01-016", "Character", 1, 4),
            line("OP01-030", "Stage", 1, 1),
            line("OP01-013", "Character", 1, 2),
            line("OP01-099", "Character", 1, 0),
        )
        assertEquals(
            listOf(
                Tile("OP01-013", "OP01-013", 2),
                Tile("OP01-016", "OP01-016", 4),
                Tile("OP01-025", "OP01-025", 1),
                Tile("OP01-025", "OP01-025_p1", 3),
                Tile("OP02-001", "OP02-001", 1),
                Tile("OP01-026", "OP01-026", 2),
                Tile("OP01-030", "OP01-030", 1),
            ),
            DeckImage.tiles(mapOf("OP01-025" to "OP01-025_p1"), mapOf("OP01-025" to 1), lines),
        )
    }

    @Test fun `uses the standard art when no art was picked`() {
        assertEquals(listOf(Tile("OP01-025", "OP01-025", 4)),
            DeckImage.tiles(emptyMap(), emptyMap(), listOf(line("OP01-025", "Character", 3, 4, listOf("OP01-025_p1")))))
    }

    @Test fun `is empty for an empty deck`() {
        assertEquals(emptyList<Tile>(), DeckImage.tiles(emptyMap(), emptyMap(), emptyList()))
    }

    @Test fun `orders the grid view one entry per card, keeping the counts`() {
        val lines = listOf(
            line("OP01-026", "Event", 2, 2),
            line("OP01-025", "Character", 3, 4, listOf("OP01-025_r1", "OP01-025_p2", "OP01-025_p1")),
            line("OP02-001", "Character", null, 1),
            line("OP01-016", "Character", 1, 4),
            line("OP01-030", "Stage", 1, 1),
            line("OP01-013", "Character", 1, 2),
            line("OP01-099", "Character", 1, 0),
        )
        val order = DeckImage.gridOrder(lines)
        assertEquals(listOf("OP01-013", "OP01-016", "OP01-025", "OP02-001", "OP01-026", "OP01-030"), order.map { it.id })
        assertEquals(listOf(2, 4, 4, 1, 2, 1), order.map { it.count })
    }

    // Grid maths

    @Test fun `sizes cards 5 wide by 7 tall`() {
        assertEquals(224, DeckImage.cardHeight(160))
        assertEquals(320, DeckImage.cardHeight(229))
        assertEquals(497, DeckImage.cardWidth(696))
        assertEquals(457, DeckImage.cardWidth(640))
    }

    @Test fun `picks the grid with the largest tiles`() {
        assertEquals(Grid(5, 3, 160), DeckImage.fitGrid(15, 991, 696, 240))
        assertEquals(Grid(2, 2, 352), DeckImage.fitGrid(4, 1000, 1000, 1000))
        assertEquals(Grid(1, 1, 300), DeckImage.fitGrid(1, 984, 988, 300))
    }

    @Test fun `prefers more columns on a tie, so rows fill first`() {
        assertEquals(Grid(3, 1, 100), DeckImage.fitGrid(3, 1000, 1000, 100))
    }

    @Test fun `has no grid without tiles`() {
        assertEquals(Grid(0, 0, 0), DeckImage.fitGrid(0, 1000, 1000, 100))
    }

    // Frame

    @Test fun `lays out landscape - Leader left, grid right, footer below`() {
        val f = DeckImage.frame(Layout.LANDSCAPE, 15)
        assertEquals(listOf(1600, 900), listOf(f.width, f.height))
        assertEquals(Rect(40, 40, 497, 696), f.leader)
        assertEquals(24, f.leaderRadius)
        assertEquals(15, f.tiles.size)
        assertEquals(Rect(569, 40, 160, 224), f.tiles[0].rect)
        assertEquals(Badge(695, 230, 26, 23), f.tiles[0].badge)
        assertEquals(Rect(1257, 512, 160, 224), f.tiles[14].rect)
        assertEquals(8, f.tileRadius)
        assertEquals(Rect(40, 760, 1520, 100), f.footer)
        assertEquals(Rect(40, 745, 1520, 6), f.stripe)
        assertEquals(TextSpot(40, 802, 40, 1520), f.title)
        assertEquals(TextSpot(40, 844, 24, 744), f.subtitle)
        assertEquals(TextSpot(1560, 844, 24, 744, alignRight = true), f.credit)
    }

    @Test fun `lays out portrait - Leader on top, grid below, footer at the bottom`() {
        val f = DeckImage.frame(Layout.PORTRAIT, 12)
        assertEquals(listOf(1080, 1920), listOf(f.width, f.height))
        assertEquals(Rect(311, 48, 457, 640), f.leader)
        assertEquals(Rect(48, 720, 229, 320), f.tiles[0].rect)
        assertEquals(Badge(227, 990, 38, 34), f.tiles[0].badge)
        assertEquals(Rect(771, 1384, 229, 320), f.tiles[11].rect)
        assertEquals(11, f.tileRadius)
        assertEquals(Rect(48, 1732, 984, 140), f.footer)
        assertEquals(TextSpot(48, 1784, 52, 984), f.title)
        assertEquals(TextSpot(48, 1826, 30, 984), f.subtitle)
        assertEquals(TextSpot(48, 1864, 26, 984), f.credit)
    }

    @Test fun `keeps a few cards smaller than the Leader`() {
        assertEquals(Rect(48, 720, 300, 420), DeckImage.frame(Layout.PORTRAIT, 1).tiles[0].rect)
        assertEquals(240, DeckImage.frame(Layout.LANDSCAPE, 1).tiles[0].rect.w)
    }

    @Test fun `puts a few cards side by side, from the top left`() {
        val f = DeckImage.frame(Layout.LANDSCAPE, 2)
        assertEquals(listOf(Rect(569, 40, 240, 336), Rect(821, 40, 240, 336)), f.tiles.map { it.rect })
    }

    @Test fun `fits a full deck of singles`() {
        val f = DeckImage.frame(Layout.LANDSCAPE, 50)
        assertEquals(Rect(569, 40, 88, 123), f.tiles[0].rect)
        assertEquals(Badge(639, 145, 14, 12), f.tiles[0].badge)
        assertEquals(Rect(1469, 580, 88, 123), f.tiles[49].rect)
    }

    @Test fun `has no tiles for an empty deck`() {
        assertTrue(DeckImage.frame(Layout.LANDSCAPE, 0).tiles.isEmpty())
    }

    // Stripe

    @Test fun `splits the stripe evenly, the last segment taking the remainder`() {
        assertEquals(
            listOf(Rect(40, 745, 506, 6), Rect(546, 745, 506, 6), Rect(1052, 745, 508, 6)),
            DeckImage.stripeSegments(Rect(40, 745, 1520, 6), 3),
        )
        assertEquals(listOf(Rect(0, 0, 10, 2)), DeckImage.stripeSegments(Rect(0, 0, 10, 2), 1))
        assertEquals(emptyList<Rect>(), DeckImage.stripeSegments(Rect(0, 0, 10, 2), 0))
    }

    // Text

    @Test fun `writes the badge`() {
        assertEquals("×4", DeckImage.badgeText(4))
    }

    @Test fun `writes the footer`() {
        assertEquals(
            DeckImage.Caption("Red Zoro", "Red · Roronoa Zoro · 50 cards", "Made with LogPoseDeck · optcg.chezley-1997.workers.dev"),
            DeckImage.caption(" Red Zoro ", "Roronoa Zoro", listOf("Red"), 50),
        )
        assertEquals("Red/Purple · Uta · 32/50 cards", DeckImage.caption("", "Uta", listOf("Red", "Purple"), 32).subtitle)
        val none = DeckImage.caption("", null, emptyList(), 0)
        assertEquals("Untitled deck", none.title)
        assertEquals("No Leader · 0/50 cards", none.subtitle)
    }

    @Test fun `names the file`() {
        assertEquals("red-zoro-landscape.png", DeckImage.fileName("Red Zoro", Layout.LANDSCAPE))
        assertEquals("el-nino-v2-portrait.png", DeckImage.fileName("  Él Niño!! (v2) ", Layout.PORTRAIT))
        assertEquals("deck-landscape.png", DeckImage.fileName("!!!", Layout.LANDSCAPE))
        assertEquals("a".repeat(59) + "-portrait.png", DeckImage.fileName("a".repeat(59) + " bcd", Layout.PORTRAIT))
    }
}
