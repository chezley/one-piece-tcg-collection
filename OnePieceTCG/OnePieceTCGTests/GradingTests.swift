import XCTest
import SwiftData
@testable import OnePieceTCG

/// Same cases as web/src/lib/grading.test.ts and android/.../domain/GradingTest.kt.
@MainActor
final class GradingTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var repository: SwiftDataCardRepository!
    private var zoro: Card!
    private var luffy: Card!

    override func setUpWithError() throws {
        container = PersistenceController.makeContainer(inMemory: true)
        context = ModelContext(container)
        repository = SwiftDataCardRepository(modelContext: context)
        zoro = Card(id: "A", name: "Zoro", setCode: "OP01", cardNumber: "A", rarity: "L", variants: ["A_p1"])
        luffy = Card(id: "B", name: "Luffy", setCode: "OP01", cardNumber: "B", rarity: "L")
        context.insert(zoro)
        context.insert(luffy)
    }

    override func tearDownWithError() throws {
        container = nil
        context = nil
        repository = nil
    }

    private func day(_ d: Int) -> Date { Date(timeIntervalSince1970: 1_767_225_600 + Double(d) * 86_400) }
    private func owned() throws -> [OwnedCard] { try repository.fetchOwnedCards() }
    private func total(_ card: Card) throws -> Int { CollectionList.totalsByCard(try owned())[card.id] ?? 0 }
    private func raw(_ card: Card, _ printing: String? = nil) throws -> Int {
        GradedCollection.rawQuantity(try owned(), cardID: card.id, printing: printing)
    }

    func testParsesGradesInHalvesFromOneToTen() {
        XCTAssertEqual(Grading.parseGrade("10"), 10)
        XCTAssertEqual(Grading.parseGrade(" 9.5 "), 9.5)
        XCTAssertEqual(Grading.parseGrade("9,5"), 9.5)
        XCTAssertEqual(Grading.parseGrade("1"), 1)
        XCTAssertNil(Grading.parseGrade("9.3"))
        XCTAssertNil(Grading.parseGrade("11"))
        XCTAssertNil(Grading.parseGrade("0.5"))
        XCTAssertNil(Grading.parseGrade("ten"))
        XCTAssertNil(Grading.parseGrade(""))
    }

    func testFormatsTheBadgeAndTheGradeName() {
        XCTAssertEqual(Grading(company: .psa, grade: 10).badge, "PSA 10")
        XCTAssertEqual(Grading(company: .bgs, grade: 9.5).badge, "BGS 9.5")
        XCTAssertEqual(Grading(company: .other, companyName: " SGC ", grade: 8).badge, "SGC 8")
        XCTAssertEqual(Grading(company: .other, grade: 7).badge, "Other 7")
        XCTAssertEqual(Grading(company: .psa, grade: 10).label, "Gem Mint")
        XCTAssertEqual(Grading(company: .bgs, grade: 10).label, "Pristine")
        XCTAssertEqual(Grading(company: .bgs, grade: 10, blackLabel: true).label, "Black Label")
        XCTAssertEqual(Grading(company: .cgc, grade: 10).label, "Pristine")
        XCTAssertNil(Grading(company: .tag, grade: 10).label)
    }

    func testKeepsGradedAndRawCopiesApartAndCountsBothInTotals() throws {
        try repository.setOwnedQuantity(2, of: zoro, printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 10), printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 10), printingID: nil) // same slab kind, no cert: joins
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 9), printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .bgs, grade: 9.5, certNumber: "123"), printingID: "A_p1")
        XCTAssertFalse(try repository.addGradedCopy(zoro, grading: Grading(company: .bgs, grade: 9.5, certNumber: "123"), printingID: "A_p1"))
        XCTAssertEqual(try owned().count, 4)
        XCTAssertEqual(try total(zoro), 6)
        XCTAssertEqual(try raw(zoro), 2)
        XCTAssertEqual(try repository.ownedQuantity(of: zoro, printingID: nil), 2)
        // Raw edits never touch graded copies.
        try repository.setOwnedQuantity(3, of: zoro, printingID: nil)
        XCTAssertEqual(try raw(zoro), 3)
        XCTAssertEqual(try total(zoro), 7)
        try repository.setOwnedQuantity(0, of: zoro, printingID: nil)
        XCTAssertEqual(try total(zoro), 4)
        XCTAssertTrue(try owned().allSatisfy(\.isGraded))
    }

    func testListsGradedEntriesAsTheirOwnCollectionRows() throws {
        try repository.setOwnedQuantity(2, of: zoro, printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 9), printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 10), printingID: nil)
        let rows = CollectionList.rows(try owned(), query: "", sort: .number)
        XCTAssertEqual(rows.map { "\($0.quantity) \($0.grading?.badge ?? "raw")" }, ["2 raw", "1 PSA 10", "1 PSA 9"])
    }

    func testGradesARawCopyEditsAndRemovesGradedEntries() throws {
        try repository.setOwnedQuantity(2, of: zoro, printingID: nil)
        XCTAssertTrue(try repository.gradeRawCopy(zoro, grading: Grading(company: .cgc, grade: 9), printingID: nil))
        XCTAssertEqual(try raw(zoro), 1)
        XCTAssertEqual(try total(zoro), 2)
        XCTAssertFalse(try repository.gradeRawCopy(zoro, grading: Grading(company: .cgc, grade: 9), printingID: "A_p1")) // no raw copy of that printing
        let cgc = try XCTUnwrap(try owned().first(where: \.isGraded))
        let added = cgc.dateAdded
        try repository.editGrading(cgc, to: Grading(company: .cgc, grade: 9.5, certNumber: " 42 "))
        XCTAssertEqual(cgc.grading, Grading(company: .cgc, grade: 9.5, certNumber: "42"))
        XCTAssertEqual(cgc.dateAdded, added)
        // Editing into an identical slab without a cert joins it.
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 8), printingID: nil)
        try repository.addGradedCopy(zoro, grading: Grading(company: .psa, grade: 7), printingID: nil)
        let psa7 = try XCTUnwrap(try owned().first { $0.grading?.grade == 7 })
        try repository.editGrading(psa7, to: Grading(company: .psa, grade: 8))
        XCTAssertEqual(try owned().first { $0.grading?.grade == 8 }?.quantity, 2)
        try repository.updateOwnedCard(cgc, quantity: 0)
        XCTAssertEqual(try owned().filter(\.isGraded).count, 1)
    }

    func testSortsAndFiltersTheGradedSection() throws {
        context.insert(OwnedCard(card: zoro, quantity: 1, dateAdded: day(1), grading: Grading(company: .psa, grade: 9)))
        context.insert(OwnedCard(card: luffy, quantity: 1, dateAdded: day(2), grading: Grading(company: .bgs, grade: 10, blackLabel: true)))
        context.insert(OwnedCard(card: luffy, quantity: 1, dateAdded: day(3), grading: Grading(company: .bgs, grade: 10)))
        context.insert(OwnedCard(card: zoro, quantity: 1, dateAdded: day(4), grading: Grading(company: .cgc, grade: 9.5)))
        context.insert(OwnedCard(card: zoro, quantity: 3, dateAdded: day(5))) // raw: not listed
        try context.save()
        func show(_ rows: [GradedCollection.Row]) -> [String] {
            rows.map { "\($0.card.id) \($0.grading.badge)\($0.grading.blackLabel ? " BL" : "")" }
        }
        let all = try owned()
        XCTAssertEqual(show(GradedCollection.rows(all, query: "", sort: .grade)), ["B BGS 10 BL", "B BGS 10", "A CGC 9.5", "A PSA 9"])
        XCTAssertEqual(show(GradedCollection.rows(all, query: "", sort: .company)), ["B BGS 10", "B BGS 10 BL", "A CGC 9.5", "A PSA 9"])
        XCTAssertEqual(show(GradedCollection.rows(all, query: "", sort: .recent)), ["A CGC 9.5", "B BGS 10", "B BGS 10 BL", "A PSA 9"])
        XCTAssertEqual(show(GradedCollection.rows(all, query: "", sort: .name)), ["B BGS 10", "B BGS 10 BL", "A CGC 9.5", "A PSA 9"])
        XCTAssertEqual(show(GradedCollection.rows(all, query: "", sort: .number, company: .psa)), ["A PSA 9"])
        XCTAssertEqual(GradedCollection.rows(all, query: "luffy", sort: .number).count, 2)
    }

    func testCarriesGradingThroughABackupAndSync() throws {
        let entries = [
            Backup.OwnedEntry(cardId: "A", condition: "Near Mint", quantity: 1, dateAdded: "2026-01-01T00:00:00.000Z"),
            Backup.OwnedEntry(cardId: "A", condition: "Near Mint", quantity: 1, dateAdded: "2026-01-02T00:00:00.000Z",
                              grading: Grading(company: .psa, grade: 10, certNumber: "99")),
            Backup.OwnedEntry(cardId: "A", condition: "Near Mint", quantity: 1, dateAdded: "2026-01-03T00:00:00.000Z",
                              printing: "A_p1", grading: Grading(company: .other, companyName: "SGC", grade: 8.5)),
        ]
        let backup = Backup(version: "5.0.0", exportedAt: "now", collection: entries, decks: [])
        XCTAssertEqual(try BackupService.decode(try BackupService.encode(backup)).collection, entries)
        try BackupService.restore(backup, into: context, gameLog: GameLogStore(defaults: UserDefaults(suiteName: UUID().uuidString)!))
        XCTAssertEqual(Set(try owned().compactMap(\.grading?.badge)), ["PSA 10", "SGC 8.5"])
        // A grading with the wrong shape fails the file, as in the website.
        let bad = #"{"app":"one-piece-tcg","version":"5.0.0","exportedAt":"now","decks":[],"collection":[{"cardId":"A","condition":"Near Mint","quantity":1,"dateAdded":"x","grading":{"company":"PSA","grade":"10"}}]}"#
        XCTAssertThrowsError(try BackupService.decode(Data(bad.utf8)))
        // Sync keeps graded and raw entries apart.
        XCTAssertEqual(Sync.normalizeCollection(entries).count, 3)
        let remote = entries + [Backup.OwnedEntry(cardId: "A", condition: "Near Mint", quantity: 1, dateAdded: "2026-01-04T00:00:00.000Z",
                                                  grading: Grading(company: .psa, grade: 9))]
        let merged = Sync.mergeCollection(base: entries, local: entries, remote: remote)
        XCTAssertEqual(merged.filter { $0.grading != nil }.count, 3)
        XCTAssertEqual(merged.filter { $0.grading == nil }.map(\.quantity), [1])
    }
}
