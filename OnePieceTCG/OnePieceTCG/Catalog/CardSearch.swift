import Foundation

/// Browse filters. Port of `CardFilters` / `filterCards` in the website's
/// `web/src/lib/search.ts` — change them together.
struct CardFilters: Equatable {
    var query = ""
    var setCode: String?
    var color: String?
    var category: String?
    /// Rarities to show; empty means all.
    var rarities: [String] = []
    /// Exact play cost (Leaders: life); 10 means "10 or more".
    var cost: Int?
    var ownedOnly = false

    /// Filters set besides the search text (for the "Filters (n)" badge).
    var activeCount: Int {
        [setCode, color, category].compactMap { $0 }.count + (rarities.isEmpty ? 0 : 1) + (cost == nil ? 0 : 1) + (ownedOnly ? 1 : 0)
    }

    /// Clears every filter but keeps the search text.
    mutating func clear() {
        self = CardFilters(query: query)
    }
}

enum CardSearch {
    /// Rarities in display order (labels: `Card.rarityLabels`).
    static let rarityOrder = ["L", "C", "UC", "R", "SR", "SEC", "SP CARD", "TR", "P"]
    /// Cost / life choices; the last one means "10 or more".
    static let costs = Array(0...10)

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
        if let set = f.setCode, card.setCode != set { return false }
        if let color = f.color, !card.colors.contains(color) { return false }
        if let category = f.category, card.type != category { return false }
        if !matchesRarities(card.rarity, f.rarities) { return false }
        if let wanted = f.cost {
            let cost = card.cost ?? card.life
            if wanted >= 10 ? (cost ?? -1) < 10 : cost != wanted { return false }
        }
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
