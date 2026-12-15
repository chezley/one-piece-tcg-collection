import Foundation
import SwiftData

/// The backup file shared with the website (Settings → Export / Import
/// backup): the same JSON, so a backup made on one platform restores on the
/// other. Matches `Backup` in `web/src/lib/backup.ts` — change them
/// together. Dates are ISO 8601 strings, card conditions their display names.
struct Backup: Codable, Equatable {
    /// Kept from before the app was renamed LogPoseDeck: older backups, and older app versions
    /// reading new ones, rely on it. Never change it.
    static let appID = "one-piece-tcg"

    var app: String = Backup.appID
    var version: String
    var exportedAt: String
    var collection: [OwnedEntry]
    var decks: [DeckEntryDTO]
    /// The art picked for each card's binder pocket (`BinderArtStore`): card ID
    /// -> printing ID. Optional: left out when empty, and absent in backups
    /// from before the binder. Older versions of the apps ignore it.
    var binderArt: [String: String]? = nil
    /// Games logged in My games (`GameLogStore`). Optional: left out when empty, and absent in
    /// backups from before the game log. Older versions of the apps ignore it.
    var games: [LoggedGame]? = nil

    struct OwnedEntry: Codable, Equatable {
        var cardId: String
        var condition: String
        var quantity: Int
        var dateAdded: String
        /// Printing ID of alternate-art copies (`OP01-001_p1`); absent for the
        /// standard art and in backups made before printings were tracked.
        var printing: String?
        /// Set for a graded copy (a slab), Grading.swift. Older app versions ignore it.
        var grading: Grading? = nil
    }

    struct DeckEntryDTO: Codable, Equatable {
        var id: String
        var name: String
        var leaderId: String?
        /// Card ID -> copies in the main deck.
        var cards: [String: Int]
        /// Card ID -> chosen alternate-art print ID. Optional, like on the website.
        var art: [String: String]?
        /// Printing ID -> copies played in an art other than the card's main
        /// art. Optional, like on the website.
        var artCopies: [String: Int]?
        /// "casual" for a Casual deck; absent (or anything else) means a
        /// Competitive deck (`DeckFormat.tournament`). Optional, like `Deck.format` on the website.
        var format: String?
        var createdAt: String
        var updatedAt: String
    }
}

enum BackupError: Error, LocalizedError {
    case notABackup

    var errorDescription: String? { "That file isn't a \(Legal.appName) backup." }
}

enum BackupService {
    struct RestoreResult: Equatable {
        var collectionEntries: Int
        var decks: Int
        /// Owned entries and deck cards whose card isn't in this app's catalog.
        var skippedCards: Int
    }

    // MARK: Dates (same format as JavaScript's toISOString)

    private static func formatter(fractional: Bool) -> ISO8601DateFormatter {
        let f = ISO8601DateFormatter()
        f.formatOptions = fractional ? [.withInternetDateTime, .withFractionalSeconds] : [.withInternetDateTime]
        return f
    }

    static func string(from date: Date) -> String { formatter(fractional: true).string(from: date) }

    static func date(from string: String) -> Date? {
        formatter(fractional: true).date(from: string) ?? formatter(fractional: false).date(from: string)
    }

    // MARK: Export

    static func makeBackup(from context: ModelContext, version: String, now: Date = Date(),
                           games: [LoggedGame] = GameLogStore.shared.games) throws -> Backup {
        let owned = try context.fetch(FetchDescriptor<OwnedCard>(sortBy: [SortDescriptor(\.dateAdded)]))
        let decks = try context.fetch(FetchDescriptor<Deck>(sortBy: [SortDescriptor(\.createdAt)]))
        return Backup(
            version: version,
            exportedAt: string(from: now),
            collection: owned.compactMap { entry in
                guard let card = entry.card else { return nil }
                return Backup.OwnedEntry(cardId: card.id, condition: entry.condition.rawValue,
                                         quantity: entry.quantity, dateAdded: string(from: entry.dateAdded),
                                         printing: entry.printingID, grading: entry.grading)
            },
            decks: decks.map { deck in
                Backup.DeckEntryDTO(id: deck.id.uuidString.lowercased(), name: deck.name, leaderId: deck.leaderID,
                                    cards: deck.counts, art: deck.art.isEmpty ? nil : deck.art,
                                    artCopies: deck.artCopies.isEmpty ? nil : deck.artCopies,
                                    format: deck.format == .casual ? DeckFormat.casual.rawValue : nil,
                                    createdAt: string(from: deck.createdAt), updatedAt: string(from: deck.updatedAt))
            },
            binderArt: BinderArtStore.art.isEmpty ? nil : BinderArtStore.art,
            games: games.isEmpty ? nil : games
        )
    }

    static func encode(_ backup: Backup) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(backup)
    }

    static func decode(_ data: Data) throws -> Backup {
        guard var backup = try? JSONDecoder().decode(Backup.self, from: data), backup.app == Backup.appID else {
            throw BackupError.notABackup
        }
        // Like the website: picks that aren't an alt art of their card are dropped.
        let art = Binder.validArt(backup.binderArt ?? [:])
        backup.binderArt = art.isEmpty ? nil : art
        // Like the website: a grading that isn't valid fails the whole file.
        for (i, entry) in backup.collection.enumerated() where entry.grading != nil {
            guard let g = entry.grading?.normalized() else { throw BackupError.notABackup }
            backup.collection[i].grading = g
        }
        // Like the website: a game with the wrong shape fails the whole file.
        if let games = backup.games {
            guard let valid = GameLog.validated(games) else { throw BackupError.notABackup }
            backup.games = valid.isEmpty ? nil : valid
        }
        return backup
    }

    // MARK: Restore

    /// Deletes the whole collection, every deck, the binder's art picks and the logged games. The catalog is untouched.
    static func deleteAll(in context: ModelContext, gameLog: GameLogStore = .shared) throws {
        for entry in try context.fetch(FetchDescriptor<OwnedCard>()) { context.delete(entry) }
        for deck in try context.fetch(FetchDescriptor<Deck>()) { context.delete(deck) } // cascades to its entries
        try context.save()
        DeckFormatStore.removeAll()
        BinderArtStore.removeAll()
        gameLog.replace([])
    }

    /// Replaces the collection and decks with the backup's. Cards that aren't
    /// in the catalog are skipped (and counted). The old data is deleted and
    /// saved first: restoring this app's own backup re-inserts decks with the
    /// same unique IDs, which must not collide with the rows being replaced.
    @discardableResult
    static func restore(_ backup: Backup, into context: ModelContext, gameLog: GameLogStore = .shared) throws -> RestoreResult {
        let cards = Dictionary(try context.fetch(FetchDescriptor<Card>()).map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        try deleteAll(in: context, gameLog: gameLog)

        var skipped = 0
        // One entry per (card, condition, printing, grading), like CardRepository.addOwnedCard.
        var merged: [String: OwnedCard] = [:]
        for item in backup.collection where item.quantity > 0 {
            guard let card = cards[item.cardId], let condition = CardCondition(rawValue: item.condition) else {
                skipped += 1
                continue
            }
            // Only an alternate printing of this card counts; anything else is the standard art.
            let printing = item.printing.flatMap { $0 != card.id && Printings.baseID(of: $0) == card.id ? $0 : nil }
            let key = "\(card.id)|\(condition.rawValue)|\(printing ?? "")|\(item.grading?.key ?? "")"
            if let existing = merged[key] {
                existing.quantity += item.quantity
            } else {
                let owned = OwnedCard(card: card, quantity: item.quantity, condition: condition,
                                      dateAdded: date(from: item.dateAdded) ?? Date(), printingID: printing,
                                      grading: item.grading)
                context.insert(owned)
                merged[key] = owned
            }
        }

        for dto in backup.decks {
            // Website deck IDs are UUIDs except in very old browsers; give those a new one.
            skipped += insertDeck(dto, id: UUID(uuidString: dto.id) ?? UUID(), cards: cards, into: context)
        }

        BinderArtStore.art = Binder.validArt(backup.binderArt ?? [:])
        gameLog.replace(backup.games ?? [])
        try context.save()
        return RestoreResult(collectionEntries: merged.count, decks: backup.decks.count, skippedCards: skipped)
    }

    /// Inserts one deck from a backup (or a synced document, `SyncService`): cards that aren't in
    /// the catalog are left out, and so are art choices for cards the deck doesn't play.
    /// Returns how many cards were left out. Doesn't save.
    @discardableResult
    static func insertDeck(_ dto: Backup.DeckEntryDTO, id: UUID, cards: [String: Card], into context: ModelContext) -> Int {
        var skipped = 0
        let created = date(from: dto.createdAt) ?? Date()
        let deck = Deck(id: id, name: dto.name,
                        leaderID: dto.leaderId.flatMap { cards[$0] != nil ? $0 : nil }, createdAt: created)
        context.insert(deck)
        for (cardID, count) in dto.cards.sorted(by: { $0.key < $1.key }) where count > 0 {
            guard cards[cardID] != nil else { skipped += 1; continue }
            let entry = DeckEntry(cardID: cardID, quantity: count)
            context.insert(entry)
            deck.entries.append(entry)
        }
        deck.art = (dto.art ?? [:]).filter { cardID, _ in cardID == deck.leaderID || deck.counts[cardID] != nil }
        deck.artCopies = (dto.artCopies ?? [:]).filter { printing, copies in
            let cardID = Printings.baseID(of: printing)
            return copies > 0 && (cardID == deck.leaderID || deck.counts[cardID] != nil)
        }
        deck.updatedAt = date(from: dto.updatedAt) ?? created
        deck.format = dto.format == DeckFormat.casual.rawValue ? .casual : .tournament
        return skipped
    }
}
