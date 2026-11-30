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
    func rename(_ deck: Deck, to name: String) throws
    /// Changing the Leader drops main-deck cards that no longer match its colors.
    func setLeader(_ leader: Card, for deck: Deck) throws
    func addCopy(of card: Card, to deck: Deck) throws
    func removeCopy(of card: Card, from deck: Deck) throws
    /// Picks the art (printing) the deck uses for `card` (its Leader or a main-deck card).
    func setArt(_ printingID: String, for card: Card, in deck: Deck) throws
    func deleteDeck(_ deck: Deck) throws
    /// Owned copies per card ID across all conditions (for Quick buy's "only cards I don't own").
    func ownedCopies() throws -> [String: Int]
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
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func addCopy(of card: Card, to deck: Deck) throws {
        let leader = try deck.leaderID.flatMap { try self.card(withID: $0) }
        if let violation = DeckRules.additionViolation(adding: card.deckCard, to: deck.counts, leader: leader?.deckCard) {
            throw DeckRepositoryError.rule(violation)
        }
        if let entry = deck.entries.first(where: { $0.cardID == card.id }) {
            entry.quantity += 1
        } else {
            let entry = DeckEntry(cardID: card.id, quantity: 1)
            modelContext.insert(entry)
            deck.entries.append(entry)
        }
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func removeCopy(of card: Card, from deck: Deck) throws {
        guard let entry = deck.entries.first(where: { $0.cardID == card.id }) else { return }
        if entry.quantity > 1 {
            entry.quantity -= 1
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
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func ownedCopies() throws -> [String: Int] {
        try modelContext.fetch(FetchDescriptor<OwnedCard>()).reduce(into: [:]) { totals, owned in
            if let id = owned.card?.id { totals[id, default: 0] += owned.quantity }
        }
    }

    func deleteDeck(_ deck: Deck) throws {
        modelContext.delete(deck)
        try modelContext.save()
    }
}
