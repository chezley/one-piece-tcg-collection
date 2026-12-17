package com.chezley.onepiecetcg.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Same cases as web/src/lib/certLookup.test.ts and OnePieceTCGTests/CertLookupTests.swift. */
class CertLookupTest {
    private val shanks = CertInfo(
        certNumber = "87654321", grade = 10.0, gradeLabel = "GEM MT 10", year = "2022",
        brand = "ONE PIECE JAPANESE ROMANCE DAWN", category = "TCG CARDS", cardNumber = "OP01-120", subject = "SHANKS", variety = "PARALLEL",
    )
    private val shanksJson = """{"company":"PSA","certNumber":"87654321","grade":10,"gradeLabel":"GEM MT 10","year":"2022",""" +
        """"brand":"ONE PIECE JAPANESE ROMANCE DAWN","category":"TCG CARDS","cardNumber":"OP01-120","subject":"SHANKS","variety":"PARALLEL"}"""

    // A card with every kind of printing.
    private val id = "OP01-120"
    private val variants = listOf("OP01-120_r1", "OP01-120_p3", "OP01-120_p1", "OP01-120_p2")
    private val rarities = mapOf("OP01-120_p1" to "SEC", "OP01-120_p2" to "MR", "OP01-120_p3" to "SP")
    private val catalog = setOf("OP01-120", "ST01-001", "P-001")

    private fun printings(variety: String) = CertLookup.printings(id, variants, rarities, variety)

    @Test
    fun looksUpPsaLabelsWithACertNumberOnly() {
        assertTrue(CertLookup.canLookUp(SlabReading(GradingCompany.PSA, 10.0, "87654321")))
        assertTrue(CertLookup.canLookUp(SlabReading(GradingCompany.PSA, 10.0, "123456789012")))
        assertFalse(CertLookup.canLookUp(SlabReading(GradingCompany.PSA, 10.0)))
        assertFalse(CertLookup.canLookUp(SlabReading(GradingCompany.PSA, 10.0, "123456")))
        assertFalse(CertLookup.canLookUp(SlabReading(GradingCompany.BGS, 9.5, "0012345678")))
        assertFalse(CertLookup.canLookUp(null))
        assertEquals("/api/cert/psa/87654321", CertLookup.path("87654321"))
    }

    @Test
    fun parsesTheEndpointsAnswer() {
        assertEquals(shanks, CertLookup.parse(shanksJson))
        assertEquals(
            CertInfo(certNumber = "1234567", grade = null, subject = "LUFFY"),
            CertLookup.parse("""{"company":"PSA","certNumber":"1234567","grade":null,"subject":" LUFFY "}"""),
        )
        assertNull(CertLookup.parse(shanksJson.replace("\"grade\":10", "\"grade\":9.3"))?.grade)
        assertNull(CertLookup.parse(shanksJson.replace("\"grade\":10", "\"grade\":11"))?.grade)
        assertNull(CertLookup.parse("""{"error":"not_found"}"""))
        assertNull(CertLookup.parse(shanksJson.replace("\"certNumber\":\"87654321\"", "\"certNumber\":\"\"")))
        assertNull(CertLookup.parse("\"junk\""))
        assertNull(CertLookup.parse("null"))
    }

    @Test
    fun findsTheCardFromPsasCardNumber() {
        assertEquals("OP01-120", CertLookup.cardId(shanks, catalog))
        assertEquals("OP01-120", CertLookup.cardId(shanks.copy(cardNumber = "OP01 120"), catalog))
        assertEquals("ST01-001", CertLookup.cardId(shanks.copy(cardNumber = "ST01-001"), catalog))
        assertNull(CertLookup.cardId(shanks.copy(cardNumber = "120"), catalog))
        assertNull(CertLookup.cardId(shanks.copy(cardNumber = "OP09-999"), catalog))
        assertNull(CertLookup.cardId(shanks.copy(cardNumber = ""), catalog))
    }

    @Test
    fun takesPsasGradeAndCertElseTheLabelsGrade() {
        assertEquals(
            Grading(GradingCompany.PSA, grade = 10.0, certNumber = "87654321"),
            CertLookup.grading(shanks, SlabReading(GradingCompany.PSA, 9.0, "87654320")),
        )
        assertEquals(Grading(GradingCompany.PSA, grade = 8.5, certNumber = "87654321"), CertLookup.grading(shanks.copy(grade = 8.5)))
        assertEquals(
            Grading(GradingCompany.PSA, grade = 9.0, certNumber = "87654321"),
            CertLookup.grading(shanks.copy(grade = null), SlabReading(GradingCompany.PSA, 9.0)),
        )
    }

    @Test
    fun narrowsTheArtFromPsasVariety() {
        assertEquals(listOf("OP01-120", "OP01-120_r1"), printings(""))
        assertEquals(listOf("OP01-120_p1"), printings("PARALLEL"))
        assertEquals(listOf("OP01-120_p1"), printings("Alternate Art"))
        assertEquals(listOf("OP01-120_p1"), printings("ALT ART"))
        assertEquals(listOf("OP01-120_p2"), printings("MANGA ALTERNATE ART"))
        assertEquals(listOf("OP01-120_p3"), printings("SP"))
        assertEquals(listOf("OP01-120_p3"), printings("SPECIAL CARD"))
        assertEquals(emptyList<String>(), printings("TREASURE RARE"))
        assertEquals(emptyList<String>(), printings("1ST EDITION"))
        // Only special parallels: "PARALLEL" still means one of them.
        assertEquals(
            listOf("X-001_p1", "X-001_p2"),
            CertLookup.printings("X-001", listOf("X-001_p1", "X-001_p2"), mapOf("X-001_p1" to "SP", "X-001_p2" to "MR"), "PARALLEL"),
        )
        assertEquals(emptyList<String>(), CertLookup.printings("X-001", emptyList(), emptyMap(), "PARALLEL"))
        // No printing of that rarity: "MANGA ALTERNATE ART" is still an alt art.
        assertEquals(
            listOf("X-002_p1"),
            CertLookup.printings("X-002", listOf("X-002_p1", "X-002_p2"), mapOf("X-002_p1" to "SEC", "X-002_p2" to "SP"), "MANGA ALTERNATE ART"),
        )
    }

    @Test
    fun tellsAMangaArtFromItsRedVersion() {
        fun luffy(variety: String) = CertLookup.printings(
            "OP13-118",
            listOf("OP13-118_p1", "OP13-118_p2", "OP13-118_p3", "OP13-118_p4"),
            mapOf("OP13-118_p1" to "SEC", "OP13-118_p2" to "MR", "OP13-118_p3" to "MR", "OP13-118_p4" to "SP"),
            variety,
        )
        assertEquals(listOf("OP13-118_p2"), luffy("MANGA ALTERNATE ART"))
        assertEquals(listOf("OP13-118_p3"), luffy("RED MANGA ALTERNATE ART"))
        assertEquals(listOf("OP13-118_p1"), luffy("ALTERNATE ART"))
        // One manga art and its reprint: both still allowed.
        assertEquals(
            listOf("OP01-120_p2", "OP01-120_r2"),
            CertLookup.printings("OP01-120", listOf("OP01-120_p2", "OP01-120_r2"), mapOf("OP01-120_p2" to "MR", "OP01-120_r2" to "MR"), "RED MANGA"),
        )
    }

    @Test
    fun choosesAmongThePrintingsTheVarietyAllows() {
        assertEquals(PrintingChoice(listOf("OP01-120_p1"), true), CertLookup.printingChoice(id, variants, rarities, shanks))
        assertEquals(
            PrintingChoice(listOf("OP01-120", "OP01-120_r1"), false),
            CertLookup.printingChoice(id, variants, rarities, shanks.copy(variety = "")),
        )
        assertEquals(PrintingChoice(listOf("P-001"), true), CertLookup.printingChoice("P-001", emptyList(), emptyMap(), shanks.copy(variety = "")))
        val all = listOf("OP01-120", "OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_r1")
        assertEquals(PrintingChoice(all, false), CertLookup.printingChoice(id, variants, rarities, shanks.copy(variety = "TREASURE RARE")))
        assertEquals(PrintingChoice(all, false), CertLookup.printingChoice(id, variants, rarities, null))
    }

    @Test
    fun usesTheLabelsVarietyWhenPsaGivesNoAnswer() {
        val all = listOf("OP01-120", "OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_r1")
        val label = SlabReading(GradingCompany.PSA, 10.0, "148961967", variety = "MANGA ALTERNATE ART")
        assertEquals(PrintingChoice(listOf("OP01-120_p2"), true), CertLookup.printingChoice(id, variants, rarities, null, label))
        // PSA's answer wins over the label.
        assertEquals(PrintingChoice(listOf("OP01-120_p1"), true), CertLookup.printingChoice(id, variants, rarities, shanks, label))
        // A label without a variety read says nothing (OCR may have missed it).
        assertEquals(PrintingChoice(all, false), CertLookup.printingChoice(id, variants, rarities, null, SlabReading(GradingCompany.PSA, 10.0)))
    }

    @Test
    fun sumsTheCertUpInOneLine() {
        assertEquals("2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL", CertLookup.summary(shanks))
        assertEquals("ONE PIECE JAPANESE ROMANCE DAWN · SHANKS", CertLookup.summary(shanks.copy(year = "", variety = "")))
    }

    @Test
    fun asksTheWebsiteAndGivesNullOnAnyFailure() = runTest {
        val urls = mutableListOf<String>()
        fun answer(status: Int, body: String) = CertLookup.Fetch { url -> urls += url; status to body }
        val origin = "https://logposedeck.com"
        assertEquals(shanks, CertLookup.lookUp("87654321", origin, answer(200, shanksJson)))
        assertEquals(listOf("https://logposedeck.com/api/cert/psa/87654321"), urls)
        assertNull(CertLookup.lookUp("87654321", origin, answer(404, """{"error":"not_found"}""")))
        assertNull(CertLookup.lookUp("87654321", origin, answer(503, """{"error":"unavailable"}""")))
        assertNull(CertLookup.lookUp("87654321", origin) { throw IOException("offline") })
    }
}
