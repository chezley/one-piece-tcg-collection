import Foundation

// Graded-card cert lookup (ticket #211). Port of web/src/lib/certLookup.ts; Android has
// the same logic in android/app/src/main/java/com/chezley/onepiecetcg/domain/CertLookup.kt.
// Change them together, and keep CertLookupTests.swift, certLookup.test.ts and
// CertLookupTest.kt on the same cases.
//
// When the scanner reads a PSA slab's label (CardScan.parseSlabLabel) with a cert number,
// it asks the website's /api/cert/psa/<cert> (https://logposedeck.com, web/worker/cert.ts,
// which holds the PSA token so the app never does) for the cert's details. The answer fills
// in the grade and cert number, picks the card from PSA's card number, and narrows the art
// from PSA's variety ("PARALLEL", "ALTERNATE ART", "MANGA", "SP"…). When the lookup fails
// (offline, unknown cert, PSA's daily limit) the scanner keeps what it read from the label
// and the art match. Only PSA has a public API: BGS, CGC, TAG and ARS slabs are read from
// the label alone.

/// /api/cert/psa/<cert>'s answer. `grade` is nil when PSA gives none (e.g. "AUTHENTIC").
struct CertInfo: Equatable, Sendable {
    var company = "PSA"
    var certNumber: String
    var grade: Double?
    var gradeLabel = ""
    var year = ""
    var brand = ""
    var category = ""
    var cardNumber = ""
    var subject = ""
    var variety = ""
}

enum CertLookup {
    /// Where the app looks certs up: the production website.
    static let origin = URL(string: "https://logposedeck.com")!

    /// The website's lookup path for a PSA cert.
    static func path(_ certNumber: String) -> String { "/api/cert/psa/\(certNumber)" }

    /// Whether a slab reading can be looked up: a PSA label with a 7 to 12 digit cert number.
    static func canLookUp(_ reading: SlabReading?) -> Bool {
        guard let reading, reading.company == .psa, let cert = reading.certNumber else { return false }
        return (7...12).contains(cert.count) && cert.allSatisfy { $0 >= "0" && $0 <= "9" }
    }

    /// The endpoint's JSON as CertInfo; nil when it isn't a cert (an error answer, junk).
    static func parse(_ body: Any?) -> CertInfo? {
        guard let o = body as? [String: Any], o["company"] as? String == "PSA",
              let cert = o["certNumber"] as? String, !cert.isEmpty else { return nil }
        func s(_ key: String) -> String { (o[key] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" }
        var grade: Double?
        if let g = number(o["grade"]), g >= 1, g <= 10, (g * 2).rounded() == g * 2 { grade = g }
        return CertInfo(certNumber: cert, grade: grade, gradeLabel: s("gradeLabel"), year: s("year"), brand: s("brand"),
                        category: s("category"), cardNumber: s("cardNumber"), subject: s("subject"), variety: s("variety"))
    }

    /// A JSON number as Double: from JSONSerialization (NSNumber) or a Swift Int / Double. Not a Bool.
    private static func number(_ value: Any?) -> Double? {
        if let n = value as? NSNumber, CFGetTypeID(n) == CFBooleanGetTypeID() { return nil }
        if let d = value as? Double { return d }
        if let i = value as? Int { return Double(i) }
        return (value as? NSNumber)?.doubleValue
    }

    /// The endpoint's JSON bytes as CertInfo.
    static func parse(data: Data) -> CertInfo? { parse(try? JSONSerialization.jsonObject(with: data)) }

    /// The catalog card PSA's card number names ("OP01-120", "OP01 120"), or nil.
    static func cardID(_ info: CertInfo, catalogIDs: Set<String>) -> String? {
        CardScan.matchCardIDs(info.cardNumber, catalogIDs: catalogIDs).first
    }

    /// The slab's grading: PSA's grade and cert, the label's grade when PSA gives no number.
    static func grading(_ info: CertInfo, reading: SlabReading? = nil) -> Grading {
        Grading(company: .psa, grade: info.grade ?? reading?.grade ?? 10, certNumber: info.certNumber)
    }

    // Varieties naming a special alt-art rarity (Printings' alt-art rarities), checked in order.
    private static let rarityPatterns: [(String, String)] = [
        ("MR", "MANGA"), ("TR", "TREASURE"), ("JDG", "JUDGE"), ("PRE", "PRE-?\\s?RELEASE"),
        ("CS", "CHAMPIONSHIP"), ("STP", "STORE|\\bSTP\\b"), ("SP", "\\bSP\\b|SPECIAL"),
    ]
    private static let rarityVarieties: [(String, NSRegularExpression)] =
        rarityPatterns.map { ($0.0, regex($0.1)) }
    private static let parallelVariety = regex("\\bALT\\b|ALTERNATE|PARALLEL|\\bAA\\b")
    private static let specialCodes = Set(rarityVarieties.map(\.0) + ["UP"])

    private static func regex(_ pattern: String) -> NSRegularExpression {
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern)
    }

    private static func matches(_ re: NSRegularExpression, _ s: String) -> Bool {
        re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
    }

    private static func isParallel(_ p: String) -> Bool { p.range(of: "_p[0-9]+$", options: .regularExpression) != nil }

    /// The printings PSA's variety allows, standard art first; empty when the variety says
    /// nothing the catalog can match (then any printing may be it). No variety is the standard
    /// art (or a reprint of it); "PARALLEL" / "ALT ART" a plain parallel; "MANGA", "SP",
    /// "TREASURE"… that alt-art rarity.
    static func printings(id: String, variants: [String], rarities: [String: String], variety: String) -> [String] {
        let all = Printings.printings(id: id, variants: variants)
        let v = variety.uppercased().trimmingCharacters(in: .whitespacesAndNewlines)
        if v.isEmpty { return all.filter { !isParallel($0) } }
        for (code, re) in rarityVarieties where matches(re, v) {
            return all.filter { rarities[$0] == code }
        }
        if matches(parallelVariety, v) {
            let parallels = all.filter(isParallel)
            let plain = parallels.filter { !specialCodes.contains(rarities[$0] ?? "") }
            return plain.isEmpty ? parallels : plain
        }
        return []
    }

    /// Which printings the scanner chooses from: those PSA's variety allows (certain when it's
    /// just one), else all of the card's printings.
    static func printingChoice(id: String, variants: [String], rarities: [String: String], info: CertInfo?) -> (printings: [String], certain: Bool) {
        let allowed = info.map { printings(id: id, variants: variants, rarities: rarities, variety: $0.variety) } ?? []
        if allowed.isEmpty { return (Printings.printings(id: id, variants: variants), false) }
        return (allowed, allowed.count == 1)
    }

    /// One line for the confirm sheet: "2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL".
    static func summary(_ info: CertInfo) -> String {
        [info.year, info.brand, info.subject, info.variety].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    /// Asks the website's /api/cert/psa/<cert>. Nil when the cert isn't found or the lookup
    /// fails in any way, so the scanner falls back to the label. `fetch` is injectable for tests.
    static func lookUp(
        _ certNumber: String,
        origin: URL = origin,
        fetch: (URLRequest) async throws -> (Data, URLResponse) = { try await URLSession.shared.data(for: $0) }
    ) async -> CertInfo? {
        guard let url = URL(string: path(certNumber), relativeTo: origin) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 6)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await fetch(request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
        return parse(data: data)
    }
}

/// Cert lookups while the app runs, so a slab held in view is looked up once. A failed
/// lookup (offline, PSA's daily limit) is tried again next time.
@MainActor
enum CertLookupCache {
    private static var found: [String: CertInfo] = [:]

    static func lookUp(_ certNumber: String) async -> CertInfo? {
        if let cached = found[certNumber] { return cached }
        let info = await CertLookup.lookUp(certNumber)
        if let info { found[certNumber] = info }
        return info
    }
}
