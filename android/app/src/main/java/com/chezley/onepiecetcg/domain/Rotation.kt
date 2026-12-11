package com.chezley.onepiecetcg.domain

import java.time.LocalDate

/**
 * Standard rotation: Bandai's Block Number System. From April 1, 2026, Standard
 * (Championships and official events) allows about three years of cards, picked
 * by the block number printed in a card's lower right corner. Port of
 * web/src/lib/rotation.ts and iOS DeckBuilding/Rotation.swift — change the three
 * together (same tests; rotation.test.ts checks every card number here matches the web).
 *
 * Sources (Bandai):
 *  - https://en.onepiece-cardgame.com/topics/013.php: the system. Boosters 1–4
 *    are block 1, 5–8 block 2 and so on. April 2026 – March 2027 allows blocks 2
 *    to 5, April 2027 – March 2028 blocks 3 to 6: the oldest legal block moves up
 *    by one every April 1.
 *  - https://en.onepiece-cardgame.com/news/blockicon-card.html: card numbers
 *    whose block Bandai changed. Super Parallel Rares (block "X") stay legal; a
 *    short list is treated as block 4 whatever its printings say; a reprint with
 *    a newer block number makes every printing of that card number legal (the
 *    catalog already keeps a card's highest block, see tools/fetch_catalog.py).
 *
 * Each card's printed block comes from the bundled `blocks.json` (the iOS app's
 * Rotation/blocks.json, written by tools/build_blocks.py), registered with
 * [setCardBlocks] when the app starts. A card without a known block number is legal.
 */
object Rotation {
    /** How Bandai's Block Number System works. */
    const val URL = "https://en.onepiece-cardgame.com/topics/013.php"

    /** Bandai's list of card numbers whose block changed. */
    const val LIST_URL = "https://en.onepiece-cardgame.com/news/blockicon-card.html"

    /** When Bandai last updated that list (YYYY-MM-DD). */
    const val UPDATED = "2026-11-20"

    /** The first rotation (YYYY-MM-DD): block 1 left Standard. Before it every block was legal. */
    const val FIRST_ROTATION = "2026-04-01"
    private const val FIRST_ROTATION_YEAR = 2026

    /** The bundled block table's asset name. */
    const val ASSET = "blocks.json"

    /** Super Parallel Rare card numbers (block "X"): legal in Standard whatever block their other printings carry. */
    val alwaysLegal: Set<String> = setOf(
        "EB01-006", "EB02-061", "EB03-061", "EB04-044", "EB05-014", "OP01-016",
        "OP01-120", "OP02-013", "OP03-122", "OP04-083", "OP05-069", "OP05-074",
        "OP05-119", "OP06-118", "OP06-119", "OP07-051", "OP08-118", "OP09-004",
        "OP09-051", "OP09-093", "OP09-118", "OP09-119", "OP10-119", "OP11-118",
        "OP12-118", "OP13-118", "OP13-119", "OP13-120", "OP14-119", "OP15-118",
        "OP16-063", "OP16-065", "OP16-073", "OP17-005", "OP17-022", "OP17-062",
        "OP17-112", "OP17-118", "OP18-031", "OP18-065",
    )

    /** Card numbers Bandai treats as a given block whatever their printings say (legal until March 31, 2029). */
    val fixedBlocks: Map<String, Int> = mapOf(
        "OP01-039" to 4,
        "OP01-055" to 4,
        "OP02-005" to 4,
        "OP02-068" to 4,
        "OP03-008" to 4,
        "OP03-044" to 4,
        "OP03-048" to 4,
        "OP03-072" to 4,
        "OP03-097" to 4,
        "OP04-016" to 4,
        "OP04-077" to 4,
        "OP04-096" to 4,
        "ST01-011" to 4,
        "ST02-007" to 4,
        "ST06-008" to 4,
    )

    @Volatile private var printedBlocks: Map<String, Int> = emptyMap()

    /** Registers each card's printed block (card number → block). Replaces what was there. */
    fun setCardBlocks(blocks: Map<String, Int>) {
        printedBlocks = blocks.toMap()
    }

    /** The oldest block legal in Standard on [today] (1 before the first rotation, 2 from April 1, 2026, 3 from April 1, 2027…). */
    fun firstLegalBlock(today: LocalDate = LocalDate.now()): Int {
        val season = today.year - if (today.monthValue >= 4) 0 else 1 // The year the current Standard season began.
        return maxOf(1, season - FIRST_ROTATION_YEAR + 2)
    }

    /** The date [block] left (or leaves) Standard, as "April 1, 2026". */
    fun rotationDate(block: Int): String = "April 1, ${FIRST_ROTATION_YEAR + block - 1}"

    /** The block Standard counts [id] as: Bandai's fixed block, else the printed one; null for "X" and unknown cards. */
    fun standardBlock(id: String): Int? {
        if (id in alwaysLegal) return null
        return fixedBlocks[id] ?: printedBlocks[id]
    }

    /** Whether [id] has rotated out of Standard on [today]. */
    fun isRotatedOut(id: String, today: LocalDate = LocalDate.now()): Boolean {
        val block = standardBlock(id) ?: return false
        return block < firstLegalBlock(today)
    }
}
