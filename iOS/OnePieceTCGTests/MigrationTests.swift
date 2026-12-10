import XCTest
import SwiftData
@testable import OnePieceTCG

/// Upgrade tests for the saved store. Mirrors web/src/state/migrate.test.ts
/// (same cases where the platforms store data the same way): change them together.
@MainActor
final class MigrationTests: XCTestCase {
    private var directory: URL!
    private var storeURL: URL!

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        storeURL = directory.appendingPathComponent("default.store")
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: directory)
    }

    private let now = ISO8601DateFormatter().date(from: "2026-12-03T13:45:00Z")!
    private let deckID = UUID(uuidString: "6F1C2A7E-3B4D-4C8A-9E2F-1A2B3C4D5E6F")!
    private let deckDate = ISO8601DateFormatter().date(from: "2026-11-03T10:00:00Z")!

    /// Writes the store exactly as app versions before schema versioning did:
    /// an unversioned `Schema` of the same models, no migration plan. This is
    /// the fixture of today's saved data: never change what it writes.
    private func writeTodaysStore() throws {
        let legacySchema = Schema([Card.self, CardSet.self, OwnedCard.self, Deck.self, DeckEntry.self])
        let container = try ModelContainer(for: legacySchema, configurations: [ModelConfiguration(schema: legacySchema, url: storeURL)])
        let context = ModelContext(container)

        let zoro = Card(id: "OP01-001", name: "Roronoa Zoro", setCode: "OP01", cardNumber: "OP01-001", rarity: "L",
                        variants: ["OP01-001_p1"])
        let nami = Card(id: "OP01-016", name: "Nami", setCode: "OP01", cardNumber: "OP01-016", rarity: "R")
        context.insert(zoro)
        context.insert(nami)
        context.insert(OwnedCard(card: zoro, quantity: 1, condition: .nearMint, dateAdded: deckDate))
        context.insert(OwnedCard(card: zoro, quantity: 2, condition: .nearMint, dateAdded: deckDate, printingID: "OP01-001_p1"))
        context.insert(OwnedCard(card: nami, quantity: 4, condition: .lightlyPlayed, dateAdded: deckDate))

        let deck = Deck(id: deckID, name: "Zoro Aggro", leaderID: "OP01-001", createdAt: deckDate)
        deck.art = ["OP01-001": "OP01-001_p1"]
        deck.artCopies = ["OP01-016_p1": 2]
        context.insert(deck)
        let entry = DeckEntry(cardID: "OP01-016", quantity: 4)
        context.insert(entry)
        entry.deck = deck
        context.insert(Deck(name: "Empty draft"))
        try context.save()
    }

    private func ownedSummary(_ context: ModelContext) throws -> Set<String> {
        Set(try context.fetch(FetchDescriptor<OwnedCard>()).map {
            "\($0.card?.id ?? "-")|\($0.printing)|\($0.condition.rawValue)|\($0.quantity)"
        })
    }

    /// Mirrors "loads today's saved data (unversioned v1) without losing anything".
    func testLoadsTodaysStoreWithoutLosingAnything() throws {
        try writeTodaysStore()

        let opened = PersistenceController.open(url: storeURL, now: now)
        XCTAssertNil(opened.recovery)
        let context = ModelContext(opened.container)

        XCTAssertEqual(try ownedSummary(context), [
            "OP01-001|OP01-001|Near Mint|1",
            "OP01-001|OP01-001_p1|Near Mint|2",
            "OP01-016|OP01-016|Lightly Played|4",
        ])
        XCTAssertEqual(try context.fetch(FetchDescriptor<Card>()).count, 2)

        let decks = try context.fetch(FetchDescriptor<Deck>())
        XCTAssertEqual(Set(decks.map(\.name)), ["Zoro Aggro", "Empty draft"])
        let zoro = try XCTUnwrap(decks.first { $0.id == deckID })
        XCTAssertEqual(zoro.leaderID, "OP01-001")
        XCTAssertEqual(zoro.counts, ["OP01-016": 4])
        XCTAssertEqual(zoro.art, ["OP01-001": "OP01-001_p1"])
        XCTAssertEqual(zoro.artCopies, ["OP01-016_p1": 2])
        XCTAssertEqual(zoro.createdAt, deckDate)
        XCTAssertNil(decks.first { $0.name == "Empty draft" }?.leaderID)
    }

    /// Mirrors "loads versioned data the same way": a store this version wrote reopens unchanged.
    func testReopensVersionedStore() throws {
        try writeTodaysStore()
        _ = PersistenceController.open(url: storeURL, now: now)

        let reopened = PersistenceController.open(url: storeURL, now: now)
        XCTAssertNil(reopened.recovery)
        XCTAssertEqual(try ownedSummary(ModelContext(reopened.container)).count, 3)
        XCTAssertEqual(try ModelContext(reopened.container).fetch(FetchDescriptor<Deck>()).count, 2)
    }

    /// Mirrors "starts empty on a first visit".
    func testStartsEmptyOnFirstLaunch() throws {
        let opened = PersistenceController.open(url: storeURL, now: now)
        XCTAssertNil(opened.recovery)
        XCTAssertEqual(try ModelContext(opened.container).fetch(FetchDescriptor<OwnedCard>()).count, 0)
    }

    /// Mirrors "keeps corrupt data aside instead of overwriting it, and reports it":
    /// an unopenable store doesn't crash the app, its files are moved aside (not
    /// deleted) and a fresh store opens.
    func testUnopenableStoreIsMovedAsideAndAFreshStoreOpens() throws {
        let garbage = Data(String(repeating: "this is not a SQLite database. ", count: 64).utf8)
        try garbage.write(to: storeURL)

        let opened = PersistenceController.open(url: storeURL, now: now)

        let recovery = try XCTUnwrap(opened.recovery)
        XCTAssertFalse(recovery.isTemporary)
        let movedStore = directory.appendingPathComponent("default.corrupt-2026-12-03T13-45-00-000Z.store")
        // SQLite may have left -wal/-shm files from the failed attempt: those move with the store.
        XCTAssertEqual(recovery.movedFiles.first?.lastPathComponent, movedStore.lastPathComponent)
        XCTAssertEqual(try Data(contentsOf: movedStore), garbage)
        XCTAssertTrue(recovery.message.contains("Nothing was deleted"))

        // The fresh store works and persists.
        let context = ModelContext(opened.container)
        let card = Card(id: "OP01-001", name: "Roronoa Zoro", setCode: "OP01", cardNumber: "OP01-001", rarity: "L")
        context.insert(card)
        context.insert(OwnedCard(card: card, quantity: 3))
        try context.save()
        let reopened = PersistenceController.open(url: storeURL, now: now)
        XCTAssertNil(reopened.recovery)
        XCTAssertEqual(try ModelContext(reopened.container).fetch(FetchDescriptor<OwnedCard>()).first?.quantity, 3)
        // The moved-aside files are still there.
        XCTAssertEqual(try Data(contentsOf: movedStore), garbage)
    }

    /// Same timestamp format as the website's `.corrupt-<time>` recovery keys.
    func testRecoveryFileNames() {
        XCTAssertEqual(PersistenceController.recoveryStamp(now), "2026-12-03T13-45-00-000Z")
        let url = URL(fileURLWithPath: "/data/default.store")
        XCTAssertEqual(PersistenceController.recoveryURL(for: url, suffix: "", stamp: "S").path, "/data/default.corrupt-S.store")
        XCTAssertEqual(PersistenceController.recoveryURL(for: url, suffix: "-shm", stamp: "S").path, "/data/default.corrupt-S.store-shm")
    }

    /// Mirrors "passes current-version data through unchanged": one schema, no stages yet.
    func testMigrationPlanStartsAtVersionOne() {
        XCTAssertEqual(CurrentSchema.versionIdentifier, Schema.Version(1, 0, 0))
        XCTAssertEqual(AppMigrationPlan.schemas.count, 1)
        XCTAssertTrue(AppMigrationPlan.stages.isEmpty)
    }
}
