import Foundation

// Card scanning: reads card numbers and grading-slab labels from camera text
// (OCR). Port of web/src/lib/cardScan.ts; Android has the same logic in
// android/app/src/main/java/com/chezley/onepiecetcg/domain/CardScan.kt. Change
// them together, and keep CardScanTests.swift, cardScan.test.ts and
// CardScanTest.kt on the same cases.
//
// The scanner (Collection → Scan, Views/ScanView.swift) runs Vision text
// recognition on the camera picture and hands the text to `CardScan.matchCardIDs`,
// which finds the card number printed bottom-right (`OP05-119`, `ST01-001`,
// `EB01-001`, `PRB01-001`, `P-001`) despite OCR noise (O/0, I/1/l, S/5, B/8, stray
// spaces, a missing hyphen). Only IDs that exist in the catalog count.
// `CardScan.parseSlabLabel` reads a grading slab's label (company, grade, cert
// number). `ScanStabilizer` decides when a read is steady enough to add, and when
// the same card number may count again (the next copy in a stack).

/// What a slab's label says. `company` is never `.other`.
struct SlabReading: Equatable {
    var company: GradingCompany
    var grade: Double
    var certNumber: String?
    /// BGS 10 Black Label.
    var blackLabel: Bool = false
    /// The art's variety as printed on the label ("MANGA ALTERNATE ART", "PARALLEL",
    /// "SP CARD"…), when one was read. Narrows the art when the PSA cert lookup can't
    /// (CertLookup.printingChoice).
    var variety: String?

    /// As a collection grading.
    var grading: Grading { Grading(company: company, grade: grade, certNumber: certNumber, blackLabel: blackLabel) }
}

enum CardScan {
    // Card number templates: L = letter, D = digit, "-" = optional separator.
    private static let templates: [[Character]] = ["LLDD-DDD", "LLLDD-DDD", "L-DDD"].map { Array($0) }

    // What OCR commonly reads in place of a letter / a digit.
    private static let asLetter: [Character: Character] = ["0": "O", "1": "I", "5": "S", "8": "B", "6": "G", "2": "Z"]
    private static let asDigit: [Character: Character] = [
        "O": "0", "Q": "0", "D": "0", "U": "0",
        "I": "1", "L": "1", "|": "1", "!": "1",
        "S": "5", "B": "8", "Z": "2", "G": "6",
    ]
    private static let separators: Set<Character> = ["-", "#"]

    private static func isLetter(_ c: Character?) -> Bool { guard let c else { return false }; return c >= "A" && c <= "Z" }
    private static func isDigit(_ c: Character?) -> Bool { guard let c else { return false }; return c >= "0" && c <= "9" }

    /// OCR text in the form the matcher reads: upper case, dashes and the
    /// underscore made "-", and each run of whitespace one space.
    static func normalizeScanText(_ text: String) -> String {
        var s = text.uppercased()
        s = s.replacingOccurrences(of: "[\\u2010-\\u2015\\u2212_~=]", with: "-", options: .regularExpression)
        return s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
    }

    /// Reads one template at `start` of normalized text: the card ID it spells, or nil.
    private static func readTemplate(_ s: [Character], _ start: Int, _ template: [Character]) -> String? {
        func at(_ i: Int) -> Character? { i >= 0 && i < s.count ? s[i] : nil }
        var out = ""
        var i = start
        for kind in template {
            // A stray space inside the number ("OP05 - 119", "OP05 119").
            if i > start && at(i) == " " { i += 1 }
            let c = at(i)
            if kind == "-" {
                if let c, separators.contains(c) { i += 1 }
                out.append("-")
                continue
            }
            guard let c else { return nil }
            let mapped: Character? = kind == "L" ? (isLetter(c) ? c : asLetter[c]) : (isDigit(c) ? c : asDigit[c])
            guard let mapped else { return nil }
            out.append(mapped)
            i += 1
        }
        // Digits right after the number don't rule it out: OCR often glues the
        // rarity printed next to it on as digits ("OP05-119 SEC" → "OP05-11968").
        return out
    }

    /// The catalog card IDs in OCR text, in the order they appear, each once.
    static func matchCardIDs(_ text: String, catalogIDs: Set<String>) -> [String] {
        let s = Array(normalizeScanText(text))
        var found: [String] = []
        for i in s.indices {
            // An ID starts a word: not right after another letter ("UP001", "STOP05-…").
            if i > 0 && isLetter(s[i - 1]) { continue }
            for template in templates {
                if let id = readTemplate(s, i, template), catalogIDs.contains(id), !found.contains(id) {
                    found.append(id)
                }
            }
        }
        return found
    }

    /// Whether the text shows a card's name, ignoring case, spaces and punctuation. The number is
    /// small and often missed in a frame; the name then tells the card is still in view.
    static func showsName(_ text: String, name: String?) -> Bool {
        func letters(_ s: String) -> String { String(s.uppercased().unicodeScalars.filter { ("A"..."Z").contains($0) || ("0"..."9").contains($0) }) }
        // "Zephyr(Navy)" is printed as Zephyr.
        guard let name = name.map({ letters(String($0.prefix { $0 != "(" })) }), name.count >= 3 else { return false }
        return letters(text).contains(name)
    }

    /// Digits OCR takes for one another in the small card number.
    private static let lookalikes: [Character: String] = [
        "0": "689", "1": "7", "3": "58", "5": "368", "6": "058", "7": "1", "8": "03569", "9": "08",
    ]

    /// Checks the numbers read against the names in the text, since one digit is easily
    /// misread (OP12-043 as OP12-048). IDs whose name is shown come first. When none is,
    /// the one ID that differs by a lookalike digit (also in the set: OP06-047 as OP05-047)
    /// and does have its name shown replaces the misread one. `sure` is false when no name backs the first ID.
    static func confirmIDs(_ ids: [String], text: String, nameOf: (String) -> String?) -> (ids: [String], sure: Bool) {
        // Names in brackets are other cards, in the effect text.
        let own = text.replacingOccurrences(of: "\\[[^\\]\\n]*\\]", with: " ", options: .regularExpression)
        func shown(_ id: String) -> Bool { nameOf(id).map { showsName(own, name: $0) } ?? false }
        let named = ids.filter(shown)
        if !named.isEmpty { return (named + ids.filter { !named.contains($0) }, true) }
        for id in ids {
            let characters = Array(id)
            var similar: [String] = []
            for i in characters.indices {
                for digit in lookalikes[characters[i]] ?? "" {
                    var other = characters
                    other[i] = digit
                    if shown(String(other)) { similar.append(String(other)) }
                }
            }
            if similar.count == 1 { return (similar + ids.filter { $0 != id }, true) }
        }
        return (ids, false)
    }

    // MARK: Grading slabs

    private static func regex(_ pattern: String) -> NSRegularExpression {
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern)
    }

    // Company names as printed on labels, in the order they're checked.
    private static let companyPatterns: [(GradingCompany, NSRegularExpression)] = [
        (.psa, regex("\\bPSA\\b|PROFESSIONAL SPORTS AUTHENTICATOR")),
        (.bgs, regex("\\bBGS\\b|BECKETT?\\b")),
        (.cgc, regex("\\bCGC\\b")),
        (.tag, regex("\\bTAG\\b")),
        (.ars, regex("\\bARS\\b")),
    ]
    // A Beckett label, when the word "BECKETT" (small, under the logo) isn't read: two of its
    // subgrade names, "BLACK LABEL", or a 10-digit cert starting "00".
    private static let bgsSubgrades = regex("\\b(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\\b")
    private static let bgsCert = regex("(?<![0-9])00[0-9]{8}(?![0-9])")

    private static func looksLikeBeckett(_ upper: String) -> Bool {
        let ns = upper as NSString
        let subgrades = Set(bgsSubgrades.matches(in: upper, range: NSRange(location: 0, length: ns.length))
            .map { ns.substring(with: $0.range(at: 1)) })
        return subgrades.count >= 2 || matches(blackLabelPattern, upper) || matches(bgsCert, upper)
    }

    // A grade name right before the number ("GEM MT 10", "NM-MT 8") …
    private static let wordBefore = regex("(?<![A-Z])(MI?NT|MT|PRISTINE|PERFECT|NM|EX|VG|GOOD|FAIR|POOR|AUTHENTIC)\\+?\\s*$")
    // … or right after it ("9.5 GEM MINT", "10 PRISTINE", "10 BLACK LABEL").
    private static let wordAfter = regex("^\\+?\\s*(GEM|PRISTINE|PERFECT|MINT|NM|NEAR|EX|VG|GOOD|FAIR|POOR|BLACK)(?![A-Z])")
    // The company right before the number ("ARS 10+", "TAG 9").
    private static let companyBefore = regex("(?<![A-Z])(PSA|BGS|CGC|TAG|ARS)\\s*$")
    // BGS / CGC subgrades: the number after these isn't the overall grade.
    private static let subgradeBefore = regex("(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\\s*$")
    // Grade candidates: 1–2 characters (digits, or O/I/L read for 0/1) and maybe
    // ".5", standing alone: not part of a longer number, a card number or a word.
    private static let gradeCandidate = regex("(?<![0-9A-Z.,])([0-9OIL|]{1,2})(?:\\s*[.,]\\s*([0-9]))?(?![0-9A-Z])")
    private static let certNumberPattern = regex("(?<![0-9])[0-9]{7,12}(?![0-9])")
    private static let companyThenDigit = regex("(PSA|BGS|CGC|TAG|ARS)(?=[0-9])")
    private static let blackLabelPattern = regex("BLACK\\s*LABEL")
    // Varieties as graders print them on the label. Only phrases a card's own text never
    // has, since the OCR text holds the card as well as the label.
    private static let labelVarietyPattern = regex(
        "\\b(?:RED\\s+)?(?:SUPER\\s+)?MANGA(?:\\s+(?:ALTERNATE|ALT\\.?)\\s+ART)?\\b"
            + "|\\b(?:SUPER\\s+)?(?:ALTERNATE|ALT\\.?)\\s+ART\\b|\\bPARALLEL\\b|\\b(?:SP|SPECIAL)\\s+CARD\\b"
            + "|\\bTREASURE\\s+RARE\\b|\\bPRE-?\\s?RELEASE\\b")

    private static func matches(_ re: NSRegularExpression, _ s: String) -> Bool {
        re.firstMatch(in: s, range: NSRange(location: 0, length: (s as NSString).length)) != nil
    }

    /// A grade written with OCR noise ("1O", "9 .5", "9,5"): 1 to 10 in halves, or nil.
    private static func gradeValue(_ whole: String, _ half: String?) -> Double? {
        guard whole.contains(where: { $0.isASCII && $0.isNumber }) else { return nil } // "IO" is a word, not a grade
        let digits = String(whole.map { c -> Character in
            switch c {
            case "O": return "0"
            case "I", "L", "|": return "1"
            default: return c
            }
        })
        guard var n = Double(digits) else { return nil }
        if let half {
            guard half == "0" || half == "5" else { return nil }
            if half == "5" { n += 0.5 }
        }
        return n >= 1 && n <= 10 ? n : nil
    }

    /// Reads a grading slab's label from OCR text: the company (PSA, BGS/Beckett,
    /// CGC, TAG, ARS; a Beckett label is also known by its subgrades or cert when the name
    /// isn't read), the grade (halves allowed) and the cert number. Nil when no
    /// company or no grade is found: the scan is then treated as a raw card.
    ///
    /// The grade is the first candidate next to a grade name ("GEM MT 10") or
    /// right after the company ("ARS10+"); otherwise the first candidate that isn't
    /// a subgrade. The cert number is the first run of 7 to 12 digits. The variety is the
    /// first label phrase naming the art ("MANGA ALTERNATE ART").
    static func parseSlabLabel(_ text: String) -> SlabReading? {
        var upper = text.uppercased()
            .replacingOccurrences(of: "[\\u2010-\\u2015\\u2212]", with: "-", options: .regularExpression)
        // "ARS10+" → "ARS 10+", so the grade stands alone.
        upper = companyThenDigit.stringByReplacingMatches(
            in: upper, range: NSRange(location: 0, length: (upper as NSString).length), withTemplate: "$1 ")
        let ns = upper as NSString
        let all = NSRange(location: 0, length: ns.length)

        var company: GradingCompany?
        var companyAt = Int.max
        for (c, re) in companyPatterns {
            if let m = re.firstMatch(in: upper, range: all), m.range.location < companyAt {
                company = c
                companyAt = m.range.location
            }
        }
        if company == nil && looksLikeBeckett(upper) { company = .bgs }
        guard let company else { return nil }

        var named: Double?
        var first: Double?
        for m in gradeCandidate.matches(in: upper, range: all) {
            let whole = ns.substring(with: m.range(at: 1))
            let half = m.range(at: 2).location == NSNotFound ? nil : ns.substring(with: m.range(at: 2))
            guard let value = gradeValue(whole, half) else { continue }
            let before = ns.substring(to: m.range.location)
            if matches(subgradeBefore, before) { continue }
            let after = ns.substring(from: m.range.location + m.range.length)
            if matches(wordBefore, before) || matches(wordAfter, after) || matches(companyBefore, before) {
                named = value
                break
            }
            if first == nil { first = value }
        }
        guard let grade = named ?? first else { return nil }

        let cert = certNumberPattern.firstMatch(in: upper, range: all).map { ns.substring(with: $0.range) }
        return SlabReading(
            company: company,
            grade: grade,
            certNumber: cert,
            blackLabel: company == .bgs && grade == 10 && matches(blackLabelPattern, upper),
            variety: labelVarietyPattern.firstMatch(in: upper, range: all).map {
                ns.substring(with: $0.range).replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            }
        )
    }

    /// A tally line in continuous mode: "OP05-119", "OP05-119_p1", "OP05-119 · PSA 10".
    static func tallyLabel(_ printing: String, grading: Grading? = nil) -> String {
        guard let grading else { return printing }
        return "\(printing) · \(grading.badge)"
    }
}

/// Turns per-frame reads into scans. A card number counts once it is read in
/// `requiredReads` frames in a row (twice as many when its name isn't seen). The same
/// number then doesn't count again until it has been out of view for `clearFrames`
/// frames in a row (take the card away, show the next copy) or another card has
/// counted — unless the pictures (`see`) show another copy was put on top of it. While
/// the pictures show that nothing moved, nothing counts, whatever is read.
/// A class, so the many updates don't redraw the view holding it.
final class ScanStabilizer {
    let requiredReads: Int
    let clearFrames: Int
    private var candidate: String?
    private var streak = 0
    /// The card that counted last, while it is still in view.
    private(set) var locked: String?
    private var missing = 0
    /// Frames in a row without a number.
    private var blank = 0
    /// Copies that came since the card counted, seen in the picture but not read yet.
    private var copies = 0
    /// Something came that looks different: a copy only if the same number is read on it.
    private var other = false
    /// Something else may lie there now, so another number may count.
    private var changed = false
    /// The next text may still be from before the last card came.
    private var stale = false
    private var watch = CopyWatch()

    init(requiredReads: Int = 2, clearFrames: Int = 3) {
        self.requiredReads = requiredReads
        self.clearFrames = clearFrames
    }

    /// The next picture of the guide, about every 0.05 s: notices another copy of the card that counted last.
    func see(_ view: ArtMatch.WatchView) {
        guard locked != nil, let came = watch.see(view) else { return }
        changed = true
        if came == .moved { return }
        if came == .copy { copies += 1 }
        other = came == .other
        stale = other
    }

    /// The card IDs read in one frame (best first); returns a card ID when it counts as a new scan.
    /// `shows`: whether the frame shows a card's name: often the name can be read when the small number can't.
    /// `sure`: the card's name backs the number (`CardScan.confirmIDs`).
    func push(_ ids: [String], sure: Bool = true, shows: (String) -> Bool = { _ in false }) -> String? {
        let id = ids.first
        if let locked {
            let fresh = !stale
            stale = false
            if id == locked || ((id == nil || !sure) && shows(locked)) {
                missing = 0
                candidate = nil
                streak = 0
                if copies > 0 {
                    copies -= 1
                } else if !fresh {
                    return nil
                } else if other {
                    other = false
                    watch.accept()
                } else {
                    changed = false
                    return nil
                }
                return locked
            }
            // The card lies where it lay: a misread, or no number read at all.
            if watch.unchanged && !changed {
                missing = 0
                candidate = nil
                streak = 0
                return nil
            }
            if ids.contains(locked) {
                missing = 0
            } else {
                missing += 1
                if missing >= clearFrames && copies == 0 { self.locked = nil }
            }
        }
        guard let id else {
            if let candidate, shows(candidate) {
                blank = 0
                return read(candidate, sure: true)
            }
            // The small number is often missed in a frame: that alone doesn't start the count again.
            blank += 1
            if blank >= clearFrames {
                candidate = nil
                streak = 0
            }
            return nil
        }
        blank = 0
        return read(id, sure: sure)
    }

    private func read(_ id: String, sure: Bool) -> String? {
        if id == candidate {
            streak += 1
        } else {
            candidate = id
            streak = 1
        }
        if streak < (sure ? requiredReads : 2 * requiredReads) { return nil }
        locked = id
        missing = 0
        forgetCopies()
        return id
    }

    /// Forgets everything (after a pause, or when the user closes the confirm sheet).
    func reset() {
        candidate = nil
        streak = 0
        locked = nil
        missing = 0
        forgetCopies()
    }

    private func forgetCopies() {
        copies = 0
        other = false
        changed = false
        stale = false
        watch.restart()
    }
}
