import XCTest
import SwiftData
@testable import OnePieceTCG

/// The backup file must stay compatible with the website's (SettingsPage.tsx).
@MainActor
final class BackupTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!

    override func setUpWithError() throws {
        container = PersistenceController.makeContainer(inMemory: true)
        context = ModelContext(container)
        for (id, type) in [("OP01-001", "Leader"), ("OP01-016", "Character"), ("OP01-025", "Character")] {
            context.insert(Card(id: id, name: id, setCode: "OP01", cardNumber: id, rarity: "C", type: type,
                                colors: ["Red"], variants: ["\(id)_p1"]))
        }
        try context.save()
    }

    override func tearDownWithError() throws {
        context = nil
        container = nil
    }

    /// A backup as the website writes it (JavaScript toISOString dates, a non-UUID deck ID).
    private let websiteBackup = """
    {
      "app": "one-piece-tcg",
      "version": "1.0.0",
      "exportedAt": "2026-11-30T17:31:36.123Z",
      "collection": [
        { "cardId": "OP01-016", "condition": "Near Mint", "quantity": 2, "dateAdded": "2026-11-01T10:00:00.000Z" },
        { "cardId": "OP01-016", "condition": "Damaged", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" },
        { "cardId": "NOT-A-CARD", "condition": "Near Mint", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" }
      ],
      "decks": [
        { "id": "lq2x9k-abc123", "name": "Zoro", "leaderId": "OP01-001",
          "cards": { "OP01-016": 4, "OP01-025": 2, "NOT-A-CARD": 1 },
          "art": { "OP01-001": "OP01-001_p1", "OP01-025": "OP01-025_p1" },
          "createdAt": "2026-11-03T10:00:00.000Z", "updatedAt": "2026-11-04T10:00:00Z" }
      ]
    }
    """

    func testRestoresAWebsiteBackup() throws {
        let backup = try BackupService.decode(Data(websiteBackup.utf8))
        let result = try BackupService.restore(backup, into: context)
        XCTAssertEqual(result, .init(collectionEntries: 2, decks: 1, skippedCards: 2))

        let owned = try context.fetch(FetchDescriptor<OwnedCard>())
        XCTAssertEqual(Set(owned.map { "\($0.card?.id ?? "?")|\($0.condition.rawValue)|\($0.quantity)" }),
                       ["OP01-016|Near Mint|2", "OP01-016|Damaged|1"])

        let deck = try XCTUnwrap(context.fetch(FetchDescriptor<Deck>()).first)
        XCTAssertEqual(deck.name, "Zoro")
        XCTAssertEqual(deck.leaderID, "OP01-001")
        XCTAssertEqual(deck.counts, ["OP01-016": 4, "OP01-025": 2])
        XCTAssertEqual(deck.art, ["OP01-001": "OP01-001_p1", "OP01-025": "OP01-025_p1"])
        XCTAssertEqual(deck.updatedAt, BackupService.date(from: "2026-11-04T10:00:00Z"))
    }

    func testExportRoundTripsAndReplacesExistingData() throws {
        try BackupService.restore(try BackupService.decode(Data(websiteBackup.utf8)), into: context)
        let exported = try BackupService.makeBackup(from: context, version: "1.0.0")
        XCTAssertEqual(exported.app, "one-piece-tcg")
        XCTAssertEqual(exported.collection.count, 2)
        XCTAssertEqual(exported.decks.first?.cards, ["OP01-016": 4, "OP01-025": 2])

        // Restoring our own backup (same deck IDs) replaces rather than duplicates.
        let decoded = try BackupService.decode(try BackupService.encode(exported))
        XCTAssertEqual(decoded, exported)
        try BackupService.restore(decoded, into: context)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Deck>()), 1)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<OwnedCard>()), 2)
    }

    func testRejectsOtherFiles() {
        XCTAssertThrowsError(try BackupService.decode(Data(#"{"app":"something-else","version":"1","exportedAt":"","collection":[],"decks":[]}"#.utf8)))
        XCTAssertThrowsError(try BackupService.decode(Data("not json".utf8)))
    }

    func testDeleteAllKeepsTheCatalog() throws {
        try BackupService.restore(try BackupService.decode(Data(websiteBackup.utf8)), into: context)
        try BackupService.deleteAll(in: context)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<OwnedCard>()), 0)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Deck>()), 0)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Card>()), 3)
    }
}
