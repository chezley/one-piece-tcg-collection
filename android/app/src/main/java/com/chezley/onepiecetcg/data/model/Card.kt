package com.chezley.onepiecetcg.data.model

import com.chezley.onepiecetcg.domain.CardCategory
import com.chezley.onepiecetcg.domain.Printings

/** A single card in the catalog, e.g. "Monkey D. Luffy" (OP01-001). Mirrors `Card` on iOS / the website. */
data class Card(
    val id: String,
    val name: String,
    val setCode: String,
    val cardNumber: String,
    val rarity: String,
    /** Play cost; null for Leaders (they have [life]). */
    val cost: Int? = null,
    val power: Int? = null,
    val attribute: String? = null,
    /** Card category: "Leader", "Character", "Event" or "Stage". */
    val type: String? = null,
    val imageUrl: String? = null,
    val colors: List<String> = emptyList(),
    val life: Int? = null,
    val counter: Int? = null,
    val traits: List<String> = emptyList(),
    val effect: String? = null,
    val trigger: String? = null,
    /** Alternate-art / reprint print IDs (`OP01-001_p1`, `OP01-001_r1`); see [Printings]. */
    val variants: List<String> = emptyList(),
    /** Products the card was released in ("OP-01", "PRB-01", "PROMO"). */
    val products: List<String> = emptyList(),
    /** Rarity code of each alt art (`OP01-016_p4` → "SP"); see [Printings.label]. */
    val variantRarities: Map<String, String> = emptyMap(),
    /** Product each reprint was reprinted in (`OP01-120_r1` → "PRB-01"). */
    val reprintSets: Map<String, String> = emptyMap(),
) {
    val category: CardCategory? get() = CardCategory.entries.firstOrNull { it.label == type }
    val isLeader: Boolean get() = category == CardCategory.LEADER

    /** Standard art first, then the alternate arts and reprints. */
    val printings: List<String> get() = Printings.printings(id, variants)

    /** Image of one printing ([id] for the standard art). */
    fun printingImageUrl(printingId: String): String? = Printings.imageUrl(imageUrl, id, printingId)

    val rarityLabel: String get() = RARITY_LABELS[rarity] ?: rarity

    /** "SP", "UP 2", "SR Alt Art", "PRB-01 Reprint", "Standard"… See [Printings.label]. */
    fun printingLabel(printingId: String): String = Printings.label(printingId, id, variants, variantRarities, reprintSets)

    /** "Special Rare (SP)" etc. See [Printings.title]. */
    fun printingTitle(printingId: String): String = Printings.title(printingId, id, variants, variantRarities, reprintSets)

    companion object {
        /** Display names for rarity codes. Same as `RARITY_LABELS` in web/src/lib/search.ts. */
        val RARITY_LABELS = mapOf(
            "L" to "Leader", "C" to "Common", "UC" to "Uncommon", "R" to "Rare", "SR" to "Super Rare",
            "SEC" to "Secret Rare", "SP CARD" to "Special", "TR" to "Treasure Rare", "P" to "Promo",
        )
    }
}
