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
    /// Card text; read for "any number of this card" (see `DeckRules.copyLimit`)
    /// and a Leader's deckbuilding rules (`DeckRules.leaderRules`).
    var effect: String? = nil
    /// Read for a Leader's cost rules ("you cannot include cards with a cost of 5 or more").
    var cost: Int? = nil
    /// Types ("East Blue", "Straw Hat Crew"); read for a Leader's type rules.
    var traits: [String] = []
}

/// A deckbuilding rule printed on a Leader. Same as `LeaderRule` in web/src/lib/deckRules.ts.
enum LeaderRule: Equatable {
    /// No `category` cards (any card when nil) with a cost of `cost` or more (`orMore`) or less.
    case cost(category: CardCategory?, cost: Int, orMore: Bool)
    /// Only cards of this type ({East Blue}).
    case onlyType(String)

    /// "no cards with a cost of 5 or more", "only {East Blue} type cards".
    var description: String {
        switch self {
        case .onlyType(let type):
            return "only {\(type)} type cards"
        case .cost(let category, let cost, let orMore):
            let what = category.map { "\($0.rawValue)s" } ?? "cards"
            return "no \(what) with a cost of \(cost) or \(orMore ? "more" : "less")"
        }
    }
}

enum DeckRuleViolation: Equatable, CustomStringConvertible {
    case noLeader
    case notALeader(String)
    case leaderInMainDeck(String)
    case notAMainDeckCard(String)
    case colorMismatch(String)
    case leaderRule(String, LeaderRule)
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
        case .leaderRule(let id, let rule): return "\(id) isn't allowed by your Leader: \(rule.description)."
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
/// - at most 4 copies of any card number, except cards whose text says "you
///   may have any number of this card in your deck" (Pacifista, Biscuit Warrior…);
/// - deckbuilding rules printed on the Leader ("Under the rules of this game,
///   you can only include {East Blue} type cards in your deck", see `leaderRules`).
enum DeckRules {
    static let mainDeckSize = 50
    static let maxCopies = 4

    /// Whether the card's text lifts the 4-copy limit ("you may have any number of this card in your deck").
    static func allowsAnyNumber(_ card: DeckCard) -> Bool {
        card.effect?.range(of: "any number of this card in your deck", options: .caseInsensitive) != nil
    }

    /// Most copies of `card` a deck may run: 4, or the whole main deck for "any number" cards.
    static func copyLimit(_ card: DeckCard) -> Int {
        allowsAnyNumber(card) ? mainDeckSize : maxCopies
    }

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
        if let rule = brokenLeaderRule(card, leader: leader) { return .leaderRule(card.id, rule) }
        return nil
    }

    // MARK: Leader rules (port of `leaderRules` in web/src/lib/deckRules.ts)

    private static let categoryWords: [String: CardCategory?] = [
        "cards": nil, "characters": .character, "events": .event, "stages": .stage,
    ]

    /// The deckbuilding rules in a Leader's text ("Under the rules of this
    /// game, you cannot include Events with a cost of 2 or more in your deck"),
    /// e.g. P-117 Nami, OP12-001 Silvers Rayleigh and OP13-079 Imu. Read from
    /// the text, so new Leaders with the same wording are covered too.
    static func leaderRules(_ leader: DeckCard) -> [LeaderRule] {
        let text = leader.effect ?? ""
        var rules: [LeaderRule] = []
        for m in matches(#"cannot include (cards|characters|events|stages) with a cost of (\d+) or (more|less)"#, in: text) {
            guard let category = categoryWords[m[0].lowercased()], let cost = Int(m[1]) else { continue }
            rules.append(.cost(category: category, cost: cost, orMore: m[2].lowercased() == "more"))
        }
        for m in matches(#"can only include \{([^}]+)\} type cards"#, in: text) {
            rules.append(.onlyType(m[0]))
        }
        return rules
    }

    /// The first rule of the Leader's that `card` breaks, or nil.
    static func brokenLeaderRule(_ card: DeckCard, leader: DeckCard) -> LeaderRule? {
        for rule in leaderRules(leader) {
            switch rule {
            case .onlyType(let type):
                if !card.traits.contains(type) { return rule }
            case .cost(let category, let cost, let orMore):
                guard category == nil || card.category == category, let cardCost = card.cost else { continue }
                if orMore ? cardCost >= cost : cardCost <= cost { return rule }
            }
        }
        return nil
    }

    /// The capture groups of every case-insensitive match of `pattern` in `text`.
    private static func matches(_ pattern: String, in text: String) -> [[String]] {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: .caseInsensitive) else { return [] }
        let range = NSRange(text.startIndex..., in: text)
        return regex.matches(in: text, range: range).map { match in
            (1..<match.numberOfRanges).map { i in
                Range(match.range(at: i), in: text).map { String(text[$0]) } ?? ""
            }
        }
    }

    /// Why one more copy of `card` can't be added, or `nil` if it can.
    /// `counts` maps card ID to copies already in the main deck.
    static func additionViolation(adding card: DeckCard, to counts: [String: Int], leader: DeckCard?) -> DeckRuleViolation? {
        guard let leader else { return .noLeader }
        if let violation = eligibilityViolation(card, for: leader) { return violation }
        if counts[card.id, default: 0] >= copyLimit(card) { return .tooManyCopies(card.id, copyLimit(card)) }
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
        return min(wanted, copyLimit(card) - counts[card.id, default: 0], mainDeckSize - totalCards(counts))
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
            if count > copyLimit(card) { violations.append(.tooManyCopies(card.id, copyLimit(card))) }
        }
        let total = cards.values.reduce(0, +)
        if total != mainDeckSize { violations.append(.wrongDeckSize(total)) }
        return violations
    }
}
