import Foundation
import SwiftData

enum DeckRepositoryError: Error, Equatable {
    case cardNotFound(String)
    case rule(DeckRuleViolation)
}

/// Repository API for decks. Every mutation enforces `DeckRules`, so a
/// deck can never hold more than 50 main-deck cards, more than 4 copies of
/// a card, a card outside the Leader's colors, or a Leader in the main deck.
protocol DeckRepository {
    func fetchDecks() throws -> [Deck]
    func fetchLeaders() throws -> [Card]
    func card(withID id: String) throws -> Card?
    /// Characters/Events/Stages sharing a color with `leader`.
    func eligibleCards(for leader: Card) throws -> [Card]

    @discardableResult
    func createDeck(name: String, leader: Card) throws -> Deck
    /// Saves a new deck holding `cards` (card ID -> copies), e.g. a tournament
    /// list from `Tournaments.deckImport`. Cards are added through the deck
    /// rules, so anything unknown or illegal is left out.
    @discardableResult
    func importDeck(name: String, leader: Card, cards: [String: Int]) throws -> Deck
    func rename(_ deck: Deck, to name: String) throws
    /// Changing the Leader drops main-deck cards that no longer match its colors.
    func setLeader(_ leader: Card, for deck: Deck) throws
    /// Adds up to `count` copies, as many as the rules allow; throws only
    /// when not even one can be added.
    func addCopies(_ count: Int, of card: Card, to deck: Deck) throws
    /// Removes up to `count` copies.
    func removeCopies(_ count: Int, of card: Card, from deck: Deck) throws
    /// Picks the art (printing) the deck uses for every copy of `card` (its Leader or a main-deck card).
    func setArt(_ printingID: String, for card: Card, in deck: Deck) throws
    /// Moves one copy of `card` from its main art to `printingID` (delta 1) or back (-1), to mix arts.
    func stepArt(_ printingID: String, delta: Int, for card: Card, in deck: Deck) throws
    func deleteDeck(_ deck: Deck) throws
    /// Owned copies per printing ID (the card ID for the standard art) across
    /// all conditions (for Quick buy's "only cards I don't own").
    func ownedCopies() throws -> [String: Int]
}

extension DeckRepository {
    func addCopy(of card: Card, to deck: Deck) throws { try addCopies(1, of: card, to: deck) }
    func removeCopy(of card: Card, from deck: Deck) throws { try removeCopies(1, of: card, from: deck) }
}

final class SwiftDataDeckRepository: DeckRepository {
    private let modelContext: ModelContext

    init(modelContext: ModelContext) {
        self.modelContext = modelContext
    }

    func fetchDecks() throws -> [Deck] {
        try modelContext.fetch(FetchDescriptor<Deck>(sortBy: [SortDescriptor(\.updatedAt, order: .reverse), SortDescriptor(\.name)]))
    }

    func fetchLeaders() throws -> [Card] {
        let leader = CardCategory.leader.rawValue
        let descriptor = FetchDescriptor<Card>(
            predicate: #Predicate { $0.type == leader },
            sortBy: [SortDescriptor(\.id)]
        )
        return try modelContext.fetch(descriptor)
    }

    func card(withID id: String) throws -> Card? {
        var descriptor = FetchDescriptor<Card>(predicate: #Predicate { $0.id == id })
        descriptor.fetchLimit = 1
        return try modelContext.fetch(descriptor).first
    }

    func eligibleCards(for leader: Card) throws -> [Card] {
        let leaderCard = leader.deckCard
        let character = CardCategory.character.rawValue
        let event = CardCategory.event.rawValue
        let stage = CardCategory.stage.rawValue
        let descriptor = FetchDescriptor<Card>(
            predicate: #Predicate { $0.type == character || $0.type == event || $0.type == stage },
            sortBy: [SortDescriptor(\.id)]
        )
        return try modelContext.fetch(descriptor).filter { DeckRules.isEligible($0.deckCard, for: leaderCard) }
    }

    @discardableResult
    func createDeck(name: String, leader: Card) throws -> Deck {
        guard leader.isLeader else { throw DeckRepositoryError.rule(.notALeader(leader.id)) }
        let deck = Deck(name: name, leaderID: leader.id)
        modelContext.insert(deck)
        try modelContext.save()
        return deck
    }

    @discardableResult
    func importDeck(name: String, leader: Card, cards: [String: Int]) throws -> Deck {
        let deck = try createDeck(name: name, leader: leader)
        for id in cards.keys.sorted() {
            guard let count = cards[id], count > 0, let card = try card(withID: id) else { continue }
            try? addCopies(count, of: card, to: deck)
        }
        return deck
    }

    func rename(_ deck: Deck, to name: String) throws {
        deck.name = name
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func setLeader(_ leader: Card, for deck: Deck) throws {
        guard leader.isLeader else { throw DeckRepositoryError.rule(.notALeader(leader.id)) }
        deck.leaderID = leader.id
        let leaderCard = leader.deckCard
        for entry in deck.entries {
            let stillEligible = try card(withID: entry.cardID).map { DeckRules.isEligible($0.deckCard, for: leaderCard) } ?? false
            if !stillEligible {
                deck.entries.removeAll { $0 === entry }
                modelContext.delete(entry)
            }
        }
        // Keep art choices only for cards still in the deck.
        let kept = Set(deck.entries.map(\.cardID))
        deck.art = deck.art.filter { kept.contains($0.key) }
        deck.artCopies = deck.artCopies.filter { kept.contains(Printings.baseID(of: $0.key)) }
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func addCopies(_ count: Int, of card: Card, to deck: Deck) throws {
        guard count > 0 else { return }
        let leader = try deck.leaderID.flatMap { try self.card(withID: $0) }
        if let violation = DeckRules.additionViolation(adding: card.deckCard, to: deck.counts, leader: leader?.deckCard) {
            throw DeckRepositoryError.rule(violation)
        }
        let added = DeckRules.addableCopies(of: card.deckCard, to: deck.counts, leader: leader?.deckCard, wanted: count)
        if let entry = deck.entries.first(where: { $0.cardID == card.id }) {
            entry.quantity += added
        } else {
            let entry = DeckEntry(cardID: card.id, quantity: added)
            modelContext.insert(entry)
            deck.entries.append(entry)
        }
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func removeCopies(_ count: Int, of card: Card, from deck: Deck) throws {
        guard count > 0, let entry = deck.entries.first(where: { $0.cardID == card.id }) else { return }
        if entry.quantity > count {
            entry.quantity -= count
        } else {
            deck.entries.removeAll { $0 === entry }
            modelContext.delete(entry)
        }
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func setArt(_ printingID: String, for card: Card, in deck: Deck) throws {
        guard card.printings.contains(printingID) else { return }
        deck.art = Printings.setting(deck.art, cardID: card.id, to: printingID)
        deck.artCopies = Printings.removingCopies(deck.artCopies, cardID: card.id)
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func stepArt(_ printingID: String, delta: Int, for card: Card, in deck: Deck) throws {
        let next = Printings.stepped(art: deck.art, artCopies: deck.artCopies, id: card.id, variants: card.variants,
                                     count: deck.copies(of: card), printing: printingID, delta: delta)
        guard next != deck.artCopies else { return }
        deck.artCopies = next
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func ownedCopies() throws -> [String: Int] {
        try modelContext.fetch(FetchDescriptor<OwnedCard>()).reduce(into: [:]) { totals, owned in
            if let id = owned.card?.id { totals[owned.printingID ?? id, default: 0] += owned.quantity }
        }
    }

    func deleteDeck(_ deck: Deck) throws {
        modelContext.delete(deck)
        try modelContext.save()
    }
}
