import XCTest
import SwiftData
@testable import OnePieceTCG

/// The backup file must stay compatible with the website's (web/src/lib/backup.ts).
@MainActor
final class BackupTests: XCTestCase {
    private var container: ModelContainer!
    private var context: ModelContext!
    private var savedBinderDefaults: UserDefaults!
    private let binderSuite = "BackupTests-binder"

    override func setUpWithError() throws {
        // The binder's art picks live in UserDefaults: keep the tests' own.
        savedBinderDefaults = BinderArtStore.defaults
        BinderArtStore.defaults = try XCTUnwrap(UserDefaults(suiteName: binderSuite))
        BinderArtStore.removeAll()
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
        UserDefaults(suiteName: binderSuite)?.removePersistentDomain(forName: binderSuite)
        BinderArtStore.defaults = savedBinderDefaults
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

    /// Mirrors 'keeps the printing of alternate-art copies' in web/src/lib/backup.test.ts.
    func testKeepsThePrintingOfAlternateArtCopies() throws {
        let json = """
        {
          "app": "one-piece-tcg", "version": "1.0.0", "exportedAt": "2026-11-30T17:31:36.123Z", "decks": [],
          "collection": [
            { "cardId": "OP01-016", "condition": "Near Mint", "printing": "OP01-016_p1", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Damaged", "printing": "OP01-016", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Lightly Played", "printing": "OP01-025_p1", "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" },
            { "cardId": "OP01-016", "condition": "Heavily Played", "printing": null, "quantity": 1, "dateAdded": "2026-11-02T10:00:00.000Z" }
          ]
        }
        """
        try BackupService.restore(try BackupService.decode(Data(json.utf8)), into: context)
        let owned = try context.fetch(FetchDescriptor<OwnedCard>())
        XCTAssertEqual(Set(owned.map { "\($0.condition.rawValue)|\($0.printingID ?? "-")" }),
                       ["Near Mint|OP01-016_p1", "Damaged|-", "Lightly Played|-", "Heavily Played|-"])

        // Exported again, only the alternate art carries a printing.
        let exported = try BackupService.makeBackup(from: context, version: "1.0.0")
        XCTAssertEqual(exported.collection.compactMap(\.printing), ["OP01-016_p1"])
        XCTAssertEqual(try BackupService.decode(try BackupService.encode(exported)), exported)
    }

    func testRejectsOtherFiles() {
        XCTAssertThrowsError(try BackupService.decode(Data(#"{"app":"something-else","version":"1","exportedAt":"","collection":[],"decks":[]}"#.utf8)))
        XCTAssertThrowsError(try BackupService.decode(Data("not json".utf8)))
    }

    // Mirrors web/src/lib/backup.test.ts: an entry with the wrong shape rejects the whole file.

    /// `websiteBackup` with its first deck or collection entry patched; a nil value removes the key.
    private func patched(deck: [String: Any?] = [:], entry: [String: Any?] = [:]) throws -> Data {
        var root = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(websiteBackup.utf8)) as? [String: Any])
        func apply(_ patch: [String: Any?], to list: String) {
            guard !patch.isEmpty, var items = root[list] as? [[String: Any]] else { return }
            for (key, value) in patch { items[0][key] = value }
            root[list] = items
        }
        apply(deck, to: "decks")
        apply(entry, to: "collection")
        return try JSONSerialization.data(withJSONObject: root)
    }

    func testRejectsDecksWithTheWrongShape() throws {
        let patches: [[String: Any?]] = [
            ["cards": NSNull()],
            ["cards": ["OP01-016": "4"]],
            ["cards": ["OP01-016": 2.5]],
            ["name": 42],
            ["id": nil],
            ["leaderId": 7],
            ["art": ["OP01-001": 1]],
            ["updatedAt": NSNull()],
        ]
        for patch in patches {
            XCTAssertThrowsError(try BackupService.decode(try patched(deck: patch)), "\(patch)")
        }
    }

    func testRejectsCollectionEntriesWithTheWrongShape() throws {
        let patches: [[String: Any?]] = [["cardId": 1], ["quantity": "2"], ["quantity": 1.5], ["condition": NSNull()], ["dateAdded": nil]]
        for patch in patches {
            XCTAssertThrowsError(try BackupService.decode(try patched(entry: patch)), "\(patch)")
        }
    }

    func testAcceptsDecksWithoutALeaderOrAlternateArt() throws {
        let backup = try BackupService.decode(try patched(deck: ["leaderId": NSNull(), "art": nil]))
        XCTAssertNil(backup.decks.first?.leaderId)
        XCTAssertNil(backup.decks.first?.art)
        XCTAssertNil(backup.decks.first?.artCopies)
    }

    // Same cases as "keeps casual decks; anything else is a tournament deck" in web/src/lib/backup.test.ts.
    func testDeckFormatCasualIsKeptAnythingElseIsTournament() throws {
        for (value, expected) in [("casual", DeckFormat.casual), ("tournament", .tournament), ("something new", .tournament)] {
            try BackupService.restore(try BackupService.decode(try patched(deck: ["format": value])), into: context)
            let deck = try XCTUnwrap(context.fetch(FetchDescriptor<Deck>()).first)
            XCTAssertEqual(deck.format, expected, value)
            let exported = try BackupService.makeBackup(from: context, version: "1.0.0")
            XCTAssertEqual(exported.decks.first?.format, expected == .casual ? "casual" : nil, value)
        }
        try BackupService.restore(try BackupService.decode(Data(websiteBackup.utf8)), into: context)
        XCTAssertEqual(try XCTUnwrap(context.fetch(FetchDescriptor<Deck>()).first).format, .tournament)
        XCTAssertThrowsError(try BackupService.decode(try patched(deck: ["format": 1])))
    }

    func testKeepsMixedArts() throws {
        let artCopies: [String: Any] = ["OP01-016_p1": 1, "OP01-025": 1, "OP01-025_p1": 0, "NOT-A-CARD_p1": 2]
        let backup = try BackupService.decode(try patched(deck: ["artCopies": artCopies]))
        try BackupService.restore(backup, into: context)
        let deck = try XCTUnwrap(context.fetch(FetchDescriptor<Deck>()).first)
        // Only cards in the deck, and only real copies.
        XCTAssertEqual(deck.artCopies, ["OP01-016_p1": 1, "OP01-025": 1])

        let exported = try BackupService.makeBackup(from: context, version: "1.0.0")
        XCTAssertEqual(exported.decks.first?.artCopies, ["OP01-016_p1": 1, "OP01-025": 1])
        XCTAssertEqual(try BackupService.decode(try BackupService.encode(exported)), exported)
        XCTAssertThrowsError(try BackupService.decode(try patched(deck: ["artCopies": ["OP01-016_p1": "1"]])))
    }

    /// Mirrors web/src/lib/backup.test.ts: the binder's art picks travel in the backup.
    func testKeepsTheBinderArtDroppingPicksThatAreNotAnAltArtOfTheirCard() throws {
        XCTAssertNil(try BackupService.decode(Data(websiteBackup.utf8)).binderArt)
        func withBinderArt(_ value: Any) throws -> Data {
            var root = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(websiteBackup.utf8)) as? [String: Any])
            root["binderArt"] = value
            return try JSONSerialization.data(withJSONObject: root)
        }
        let backup = try BackupService.decode(try withBinderArt(
            ["OP01-016": "OP01-016_p1", "OP01-025": "OP01-025", "OP01-001": "OP01-002_p1"]))
        XCTAssertEqual(backup.binderArt, ["OP01-016": "OP01-016_p1"])
        XCTAssertNil(try BackupService.decode(try withBinderArt(NSNull())).binderArt)
        XCTAssertNil(try BackupService.decode(try withBinderArt([String: String]())).binderArt)
        XCTAssertThrowsError(try BackupService.decode(try withBinderArt(["OP01-016": 1])))
        XCTAssertThrowsError(try BackupService.decode(try withBinderArt(["OP01-016_p1"])))

        try BackupService.restore(backup, into: context)
        XCTAssertEqual(BinderArtStore.art, ["OP01-016": "OP01-016_p1"])
        let exported = try BackupService.makeBackup(from: context, version: "1.0.0")
        XCTAssertEqual(exported.binderArt, ["OP01-016": "OP01-016_p1"])
        XCTAssertEqual(try BackupService.decode(try BackupService.encode(exported)), exported)

        // Restoring a backup without picks clears them; so does deleting everything.
        try BackupService.restore(try BackupService.decode(Data(websiteBackup.utf8)), into: context)
        XCTAssertEqual(BinderArtStore.art, [:])
        XCTAssertNil(try BackupService.makeBackup(from: context, version: "1.0.0").binderArt)
        BinderArtStore.art = ["OP01-016": "OP01-016_p1"]
        try BackupService.deleteAll(in: context)
        XCTAssertEqual(BinderArtStore.art, [:])
    }

    /// Mirrors web/src/lib/backup.test.ts: logged games travel in the backup.
    func testKeepsLoggedGamesAndFailsTheFileWhenOneHasTheWrongShape() throws {
        let suite = "BackupTests-games"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let gameLog = GameLogStore(defaults: defaults)
        let game: [String: Any] = ["id": "g1", "date": "2026-12-01", "leaderId": "OP01-001", "opponentId": "OP02-001",
                                   "won": true, "wentFirst": true, "venue": "optcgsim", "loggedAt": "2026-12-01T10:00:00.000Z"]
        func withGames(_ value: Any) throws -> Data {
            var root = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(websiteBackup.utf8)) as? [String: Any])
            root["games"] = value
            return try JSONSerialization.data(withJSONObject: root)
        }
        XCTAssertNil(try BackupService.decode(Data(websiteBackup.utf8)).games)
        var second = game
        second["id"] = "g2"
        second["venue"] = "worlds"
        second["note"] = " close "
        let backup = try BackupService.decode(try withGames([game, second]))
        XCTAssertEqual(backup.games?.map(\.id), ["g1", "g2"])
        XCTAssertEqual(backup.games?[1].venue, "other")
        XCTAssertEqual(backup.games?[1].note, "close")
        XCTAssertEqual(try BackupService.decode(try BackupService.encode(backup)), backup)
        XCTAssertNil(try BackupService.decode(try withGames(NSNull())).games)
        XCTAssertNil(try BackupService.decode(try withGames([Any]())).games)
        var wrong = game
        wrong["won"] = 1
        XCTAssertThrowsError(try BackupService.decode(try withGames([wrong])))
        XCTAssertThrowsError(try BackupService.decode(try withGames(["g1": game])))

        // Restoring replaces the games; exporting writes them; deleting everything clears them.
        try BackupService.restore(backup, into: context, gameLog: gameLog)
        XCTAssertEqual(gameLog.games.map(\.id), ["g1", "g2"])
        XCTAssertEqual(try BackupService.makeBackup(from: context, version: "1.0.0", games: gameLog.games).games, backup.games)
        try BackupService.deleteAll(in: context, gameLog: gameLog)
        XCTAssertEqual(gameLog.games, [])
        XCTAssertNil(try BackupService.makeBackup(from: context, version: "1.0.0", games: gameLog.games).games)
    }

    func testDeleteAllKeepsTheCatalog() throws {
        try BackupService.restore(try BackupService.decode(Data(websiteBackup.utf8)), into: context)
        try BackupService.deleteAll(in: context)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<OwnedCard>()), 0)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Deck>()), 0)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Card>()), 3)
    }
}
