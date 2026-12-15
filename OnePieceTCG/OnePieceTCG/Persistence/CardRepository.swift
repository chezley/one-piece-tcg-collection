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
    /// Raw (ungraded) copies of one printing of `card` (nil or `card.id` for the standard art).
    /// Card condition isn't tracked: copies saved in different conditions are added together.
    func ownedQuantity(of card: Card, printingID: String?) throws -> Int
    /// Printing ID -> copies of `card` (graded ones included), for printings that have any.
    func ownedQuantitiesByPrinting(of card: Card) throws -> [String: Int]
    /// Sets the raw copies of one printing of `card` (nil or `card.id` for the
    /// standard art); 0 or less removes them. Its raw entries become a single
    /// one; graded copies (slabs) are never touched.
    func setOwnedQuantity(_ quantity: Int, of card: Card, printingID: String?) throws

    /// Adds copies in one condition and printing, merging with an existing
    /// entry for both. The app no longer asks for a condition (new copies are
    /// Near Mint); backups restore the conditions they hold.
    @discardableResult
    func addOwnedCard(_ card: Card, quantity: Int, condition: CardCondition, printingID: String?) throws -> OwnedCard

    func updateOwnedCard(_ ownedCard: OwnedCard, quantity: Int) throws
    func removeOwnedCard(_ ownedCard: OwnedCard) throws

    // Graded copies (slabs), Grading.swift. Same as web/src/lib/grading.ts.

    /// Adds one graded copy of a printing. It joins an identical slab without a
    /// certification number; a slab whose certification number is already in
    /// the collection isn't added twice. Returns whether anything changed.
    @discardableResult
    func addGradedCopy(_ card: Card, grading: Grading, printingID: String?) throws -> Bool
    /// Changes a graded entry's grading. When it then matches another slab
    /// without a certification number, the two become one entry.
    func editGrading(_ entry: OwnedCard, to grading: Grading) throws
    /// Turns one raw copy of a printing into a graded one. Does nothing without a raw copy.
    @discardableResult
    func gradeRawCopy(_ card: Card, grading: Grading, printingID: String?) throws -> Bool
}

@MainActor
extension CardRepository {
    /// Adds `delta` copies of one printing (standard art when `printingID`
    /// is nil); a negative delta removes copies, stopping at none. Browse's
    /// -4 / +4 buttons use it. Same as `addOwnedCopies` in
    /// web/src/lib/collection.ts.
    func addOwnedCopies(_ delta: Int, of card: Card, printingID: String? = nil) throws {
        guard delta != 0 else { return }
        let current = try ownedQuantity(of: card, printingID: printingID)
        try setOwnedQuantity(max(0, current + delta), of: card, printingID: printingID)
    }
}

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

    func ownedQuantity(of card: Card, printingID: String?) throws -> Int {
        let printing = Self.normalized(printingID, card: card)
        return try ownedEntries(for: card).filter { !$0.isGraded && $0.printingID == printing }.reduce(0) { $0 + $1.quantity }
    }

    func ownedQuantitiesByPrinting(of card: Card) throws -> [String: Int] {
        try ownedEntries(for: card).reduce(into: [:]) { $0[$1.printingID ?? card.id, default: 0] += $1.quantity }
    }

    /// Like the website's `setOwnedQuantity`: the printing's entries (one per
    /// condition saved before conditions were dropped) merge into one Near Mint
    /// entry that keeps the most recent `dateAdded`, so the card doesn't jump
    /// around in "Recently added".
    func setOwnedQuantity(_ quantity: Int, of card: Card, printingID: String? = nil) throws {
        let printing = Self.normalized(printingID, card: card)
        let entries = try ownedEntries(for: card).filter { !$0.isGraded && $0.printingID == printing }
        guard quantity > 0 else {
            for entry in entries { modelContext.delete(entry) }
            try modelContext.save()
            return
        }
        if let keep = entries.max(by: { $0.dateAdded < $1.dateAdded }) {
            keep.quantity = quantity
            keep.condition = .nearMint
            for entry in entries where entry !== keep { modelContext.delete(entry) }
        } else {
            modelContext.insert(OwnedCard(card: card, quantity: quantity, condition: .nearMint, printingID: printing))
        }
        try modelContext.save()
    }

    @discardableResult
    func addOwnedCard(_ card: Card, quantity: Int = 1, condition: CardCondition = .nearMint,
                      printingID: String? = nil) throws -> OwnedCard {
        if let existing = try existingOwnedCard(for: card, condition: condition, printingID: printingID) {
            existing.quantity += quantity
            try modelContext.save()
            return existing
        }

        let ownedCard = OwnedCard(card: card, quantity: quantity, condition: condition,
                                  printingID: Self.normalized(printingID, card: card))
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

    /// Copies are tracked per (card, condition, printing), like the website:
    /// adding a Lightly Played copy must not bump a Near Mint entry, and an
    /// alternate art must not bump the standard art. Conditions are compared
    /// in memory because SwiftData predicates can't filter on enums.
    private func existingOwnedCard(for card: Card, condition: CardCondition, printingID: String?) throws -> OwnedCard? {
        let printing = Self.normalized(printingID, card: card)
        return try ownedEntries(for: card).first { !$0.isGraded && $0.condition == condition && $0.printingID == printing }
    }

    // MARK: Graded copies

    @discardableResult
    func addGradedCopy(_ card: Card, grading: Grading, printingID: String? = nil) throws -> Bool {
        guard let g = grading.normalized() else { return false }
        let printing = Self.normalized(printingID, card: card)
        if let same = try ownedEntries(for: card).first(where: { $0.printingID == printing && $0.grading?.key == g.key }) {
            if g.certNumber != nil { return false }
            same.quantity += 1
        } else {
            modelContext.insert(OwnedCard(card: card, quantity: 1, condition: .nearMint, printingID: printing, grading: g))
        }
        try modelContext.save()
        return true
    }

    func editGrading(_ entry: OwnedCard, to grading: Grading) throws {
        guard let g = grading.normalized(), let card = entry.card, entry.isGraded else { return }
        if entry.grading?.key == g.key {
            entry.grading = g
        } else if let target = try ownedEntries(for: card).first(where: {
            $0 !== entry && $0.printingID == entry.printingID && $0.grading?.key == g.key
        }) {
            if g.certNumber != nil { return } // that certification number is already in the collection
            target.quantity += entry.quantity
            modelContext.delete(entry)
        } else {
            entry.grading = g
        }
        try modelContext.save()
    }

    @discardableResult
    func gradeRawCopy(_ card: Card, grading: Grading, printingID: String? = nil) throws -> Bool {
        let printing = Self.normalized(printingID, card: card)
        let raw = try ownedEntries(for: card).filter { !$0.isGraded && $0.printingID == printing }
            .sorted { $0.dateAdded < $1.dateAdded }
        guard let from = raw.last, grading.normalized() != nil else { return false }
        guard try addGradedCopy(card, grading: grading, printingID: printing) else { return false }
        if from.quantity > 1 { from.quantity -= 1 } else { modelContext.delete(from) }
        try modelContext.save()
        return true
    }

    /// The stored form of a printing: nil for the standard art.
    private static func normalized(_ printingID: String?, card: Card) -> String? {
        printingID == card.id ? nil : printingID
    }
}
