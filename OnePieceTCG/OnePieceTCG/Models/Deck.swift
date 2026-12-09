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
    /// Alternate art chosen per card: base card ID (Leader or main deck) ->
    /// print ID (`OP01-001_p1`). Cards not listed use the standard art.
    /// Same as `Deck.art` on the website.
    var art: [String: String] = [:]
    /// Copies played in an art other than the card's main art (`art`, else the
    /// standard art): printing ID (`OP17-040_p2`, or the standard art's card
    /// ID) -> copies. The main art takes the rest; see `Printings.split`.
    /// Same as `Deck.artCopies` on the website.
    var artCopies: [String: Int] = [:]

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

    /// The printing this deck uses for `card`: the player's pick, else the standard art.
    func printing(of card: Card) -> String {
        Printings.chosen(in: art, id: card.id, variants: card.variants)
    }

    /// Copies of `card` this deck plays: 1 for its Leader, else its main-deck copies.
    func copies(of card: Card) -> Int {
        card.id == leaderID ? 1 : counts[card.id, default: 0]
    }

    /// How this deck's copies of `card` split across its arts ("2× Standard, 1× TR, 1× SP").
    func artSplit(of card: Card) -> [ArtCopies] {
        Printings.split(art: art, artCopies: artCopies, id: card.id, variants: card.variants, count: copies(of: card))
    }

    /// Whether one copy of `card` can move from its main art to `printing` (delta 1) or back (-1).
    func canStepArt(_ printing: String, delta: Int, for card: Card) -> Bool {
        Printings.canStep(art: art, artCopies: artCopies, id: card.id, variants: card.variants,
                          count: copies(of: card), printing: printing, delta: delta)
    }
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

// MARK: - Format (Tournament / Casual)

/// Each deck's format (the Decks tab it's in), kept in UserDefaults by deck ID
/// rather than in the SwiftData store, so adding it needs no store migration.
/// Only casual decks are listed: every other deck, including those saved
/// before formats existed, is a tournament deck. Backups carry the format
/// (`Backup.DeckEntryDTO.format`), like the website's `Deck.format`.
enum DeckFormatStore {
    static let key = "casualDeckIDs"
    static var defaults: UserDefaults = .standard

    private static var casualIDs: Set<String> {
        get { Set(defaults.stringArray(forKey: key) ?? []) }
        set { defaults.set(newValue.sorted(), forKey: key) }
    }

    static func format(of deckID: UUID) -> DeckFormat {
        casualIDs.contains(deckID.uuidString) ? .casual : .tournament
    }

    static func set(_ format: DeckFormat, for deckID: UUID) {
        var ids = casualIDs
        if format == .casual { ids.insert(deckID.uuidString) } else { ids.remove(deckID.uuidString) }
        casualIDs = ids
    }

    /// Forgets every deck's format (all decks deleted).
    static func removeAll() {
        defaults.removeObject(forKey: key)
    }
}

extension Deck {
    /// Competitive (follows the ban list) or Casual (for fun). See `DeckFormatStore`.
    var format: DeckFormat {
        get { DeckFormatStore.format(of: id) }
        set { DeckFormatStore.set(newValue, for: id) }
    }
}
