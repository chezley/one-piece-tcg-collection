import Foundation

// The official ban list: cards no deck may include, and pairs of cards that
// can't be in the same deck. Port of web/src/lib/banList.ts — change them
// together (banList.test.ts checks every card number here matches the web).
//
// Source: https://en.onepiece-cardgame.com/rules/restriction/ (Bandai). Bans
// cover every printing of a card (alternate arts included); decks store the
// base card number, so a plain number check is enough.

enum BanViolation: Equatable {
    case banned(String)
    case bannedPair(String, String)
}

enum BanList {
    /// When the current list took effect (YYYY-MM-DD).
    static let effective = "2026-11-27"

    /// Where players can read the official list.
    static let url = "https://en.onepiece-cardgame.com/rules/restriction/"

    /// Cards that can't be included in any deck, by card number.
    static let bannedCards: [String: String] = [
        "OP03-040": "Nami",
        "OP06-047": "Charlotte Pudding",
        "OP06-086": "Gecko Moria",
        "OP06-116": "Reject",
        "OP14-020": "Dracule Mihawk",
        "ST10-001": "Trafalgar Law",
    ]

    /// Pairs of cards that can't be included in the same deck (either may be the Leader).
    static let bannedPairs: [(String, String)] = [
        ("EB04-058", "OP07-115"),
        ("OP11-040", "OP11-067"),
        ("OP11-040", "OP08-069"),
        ("EB05-001", "OP13-001"),
        ("EB05-001", "OP01-002"),
    ]

    static func isBanned(_ id: String) -> Bool { bannedCards[id] != nil }

    /// `names` maps card numbers to names for the message; falls back to the bare number.
    static func describe(_ violation: BanViolation, names: (String) -> String? = { _ in nil }) -> String {
        func label(_ id: String) -> String {
            guard let name = names(id) ?? bannedCards[id] else { return id }
            return "\(name) (\(id))"
        }
        switch violation {
        case .banned(let id):
            return "\(label(id)) is banned and can't be played in official events."
        case .bannedPair(let a, let b):
            return "\(label(a)) and \(label(b)) are banned together and can't be in the same deck."
        }
    }

    /// Every ban the deck breaks: banned cards first (Leader, then cards by
    /// number), then banned pairs in list order. `cardIDs` are the main deck's
    /// card numbers (copies don't matter).
    static func violations(leaderID: String?, cardIDs: [String]) -> [BanViolation] {
        var inDeck = Set(cardIDs)
        if let leaderID { inDeck.insert(leaderID) }
        let banned = inDeck.filter(isBanned).sorted { a, b in
            if a == leaderID { return true }
            if b == leaderID { return false }
            return a < b
        }.map(BanViolation.banned)
        let pairs = bannedPairs.filter { inDeck.contains($0.0) && inDeck.contains($0.1) }.map { BanViolation.bannedPair($0.0, $0.1) }
        return banned + pairs
    }

    /// The bans that adding `cardID` to the deck (or making it the Leader)
    /// would newly break: what to warn about as it is added. Empty when it
    /// breaks none, or only ones already broken.
    static func bansAdded(by cardID: String, leaderID: String?, cardIDs: [String]) -> [BanViolation] {
        var inDeck = Set(cardIDs)
        if let leaderID { inDeck.insert(leaderID) }
        if inDeck.contains(cardID) { return [] }
        var result: [BanViolation] = []
        if isBanned(cardID) { result.append(.banned(cardID)) }
        for (a, b) in bannedPairs where (a == cardID && inDeck.contains(b)) || (b == cardID && inDeck.contains(a)) {
            result.append(.bannedPair(a, b))
        }
        return result
    }
}
