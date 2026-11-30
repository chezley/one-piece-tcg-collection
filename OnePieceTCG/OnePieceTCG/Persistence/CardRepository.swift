import Foundation
import SwiftData

/// Repository API for cards and owned cards. UI code depends on this
/// protocol, never on SwiftData directly, so the persistence framework can
/// be swapped without touching views.
///
/// `@MainActor`-isolated because `ModelContext` is confined to the
/// thread/queue it was created on and is not safe for concurrent access
/// (see Apple's SwiftData docs). Pinning the whole repository to the main
/// actor means the compiler enforces that constraint at every call site,
/// rather than relying on callers to serialize access themselves.
@MainActor
protocol CardRepository {
    func fetchAllCards() throws -> [Card]
    func fetchCards(inSet setCode: String) throws -> [Card]
    func card(withID id: String) throws -> Card?
    func cardSet(code: String) throws -> CardSet?
    func fetchSets() throws -> [CardSet]
    func fetchOwnedCards() throws -> [OwnedCard]
    /// Copies of `card` owned in each condition (conditions with none are left out).
    func ownedQuantities(of card: Card) throws -> [CardCondition: Int]
    /// Sets the copies of `card` in one condition; 0 or less removes that entry.
    func setOwnedQuantity(_ quantity: Int, of card: Card, condition: CardCondition) throws

    @discardableResult
    func addOwnedCard(_ card: Card, quantity: Int, condition: CardCondition) throws -> OwnedCard

    func updateOwnedCard(_ ownedCard: OwnedCard, quantity: Int) throws
    func removeOwnedCard(_ ownedCard: OwnedCard) throws
}

@MainActor
final class SwiftDataCardRepository: CardRepository {
    private let modelContext: ModelContext

    init(modelContext: ModelContext) {
        self.modelContext = modelContext
    }

    func fetchAllCards() throws -> [Card] {
        try modelContext.fetch(FetchDescriptor<Card>(sortBy: [SortDescriptor(\.name)]))
    }

    func fetchCards(inSet setCode: String) throws -> [Card] {
        let descriptor = FetchDescriptor<Card>(
            predicate: #Predicate { $0.setCode == setCode },
            sortBy: [SortDescriptor(\.cardNumber)]
        )
        return try modelContext.fetch(descriptor)
    }

    func card(withID id: String) throws -> Card? {
        var descriptor = FetchDescriptor<Card>(predicate: #Predicate { $0.id == id })
        descriptor.fetchLimit = 1
        return try modelContext.fetch(descriptor).first
    }

    func cardSet(code: String) throws -> CardSet? {
        var descriptor = FetchDescriptor<CardSet>(predicate: #Predicate { $0.code == code })
        descriptor.fetchLimit = 1
        return try modelContext.fetch(descriptor).first
    }

    func fetchSets() throws -> [CardSet] {
        try modelContext.fetch(FetchDescriptor<CardSet>(sortBy: [SortDescriptor(\.code)]))
    }

    func fetchOwnedCards() throws -> [OwnedCard] {
        try modelContext.fetch(FetchDescriptor<OwnedCard>(sortBy: [SortDescriptor(\.dateAdded)]))
    }

    func ownedQuantities(of card: Card) throws -> [CardCondition: Int] {
        try ownedEntries(for: card).reduce(into: [:]) { $0[$1.condition, default: 0] += $1.quantity }
    }

    func setOwnedQuantity(_ quantity: Int, of card: Card, condition: CardCondition) throws {
        if let existing = try existingOwnedCard(for: card, condition: condition) {
            try updateOwnedCard(existing, quantity: quantity)
        } else if quantity > 0 {
            try addOwnedCard(card, quantity: quantity, condition: condition)
        }
    }

    @discardableResult
    func addOwnedCard(_ card: Card, quantity: Int = 1, condition: CardCondition = .nearMint) throws -> OwnedCard {
        if let existing = try existingOwnedCard(for: card, condition: condition) {
            existing.quantity += quantity
            try modelContext.save()
            return existing
        }

        let ownedCard = OwnedCard(card: card, quantity: quantity, condition: condition)
        modelContext.insert(ownedCard)
        try modelContext.save()
        return ownedCard
    }

    func updateOwnedCard(_ ownedCard: OwnedCard, quantity: Int) throws {
        guard quantity > 0 else {
            try removeOwnedCard(ownedCard)
            return
        }
        ownedCard.quantity = quantity
        try modelContext.save()
    }

    func removeOwnedCard(_ ownedCard: OwnedCard) throws {
        modelContext.delete(ownedCard)
        try modelContext.save()
    }

    private func ownedEntries(for card: Card) throws -> [OwnedCard] {
        let cardID = card.id
        let descriptor = FetchDescriptor<OwnedCard>(
            predicate: #Predicate { $0.card?.id == cardID }
        )
        return try modelContext.fetch(descriptor)
    }

    /// Copies are tracked per (card, condition), like the website: adding a
    /// Lightly Played copy must not bump a Near Mint entry. Conditions are
    /// compared in memory because SwiftData predicates can't filter on enums.
    private func existingOwnedCard(for card: Card, condition: CardCondition) throws -> OwnedCard? {
        try ownedEntries(for: card).first { $0.condition == condition }
    }
}
