import Foundation

/// Browse filters. Port of `CardFilters` / `filterCards` in the website's
/// `web/src/lib/search.ts` (Android: `domain/CardSearch.kt`) — change them together.
struct CardFilters: Equatable {
    var query = ""
    /// Set codes to show; empty means all.
    var setCodes: [String] = []
    /// Colours to show (a multi-colour card matches any of them); empty means all.
    var colors: [String] = []
    /// Categories (Leader, Character…) to show; empty means all.
    var categories: [String] = []
    /// Rarities to show; empty means all.
    var rarities: [String] = []
    /// Lowest play cost (Leaders: life) to show; nil means no lower limit.
    var costMin: Int?
    /// Highest play cost (Leaders: life) to show; nil means no upper limit.
    var costMax: Int?
    var ownedOnly = false

    /// Filters set besides the search text (for the "Filters (n)" badge); each list and the cost range count once.
    var activeCount: Int {
        [setCodes, colors, categories, rarities].filter { !$0.isEmpty }.count
            + (costMin == nil && costMax == nil ? 0 : 1) + (ownedOnly ? 1 : 0)
    }

    /// Clears every filter but keeps the search text.
    mutating func clear() {
        self = CardFilters(query: query)
    }
}

enum CardSearch {
    /// Rarities in display order (labels: `Card.rarityLabels`).
    static let rarityOrder = ["L", "C", "UC", "R", "SR", "SEC", "SP CARD", "TR", "P"]
    /// Adds the value if it isn't picked, removes it if it is.
    static func toggleValue(_ values: [String], _ value: String) -> [String] {
        values.contains(value) ? values.filter { $0 != value } : values + [value]
    }

    /// Reads a cost / life text field: a whole number from 0 to 99, or nil for
    /// empty or anything else (negative, decimals, letters), meaning "no limit".
    static func parseCostBound(_ text: String) -> Int? {
        let t = text.trimmingCharacters(in: .whitespaces)
        guard (1...2).contains(t.count), t.allSatisfy({ $0.isASCII && $0.isNumber }) else { return nil }
        return Int(t)
    }

    /// True when the cost (Leaders: life) is in the range; a min above the max is read the other way round.
    static func matchesCost(_ cost: Int?, min: Int?, max: Int?) -> Bool {
        if min == nil && max == nil { return true }
        guard let cost else { return false }
        var lo = min, hi = max
        if let a = min, let b = max { lo = Swift.min(a, b); hi = Swift.max(a, b) }
        return (lo.map { cost >= $0 } ?? true) && (hi.map { cost <= $0 } ?? true)
    }

    /// Matches name, card number, traits and effect text (case-insensitive).
    static func matchesQuery(_ card: Card, _ query: String) -> Bool {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        if q.isEmpty { return true }
        return card.name.lowercased().contains(q)
            || card.id.lowercased().contains(q)
            || card.traits.contains { $0.lowercased().contains(q) }
            || (card.effect ?? "").lowercased().contains(q)
    }

    /// True when no rarity is picked, or the card's rarity is one of them.
    static func matchesRarities(_ rarity: String, _ rarities: [String]) -> Bool {
        rarities.isEmpty || rarities.contains(rarity)
    }

    /// Adds the rarity if it isn't picked, removes it if it is (kept in display order).
    static func toggleRarity(_ rarities: [String], _ rarity: String) -> [String] {
        sortRarities(rarities.contains(rarity) ? rarities.filter { $0 != rarity } : rarities + [rarity])
    }

    /// Sorts rarity codes into display order; unknown codes go last, alphabetically.
    static func sortRarities(_ rarities: [String]) -> [String] {
        func rank(_ r: String) -> Int { rarityOrder.firstIndex(of: r) ?? rarityOrder.count }
        return rarities.sorted { rank($0) != rank($1) ? rank($0) < rank($1) : $0 < $1 }
    }

    /// The rarities that occur in these cards, in display order.
    static func raritiesIn(_ cards: [Card]) -> [String] {
        sortRarities(Array(Set(cards.map(\.rarity))))
    }

    static func matches(_ card: Card, _ f: CardFilters, owned: [String: Int] = [:]) -> Bool {
        if !f.setCodes.isEmpty, !f.setCodes.contains(card.setCode) { return false }
        if !f.colors.isEmpty, !card.colors.contains(where: { f.colors.contains($0) }) { return false }
        if !f.categories.isEmpty, !f.categories.contains(card.type ?? "") { return false }
        if !matchesRarities(card.rarity, f.rarities) { return false }
        if !matchesCost(card.cost ?? card.life, min: f.costMin, max: f.costMax) { return false }
        if f.ownedOnly, owned[card.id, default: 0] == 0 { return false }
        return matchesQuery(card, f.query)
    }

    static func filter(_ cards: [Card], _ f: CardFilters, owned: [String: Int] = [:]) -> [Card] {
        cards.filter { matches($0, f, owned: owned) }
    }

    /// Catalog order, same as the website: by set code, then card number.
    static func catalogOrder(_ cards: [Card]) -> [Card] {
        cards.sorted { $0.setCode != $1.setCode ? $0.setCode < $1.setCode : $0.id < $1.id }
    }
}
