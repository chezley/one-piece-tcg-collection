import Foundation

// Graded cards (slabs). Port of web/src/lib/grading.ts; Android has the same
// logic in android/app/src/main/java/com/chezley/onepiecetcg/domain/Grading.kt.
// Change them together, and keep GradingTests.swift, grading.test.ts and
// GradingTest.kt on the same cases.
//
// A graded copy is its own collection entry (`OwnedCard.grading` set). It never
// merges with raw copies of the same card and printing, and slabs with a
// different company, grade or certification number are separate entries.
// Identical slabs without a certification number share an entry (quantity > 1).
// Totals (owned per card, deck building, playsets) still count graded copies.

enum GradingCompany: String, CaseIterable, Identifiable, Codable {
    case psa = "PSA"
    case bgs = "BGS"
    case cgc = "CGC"
    case tag = "TAG"
    case ars = "ARS"
    case other = "Other"

    var id: String { rawValue }

    /// The name in the company picker.
    var pickerTitle: String { self == .bgs ? "BGS (Beckett)" : rawValue }
}

struct Grading: Equatable, Hashable, Codable {
    var company: GradingCompany
    /// The company's name when `company` is `.other`.
    var companyName: String?
    /// 1 to 10 in steps of 0.5.
    var grade: Double
    /// The slab's certification number.
    var certNumber: String?
    /// BGS 10 Black Label.
    var blackLabel: Bool = false

    init(company: GradingCompany, companyName: String? = nil, grade: Double, certNumber: String? = nil, blackLabel: Bool = false) {
        self.company = company
        self.companyName = companyName
        self.grade = grade
        self.certNumber = certNumber
        self.blackLabel = blackLabel
    }

    // JSON like the website's: optional fields and a false Black Label are left out.
    private enum CodingKeys: String, CodingKey { case company, companyName, grade, certNumber, blackLabel }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        company = try c.decode(GradingCompany.self, forKey: .company)
        companyName = try c.decodeIfPresent(String.self, forKey: .companyName)
        grade = try c.decode(Double.self, forKey: .grade)
        certNumber = try c.decodeIfPresent(String.self, forKey: .certNumber)
        blackLabel = try c.decodeIfPresent(Bool.self, forKey: .blackLabel) ?? false
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(company, forKey: .company)
        try c.encodeIfPresent(companyName, forKey: .companyName)
        try c.encode(grade, forKey: .grade)
        try c.encodeIfPresent(certNumber, forKey: .certNumber)
        if blackLabel { try c.encode(true, forKey: .blackLabel) }
    }

    private static let labels: [GradingCompany: [Double: String]] = [
        .psa: [10: "Gem Mint", 9: "Mint", 8: "NM-MT", 7: "NM", 6: "EX-MT", 5: "EX", 4: "VG-EX", 3: "VG", 2: "Good", 1.5: "Fair", 1: "Poor"],
        .bgs: [10: "Pristine", 9.5: "Gem Mint", 9: "Mint", 8.5: "NM-MT+", 8: "NM-MT", 7: "NM"],
        .cgc: [10: "Pristine", 9.5: "Gem Mint", 9: "Mint", 8.5: "NM/Mint+", 8: "NM/Mint", 7: "NM"],
    ]

    /// A grade typed by the user ("9.5", "9,5", " 10 "): 1 to 10 in halves, or nil.
    static func parseGrade(_ text: String) -> Double? {
        let t = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        guard !t.isEmpty, t.range(of: #"^\d+(\.\d+)?$"#, options: .regularExpression) != nil, let n = Double(t) else { return nil }
        guard n >= 1, n <= 10, (n * 2).rounded() == n * 2 else { return nil }
        return n
    }

    /// "10", "9.5".
    static func formatGradeNumber(_ grade: Double) -> String {
        grade == grade.rounded() ? String(Int(grade)) : String(format: "%.1f", grade)
    }

    /// The company as shown: its name for Other ("Other" when none was given).
    var companyLabel: String {
        guard company == .other else { return company.rawValue }
        let name = companyName?.trimmingCharacters(in: .whitespaces) ?? ""
        return name.isEmpty ? "Other" : name
    }

    /// The slab badge: "PSA 10", "BGS 9.5".
    var badge: String { "\(companyLabel) \(Self.formatGradeNumber(grade))" }

    /// The grade's name where the company has one ("Gem Mint", "Black Label").
    var label: String? {
        if company == .bgs && grade == 10 && blackLabel { return "Black Label" }
        return Self.labels[company]?[grade]
    }

    /// In normal form (trimmed text, no empty fields, Black Label only on BGS 10), or nil when invalid.
    func normalized() -> Grading? {
        guard grade >= 1, grade <= 10, (grade * 2).rounded() == grade * 2 else { return nil }
        let name = companyName?.trimmingCharacters(in: .whitespaces) ?? ""
        let cert = certNumber?.trimmingCharacters(in: .whitespaces) ?? ""
        return Grading(company: company,
                       companyName: company == .other && !name.isEmpty ? name : nil,
                       grade: grade,
                       certNumber: cert.isEmpty ? nil : cert,
                       blackLabel: company == .bgs && grade == 10 && blackLabel)
    }

    /// Identifies a grading: entries with the same key (and card and printing) are the same slab kind.
    var key: String {
        [company.rawValue, companyName ?? "", Self.formatGradeNumber(grade), certNumber ?? "", blackLabel ? "BL" : ""].joined(separator: "|")
    }
}

/// Graded entries in the collection. Same as the functions in web/src/lib/grading.ts.
enum GradedCollection {
    /// Identifies a graded entry: card, printing and grading. Same as `gradedEntryKey`.
    static func entryKey(_ entry: OwnedCard) -> String {
        "\(entry.card?.id ?? "")|\(entry.printing)|\(entry.grading?.key ?? "")"
    }

    /// Raw (ungraded) copies of a card, optionally only of one printing (the card ID for the standard art).
    static func rawQuantity(_ owned: [OwnedCard], cardID: String, printing: String? = nil) -> Int {
        owned.filter { !$0.isGraded && $0.card?.id == cardID && (printing == nil || $0.printing == printing) }
            .reduce(0) { $0 + $1.quantity }
    }

    enum Sort: String, CaseIterable, Identifiable {
        case grade, company, number, name, recent
        var id: String { rawValue }
        var title: String {
            switch self {
            case .grade: "Grade"
            case .company: "Company"
            case .number: "Card number"
            case .name: "Name"
            case .recent: "Recently added"
            }
        }
    }

    struct Row: Identifiable {
        let card: Card
        let printing: String
        let grading: Grading
        let quantity: Int
        let dateAdded: Date
        let entry: OwnedCard
        /// `entryKey` of the entry.
        let key: String
        var id: String { key }
    }

    /// The Graded section's rows: one per graded entry, for cards that match
    /// `query` and companies that match `company` (nil: all), sorted by grade
    /// (highest first), company, card number, name or most recently added.
    /// Ties go by card number, then printing. Same as `gradedRows`.
    static func rows(_ owned: [OwnedCard], query: String, sort: Sort, company: GradingCompany? = nil) -> [Row] {
        var rows: [Row] = []
        for entry in owned where entry.quantity > 0 {
            guard let g = entry.grading, let card = entry.card, CardSearch.matchesQuery(card, query) else { continue }
            if let company, g.company != company { continue }
            rows.append(Row(card: card, printing: entry.printing, grading: g, quantity: entry.quantity,
                            dateAdded: entry.dateAdded, entry: entry, key: entryKey(entry)))
        }
        func byNumber(_ a: Row, _ b: Row) -> Bool {
            if a.card.id != b.card.id { return a.card.id < b.card.id }
            let ra = Printings.rank(a.printing), rb = Printings.rank(b.printing)
            if ra != rb { return ra < rb }
            return a.key < b.key
        }
        return rows.sorted { a, b in
            switch sort {
            case .grade:
                if a.grading.grade != b.grading.grade { return a.grading.grade > b.grading.grade }
                if a.grading.blackLabel != b.grading.blackLabel { return a.grading.blackLabel }
            case .company:
                let c = a.grading.companyLabel.localizedCompare(b.grading.companyLabel)
                if c != .orderedSame { return c == .orderedAscending }
                if a.grading.grade != b.grading.grade { return a.grading.grade > b.grading.grade }
            case .name:
                let c = a.card.name.localizedCompare(b.card.name)
                if c != .orderedSame { return c == .orderedAscending }
            case .recent:
                if a.dateAdded != b.dateAdded { return a.dateAdded > b.dateAdded }
            case .number:
                break
            }
            return byNumber(a, b)
        }
    }
}
