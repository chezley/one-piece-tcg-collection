import Foundation
import SwiftData

/// A user-built deck: one Leader plus a 50-card main deck.
/// Cards are referenced by catalog ID so decks survive catalog re-seeding.
@Model
final class Deck {
    @Attribute(.unique) var id: UUID
    var name: String
    var leaderID: String?
    var createdAt: Date
    var updatedAt: Date
    @Relationship(deleteRule: .cascade, inverse: \DeckEntry.deck)
    var entries: [DeckEntry] = []

    init(id: UUID = UUID(), name: String, leaderID: String? = nil, createdAt: Date = Date()) {
        self.id = id
        self.name = name
        self.leaderID = leaderID
        self.createdAt = createdAt
        self.updatedAt = createdAt
    }

    /// Card ID -> copies in the main deck.
    var counts: [String: Int] {
        entries.reduce(into: [:]) { $0[$1.cardID, default: 0] += $1.quantity }
    }

    var mainDeckCount: Int { entries.reduce(0) { $0 + $1.quantity } }
}

/// `quantity` copies of one card in a `Deck`'s main deck.
@Model
final class DeckEntry {
    var cardID: String
    var quantity: Int
    var deck: Deck?

    init(cardID: String, quantity: Int) {
        self.cardID = cardID
        self.quantity = quantity
    }
}
