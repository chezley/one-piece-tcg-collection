import Foundation

// Pure deck-building rules. Foundation-only on purpose: no SwiftUI/SwiftData,
// so this file can be compiled and unit-tested anywhere.

enum CardCategory: String, Codable, CaseIterable, Identifiable {
    case leader = "Leader"
    case character = "Character"
    case event = "Event"
    case stage = "Stage"

    var id: String { rawValue }

    /// Categories that may go in the 50-card main deck.
    static let mainDeck: [CardCategory] = [.character, .event, .stage]
}

/// The six card colors, in the order the official card list uses.
enum CardColor: String, CaseIterable, Identifiable {
    case red = "Red", green = "Green", blue = "Blue", purple = "Purple", black = "Black", yellow = "Yellow"
    var id: String { rawValue }
}

/// Minimal value snapshot of a card, enough to apply the rules.
struct DeckCard: Hashable {
    let id: String
    let category: CardCategory?
    let colors: [String]
}

enum DeckRuleViolation: Equatable, CustomStringConvertible {
    case noLeader
    case notALeader(String)
    case leaderInMainDeck(String)
    case notAMainDeckCard(String)
    case colorMismatch(String)
    case tooManyCopies(String, Int)
    case deckFull
    case wrongDeckSize(Int)

    var description: String {
        switch self {
        case .noLeader: return "Choose a Leader first."
        case .notALeader(let id): return "\(id) is not a Leader card."
        case .leaderInMainDeck(let id): return "\(id) is a Leader and can't go in the main deck."
        case .notAMainDeckCard(let id): return "\(id) can't be put in a deck."
        case .colorMismatch(let id): return "\(id) doesn't share a color with your Leader."
        case .tooManyCopies(let id, let max): return "You can run at most \(max) copies of \(id)."
        case .deckFull: return "Your deck already has \(DeckRules.mainDeckSize) cards."
        case .wrongDeckSize(let n): return "A deck needs exactly \(DeckRules.mainDeckSize) cards (plus the Leader); it has \(n)."
        }
    }
}

/// Official One Piece Card Game construction rules:
/// - exactly 1 Leader, plus a main deck of exactly 50 cards (51 with the Leader);
/// - the main deck holds Characters, Events and Stages only;
/// - every main-deck card must share at least one color with the Leader;
/// - at most 4 copies of any card number.
enum DeckRules {
    static let mainDeckSize = 50
    static let maxCopies = 4

    /// Whether `card` may appear in a deck led by `leader`, ignoring counts.
    static func isEligible(_ card: DeckCard, for leader: DeckCard) -> Bool {
        eligibilityViolation(card, for: leader) == nil
    }

    static func eligibilityViolation(_ card: DeckCard, for leader: DeckCard) -> DeckRuleViolation? {
        if card.category == .leader { return .leaderInMainDeck(card.id) }
        guard let category = card.category, CardCategory.mainDeck.contains(category) else {
            return .notAMainDeckCard(card.id)
        }
        if Set(card.colors).isDisjoint(with: leader.colors) { return .colorMismatch(card.id) }
        return nil
    }

    /// Why one more copy of `card` can't be added, or `nil` if it can.
    /// `counts` maps card ID to copies already in the main deck.
    static func additionViolation(adding card: DeckCard, to counts: [String: Int], leader: DeckCard?) -> DeckRuleViolation? {
        guard let leader else { return .noLeader }
        if let violation = eligibilityViolation(card, for: leader) { return violation }
        if counts[card.id, default: 0] >= maxCopies { return .tooManyCopies(card.id, maxCopies) }
        if totalCards(counts) >= mainDeckSize { return .deckFull }
        return nil
    }

    /// How many copies a bulk "+4" adds at once.
    static let bulkCopies = maxCopies

    /// How many of `wanted` copies of `card` can be added right now: as many
    /// as fit under the copy limit and the 50-card cap, or 0 when even one
    /// can't (then `additionViolation` says why). Mirrors `addableCopies` in
    /// web/src/lib/deckRules.ts.
    static func addableCopies(of card: DeckCard, to counts: [String: Int], leader: DeckCard?, wanted: Int = bulkCopies) -> Int {
        guard wanted > 0, additionViolation(adding: card, to: counts, leader: leader) == nil else { return 0 }
        return min(wanted, maxCopies - counts[card.id, default: 0], mainDeckSize - totalCards(counts))
    }

    static func totalCards(_ counts: [String: Int]) -> Int {
        counts.values.reduce(0, +)
    }

    /// Every rule a finished deck breaks; empty means tournament-legal
    /// (ban list aside).
    static func validate(leader: DeckCard?, cards: [DeckCard: Int]) -> [DeckRuleViolation] {
        guard let leader else { return [.noLeader] }
        var violations: [DeckRuleViolation] = []
        if leader.category != .leader { violations.append(.notALeader(leader.id)) }
        for (card, count) in cards.sorted(by: { $0.key.id < $1.key.id }) where count > 0 {
            if let violation = eligibilityViolation(card, for: leader) { violations.append(violation) }
            if count > maxCopies { violations.append(.tooManyCopies(card.id, maxCopies)) }
        }
        let total = cards.values.reduce(0, +)
        if total != mainDeckSize { violations.append(.wrongDeckSize(total)) }
        return violations
    }
}
