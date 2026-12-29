package com.chezley.onepiecetcg.domain

// Card scanning: reads card numbers and grading-slab labels from camera text
// (OCR). Port of web/src/lib/cardScan.ts; iOS has the same logic in
// OnePieceTCG/OnePieceTCG/Catalog/CardScan.swift. Change them together, and keep
// CardScanTest.kt, cardScan.test.ts and CardScanTests.swift on the same cases.
//
// The scanner (Collection → Scan, ui/screens/ScanScreen.kt) runs ML Kit text
// recognition on the camera picture and hands the text to [CardScan.matchCardIds],
// which finds the card number printed bottom-right (`OP05-119`, `ST01-001`,
// `EB01-001`, `PRB01-001`, `P-001`) despite OCR noise (O/0, I/1/l, S/5, B/8, stray
// spaces, a missing hyphen). Only IDs that exist in the catalog count.
// [CardScan.parseSlabLabel] reads a grading slab's label (company, grade, cert
// number). [ScanStabilizer] decides when a read is steady enough to add, and when
// the same card number may count again (the next copy in a stack).

/** What a slab's label says. [company] is never Other. */
data class SlabReading(
    val company: GradingCompany,
    val grade: Double,
    val certNumber: String? = null,
    /** BGS 10 Black Label. */
    val blackLabel: Boolean = false,
    /**
     * The art's variety as printed on the label ("MANGA ALTERNATE ART", "PARALLEL", "SP CARD"…),
     * when one was read. Narrows the art when the PSA cert lookup can't (CertLookup.printingChoice).
     */
    val variety: String? = null,
) {
    /** As a collection grading. */
    fun toGrading(): Grading = Grading(company = company, grade = grade, certNumber = certNumber, blackLabel = blackLabel)
}

object CardScan {
    // Card number templates: L = letter, D = digit, '-' = optional separator.
    private val TEMPLATES = listOf("LLDD-DDD", "LLLDD-DDD", "L-DDD")

    // What OCR commonly reads in place of a letter / a digit.
    private val AS_LETTER = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '6' to 'G', '2' to 'Z')
    private val AS_DIGIT = mapOf(
        'O' to '0', 'Q' to '0', 'D' to '0', 'U' to '0',
        'I' to '1', 'L' to '1', '|' to '1', '!' to '1',
        'S' to '5', 'B' to '8', 'Z' to '2', 'G' to '6',
    )
    private val SEPARATORS = setOf('-', '#')
    private val DASHES = Regex("[‐-―−_~=]")
    private val WHITESPACE = Regex("\\s+")

    private fun isLetter(c: Char?) = c != null && c in 'A'..'Z'
    private fun isDigit(c: Char?) = c != null && c in '0'..'9'

    /**
     * OCR text in the form the matcher reads: upper case, dashes and the
     * underscore made '-', and each run of whitespace one space.
     */
    fun normalizeScanText(text: String): String =
        text.uppercase().replace(DASHES, "-").replace(WHITESPACE, " ")

    /** Reads one template at [start] of normalized text: the card ID it spells, or null. */
    private fun readTemplate(s: String, start: Int, template: String): String? {
        val out = StringBuilder()
        var i = start
        for (kind in template) {
            // A stray space inside the number ("OP05 - 119", "OP05 119").
            if (i > start && s.getOrNull(i) == ' ') i++
            val c = s.getOrNull(i)
            if (kind == '-') {
                if (c != null && c in SEPARATORS) i++
                out.append('-')
                continue
            }
            if (c == null) return null
            val mapped = if (kind == 'L') (if (isLetter(c)) c else AS_LETTER[c]) else (if (isDigit(c)) c else AS_DIGIT[c])
            mapped ?: return null
            out.append(mapped)
            i++
        }
        // Digits right after the number don't rule it out: OCR often glues the
        // rarity printed next to it on as digits ("OP05-119 SEC" → "OP05-11968").
        return out.toString()
    }

    /** The catalog card IDs in OCR text, in the order they appear, each once. */
    fun matchCardIds(text: String, catalogIds: Set<String>): List<String> {
        val s = normalizeScanText(text)
        val found = mutableListOf<String>()
        for (i in s.indices) {
            // An ID starts a word: not right after another letter ("UP001", "STOP05-…").
            if (isLetter(s.getOrNull(i - 1))) continue
            for (template in TEMPLATES) {
                val id = readTemplate(s, i, template)
                if (id != null && id in catalogIds && id !in found) found += id
            }
        }
        return found
    }

    // --- Grading slabs ------------------------------------------------------

    // A Beckett label, when the word "BECKETT" (small, under the logo) isn't read: two of its
    // subgrade names, "BLACK LABEL", or a 10-digit cert starting "00".
    private val BGS_SUBGRADES = Regex("""\b(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\b""")
    private val BGS_CERT = Regex("""(?<![0-9])00[0-9]{8}(?![0-9])""")

    private fun looksLikeBeckett(upper: String): Boolean =
        BGS_SUBGRADES.findAll(upper).map { it.groupValues[1] }.toSet().size >= 2 ||
            Regex("""BLACK\s*LABEL""").containsMatchIn(upper) || BGS_CERT.containsMatchIn(upper)

    // Company names as printed on labels, in the order they're checked.
    private val COMPANY_PATTERNS = listOf(
        GradingCompany.PSA to Regex("""\bPSA\b|PROFESSIONAL SPORTS AUTHENTICATOR"""),
        GradingCompany.BGS to Regex("""\bBGS\b|BECKETT?\b"""),
        GradingCompany.CGC to Regex("""\bCGC\b"""),
        GradingCompany.TAG to Regex("""\bTAG\b"""),
        GradingCompany.ARS to Regex("""\bARS\b"""),
    )
    // A grade name right before the number ("GEM MT 10", "NM-MT 8") …
    private val WORD_BEFORE = Regex("""(?<![A-Z])(MI?NT|MT|PRISTINE|PERFECT|NM|EX|VG|GOOD|FAIR|POOR|AUTHENTIC)\+?\s*$""")
    // … or right after it ("9.5 GEM MINT", "10 PRISTINE", "10 BLACK LABEL").
    private val WORD_AFTER = Regex("""^\+?\s*(GEM|PRISTINE|PERFECT|MINT|NM|NEAR|EX|VG|GOOD|FAIR|POOR|BLACK)(?![A-Z])""")
    // The company right before the number ("ARS 10+", "TAG 9").
    private val COMPANY_BEFORE = Regex("""(?<![A-Z])(PSA|BGS|CGC|TAG|ARS)\s*$""")
    // BGS / CGC subgrades: the number after these isn't the overall grade.
    private val SUBGRADE_BEFORE = Regex("""(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\s*$""")
    // Grade candidates: 1–2 characters (digits, or O/I/L read for 0/1) and maybe
    // ".5", standing alone: not part of a longer number, a card number or a word.
    private val GRADE_CANDIDATE = Regex("""(?<![0-9A-Z.,])([0-9OIL|]{1,2})(?:\s*[.,]\s*([0-9]))?(?![0-9A-Z])""")
    private val CERT_NUMBER = Regex("""(?<![0-9])[0-9]{7,12}(?![0-9])""")
    private val COMPANY_THEN_DIGIT = Regex("""(PSA|BGS|CGC|TAG|ARS)(?=[0-9])""")
    private val BLACK_LABEL = Regex("""BLACK\s*LABEL""")
    // Varieties as graders print them on the label. Only phrases a card's own text never has,
    // since the OCR text holds the card as well as the label.
    private val LABEL_VARIETY = Regex(
        """\b(?:RED\s+)?(?:SUPER\s+)?MANGA(?:\s+(?:ALTERNATE|ALT\.?)\s+ART)?\b""" +
            """|\b(?:SUPER\s+)?(?:ALTERNATE|ALT\.?)\s+ART\b|\bPARALLEL\b|\b(?:SP|SPECIAL)\s+CARD\b""" +
            """|\bTREASURE\s+RARE\b|\bPRE-?\s?RELEASE\b""",
    )

    /** A grade written with OCR noise ("1O", "9 .5", "9,5"): 1 to 10 in halves, or null. */
    private fun gradeValue(whole: String, half: String?): Double? {
        if (whole.none { it in '0'..'9' }) return null // "IO" is a word, not a grade
        var n = whole.replace('O', '0').replace(Regex("[IL|]"), "1").toDoubleOrNull() ?: return null
        if (half != null) {
            if (half != "0" && half != "5") return null
            if (half == "5") n += 0.5
        }
        return if (n in 1.0..10.0) n else null
    }

    /**
     * Reads a grading slab's label from OCR text: the company (PSA, BGS/Beckett,
     * CGC, TAG, ARS; a Beckett label is also known by its subgrades or cert when the
     * name isn't read), the grade (halves allowed) and the cert number. Null when no
     * company or no grade is found: the scan is then treated as a raw card.
     *
     * The grade is the first candidate next to a grade name ("GEM MT 10") or
     * right after the company ("ARS10+"); otherwise the first candidate that isn't
     * a subgrade. The cert number is the first run of 7 to 12 digits.
     */
    fun parseSlabLabel(text: String): SlabReading? {
        val upper = text.uppercase()
            .replace(Regex("[‐-―−]"), "-")
            // "ARS10+" → "ARS 10+", so the grade stands alone.
            .replace(COMPANY_THEN_DIGIT, "$1 ")
        val company = COMPANY_PATTERNS
            .mapNotNull { (c, re) -> re.find(upper)?.let { c to it.range.first } }
            .minByOrNull { it.second }?.first
            ?: (if (looksLikeBeckett(upper)) GradingCompany.BGS else null)
            ?: return null

        var named: Double? = null
        var first: Double? = null
        for (m in GRADE_CANDIDATE.findAll(upper)) {
            val value = gradeValue(m.groupValues[1], m.groups[2]?.value) ?: continue
            val before = upper.substring(0, m.range.first)
            if (SUBGRADE_BEFORE.containsMatchIn(before)) continue
            val after = upper.substring(m.range.last + 1)
            if (WORD_BEFORE.containsMatchIn(before) || WORD_AFTER.containsMatchIn(after) || COMPANY_BEFORE.containsMatchIn(before)) {
                named = value
                break
            }
            if (first == null) first = value
        }
        val grade = named ?: first ?: return null
        return SlabReading(
            company = company,
            grade = grade,
            certNumber = CERT_NUMBER.find(upper)?.value,
            blackLabel = company == GradingCompany.BGS && grade == 10.0 && BLACK_LABEL.containsMatchIn(upper),
            variety = LABEL_VARIETY.find(upper)?.value?.replace(Regex("\\s+"), " "),
        )
    }

    /**
     * Whether the text shows a card's name, ignoring case, spaces and punctuation. The number is
     * small and often missed in a frame; the name then tells the card is still in view.
     */
    fun showsName(text: String, name: String?): Boolean {
        fun letters(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        // "Zephyr(Navy)" is printed as Zephyr.
        val wanted = letters(name.orEmpty().substringBefore('('))
        return wanted.length >= 3 && wanted in letters(text)
    }

    /** Numbers checked against the names in the text, see [confirmIds]. */
    data class ConfirmedIds(val ids: List<String>, val sure: Boolean)

    /** Digits OCR takes for one another in the small card number. */
    private val LOOKALIKES = mapOf(
        '0' to "689", '1' to "7", '3' to "58", '5' to "368", '6' to "058", '7' to "1", '8' to "03569", '9' to "08",
    )
    private val BRACKETED = Regex("\\[[^\\]\\n]*\\]")

    /**
     * Checks the numbers read against the names in the text, since one digit is easily
     * misread (OP12-043 as OP12-048). IDs whose name is shown come first. When none is,
     * the one ID that differs by a lookalike digit (also in the set: OP06-047 as OP05-047)
     * and does have its name shown replaces the misread one. `sure` is false when no name backs the first ID.
     */
    fun confirmIds(ids: List<String>, text: String, nameOf: (String) -> String?): ConfirmedIds {
        // Names in brackets are other cards, in the effect text.
        val own = text.replace(BRACKETED, " ")
        fun shown(id: String) = showsName(own, nameOf(id))
        val named = ids.filter { shown(it) }
        if (named.isNotEmpty()) return ConfirmedIds(named + (ids - named.toSet()), true)
        for (id in ids) {
            val similar = id.indices.flatMap { i ->
                LOOKALIKES[id[i]].orEmpty().map { digit -> id.substring(0, i) + digit + id.substring(i + 1) }
            }.filter { shown(it) }
            if (similar.size == 1) return ConfirmedIds(similar + (ids - id), true)
        }
        return ConfirmedIds(ids, false)
    }

    /** A tally line in continuous mode: "OP05-119", "OP05-119_p1", "OP05-119 · PSA 10". */
    fun tallyLabel(printing: String, grading: Grading? = null): String =
        if (grading == null) printing else "$printing · ${grading.badge}"
}

/**
 * Turns per-frame reads into scans. A card number counts once it is read in
 * [requiredReads] frames in a row (twice as many when its name isn't seen). The same
 * number then doesn't count again until it has been out of view for [clearFrames]
 * frames in a row (take the card away, show the next copy) or another card has
 * counted — unless the pictures ([see]) show another copy was put on top of it. While
 * the pictures show that nothing moved, nothing counts, whatever is read.
 */
class ScanStabilizer(private val requiredReads: Int = 2, private val clearFrames: Int = 3) {
    private var candidate: String? = null
    private var streak = 0

    /** The card that counted last, while it is still in view. */
    var locked: String? = null
        private set
    private var missing = 0

    /** Frames in a row without a number. */
    private var blank = 0

    /** Copies that came since the card counted, seen in the picture but not read yet. */
    private var copies = 0

    /** Something came that looks different: a copy only if the same number is read on it. */
    private var other = false

    /** Something else may lie there now, so another number may count. */
    private var changed = false

    /** The next text may still be from before the last card came. */
    private var stale = false
    private val watch = CopyWatch()

    /** The next picture of the guide, about every 0.05 s: notices another copy of the card that counted last. */
    fun see(view: ArtMatch.WatchView) {
        if (locked == null) return
        val came = watch.see(view) ?: return
        changed = true
        if (came == CopyWatch.Event.MOVED) return
        if (came == CopyWatch.Event.COPY) copies++
        other = came == CopyWatch.Event.OTHER
        stale = other
    }

    /**
     * The card IDs read in one frame (best first); returns a card ID when it counts as a new scan.
     * [sure]: the card's name backs the number ([CardScan.confirmIds]).
     * [shows]: whether the frame shows a card's name: often the name can be read when the small number can't.
     */
    fun push(ids: List<String>, sure: Boolean = true, shows: (String) -> Boolean = { false }): String? {
        val id = ids.firstOrNull()
        val last = locked
        if (last != null) {
            val fresh = !stale
            stale = false
            if (id == last || ((id == null || !sure) && shows(last))) {
                missing = 0
                candidate = null
                streak = 0
                if (copies > 0) {
                    copies--
                } else if (!fresh) {
                    return null
                } else if (other) {
                    other = false
                    watch.accept()
                } else {
                    changed = false
                    return null
                }
                return last
            }
            // The card lies where it lay: a misread, or no number read at all.
            if (watch.unchanged && !changed) {
                missing = 0
                candidate = null
                streak = 0
                return null
            }
            if (last in ids) missing = 0
            else if (++missing >= clearFrames && copies == 0) locked = null
        }
        if (id == null) {
            candidate?.let {
                if (shows(it)) {
                    blank = 0
                    return read(it, true)
                }
            }
            // The small number is often missed in a frame: that alone doesn't start the count again.
            if (++blank >= clearFrames) {
                candidate = null
                streak = 0
            }
            return null
        }
        blank = 0
        return read(id, sure)
    }

    private fun read(id: String, sure: Boolean): String? {
        if (id == candidate) streak++ else {
            candidate = id
            streak = 1
        }
        if (streak < (if (sure) requiredReads else 2 * requiredReads)) return null
        locked = id
        missing = 0
        forgetCopies()
        return id
    }

    /** Forgets everything (after a pause, or when the user closes the confirm sheet). */
    fun reset() {
        candidate = null
        streak = 0
        locked = null
        missing = 0
        forgetCopies()
    }

    private fun forgetCopies() {
        copies = 0
        other = false
        changed = false
        stale = false
        watch.restart()
    }
}
