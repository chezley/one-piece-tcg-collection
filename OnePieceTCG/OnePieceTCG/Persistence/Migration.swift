// Versioned schema and migration plan for the app's SwiftData store, so the
// user's collection and decks survive every update. The website does the
// same for its saved data in web/src/state/migrate.ts: change them together.
//
// - Today's store (built before versioning, from the same models) opens as
//   SchemaV1 unchanged; MigrationTests checks that with a store written the
//   way older versions wrote it.
// - When a model changes: copy the current models into a new `SchemaV2`
//   enum, add it to `AppMigrationPlan.schemas`, add a `MigrationStage`
//   (lightweight or custom) to `stages`, point `CurrentSchema` at it, and
//   bump SCHEMA_VERSION in migrate.ts if the website's format changes too.
//   Keep the version-1 tests passing.
// - A store that still won't open is moved aside, never deleted
//   (PersistenceController.open), like the website's `.corrupt-<time>` copies.

import Foundation
import SwiftData

/// Version 1: the models as they shipped before the schema was versioned
/// (up to app 4.7.0). Frozen copies of their stored properties: never change
/// them, or stores written by those versions stop opening.
enum SchemaV1: VersionedSchema {
    static let versionIdentifier = Schema.Version(1, 0, 0)

    static var models: [any PersistentModel.Type] {
        [Card.self, CardSet.self, OwnedCard.self, Deck.self, DeckEntry.self]
    }

    @Model
    final class Card {
        @Attribute(.unique) var id: String
        var name: String
        var setCode: String
        var cardNumber: String
        var rarity: String
        var cost: Int?
        var power: Int?
        var attribute: String?
        var type: String?
        var imageURL: String?
        var colorsRaw: String = ""
        var life: Int?
        var counter: Int?
        var traitsRaw: String = ""
        var effect: String?
        var trigger: String?
        var variantsRaw: String = ""
        var productsRaw: String = ""
        var variantRaritiesRaw: String = ""
        var reprintSetsRaw: String = ""

        init(id: String, name: String, setCode: String, cardNumber: String, rarity: String, variantsRaw: String = "") {
            self.id = id
            self.name = name
            self.setCode = setCode
            self.cardNumber = cardNumber
            self.rarity = rarity
            self.cost = nil
            self.power = nil
            self.attribute = nil
            self.type = nil
            self.imageURL = nil
            self.life = nil
            self.counter = nil
            self.effect = nil
            self.trigger = nil
            self.variantsRaw = variantsRaw
        }
    }

    @Model
    final class CardSet {
        @Attribute(.unique) var code: String
        var name: String
        var releaseDate: Date?

        init(code: String, name: String, releaseDate: Date? = nil) {
            self.code = code
            self.name = name
            self.releaseDate = releaseDate
        }
    }

    @Model
    final class OwnedCard {
        var card: Card?
        var quantity: Int
        var condition: CardCondition
        var dateAdded: Date
        var printingID: String?

        init(card: Card, quantity: Int, condition: CardCondition, dateAdded: Date, printingID: String? = nil) {
            self.card = card
            self.quantity = quantity
            self.condition = condition
            self.dateAdded = dateAdded
            self.printingID = printingID
        }
    }

    @Model
    final class Deck {
        @Attribute(.unique) var id: UUID
        var name: String
        var leaderID: String?
        var createdAt: Date
        var updatedAt: Date
        @Relationship(deleteRule: .cascade, inverse: \DeckEntry.deck)
        var entries: [DeckEntry] = []
        var art: [String: String] = [:]
        var artCopies: [String: Int] = [:]

        init(id: UUID = UUID(), name: String, leaderID: String? = nil, createdAt: Date = Date()) {
            self.id = id
            self.name = name
            self.leaderID = leaderID
            self.createdAt = createdAt
            self.updatedAt = createdAt
        }
    }

    @Model
    final class DeckEntry {
        var cardID: String
        var quantity: Int
        var deck: Deck?

        init(cardID: String, quantity: Int) {
            self.cardID = cardID
            self.quantity = quantity
            self.deck = nil
        }
    }
}

/// Version 2 (app 5.0.0): `OwnedCard` gained the grading of graded copies
/// (slabs, Grading.swift). Optional fields, so a lightweight migration.
enum SchemaV2: VersionedSchema {
    static let versionIdentifier = Schema.Version(2, 0, 0)

    static var models: [any PersistentModel.Type] {
        [Card.self, CardSet.self, OwnedCard.self, Deck.self, DeckEntry.self]
    }
}

/// The schema this version of the app reads and writes.
typealias CurrentSchema = SchemaV2

/// How older stores are brought up to `CurrentSchema`.
enum AppMigrationPlan: SchemaMigrationPlan {
    static var schemas: [any VersionedSchema.Type] { [SchemaV1.self, SchemaV2.self] }
    static var stages: [MigrationStage] {
        [.lightweight(fromVersion: SchemaV1.self, toVersion: SchemaV2.self)]
    }
}

/// What happened when the saved store couldn't be opened at launch.
struct StoreRecovery: Equatable {
    /// The store's files, moved aside (renamed, never deleted) so the data can still be recovered.
    let movedFiles: [URL]
    /// True when even a fresh store couldn't be created, so this session's changes aren't saved.
    let isTemporary: Bool
    /// The error the store failed to open with, for support.
    let reason: String

    /// Same wording as the website's notice (web/src/App.tsx `RecoveryNotice`).
    var message: String {
        var text = "We couldn't read your saved collection and decks, so the app started empty. "
        if movedFiles.isEmpty {
            text += "Nothing was deleted: your saved data was left where it was."
        } else {
            text += "Nothing was deleted: the original is kept on this device. Share it and keep it safe, or send it to us so we can help restore it."
        }
        if isTemporary { text += " Changes won't be saved until the app is restarted." }
        return text
    }
}

extension PersistenceController {
    /// A timestamp for file names: ISO 8601 UTC with `:` and `.` replaced by `-`
    /// (`2026-12-03T13-45-00-000Z`), the same as the website's recovery keys.
    static func recoveryStamp(_ date: Date) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        formatter.timeZone = TimeZone(identifier: "UTC")
        return formatter.string(from: date)
            .replacingOccurrences(of: ":", with: "-")
            .replacingOccurrences(of: ".", with: "-")
    }

    /// Where one of the store's files is moved: `default.store-wal` ->
    /// `default.corrupt-<stamp>.store-wal`. The store and its `-wal`/`-shm`
    /// files keep matching names, so the moved store can still be opened.
    static func recoveryURL(for storeURL: URL, suffix: String, stamp: String) -> URL {
        let base = storeURL.deletingPathExtension().lastPathComponent
        let ext = storeURL.pathExtension.isEmpty ? "" : ".\(storeURL.pathExtension)"
        return storeURL.deletingLastPathComponent()
            .appendingPathComponent("\(base).corrupt-\(stamp)\(ext)\(suffix)")
    }

    /// The SQLite files that make up a store.
    static let storeFileSuffixes = ["", "-wal", "-shm"]

    /// Renames the store's files aside; returns the new locations. Never deletes anything.
    static func moveStoreAside(at storeURL: URL, now: Date) -> [URL] {
        let fileManager = FileManager.default
        let stamp = recoveryStamp(now)
        var moved: [URL] = []
        for suffix in storeFileSuffixes {
            let source = URL(fileURLWithPath: storeURL.path + suffix)
            guard fileManager.fileExists(atPath: source.path) else { continue }
            let destination = recoveryURL(for: storeURL, suffix: suffix, stamp: stamp)
            do {
                try fileManager.moveItem(at: source, to: destination)
                moved.append(destination)
            } catch {
                // Left in place: the fresh store then can't open there either,
                // and the app falls back to a temporary in-memory store.
            }
        }
        return moved
    }
}
