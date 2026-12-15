import Foundation

// Deck names are unique (owner request, 2026-12-15, with ticket #191): a new deck named after
// its Leader, or an imported one, gets " (2)", " (3)"… when the name is taken; renaming to a
// name another deck has is refused. Names compare without case and extra spaces.
// Port of web/src/lib/deckNames.ts ↔ android/.../domain/DeckNames.kt. Change them together;
// DeckNamesTests.swift mirrors deckNames.test.ts and DeckNamesTest.kt.
//
// Decks that already share a name (saved before this rule, or synced from two devices) keep it
// until one is renamed. Foundation only.

enum DeckNames {
    /// A deck as far as names go: its ID and name.
    struct Named: Equatable {
        let id: String
        let name: String
    }

    /// Spaces trimmed and runs of spaces made one.
    static func clean(_ name: String) -> String {
        name.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    private static func key(_ name: String) -> String { clean(name).lowercased() }

    /// Whether another deck (not `exceptId`) already has this name.
    static func isTaken(_ decks: [Named], _ name: String, exceptId: String? = nil) -> Bool {
        let k = key(name)
        return decks.contains { $0.id != exceptId && key($0.name) == k }
    }

    /// `name`, or the first of "name (2)", "name (3)"… no deck has yet.
    static func unique(_ decks: [Named], _ name: String) -> String {
        let cleaned = clean(name)
        let base = cleaned.isEmpty ? "Deck" : cleaned
        if !isTaken(decks, base) { return base }
        var n = 2
        while isTaken(decks, "\(base) (\(n))") { n += 1 }
        return "\(base) (\(n))"
    }

    /// Why a deck can't be given this name (nil: it can).
    static func error(_ decks: [Named], _ name: String, exceptId: String? = nil) -> String? {
        let cleaned = clean(name)
        if cleaned.isEmpty { return "Give the deck a name." }
        if isTaken(decks, cleaned, exceptId: exceptId) { return "You already have a deck called “\(cleaned)”. Pick another name." }
        return nil
    }
}

extension Deck {
    var named: DeckNames.Named { DeckNames.Named(id: id.uuidString, name: name) }
}
