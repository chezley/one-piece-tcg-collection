package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.OwnedCard
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Graded cards (slabs). Port of web/src/lib/grading.ts; iOS has the same logic
// in OnePieceTCG/OnePieceTCG/Catalog/Grading.swift. Change them together, and
// keep GradingTest.kt, grading.test.ts and GradingTests.swift on the same cases.
//
// A graded copy is its own collection entry (`OwnedCard.grading` set). It never
// merges with raw copies of the same card and printing, and slabs with a
// different company, grade or certification number are separate entries.
// Identical slabs without a certification number share an entry (quantity > 1).
// Totals (owned per card, deck building, playsets) still count graded copies.

@Serializable
enum class GradingCompany(val label: String) {
    @SerialName("PSA") PSA("PSA"),
    @SerialName("BGS") BGS("BGS"),
    @SerialName("CGC") CGC("CGC"),
    @SerialName("TAG") TAG("TAG"),
    @SerialName("ARS") ARS("ARS"),
    @SerialName("Other") OTHER("Other"),
    ;

    /** The name in the company picker. */
    val pickerTitle: String get() = if (this == BGS) "BGS (Beckett)" else label

    companion object {
        fun fromLabel(label: String?): GradingCompany? = entries.firstOrNull { it.label == label }
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Grading(
    val company: GradingCompany,
    /** The company's name when [company] is [GradingCompany.OTHER]. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val companyName: String? = null,
    /** 1 to 10 in steps of 0.5. */
    @Serializable(with = GradeSerializer::class)
    val grade: Double,
    /** The slab's certification number. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val certNumber: String? = null,
    /** BGS 10 Black Label. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val blackLabel: Boolean = false,
) {
    /** The company as shown: its name for Other ("Other" when none was given). */
    val companyLabel: String
        get() = if (company != GradingCompany.OTHER) company.label else companyName?.trim()?.ifEmpty { null } ?: "Other"

    /** The slab badge: "PSA 10", "BGS 9.5". */
    val badge: String get() = "$companyLabel ${formatGradeNumber(grade)}"

    /** The grade's name where the company has one ("Gem Mint", "Black Label"). */
    val label: String?
        get() = if (company == GradingCompany.BGS && grade == 10.0 && blackLabel) "Black Label" else LABELS[company]?.get(grade)

    /** In normal form (trimmed text, no empty fields, Black Label only on BGS 10), or null when invalid. */
    fun normalized(): Grading? {
        if (grade < 1 || grade > 10 || Math.round(grade * 2) * 1.0 != grade * 2) return null
        return Grading(
            company = company,
            companyName = companyName?.trim()?.takeIf { company == GradingCompany.OTHER && it.isNotEmpty() },
            grade = grade,
            certNumber = certNumber?.trim()?.ifEmpty { null },
            blackLabel = company == GradingCompany.BGS && grade == 10.0 && blackLabel,
        )
    }

    /** Identifies a grading: entries with the same key (and card and printing) are the same slab kind. */
    val key: String
        get() = listOf(company.label, companyName.orEmpty(), formatGradeNumber(grade), certNumber.orEmpty(), if (blackLabel) "BL" else "")
            .joinToString("|")

    companion object {
        private val LABELS: Map<GradingCompany, Map<Double, String>> = mapOf(
            GradingCompany.PSA to mapOf(
                10.0 to "Gem Mint", 9.0 to "Mint", 8.0 to "NM-MT", 7.0 to "NM", 6.0 to "EX-MT", 5.0 to "EX",
                4.0 to "VG-EX", 3.0 to "VG", 2.0 to "Good", 1.5 to "Fair", 1.0 to "Poor",
            ),
            GradingCompany.BGS to mapOf(10.0 to "Pristine", 9.5 to "Gem Mint", 9.0 to "Mint", 8.5 to "NM-MT+", 8.0 to "NM-MT", 7.0 to "NM"),
            GradingCompany.CGC to mapOf(10.0 to "Pristine", 9.5 to "Gem Mint", 9.0 to "Mint", 8.5 to "NM/Mint+", 8.0 to "NM/Mint", 7.0 to "NM"),
        )

        private val GRADE_PATTERN = Regex("""^\d+(\.\d+)?$""")

        /** A grade typed by the user ("9.5", "9,5", " 10 "): 1 to 10 in halves, or null. */
        fun parseGrade(text: String): Double? {
            val t = text.trim().replace(',', '.')
            if (!GRADE_PATTERN.matches(t)) return null
            val n = t.toDoubleOrNull() ?: return null
            if (n < 1 || n > 10 || Math.round(n * 2) * 1.0 != n * 2) return null
            return n
        }

        /** "10", "9.5". */
        fun formatGradeNumber(grade: Double): String =
            if (grade == Math.floor(grade)) grade.toLong().toString() else String.format(java.util.Locale.ROOT, "%.1f", grade)
    }
}

/** A grade in JSON: a number only ("10" in quotes fails the file, like the website and iOS). */
object GradeSerializer : KSerializer<Double> {
    override val descriptor = PrimitiveSerialDescriptor("Grade", PrimitiveKind.DOUBLE)

    override fun serialize(encoder: Encoder, value: Double) {
        // Whole grades as integers ("10"), like the website's JSON.
        if (value == Math.floor(value)) encoder.encodeLong(value.toLong()) else encoder.encodeDouble(value)
    }

    override fun deserialize(decoder: Decoder): Double {
        if (decoder !is JsonDecoder) return decoder.decodeDouble()
        val e = decoder.decodeJsonElement()
        if (e !is JsonPrimitive || e.isString) throw SerializationException("grade must be a number")
        return e.doubleOrNull ?: throw SerializationException("grade must be a number")
    }
}

/** Graded entries in the collection. Same as the functions in web/src/lib/grading.ts. */
object GradedCollection {
    /** Identifies a graded entry: card, printing and grading. Same as `gradedEntryKey`. */
    fun entryKey(entry: OwnedCard): String = "${entry.card.id}|${entry.printingId}|${entry.grading?.key.orEmpty()}"

    /** Raw (ungraded) copies of a card, optionally only of one printing (the card ID for the standard art). */
    fun rawQuantity(owned: List<OwnedCard>, cardId: String, printing: String? = null): Int =
        owned.filter { it.grading == null && it.card.id == cardId && (printing == null || it.printingId == printing) }.sumOf { it.quantity }

    enum class Sort(val title: String) {
        GRADE("Grade"), COMPANY("Company"), NUMBER("Card number"), NAME("Name"), RECENT("Recently added"),
    }

    data class Row(
        val card: Card,
        val printing: String,
        val grading: Grading,
        val quantity: Int,
        val dateAdded: Long,
        val entry: OwnedCard,
        /** [entryKey] of the entry. */
        val key: String,
    )

    /**
     * The Graded section's rows: one per graded entry, for cards that match
     * [query] and companies that match [company] (null: all), sorted by grade
     * (highest first), company, card number, name or most recently added. Ties
     * go by card number, then printing. Same as `gradedRows`.
     */
    fun rows(owned: List<OwnedCard>, query: String, sort: Sort, company: GradingCompany? = null): List<Row> {
        val rows = owned.mapNotNull { entry ->
            val g = entry.grading ?: return@mapNotNull null
            if (entry.quantity <= 0 || (company != null && g.company != company) || !CardSearch.matchesQuery(entry.card, query)) {
                return@mapNotNull null
            }
            Row(entry.card, entry.printingId, g, entry.quantity, entry.dateAdded, entry, entryKey(entry))
        }
        val byNumber = compareBy<Row>({ it.card.id }, { Printings.rank(it.printing) }, { it.key })
        val comparator: Comparator<Row> = when (sort) {
            Sort.GRADE -> compareByDescending<Row> { it.grading.grade }.thenByDescending { it.grading.blackLabel }.then(byNumber)
            Sort.COMPANY -> compareBy<Row> { it.grading.companyLabel.lowercase() }.thenByDescending { it.grading.grade }.then(byNumber)
            Sort.NAME -> compareBy<Row> { it.card.name.lowercase() }.then(byNumber)
            Sort.RECENT -> compareByDescending<Row> { it.dateAdded }.then(byNumber)
            Sort.NUMBER -> byNumber
        }
        return rows.sortedWith(comparator)
    }
}
