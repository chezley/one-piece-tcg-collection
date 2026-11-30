package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import java.net.URLEncoder

/**
 * Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
 * Port of web/src/lib/quickBuy.ts and DeckBuilding/QuickBuy.swift — change them together.
 *
 * - Cardmarket: Wants → create a wants list → "Add deck list", one card per
 *   line: `1x Roronoa Zoro OP01-025 (V.2)` (V.1 = standard art, V.2… the
 *   parallels; no version = any). We copy the list and open the Wants page.
 * - TCGplayer: Mass Entry, pre-filled from the URL (`c=` lines joined by `||`).
 */
enum class Marketplace(val title: String, val region: String) {
    CARDMARKET("Cardmarket", "Europe"),
    TCGPLAYER("TCGplayer", "North America"),
}

/** Copies of one card to buy, in the printing the deck uses. */
data class BuyLine(
    val cardId: String,
    val name: String,
    val setCode: String,
    /** [cardId] (standard art) or one of the card's variants. */
    val printingId: String,
    val quantity: Int,
) {
    /** "Parallel 1" etc. for display; null for the standard art. */
    val artNote: String? get() = if (printingId == cardId) null else Printings.label(printingId)
}

object QuickBuy {
    const val CARDMARKET_WANTS_URL = "https://www.cardmarket.com/en/OnePiece/Wants"
    const val TCGPLAYER_MASS_ENTRY_URL = "https://www.tcgplayer.com/massentry"
    private const val TCGPLAYER_PRODUCT_LINE = "One Piece Card Game"

    /** Standard art is V.1 and parallel N is V.(N+1); reprints (`_rN`) are "any version" (null). */
    fun cardmarketVersion(printingId: String): Int? =
        if (printingId == Printings.baseId(printingId)) 1 else Printings.parallelNumber(printingId)?.plus(1)

    fun cardmarketLine(line: BuyLine): String {
        val version = cardmarketVersion(line.printingId)?.let { " (V.$it)" } ?: ""
        return "${line.quantity}x ${line.name} ${line.cardId}$version"
    }

    /** TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match. */
    fun tcgplayerLine(line: BuyLine): String {
        val parallel = if (Printings.isParallel(line.printingId)) " (Parallel)" else ""
        return "${line.quantity} ${line.name}$parallel [${line.setCode}]"
    }

    fun wantsListText(market: Marketplace, lines: List<BuyLine>): String =
        lines.joinToString("\n") { if (market == Marketplace.CARDMARKET) cardmarketLine(it) else tcgplayerLine(it) }

    fun tcgplayerMassEntryUrl(lines: List<BuyLine>): String {
        // URLEncoder writes spaces as "+"; use %20 like the website so "+" can only mean a literal plus (%2B).
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val cards = lines.joinToString("||") { tcgplayerLine(it) }
        return "$TCGPLAYER_MASS_ENTRY_URL?productline=${encode(TCGPLAYER_PRODUCT_LINE)}&c=${encode(cards)}"
    }

    /**
     * The lines to buy for a deck: the Leader plus every main-deck card in the
     * printing the player chose. With [owned] (card ID → copies), copies already
     * in the collection are subtracted and cards that need nothing are dropped.
     */
    fun lines(
        leader: Pair<Card, String>?,
        cards: List<Triple<Card, Int, String>>,
        owned: Map<String, Int>? = null,
    ): List<BuyLine> {
        val wanted = listOfNotNull(leader?.let { Triple(it.first, 1, it.second) }) + cards
        return wanted.mapNotNull { (card, count, printingId) ->
            val quantity = count - (owned?.get(card.id) ?: 0)
            if (quantity <= 0) null else BuyLine(card.id, card.name, card.setCode, printingId, quantity)
        }
    }
}
