import Foundation
import SwiftData

enum DeckRepositoryError: Error, Equatable, LocalizedError {
    case cardNotFound(String)
    case rule(DeckRuleViolation)
    /// A tournament deck refused a banned card, Leader or pair (see `BanList.refusal`).
    case banned(BanViolation)
    /// The deck can't become a tournament deck: it breaks the ban list.
    case breaksBanList(String)
    /// The name is empty or another deck has it (`DeckNames.error`).
    case name(String)

    var errorDescription: String? {
        switch self {
        case .cardNotFound(let id): return "\(id) isn't in the card list."
        case .rule(let violation): return violation.description
        case .banned(let violation): return BanList.describeRefusal(violation)
        case .breaksBanList(let message): return message
        case .name(let message): return message
        }
    }
}

/// Repository API for decks. Every mutation enforces `DeckRules`, so a
/// deck can never hold more than 50 main-deck cards, more than 4 copies of
/// a card, a card outside the Leader's colors, or a Leader in the main deck.
/// In a tournament deck, mutations also enforce the ban list (`BanList.refusal`).
protocol DeckRepository {
    func fetchDecks() throws -> [Deck]
    func fetchLeaders() throws -> [Card]
    func card(withID id: String) throws -> Card?
    /// Characters/Events/Stages sharing a color with `leader` and allowed by its deckbuilding rules.
    func eligibleCards(for leader: Card) throws -> [Card]

    /// Throws `.banned` for a banned Leader in a tournament deck. A taken name gets " (2)", " (3)"… (`DeckNames.unique`).
    @discardableResult
    func createDeck(name: String, leader: Card, format: DeckFormat) throws -> Deck
    /// Saves a new deck holding `cards` (card ID -> copies), e.g. a tournament
    /// list from `Tournaments.deckImport`. Cards are added through the deck
    /// rules, so anything unknown or illegal is left out.
    /// `format` is the Decks tab chosen for it; `nil` picks one: a tournament
    /// deck unless the list breaks the ban list (`BanList.importFormat`), so
    /// nothing banned is dropped. Throws `.breaksBanList` when a list that
    /// breaks the ban list is imported as a tournament deck.
    @discardableResult
    func importDeck(name: String, leader: Card, cards: [String: Int], format: DeckFormat?) throws -> Deck
    /// Moves the deck to the other Decks tab. Throws `.breaksBanList` when a
    /// deck that breaks the ban list would become a tournament deck.
    func setFormat(_ format: DeckFormat, for deck: Deck) throws
    /// Throws `.name` when the name is empty or another deck has it (names are unique, `DeckNames`).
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
    /// Puts the deck's cards and arts back as they were (deck builder undo / redo, `DeckUndo`).
    /// Not checked against the rules: it only restores what the deck held before.
    func restore(cards: [String: Int], art: [String: String], artCopies: [String: Int], in deck: Deck) throws
    func deleteDeck(_ deck: Deck) throws
    /// Owned copies per printing ID (the card ID for the standard art) across
    /// all conditions (for Quick buy's "only cards I don't own").
    func ownedCopies() throws -> [String: Int]
}

extension DeckRepository {
    /// Imports into the Decks tab the list fits (`BanList.importFormat`).
    @discardableResult
    func importDeck(name: String, leader: Card, cards: [String: Int]) throws -> Deck {
        try importDeck(name: name, leader: leader, cards: cards, format: nil)
    }

    @discardableResult
    func createDeck(name: String, leader: Card) throws -> Deck { try createDeck(name: name, leader: leader, format: .tournament) }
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
    func createDeck(name: String, leader: Card, format: DeckFormat) throws -> Deck {
        guard leader.isLeader else { throw DeckRepositoryError.rule(.notALeader(leader.id)) }
        if let banned = BanList.refusal(format: format, adding: leader.id, leaderID: nil, cardIDs: []) {
            throw DeckRepositoryError.banned(banned)
        }
        let deck = Deck(name: DeckNames.unique(try fetchDecks().map(\.named), name), leaderID: leader.id)
        modelContext.insert(deck)
        try modelContext.save()
        deck.format = format
        return deck
    }

    @discardableResult
    func importDeck(name: String, leader: Card, cards: [String: Int], format chosen: DeckFormat?) throws -> Deck {
        let cardIDs = cards.filter { $0.value > 0 }.map(\.key)
        if let chosen, let refusal = BanList.importRefusal(as: chosen, leaderID: leader.id, cardIDs: cardIDs) {
            throw DeckRepositoryError.breaksBanList(refusal)
        }
        let format = chosen ?? BanList.importFormat(leaderID: leader.id, cardIDs: cardIDs)
        let deck = try createDeck(name: name, leader: leader, format: format)
        for id in cards.keys.sorted() {
            guard let count = cards[id], count > 0, let card = try card(withID: id) else { continue }
            try? addCopies(count, of: card, to: deck)
        }
        return deck
    }

    func rename(_ deck: Deck, to name: String) throws {
        if let problem = DeckNames.error(try fetchDecks().map(\.named), name, exceptId: deck.id.uuidString) {
            throw DeckRepositoryError.name(problem)
        }
        deck.name = DeckNames.clean(name)
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func setFormat(_ format: DeckFormat, for deck: Deck) throws {
        if let refusal = BanList.formatChangeRefusal(to: format, leaderID: deck.leaderID, cardIDs: Array(deck.counts.keys)) {
            throw DeckRepositoryError.breaksBanList(refusal)
        }
        deck.format = format
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func setLeader(_ leader: Card, for deck: Deck) throws {
        guard leader.isLeader else { throw DeckRepositoryError.rule(.notALeader(leader.id)) }
        let leaderCard = leader.deckCard
        // A tournament deck refuses a Leader that is banned, or banned together with a card it keeps.
        let keptIDs = try deck.entries.map(\.cardID).filter { id in
            try card(withID: id).map { DeckRules.isEligible($0.deckCard, for: leaderCard) } ?? false
        }
        if let banned = BanList.refusal(format: deck.format, adding: leader.id, leaderID: nil, cardIDs: keptIDs) {
            throw DeckRepositoryError.banned(banned)
        }
        deck.leaderID = leader.id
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
        if let banned = BanList.refusal(format: deck.format, adding: card.id, leaderID: deck.leaderID, cardIDs: Array(deck.counts.keys)) {
            throw DeckRepositoryError.banned(banned)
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

    func restore(cards: [String: Int], art: [String: String], artCopies: [String: Int], in deck: Deck) throws {
        for entry in deck.entries {
            if let count = cards[entry.cardID], count > 0 {
                entry.quantity = count
            } else {
                deck.entries.removeAll { $0 === entry }
                modelContext.delete(entry)
            }
        }
        let existing = Set(deck.entries.map(\.cardID))
        for (id, count) in cards.sorted(by: { $0.key < $1.key }) where count > 0 && !existing.contains(id) {
            let entry = DeckEntry(cardID: id, quantity: count)
            modelContext.insert(entry)
            deck.entries.append(entry)
        }
        deck.art = art
        deck.artCopies = artCopies
        deck.updatedAt = Date()
        try modelContext.save()
    }

    func ownedCopies() throws -> [String: Int] {
        try modelContext.fetch(FetchDescriptor<OwnedCard>()).reduce(into: [:]) { totals, owned in
            if let id = owned.card?.id { totals[owned.printingID ?? id, default: 0] += owned.quantity }
        }
    }

    func deleteDeck(_ deck: Deck) throws {
        DeckFormatStore.set(.tournament, for: deck.id) // forget it
        modelContext.delete(deck)
        try modelContext.save()
    }
}
