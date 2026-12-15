package com.chezley.onepiecetcg.domain

import java.text.Normalizer

/**
 * Share a deck as an image: the layout maths behind the deck builder's
 * "Share as image".
 *
 * The picture shows the Leader large (left in landscape, top in portrait),
 * then a grid of the main deck with one tile per art played and a copy-count
 * badge on each, then a footer with the deck's name, the Leader's colours and
 * name, the card count and the app's name and address.
 *
 * Everything here is plain numbers so every platform draws the same picture:
 * Android draws on a Bitmap (ui/decks/DeckImageRenderer.kt), the website on a
 * canvas, iOS with ImageRenderer. Port of web/src/lib/deckImage.ts and
 * OnePieceTCG/OnePieceTCG/DeckBuilding/DeckImage.swift — change them together
 * with their tests (DeckImageTest.kt, deckImage.test.ts, DeckImageTests.swift).
 */
object DeckImage {
    enum class Layout(val title: String, val hint: String, val slug: String) {
        LANDSCAPE("Landscape", "For X and Discord", "landscape"),
        PORTRAIT("Portrait", "For phone stories", "portrait"),
    }

    /** Address printed in the footer: the public website. */
    const val URL = "optcg.chezley-1997.workers.dev"

    /** Cards are 5 wide by 7 tall (63 × 88 mm, rounded). */
    private const val ASPECT_W = 5
    private const val ASPECT_H = 7
    /** Space between tiles. */
    const val GAP = 12
    /** Space between the Leader and the grid, and above the footer. */
    private const val SECTION_GAP = 32
    private const val FOOTER_GAP = 24
    private const val MAIN_DECK_SIZE = 50

    data class Rect(val x: Int, val y: Int, val w: Int, val h: Int)

    /** A deck line as the picture needs it. */
    data class Line(val id: String, val category: String, val cost: Int?, val variants: List<String>, val count: Int)

    /** One tile of the grid: one art of one card and the copies played in it. */
    data class Tile(val cardId: String, val printing: String, val copies: Int)

    /** Centre and radius of the copy-count circle. */
    data class Badge(val cx: Int, val cy: Int, val r: Int, val fontSize: Int)

    /** Text on a baseline; right-aligned at [x] when [alignRight], else left-aligned. */
    data class TextSpot(val x: Int, val baseline: Int, val fontSize: Int, val maxWidth: Int, val alignRight: Boolean = false)

    data class PlacedTile(val rect: Rect, val badge: Badge)

    data class Frame(
        val width: Int,
        val height: Int,
        val leader: Rect,
        val tiles: List<PlacedTile>,
        /** Corner radius of the grid's cards and of the Leader. */
        val tileRadius: Int,
        val leaderRadius: Int,
        /** Leader colours as a thin bar above the footer (see [stripeSegments]). */
        val stripe: Rect,
        val footer: Rect,
        val title: TextSpot,
        val subtitle: TextSpot,
        /** Right-aligned at `x` in landscape, left-aligned in portrait. */
        val credit: TextSpot,
    )

    data class Caption(val title: String, val subtitle: String, val credit: String)

    data class Grid(val columns: Int, val rows: Int, val tileWidth: Int)

    private val CATEGORY_ORDER = listOf("Character", "Event", "Stage")

    private fun categoryRank(category: String): Int =
        CATEGORY_ORDER.indexOf(category).let { if (it < 0) CATEGORY_ORDER.size else it }

    /**
     * The grid's tiles: Characters, then Events, then Stages (anything else
     * last), each by cost (no cost last), then card number. A card played in
     * several arts gets one tile per art, in printing order.
     */
    fun tiles(art: Map<String, String>, artCopies: Map<String, Int>, lines: List<Line>): List<Tile> =
        gridOrder(lines)
            .flatMap { line ->
                Printings.split(art, artCopies, line.id, line.variants, line.count)
                    .map { Tile(line.id, it.printing, it.copies) }
            }

    /**
     * The order of a deck shown as a grid (the shared picture and the deck
     * builder's grid view): Characters, then Events, then Stages (anything else
     * last), each by cost (no cost last), then card number. Lines without
     * copies are dropped.
     */
    fun gridOrder(lines: List<Line>): List<Line> =
        lines.filter { it.count > 0 }
            .sortedWith(compareBy<Line>({ categoryRank(it.category) }, { it.cost ?: Int.MAX_VALUE }, { it.id }))

    /**
     * Columns, rows and tile width that make [count] tiles as large as possible
     * (but no wider than [maxWidth]) inside [width] × [height]. Ties go to more
     * columns. Integer maths only, so every platform gets the same numbers.
     */
    fun fitGrid(count: Int, width: Int, height: Int, maxWidth: Int, gap: Int = GAP): Grid {
        if (count <= 0) return Grid(0, 0, 0)
        var best = Grid(1, count, -1)
        for (columns in 1..count) {
            val rows = (count + columns - 1) / columns
            val byWidth = Math.floorDiv(width - (columns - 1) * gap, columns)
            val byHeight = Math.floorDiv((height - (rows - 1) * gap) * ASPECT_W, rows * ASPECT_H)
            val tileWidth = maxOf(0, minOf(byWidth, byHeight, maxWidth))
            if (tileWidth >= best.tileWidth) best = Grid(columns, rows, tileWidth)
        }
        return best
    }

    /** Height of a card [width] wide. */
    fun cardHeight(width: Int): Int = Math.floorDiv(width * ASPECT_H, ASPECT_W)

    /** Width of a card [height] tall. */
    fun cardWidth(height: Int): Int = Math.floorDiv(height * ASPECT_W, ASPECT_H)

    private fun badgeFor(rect: Rect): Badge {
        val r = maxOf(12, rect.w / 6)
        val inset = r / 3
        return Badge(rect.x + rect.w - r - inset, rect.y + rect.h - r - inset, r, r * 9 / 10)
    }

    /** Lays [count] tiles (at most [maxWidth] wide) out in [area] from its top-left corner, filling rows left to right. */
    fun gridRects(count: Int, area: Rect, maxWidth: Int, gap: Int = GAP): List<Rect> {
        val fit = fitGrid(count, area.w, area.h, maxWidth, gap)
        if (fit.columns == 0) return emptyList()
        val tileHeight = cardHeight(fit.tileWidth)
        val x0 = area.x
        val y0 = area.y
        return List(count) { i ->
            Rect(x0 + (i % fit.columns) * (fit.tileWidth + gap), y0 + (i / fit.columns) * (tileHeight + gap), fit.tileWidth, tileHeight)
        }
    }

    /** Where everything goes in a picture of [tileCount] tiles. */
    fun frame(layout: Layout, tileCount: Int): Frame {
        val landscape = layout == Layout.LANDSCAPE
        val width = if (landscape) 1600 else 1080
        val height = if (landscape) 900 else 1920
        val pad = if (landscape) 40 else 48
        val footerH = if (landscape) 100 else 140
        val footer = Rect(pad, height - pad - footerH, width - 2 * pad, footerH)
        val contentBottom = footer.y - FOOTER_GAP

        val leader: Rect
        val area: Rect
        if (landscape) {
            val h = contentBottom - pad
            leader = Rect(pad, pad, cardWidth(h), h)
            val x = pad + leader.w + SECTION_GAP
            area = Rect(x, pad, width - pad - x, h)
        } else {
            val h = 640
            val w = cardWidth(h)
            leader = Rect((width - w) / 2, pad, w, h)
            val y = pad + h + SECTION_GAP
            area = Rect(pad, y, width - 2 * pad, contentBottom - y)
        }

        // Capped so a deck of a few cards doesn't get tiles larger than its Leader.
        val rects = gridRects(tileCount, area, if (landscape) 240 else 300)
        return Frame(
            width = width,
            height = height,
            leader = leader,
            tiles = rects.map { PlacedTile(it, badgeFor(it)) },
            tileRadius = rects.firstOrNull()?.let { maxOf(4, it.w / 20) } ?: 4,
            leaderRadius = leader.w / 20,
            stripe = Rect(pad, footer.y - FOOTER_GAP / 2 - 3, footer.w, 6),
            footer = footer,
            title = TextSpot(pad, footer.y + if (landscape) 42 else 52, if (landscape) 40 else 52, footer.w),
            subtitle = TextSpot(pad, footer.y + if (landscape) 84 else 94, if (landscape) 24 else 30,
                if (landscape) footer.w / 2 - 16 else footer.w),
            credit = if (landscape) TextSpot(width - pad, footer.y + 84, 24, footer.w / 2 - 16, alignRight = true)
            else TextSpot(pad, footer.y + 132, 26, footer.w),
        )
    }

    /** The stripe split into one equal segment per colour; the last takes the remainder. */
    fun stripeSegments(stripe: Rect, count: Int): List<Rect> {
        if (count <= 0) return emptyList()
        val w = stripe.w / count
        return List(count) { i -> Rect(stripe.x + i * w, stripe.y, if (i == count - 1) stripe.w - i * w else w, stripe.h) }
    }

    /** The text on a copy-count badge. */
    fun badgeText(copies: Int): String = "×$copies"

    /** The footer's three lines. */
    fun caption(deckName: String, leaderName: String?, leaderColors: List<String>, mainDeckCount: Int): Caption {
        val cards = if (mainDeckCount == MAIN_DECK_SIZE) "$MAIN_DECK_SIZE cards" else "$mainDeckCount/$MAIN_DECK_SIZE cards"
        val parts = if (leaderName != null) listOf(leaderColors.joinToString("/"), leaderName, cards).filter { it.isNotEmpty() }
        else listOf("No Leader", cards)
        return Caption(
            title = deckName.trim().ifEmpty { "Untitled deck" },
            subtitle = parts.joinToString(" · "),
            credit = "Made with ${Legal.APP_NAME} · $URL",
        )
    }

    /** File name for the saved picture: `red-zoro-landscape.png`. */
    fun fileName(deckName: String, layout: Layout): String {
        val slug = Normalizer.normalize(deckName.lowercase(), Normalizer.Form.NFKD)
            .replace(Regex("[\\u0300-\\u036f]"), "")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(60)
            .trimEnd('-')
        return "${slug.ifEmpty { "deck" }}-${layout.slug}.png"
    }
}
