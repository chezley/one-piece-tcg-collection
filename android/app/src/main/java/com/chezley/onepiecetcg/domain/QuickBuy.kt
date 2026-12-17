package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import java.net.URLEncoder

/**
 * Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
 * Port of web/src/lib/quickBuy.ts and DeckBuilding/QuickBuy.swift — change them together.
 *
 * - Cardmarket: Wants → create a wants list → "Add deck list", one card per
 *   line: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`. The version only
 *   sticks when the expansion follows it (tested 2026-12), and versions are
 *   numbered per Cardmarket expansion, so both come from the art's product
 *   link ([QuickBuy.cardmarketProduct]). Without a link: V.1 = standard art,
 *   V.2… the parallels, no expansion. We copy the list and open the Wants page.
 * - TCGplayer: Mass Entry, pre-filled from the URL (`c=` lines joined by `||`).
 *
 * The marketplace is chosen in Settings; the deck builder's Quick buy opens it
 * straight away ([QuickBuy.url]). A card page's buy button opens the art's own
 * product page there ([QuickBuy.productUrl]).
 */
enum class Marketplace(val title: String, val region: String) {
    CARDMARKET("Cardmarket", "Europe"),
    TCGPLAYER("TCGplayer", "North America");

    companion object {
        /** Marketplace Quick buy uses until the player picks one in Settings. */
        val DEFAULT = CARDMARKET
    }
}

/** Copies of one card to buy in one printing. A card the deck plays in several arts gets a line per art. */
data class BuyLine(
    val cardId: String,
    val name: String,
    val setCode: String,
    /** [cardId] (standard art) or one of the card's variants. */
    val printingId: String,
    val quantity: Int,
    /** The card's printings and their rarities, to name the art. */
    val variants: List<String> = emptyList(),
    val variantRarities: Map<String, String> = emptyMap(),
    val reprintSets: Map<String, String> = emptyMap(),
) {
    /** Printing IDs are unique across cards, and a card has one line per printing. */
    val id: String get() = printingId

    /** "SP", "SR Alt Art" etc. for display; null for the standard art. */
    val artNote: String?
        get() = if (printingId == cardId) null else Printings.label(printingId, cardId, variants, variantRarities, reprintSets)
}

/** A card and how a deck's copies of it split across its arts. */
data class WantedCard(val card: Card, val split: List<ArtCopies>)

object QuickBuy {
    const val CARDMARKET_WANTS_URL = "https://www.cardmarket.com/en/OnePiece/Wants"
    const val TCGPLAYER_MASS_ENTRY_URL = "https://www.tcgplayer.com/massentry"
    private const val TCGPLAYER_PRODUCT_LINE = "One Piece Card Game"
    const val CARDMARKET_PRODUCTS_BASE = "https://www.cardmarket.com/en/OnePiece/Products"
    const val TCGPLAYER_BASE = "https://www.tcgplayer.com"

    /** Percent-encodes everything but [keep] and ASCII letters and digits (UTF-8). */
    private fun encode(value: String, keep: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = (byte.toInt() and 0xFF).toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in keep) append(c)
            else append('%').append("%02X".format(byte.toInt() and 0xFF))
        }
    }

    /**
     * The page to buy one printing on: its own product page when the price
     * data links it ([links], from tools/fetch_prices.py), else a search for
     * the card number, which lists every art.
     */
    fun productUrl(market: Marketplace, printingId: String, links: Map<String, PrintingLinks>? = null): String {
        // Same characters as the website's encodeURIComponent leaves alone.
        val keep = "-_.!~*'()"
        val link = links?.get(printingId)
        val cardId = encode(Printings.baseId(printingId), keep)
        return when (market) {
            Marketplace.CARDMARKET -> {
                val path = link?.cardmarket
                if (!path.isNullOrEmpty()) "$CARDMARKET_PRODUCTS_BASE/Singles/${path.split("/").joinToString("/") { encode(it, keep) }}"
                else "$CARDMARKET_PRODUCTS_BASE/Search?searchString=$cardId"
            }
            Marketplace.TCGPLAYER -> {
                val product = link?.tcgplayer
                if (product != null && product > 0) "$TCGPLAYER_BASE/product/$product"
                else "$TCGPLAYER_BASE/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=$cardId"
            }
        }
    }

    /** Standard art is V.1 and parallel N is V.(N+1); reprints (`_rN`) are "any version" (null). */
    fun cardmarketVersion(printingId: String): Int? =
        if (printingId == Printings.baseId(printingId)) 1 else Printings.parallelNumber(printingId)?.plus(1)

    /** A Cardmarket product's expansion and version, as named in a wants list. */
    data class CardmarketProduct(val expansion: String, val version: Int)

    /**
     * Expansion and version of a printing's Cardmarket product, read from its
     * product link (`Legacy-of-the-Master/Sanji-OP12-070-V2` →
     * "Legacy of the Master", 2; no `-Vn` → 1). Null without a usable link.
     */
    fun cardmarketProduct(link: PrintingLinks?): CardmarketProduct? {
        val m = Regex("^([^/]+)/[^/]*?(?:-V(\\d+))?$").find(link?.cardmarket ?: return null) ?: return null
        val slug = m.groupValues[1]
        return CardmarketProduct(CARDMARKET_EXPANSION_NAMES[slug] ?: slug.replace('-', ' '), m.groupValues[2].toIntOrNull() ?: 1)
    }

    /**
     * Cardmarket expansions whose name the link slug loses punctuation from. The
     * import matches the name exactly (tested 2026-12: "Adventure on Kamis
     * Island" fails, and Cardmarket writes "Kami’s" with a curly apostrophe), so these are spelled out. Same table on web and iOS.
     */
    val CARDMARKET_EXPANSION_NAMES: Map<String, String> = mapOf(
        "Adventure-on-Kamis-Island" to "Adventure on Kami’s Island",
        "The-Azure-Seas-Seven" to "The Azure Sea’s Seven",
    )

    /**
     * One wants-list line. With the art's product link ([links], by printing ID)
     * it names Cardmarket's own version and expansion, which the import needs to
     * keep the version: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`.
     */
    fun cardmarketLine(line: BuyLine, links: Map<String, PrintingLinks>? = null): String {
        cardmarketProduct(links?.get(line.printingId))?.let {
            return "${line.quantity}x ${line.name} ${line.cardId} (V.${it.version}) (${it.expansion})"
        }
        val version = cardmarketVersion(line.printingId)?.let { " (V.$it)" } ?: ""
        return "${line.quantity}x ${line.name} ${line.cardId}$version"
    }

    /** TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match. */
    fun tcgplayerLine(line: BuyLine): String {
        val parallel = if (Printings.isParallel(line.printingId)) " (Parallel)" else ""
        return "${line.quantity} ${line.name}$parallel [${line.setCode}]"
    }

    fun wantsListText(market: Marketplace, lines: List<BuyLine>, links: Map<String, PrintingLinks>? = null): String =
        lines.joinToString("\n") { if (market == Marketplace.CARDMARKET) cardmarketLine(it, links) else tcgplayerLine(it) }

    fun tcgplayerMassEntryUrl(lines: List<BuyLine>): String {
        // URLEncoder writes spaces as "+"; use %20 like the website so "+" can only mean a literal plus (%2B).
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val cards = lines.joinToString("||") { tcgplayerLine(it) }
        return "$TCGPLAYER_MASS_ENTRY_URL?productline=${encode(TCGPLAYER_PRODUCT_LINE)}&c=${encode(cards)}"
    }

    /** The page Quick buy opens: TCGplayer Mass Entry pre-filled, or the Cardmarket Wants page (list on the clipboard). */
    fun url(market: Marketplace, lines: List<BuyLine>): String =
        if (market == Marketplace.TCGPLAYER) tcgplayerMassEntryUrl(lines) else CARDMARKET_WANTS_URL

    /**
     * The lines to buy for a deck: the Leader plus every main-deck card, one
     * line per art the deck plays it in ([com.chezley.onepiecetcg.data.model.Deck.artSplit]).
     * With [owned] (printing ID → copies, the standard art under the card ID),
     * copies already in the collection are subtracted: first those of the same
     * art, then any other printing from the first line on. Lines that need
     * nothing are dropped.
     */
    fun lines(leader: WantedCard?, cards: List<WantedCard>, owned: Map<String, Int>? = null): List<BuyLine> {
        val wanted = listOfNotNull(leader) + cards
        return wanted.flatMap { item ->
            val card = item.card
            fun line(printing: String, quantity: Int) = BuyLine(card.id, card.name, card.setCode, printing, quantity,
                card.variants, card.variantRarities, card.reprintSets)
            if (owned == null) return@flatMap item.split.map { line(it.printing, it.copies) }
            fun exact(p: String) = owned[p] ?: 0
            val total = owned.entries.sumOf { if (Printings.baseId(it.key) == card.id) it.value else 0 }
            var spare = total - item.split.sumOf { minOf(it.copies, exact(it.printing)) }
            item.split.mapNotNull { s ->
                var quantity = s.copies - minOf(s.copies, exact(s.printing))
                val covered = minOf(quantity, maxOf(0, spare))
                quantity -= covered
                spare -= covered
                if (quantity > 0) line(s.printing, quantity) else null
            }
        }
    }
}
