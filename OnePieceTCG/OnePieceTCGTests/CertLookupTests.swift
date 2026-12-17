import XCTest
@testable import OnePieceTCG

/// Same cases as web/src/lib/certLookup.test.ts and android/.../domain/CertLookupTest.kt.
final class CertLookupTests: XCTestCase {
    private let shanks = CertInfo(
        certNumber: "87654321", grade: 10, gradeLabel: "GEM MT 10", year: "2022",
        brand: "ONE PIECE JAPANESE ROMANCE DAWN", category: "TCG CARDS", cardNumber: "OP01-120", subject: "SHANKS", variety: "PARALLEL"
    )
    private let shanksJSON: [String: Any] = [
        "company": "PSA", "certNumber": "87654321", "grade": 10, "gradeLabel": "GEM MT 10", "year": "2022",
        "brand": "ONE PIECE JAPANESE ROMANCE DAWN", "category": "TCG CARDS", "cardNumber": "OP01-120", "subject": "SHANKS", "variety": "PARALLEL",
    ]
    // A card with every kind of printing.
    private let id = "OP01-120"
    private let variants = ["OP01-120_r1", "OP01-120_p3", "OP01-120_p1", "OP01-120_p2"]
    private let rarities = ["OP01-120_p1": "SEC", "OP01-120_p2": "MR", "OP01-120_p3": "SP"]
    private let catalog: Set<String> = ["OP01-120", "ST01-001", "P-001"]

    private func with(_ change: (inout CertInfo) -> Void) -> CertInfo {
        var info = shanks
        change(&info)
        return info
    }

    private func printings(_ variety: String) -> [String] {
        CertLookup.printings(id: id, variants: variants, rarities: rarities, variety: variety)
    }

    func testLooksUpPSALabelsWithACertNumberOnly() {
        XCTAssertTrue(CertLookup.canLookUp(SlabReading(company: .psa, grade: 10, certNumber: "87654321")))
        XCTAssertTrue(CertLookup.canLookUp(SlabReading(company: .psa, grade: 10, certNumber: "123456789012")))
        XCTAssertFalse(CertLookup.canLookUp(SlabReading(company: .psa, grade: 10)))
        XCTAssertFalse(CertLookup.canLookUp(SlabReading(company: .psa, grade: 10, certNumber: "123456")))
        XCTAssertFalse(CertLookup.canLookUp(SlabReading(company: .bgs, grade: 9.5, certNumber: "0012345678")))
        XCTAssertFalse(CertLookup.canLookUp(nil))
        XCTAssertEqual(CertLookup.path("87654321"), "/api/cert/psa/87654321")
    }

    func testParsesTheEndpointsAnswer() {
        XCTAssertEqual(CertLookup.parse(shanksJSON), shanks)
        // As JSONSerialization gives it (NSNumber), like a real answer.
        XCTAssertEqual(CertLookup.parse(data: try! JSONSerialization.data(withJSONObject: shanksJSON)), shanks)
        XCTAssertEqual(CertLookup.parse(["company": "PSA", "certNumber": "1234567", "grade": NSNull(), "subject": " LUFFY "]),
                       CertInfo(certNumber: "1234567", grade: nil, subject: "LUFFY"))
        var odd = shanksJSON
        odd["grade"] = 9.3
        XCTAssertNil(CertLookup.parse(odd)?.grade)
        odd["grade"] = 11
        XCTAssertNil(CertLookup.parse(odd)?.grade)
        XCTAssertNil(CertLookup.parse(["error": "not_found"]))
        var empty = shanksJSON
        empty["certNumber"] = ""
        XCTAssertNil(CertLookup.parse(empty))
        XCTAssertNil(CertLookup.parse("junk"))
        XCTAssertNil(CertLookup.parse(nil))
    }

    func testFindsTheCardFromPSAsCardNumber() {
        XCTAssertEqual(CertLookup.cardID(shanks, catalogIDs: catalog), "OP01-120")
        XCTAssertEqual(CertLookup.cardID(with { $0.cardNumber = "OP01 120" }, catalogIDs: catalog), "OP01-120")
        XCTAssertEqual(CertLookup.cardID(with { $0.cardNumber = "ST01-001" }, catalogIDs: catalog), "ST01-001")
        XCTAssertNil(CertLookup.cardID(with { $0.cardNumber = "120" }, catalogIDs: catalog))
        XCTAssertNil(CertLookup.cardID(with { $0.cardNumber = "OP09-999" }, catalogIDs: catalog))
        XCTAssertNil(CertLookup.cardID(with { $0.cardNumber = "" }, catalogIDs: catalog))
    }

    func testTakesPSAsGradeAndCertElseTheLabelsGrade() {
        XCTAssertEqual(CertLookup.grading(shanks, reading: SlabReading(company: .psa, grade: 9, certNumber: "87654320")),
                       Grading(company: .psa, grade: 10, certNumber: "87654321"))
        XCTAssertEqual(CertLookup.grading(with { $0.grade = 8.5 }), Grading(company: .psa, grade: 8.5, certNumber: "87654321"))
        XCTAssertEqual(CertLookup.grading(with { $0.grade = nil }, reading: SlabReading(company: .psa, grade: 9)),
                       Grading(company: .psa, grade: 9, certNumber: "87654321"))
    }

    func testNarrowsTheArtFromPSAsVariety() {
        XCTAssertEqual(printings(""), ["OP01-120", "OP01-120_r1"])
        XCTAssertEqual(printings("PARALLEL"), ["OP01-120_p1"])
        XCTAssertEqual(printings("Alternate Art"), ["OP01-120_p1"])
        XCTAssertEqual(printings("ALT ART"), ["OP01-120_p1"])
        XCTAssertEqual(printings("MANGA ALTERNATE ART"), ["OP01-120_p2"])
        XCTAssertEqual(printings("SP"), ["OP01-120_p3"])
        XCTAssertEqual(printings("SPECIAL CARD"), ["OP01-120_p3"])
        XCTAssertEqual(printings("TREASURE RARE"), [])
        XCTAssertEqual(printings("1ST EDITION"), [])
        // Only special parallels: "PARALLEL" still means one of them.
        XCTAssertEqual(CertLookup.printings(id: "X-001", variants: ["X-001_p1", "X-001_p2"],
                                            rarities: ["X-001_p1": "SP", "X-001_p2": "MR"], variety: "PARALLEL"),
                       ["X-001_p1", "X-001_p2"])
        XCTAssertEqual(CertLookup.printings(id: "X-001", variants: [], rarities: [:], variety: "PARALLEL"), [])
        // No printing of that rarity: "MANGA ALTERNATE ART" is still an alt art.
        XCTAssertEqual(CertLookup.printings(id: "X-002", variants: ["X-002_p1", "X-002_p2"],
                                            rarities: ["X-002_p1": "SEC", "X-002_p2": "SP"], variety: "MANGA ALTERNATE ART"),
                       ["X-002_p1"])
    }

    func testTellsAMangaArtFromItsRedVersion() {
        func luffy(_ variety: String) -> [String] {
            CertLookup.printings(
                id: "OP13-118", variants: ["OP13-118_p1", "OP13-118_p2", "OP13-118_p3", "OP13-118_p4"],
                rarities: ["OP13-118_p1": "SEC", "OP13-118_p2": "MR", "OP13-118_p3": "MR", "OP13-118_p4": "SP"], variety: variety)
        }
        XCTAssertEqual(luffy("MANGA ALTERNATE ART"), ["OP13-118_p2"])
        XCTAssertEqual(luffy("RED MANGA ALTERNATE ART"), ["OP13-118_p3"])
        XCTAssertEqual(luffy("ALTERNATE ART"), ["OP13-118_p1"])
        // One manga art and its reprint: both still allowed.
        XCTAssertEqual(CertLookup.printings(id: "OP01-120", variants: ["OP01-120_p2", "OP01-120_r2"],
                                            rarities: ["OP01-120_p2": "MR", "OP01-120_r2": "MR"], variety: "RED MANGA"),
                       ["OP01-120_p2", "OP01-120_r2"])
    }

    func testChoosesAmongThePrintingsTheVarietyAllows() {
        func choice(_ info: CertInfo?, id: String? = nil) -> ([String], Bool) {
            let c = id == nil
                ? CertLookup.printingChoice(id: self.id, variants: variants, rarities: rarities, info: info)
                : CertLookup.printingChoice(id: id!, variants: [], rarities: [:], info: info)
            return (c.printings, c.certain)
        }
        XCTAssertTrue(choice(shanks) == (["OP01-120_p1"], true))
        XCTAssertTrue(choice(with { $0.variety = "" }) == (["OP01-120", "OP01-120_r1"], false))
        XCTAssertTrue(choice(with { $0.variety = "" }, id: "P-001") == (["P-001"], true))
        let all = ["OP01-120", "OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_r1"]
        XCTAssertTrue(choice(with { $0.variety = "TREASURE RARE" }) == (all, false))
        XCTAssertTrue(choice(nil) == (all, false))
    }

    func testUsesTheLabelsVarietyWhenPSAGivesNoAnswer() {
        func choice(_ info: CertInfo?, _ reading: SlabReading) -> ([String], Bool) {
            let c = CertLookup.printingChoice(id: id, variants: variants, rarities: rarities, info: info, reading: reading)
            return (c.printings, c.certain)
        }
        let all = ["OP01-120", "OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_r1"]
        let label = SlabReading(company: .psa, grade: 10, certNumber: "148961967", variety: "MANGA ALTERNATE ART")
        XCTAssertTrue(choice(nil, label) == (["OP01-120_p2"], true))
        // PSA's answer wins over the label.
        XCTAssertTrue(choice(shanks, label) == (["OP01-120_p1"], true))
        // A label without a variety read says nothing (OCR may have missed it).
        XCTAssertTrue(choice(nil, SlabReading(company: .psa, grade: 10)) == (all, false))
    }

    func testSumsTheCertUpInOneLine() {
        XCTAssertEqual(CertLookup.summary(shanks), "2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL")
        XCTAssertEqual(CertLookup.summary(with { $0.year = ""; $0.variety = "" }), "ONE PIECE JAPANESE ROMANCE DAWN · SHANKS")
    }

    func testAsksTheWebsiteAndGivesNilOnAnyFailure() async {
        var urls: [String] = []
        func answer(_ status: Int, _ body: Any) -> (URLRequest) async throws -> (Data, URLResponse) {
            { request in
                urls.append(request.url!.absoluteString)
                let data = try JSONSerialization.data(withJSONObject: body)
                return (data, HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
            }
        }
        let origin = URL(string: "https://logposedeck.com")!
        let found = await CertLookup.lookUp("87654321", origin: origin, fetch: answer(200, shanksJSON))
        XCTAssertEqual(found, shanks)
        XCTAssertEqual(urls, ["https://logposedeck.com/api/cert/psa/87654321"])
        let missing = await CertLookup.lookUp("87654321", origin: origin, fetch: answer(404, ["error": "not_found"]))
        XCTAssertNil(missing)
        let unavailable = await CertLookup.lookUp("87654321", origin: origin, fetch: answer(503, ["error": "unavailable"]))
        XCTAssertNil(unavailable)
        let offline = await CertLookup.lookUp("87654321", origin: origin, fetch: { _ in throw URLError(.notConnectedToInternet) })
        XCTAssertNil(offline)
    }
}
