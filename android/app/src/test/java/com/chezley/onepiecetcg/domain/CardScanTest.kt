package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** Same cases as web/src/lib/cardScan.test.ts and OnePieceTCGTests/CardScanTests.swift. */
class CardScanTest {
    private val catalog = setOf("OP05-119", "OP01-120", "OP01-001", "ST01-001", "EB01-001", "PRB01-001", "P-001")
    private fun match(text: String) = CardScan.matchCardIds(text, catalog)

    // --- matchCardIds

    @Test
    fun readsCleanCardNumbersOfEveryFormat() {
        assertEquals(listOf("OP05-119"), match("OP05-119 SEC"))
        assertEquals(listOf("ST01-001"), match("ST01-001"))
        assertEquals(listOf("EB01-001"), match("EB01-001"))
        assertEquals(listOf("PRB01-001"), match("PRB01-001"))
        assertEquals(listOf("P-001"), match("P-001 P"))
        assertEquals(listOf("OP05-119"), match("op05-119"))
    }

    @Test
    fun allowsForOcrNoise() {
        assertEquals(listOf("OP05-119"), match("0P05-ll9"))
        assertEquals(listOf("OP05-119"), match("OPO5-1I9"))
        assertEquals(listOf("OP05-119"), match("OP05 119"))
        assertEquals(listOf("OP05-119"), match("OP05119"))
        assertEquals(listOf("OP05-119"), match("OP05 - 119"))
        assertEquals(listOf("ST01-001"), match("ST01–001"))
        assertEquals(listOf("ST01-001"), match("5T01-001"))
        assertEquals(listOf("EB01-001"), match("E801-001"))
        assertEquals(listOf("PRB01-001"), match("PR801-OO1"))
        assertEquals(listOf("P-001"), match("P001"))
        // Real OCR of a card's bottom line: the rarity (SEC) read as digits.
        assertEquals(listOf("OP05-119"), match("The Four Emperors/Straw Hat Crew 0P05-11968 @"))
    }

    @Test
    fun onlyAcceptsCatalogIdsWholeAndAtTheStartOfAWord() {
        assertEquals(emptyList<String>(), match("OP99-999"))
        assertEquals(emptyList<String>(), match("UP-001"))
        assertEquals(emptyList<String>(), match("MONKEY.D.LUFFY 5000 +1000"))
        assertEquals(emptyList<String>(), match(""))
    }

    @Test
    fun listsEveryCardNumberOnceInReadingOrder() {
        assertEquals(listOf("OP01-120", "ST01-001"), match("OP01-120 SR\nST01-001 C\nOP01-120"))
    }

    // --- parseSlabLabel

    @Test
    fun readsAPsaLabel() {
        val text = "2022 ONE PIECE JAPANESE ROMANCE DAWN\n#120 SHANKS - ALT ART\nGEM MT 10\n71234567\nPSA"
        assertEquals(SlabReading(GradingCompany.PSA, 10.0, "71234567", variety = "ALT ART"), CardScan.parseSlabLabel(text))
    }

    @Test
    fun knowsABeckettLabelWhenTheNameIsntRead() {
        val luffy = "2025 ONE PIECE\nCARRYING ON HIS WILL JAPANESE\n#OP13118 MONKEY.D.LUFFY\nMANGA ART SEC\n" +
            "CENTERING 9.5 CORNERS 10\nEDGES 10 SURFACE 10\n10\nPRISTINE\n0021000817"
        val bgs = SlabReading(GradingCompany.BGS, 10.0, "0021000817", variety = "MANGA")
        assertEquals(bgs, CardScan.parseSlabLabel(luffy))
        assertEquals(bgs, CardScan.parseSlabLabel(luffy + "\nBECKETT"))
        assertEquals(SlabReading(GradingCompany.BGS, 9.5), CardScan.parseSlabLabel("B\nBECKET\nGEM MINT 9.5\nOP01-120"))
        // The cert alone, or one subgrade name, is enough / not enough.
        assertEquals(
            SlabReading(GradingCompany.BGS, 9.5, "0012345678"),
            CardScan.parseSlabLabel("ONE PIECE OP01-120\nGEM MINT 9.5\n0012345678"),
        )
        assertNull(CardScan.parseSlabLabel("OP01-120 SURFACE 10\n71234567"))
    }

    @Test
    fun readsTheArtsVarietyOffTheLabel() {
        val luffy = "2025 ONE PIECE OP13 EN #118\nMONKEY D. LUFFY\nMANGA ALTERNATE ART\nGEM MT 10\n148961967\nPSA\n6 7000\n" +
            "Double Attack\nOn Play If your Leader is multicolored\nMonkey.D.Luffy\nOP13-118"
        assertEquals(
            SlabReading(GradingCompany.PSA, 10.0, "148961967", variety = "MANGA ALTERNATE ART"),
            CardScan.parseSlabLabel(luffy),
        )
        assertEquals("RED MANGA ALTERNATE ART", CardScan.parseSlabLabel("PSA\nGEM MT 10\nRED  MANGA\nALTERNATE ART\n148961968")?.variety)
        assertEquals("PARALLEL", CardScan.parseSlabLabel("PSA GEM MT 10 SHANKS PARALLEL 71234567")?.variety)
        assertEquals("SP CARD", CardScan.parseSlabLabel("PSA GEM MT 10 SP CARD 71234567")?.variety)
        // A card's own text names no variety.
        assertNull(CardScan.parseSlabLabel("PSA GEM MT 10 OP05-119 MONKEY.D.LUFFY Rush DON!! -1 71234567")?.variety)
    }

    @Test
    fun readsAPsaLabelWithOcrNoise() {
        assertEquals(SlabReading(GradingCompany.PSA, 10.0, "81234567"), CardScan.parseSlabLabel("PSA OP05-119 MONKEY.D.LUFFY\nGEM MT 1O\n81234567"))
        assertEquals(SlabReading(GradingCompany.PSA, 8.0, "61234567"), CardScan.parseSlabLabel("psa\nNM-MT 8\n61234567"))
    }

    @Test
    fun readsABgsLabelAndSkipsTheSubgrades() {
        val text = "BECKETT GRADING SERVICES\nONE PIECE OP01-120 SHANKS\nCENTERING 9.5 CORNERS 9.0\nEDGES 9.5 SURFACE 9.5\n9 .5 GEM MINT\n0012345678"
        assertEquals(SlabReading(GradingCompany.BGS, 9.5, "0012345678"), CardScan.parseSlabLabel(text))
    }

    @Test
    fun readsABgsBlackLabel() {
        assertEquals(
            SlabReading(GradingCompany.BGS, 10.0, "0012345679", blackLabel = true),
            CardScan.parseSlabLabel("BECKETT BLACK LABEL\n10 PRISTINE\n0012345679"),
        )
    }

    @Test
    fun readsCgcTagAndArsLabels() {
        assertEquals(
            SlabReading(GradingCompany.CGC, 10.0, "4012345001"),
            CardScan.parseSlabLabel("CGC\nPRISTINE 10\nONE PIECE\nST01-001 MONKEY.D.LUFFY\n4012345001"),
        )
        assertEquals(
            SlabReading(GradingCompany.TAG, 9.0, "82345671"),
            CardScan.parseSlabLabel("TAG GRADING\nONE PIECE 2023 OP05-119\nMONKEY D LUFFY SEC\n9 MINT\n82345671"),
        )
        assertEquals(SlabReading(GradingCompany.ARS, 10.0), CardScan.parseSlabLabel("ARS10+\nOP01-120"))
    }

    @Test
    fun isNullWithoutACompanyOrAGrade() {
        assertNull(CardScan.parseSlabLabel("OP05-119 MONKEY.D.LUFFY 5000 +1000"))
        assertNull(CardScan.parseSlabLabel("PSA\n12345678"))
        assertNull(CardScan.parseSlabLabel(""))
    }

    @Test
    fun turnsAReadingIntoAGrading() {
        assertEquals(Grading(GradingCompany.PSA, grade = 10.0, certNumber = "71234567"), SlabReading(GradingCompany.PSA, 10.0, "71234567").toGrading())
        assertEquals(Grading(GradingCompany.BGS, grade = 10.0, blackLabel = true), SlabReading(GradingCompany.BGS, 10.0, blackLabel = true).toGrading())
    }

    // --- ScanStabilizer

    @Test
    fun countsACardOnceItIsReadTwiceInARow() {
        val s = ScanStabilizer(2, 3)
        assertNull(s.push(listOf("A")))
        assertEquals("A", s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun ignoresAReadThatFlickersBetweenCards() {
        val s = ScanStabilizer(2, 3)
        assertNull(s.push(listOf("A")))
        assertNull(s.push(listOf("B")))
        assertNull(s.push(listOf("A")))
        assertNull(s.push(emptyList()))
    }

    @Test
    fun countsTheSameCardAgainOnlyAfterItWasOutOfView() {
        val s = ScanStabilizer(2, 3)
        s.push(listOf("A"))
        assertEquals("A", s.push(listOf("A")))
        // Out of view for two frames only: still the same copy.
        assertNull(s.push(emptyList()))
        assertNull(s.push(emptyList()))
        assertNull(s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
        // Out of view for three frames: the next copy counts.
        s.push(emptyList())
        s.push(emptyList())
        s.push(emptyList())
        assertNull(s.push(listOf("A")))
        assertEquals("A", s.push(listOf("A")))
    }

    @Test
    fun countsAnotherCardRightAwayAndStartsOverAfterAReset() {
        val s = ScanStabilizer(2, 3)
        s.push(listOf("A"))
        assertEquals("A", s.push(listOf("A")))
        assertNull(s.push(listOf("B", "A")))
        assertEquals("B", s.push(listOf("B")))
        s.reset()
        assertNull(s.push(listOf("B")))
        assertEquals("B", s.push(listOf("B")))
    }

    @Test
    fun staysTheSameCopyWhileItsNameIsInView() {
        val s = ScanStabilizer(2, 3)
        s.push(listOf("A"))
        assertEquals("A", s.push(listOf("A")))
        repeat(5) { assertNull(s.push(emptyList(), sure = false) { it == "A" }) }
        assertNull(s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
        // Another card still counts, whatever name is in view.
        assertNull(s.push(listOf("B")) { it == "A" })
        assertEquals("B", s.push(listOf("B")) { it == "A" })
    }

    @Test
    fun findsTheNameDespiteCaseSpacesAndPunctuation() {
        assertEquals(true, CardScan.showsName("CHARACTER\nMarco\nWhitebeard Pirates", "Marco"))
        assertEquals(true, CardScan.showsName("MONKEY D LUFFY", "Monkey.D.Luffy"))
        assertEquals(false, CardScan.showsName("Portgas.D.Ace", "Marco"))
        assertEquals(false, CardScan.showsName("", "Marco"))
        assertEquals(false, CardScan.showsName("Marco", null))
        assertEquals(false, CardScan.showsName("Marco", ""))
    }

    // --- confirmIds

    private fun confirm(ids: List<String>, text: String) = CardScan.confirmIds(ids, text) {
        mapOf(
            "OP12-043" to "Kuzan", "OP12-047" to "Sengoku", "OP12-048" to "Donquixote Rosinante", "OP12-046" to "Zephyr(Navy)",
            "OP06-047" to "Charlotte Pudding", "OP05-047" to "Basil Hawkins",
        )[it]
    }

    @Test
    fun replacesAMisreadNumberByTheLookalikeWhoseNameIsShown() {
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-043"), true), confirm(listOf("OP12-048"), "OP12-048\nCHARACTER\nKuzan\nNavy"))
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-043"), true), confirm(listOf("OP12-043"), "OP12-043\nKuzan"))
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-046"), true), confirm(listOf("OP12-046"), "OP12-046\nZephyr"))
    }

    @Test
    fun alsoCorrectsADigitOfTheSet() {
        assertEquals(CardScan.ConfirmedIds(listOf("OP06-047"), true), confirm(listOf("OP05-047"), "OP05-047\nCharlotte Pudding"))
    }

    @Test
    fun putsTheNumberWhoseNameIsShownFirst() {
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-043", "OP12-048"), true), confirm(listOf("OP12-048", "OP12-043"), "Kuzan"))
    }

    @Test
    fun isNotSureWithoutANameAndIgnoresNamesInTheEffectText() {
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-048"), false), confirm(listOf("OP12-048"), "OP12-048"))
        assertEquals(CardScan.ConfirmedIds(listOf("OP12-048"), false), confirm(listOf("OP12-048"), "cards other than [Kuzan]"))
        assertEquals(CardScan.ConfirmedIds(emptyList(), false), confirm(emptyList(), "Kuzan"))
    }

    @Test
    fun needsMoreReadsWhenNotSure() {
        val s = ScanStabilizer(2, 3)
        repeat(3) { assertNull(s.push(listOf("A"), sure = false)) }
        assertEquals("A", s.push(listOf("A"), sure = false))
    }

    // --- another copy put on top of the last

    /** A made-up card picture: [seed] picks the art, [shift] moves it, [covered] puts a hand over most of it. */
    private fun view(seed: Double, shift: Int = 0, covered: Boolean = false): ArtMatch.WatchView {
        val width = 96
        val height = 132
        val argb = IntArray(width * height) { i ->
            val x = i % width
            val u = (x + shift) / 9.0
            val v = (i / width) / 11.0
            val hand = covered && x > 20
            val r = if (hand) 205 else (128 + 120 * sin(u + seed) * cos(v)).toInt()
            val g = if (hand) 150 else (128 + 120 * sin(v + seed * 2)).toInt()
            val b = if (hand) 120 else (128 + 120 * cos(u * 0.7 + v * 0.5 + seed * 3)).toInt()
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return ArtMatch.watchView(
            ArtMatch.Pixels(argb, width, height), ArtMatch.Rect(0.0, 0.0, width.toDouble(), height.toDouble()),
        )
    }

    private val card = view(1.0)
    private val copy = view(1.0, shift = 4)
    private val hand = view(1.0, covered = true)
    private val other = view(3.0)

    private fun see(s: ScanStabilizer, view: ArtMatch.WatchView, times: Int) = repeat(times) { s.see(view) }

    /** "A" counted, and lies still. */
    private fun counted(): ScanStabilizer {
        val s = ScanStabilizer(2, 3)
        s.push(listOf("A"))
        assertEquals("A", s.push(listOf("A")))
        see(s, card, 4)
        return s
    }

    @Test
    fun countsAnotherCopyOnceItLiesStill() {
        val s = counted()
        see(s, hand, 3)
        // Still covered: not yet, even if the number shows.
        assertNull(s.push(listOf("A")))
        see(s, copy, 4)
        assertEquals("A", s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun countsWhenOnlyTheNameIsRead() {
        val s = counted()
        see(s, hand, 3)
        see(s, copy, 4)
        assertEquals("A", s.push(emptyList(), sure = false) { it == "A" })
        assertNull(s.push(emptyList(), sure = false) { it == "A" })
    }

    @Test
    fun countsEveryCopyAlsoWhenTheyComeFasterThanTextIsRead() {
        val s = counted()
        for (shift in listOf(4, 8)) {
            see(s, hand, 3)
            see(s, view(1.0, shift), 4)
        }
        // Frames without any text lose nothing.
        repeat(5) { assertNull(s.push(emptyList())) }
        assertEquals("A", s.push(listOf("A")))
        assertEquals("A", s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun doesNotCountACardThatLiesStillOrMovesALittle() {
        val s = counted()
        see(s, card, 5)
        see(s, copy, 5)
        see(s, card, 5)
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun doesNotCountAHandThatPassesOrTheCopyBelowWhenTheTopOneIsTakenOff() {
        val s = counted()
        see(s, hand, 3)
        see(s, card, 4)
        assertNull(s.push(listOf("A")))
        see(s, hand, 3)
        see(s, copy, 4)
        assertEquals("A", s.push(listOf("A")))
        see(s, hand, 3)
        see(s, card, 4)
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun countsNothingWhileTheCardLiesStillWhateverIsRead() {
        val s = counted()
        for (i in 0 until 20) {
            see(s, card, 2)
            assertNull(s.push(listOf(if (i % 10 < 5) "B" else "A"), sure = i % 2 == 0))
        }
        repeat(5) { assertNull(s.push(emptyList())) }
        assertNull(s.push(listOf("A")))
    }

    @Test
    fun countsSomethingThatLooksDifferentOnlyByItsNumber() {
        val s = counted()
        see(s, hand, 3)
        see(s, other, 15)
        // This text may be from before.
        assertNull(s.push(listOf("A")))
        assertNull(s.push(listOf("B")))
        assertEquals("B", s.push(listOf("B")))
        // A copy that landed askew.
        val t = counted()
        see(t, hand, 3)
        see(t, other, 4)
        assertNull(t.push(listOf("A")))
        assertEquals("A", t.push(listOf("A")))
        assertNull(t.push(listOf("A")))
    }

    @Test
    fun countsOnceTheSamePictureIsBackWhenThePhoneIsHeldByHand() {
        val s = ScanStabilizer(2, 3)
        repeat(2) { s.push(listOf("A")) }
        fun held() = repeat(6) { s.see(view(1.0, it % 2 * 3)) }
        held()
        assertNull(s.push(listOf("A")))
        see(s, hand, 3)
        held()
        assertEquals("A", s.push(listOf("A")))
        assertNull(s.push(listOf("A")))
    }

    // --- tallyLabel

    @Test
    fun namesThePrintingAndTheSlab() {
        assertEquals("OP05-119", CardScan.tallyLabel("OP05-119"))
        assertEquals("OP05-119_p1", CardScan.tallyLabel("OP05-119_p1"))
        assertEquals("OP05-119 · PSA 10", CardScan.tallyLabel("OP05-119", Grading(GradingCompany.PSA, grade = 10.0)))
        assertEquals("OP05-119 · BGS 9.5", CardScan.tallyLabel("OP05-119", Grading(GradingCompany.BGS, grade = 9.5)))
        assertEquals("OP05-119 · SGC 8", CardScan.tallyLabel("OP05-119", Grading(GradingCompany.OTHER, companyName = "SGC", grade = 8.0)))
    }
}
