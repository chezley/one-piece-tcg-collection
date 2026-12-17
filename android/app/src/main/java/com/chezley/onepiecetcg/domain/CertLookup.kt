package com.chezley.onepiecetcg.domain

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// Graded-card cert lookup (ticket #211). Port of web/src/lib/certLookup.ts; iOS has the
// same logic in OnePieceTCG/OnePieceTCG/Catalog/CertLookup.swift. Change them together,
// and keep CertLookupTest.kt, certLookup.test.ts and CertLookupTests.swift on the same
// cases.
//
// When the scanner reads a PSA slab's label (CardScan.parseSlabLabel) with a cert number,
// it asks the website's /api/cert/psa/<cert> (https://logposedeck.com, web/worker/cert.ts,
// which holds the PSA token so the app never does) for the cert's details. The answer fills
// in the grade and cert number, picks the card from PSA's card number, and narrows the art
// from PSA's variety ("PARALLEL", "ALTERNATE ART", "MANGA", "SP"…). When the lookup fails
// (offline, unknown cert, PSA's daily limit) the scanner keeps what it read from the label
// and the art match. Only PSA has a public API: BGS, CGC, TAG and ARS slabs are read from
// the label alone.

/** /api/cert/psa/<cert>'s answer. [grade] is null when PSA gives none (e.g. "AUTHENTIC"). */
data class CertInfo(
    val company: String = "PSA",
    val certNumber: String,
    val grade: Double? = null,
    val gradeLabel: String = "",
    val year: String = "",
    val brand: String = "",
    val category: String = "",
    val cardNumber: String = "",
    val subject: String = "",
    val variety: String = "",
)

/** Which printings the scanner chooses from, and whether that settles it. */
data class PrintingChoice(val printings: List<String>, val certain: Boolean)

object CertLookup {
    /** Where the app looks certs up: the production website. */
    const val ORIGIN = Account.API_ORIGIN

    /** The website's lookup path for a PSA cert. */
    fun path(certNumber: String): String = "/api/cert/psa/$certNumber"

    /** Whether a slab reading can be looked up: a PSA label with a 7 to 12 digit cert number. */
    fun canLookUp(reading: SlabReading?): Boolean =
        reading?.company == GradingCompany.PSA && Regex("[0-9]{7,12}").matches(reading.certNumber ?: "")

    /** The endpoint's JSON as CertInfo; null when it isn't a cert (an error answer, junk). */
    fun parse(body: JsonElement?): CertInfo? {
        val o = body as? JsonObject ?: return null
        fun s(key: String): String {
            val v = o[key] as? JsonPrimitive ?: return ""
            return if (v.isString) v.content.trim() else ""
        }
        if (s("company") != "PSA") return null
        val cert = (o["certNumber"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (cert.isEmpty()) return null
        val g = (o["grade"] as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull
        val grade = g?.takeIf { it in 1.0..10.0 && Math.round(it * 2).toDouble() == it * 2 }
        return CertInfo(
            certNumber = cert, grade = grade, gradeLabel = s("gradeLabel"), year = s("year"), brand = s("brand"),
            category = s("category"), cardNumber = s("cardNumber"), subject = s("subject"), variety = s("variety"),
        )
    }

    /** The endpoint's JSON text as CertInfo. */
    fun parse(text: String): CertInfo? = parse(runCatching { Json.parseToJsonElement(text) }.getOrNull())

    /** The catalog card PSA's card number names ("OP01-120", "OP01 120"), or null. */
    fun cardId(info: CertInfo, catalogIds: Set<String>): String? =
        CardScan.matchCardIds(info.cardNumber, catalogIds).firstOrNull()

    /** The slab's grading: PSA's grade and cert, the label's grade when PSA gives no number. */
    fun grading(info: CertInfo, reading: SlabReading? = null): Grading =
        Grading(company = GradingCompany.PSA, grade = info.grade ?: reading?.grade ?: 10.0, certNumber = info.certNumber)

    // Varieties naming a special alt-art rarity (Printings' alt-art rarities), checked in order.
    private val rarityVarieties: List<Pair<String, Regex>> = listOf(
        "MR" to Regex("MANGA"),
        "TR" to Regex("TREASURE"),
        "JDG" to Regex("JUDGE"),
        "PRE" to Regex("PRE-?\\s?RELEASE"),
        "CS" to Regex("CHAMPIONSHIP"),
        "STP" to Regex("STORE|\\bSTP\\b"),
        "SP" to Regex("\\bSP\\b|SPECIAL"),
    )
    private val parallelVariety = Regex("\\bALT\\b|ALTERNATE|PARALLEL|\\bAA\\b")
    private val specialCodes = rarityVarieties.map { it.first }.toSet() + "UP"

    private fun parallelNumber(p: String): Int =
        Regex("_p([0-9]+)$").find(p)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /**
     * A card with more than one manga parallel (OP13's Luffy, Ace and Sabo: the manga art and its
     * red version, both "MR"): "RED MANGA…" is the later ones, plain "MANGA…" the first (with its
     * reprints).
     */
    private fun mangaByRed(manga: List<String>, variety: String): List<String> {
        val parallels = manga.filter { Printings.isParallel(it) }
        if (parallels.size < 2) return manga
        val first = parallels.minBy { parallelNumber(it) }
        val red = Regex("\\bRED\\b").containsMatchIn(variety)
        return manga.filter { (Printings.isParallel(it) && it != first) == red }
    }

    /**
     * The printings PSA's variety allows, standard art first; empty when the variety says
     * nothing the catalog can match (then any printing may be it). No variety is the standard
     * art (or a reprint of it); "PARALLEL" / "ALT ART" a plain parallel; "MANGA", "SP",
     * "TREASURE"… that alt-art rarity ("RED MANGA" the red manga art). A rarity the card has no
     * printing of falls back to the parallel rule ("MANGA ALTERNATE ART" is still an alt art).
     */
    fun printings(id: String, variants: List<String>, rarities: Map<String, String>, variety: String): List<String> {
        val all = Printings.printings(id, variants)
        val v = variety.uppercase().trim()
        if (v.isEmpty()) return all.filter { !Printings.isParallel(it) }
        val code = rarityVarieties.firstOrNull { (_, re) -> re.containsMatchIn(v) }?.first
        if (code != null) {
            val special = all.filter { rarities[it] == code }
            if (special.isNotEmpty()) return if (code == "MR") mangaByRed(special, v) else special
        }
        if (parallelVariety.containsMatchIn(v)) {
            val parallels = all.filter { Printings.isParallel(it) }
            val plain = parallels.filter { (rarities[it] ?: "") !in specialCodes }
            return plain.ifEmpty { parallels }
        }
        return emptyList()
    }

    /**
     * Which printings the scanner chooses from: those PSA's variety allows (certain when it's
     * just one), else all of the card's printings. Without PSA's answer (the lookup failed, or
     * not a PSA slab) the variety read off the label is used instead, when one was read.
     */
    fun printingChoice(
        id: String,
        variants: List<String>,
        rarities: Map<String, String>,
        info: CertInfo?,
        reading: SlabReading? = null,
    ): PrintingChoice {
        val variety = if (info != null) info.variety else reading?.variety
        val allowed = variety?.let { printings(id, variants, rarities, it) } ?: emptyList()
        if (allowed.isEmpty()) return PrintingChoice(Printings.printings(id, variants), false)
        return PrintingChoice(allowed, allowed.size == 1)
    }

    /** One line for the confirm sheet: "2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL". */
    fun summary(info: CertInfo): String =
        listOf(info.year, info.brand, info.subject, info.variety).filter { it.isNotEmpty() }.joinToString(" · ")

    /** GETs a URL: the status and body, or throws when offline. */
    fun interface Fetch {
        suspend fun get(url: String): Pair<Int, String>
    }

    /**
     * Asks the website's /api/cert/psa/<cert>. Null when the cert isn't found or the lookup
     * fails in any way, so the scanner falls back to the label.
     */
    suspend fun lookUp(certNumber: String, origin: String = ORIGIN, fetch: Fetch = HttpFetch): CertInfo? {
        val (status, body) = try {
            fetch.get(origin + path(certNumber))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return null
        }
        if (status !in 200..299) return null
        return parse(body)
    }

    /** [Fetch] over HttpURLConnection; never reaches the network under Robolectric (ticket #203). */
    private val HttpFetch = Fetch { url ->
        withContext(Dispatchers.IO) {
            if (Build.FINGERPRINT == "robolectric") throw IOException("No network in tests")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 6_000
                connection.readTimeout = 6_000
                connection.setRequestProperty("Accept", "application/json")
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally {
                connection.disconnect()
            }
        }
    }

    private val found = java.util.concurrent.ConcurrentHashMap<String, CertInfo>()

    /**
     * [lookUp] remembered while the app runs, so a slab held in view is looked up once. A
     * failed lookup (offline, PSA's daily limit) is tried again next time.
     */
    suspend fun lookUpCached(certNumber: String): CertInfo? =
        found[certNumber] ?: lookUp(certNumber)?.also { found[certNumber] = it }
}
