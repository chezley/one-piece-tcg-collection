import Foundation

/// Collection completion stats for the Stats tab. Port of `collectionStats`
/// in the website's `web/src/lib/stats.ts` — change them together.
struct CollectionStats: Equatable {
    struct Completion: Equatable {
        var total = 0
        var collected = 0

        var fraction: Double { total > 0 ? Double(collected) / Double(total) : 0 }
    }

    var bySet: [String: Completion] = [:]
    var byColor: [String: Completion] = [:]
    var byCategory: [String: Completion] = [:]
    var byRarity: [String: Completion] = [:]
    /// Distinct cards owned (any condition).
    var unique = 0
    /// Total copies owned.
    var copies = 0
    /// Whole-number percent of the catalog owned.
    var completion = 0

    /// `owned`: card ID -> copies owned across conditions.
    init(cards: [Card], owned: [String: Int]) {
        for card in cards {
            let has = owned[card.id, default: 0] > 0
            func count(_ key: String, in groups: inout [String: Completion]) {
                groups[key, default: Completion()].total += 1
                if has { groups[key, default: Completion()].collected += 1 }
            }
            count(card.setCode, in: &bySet)
            for color in card.colors { count(color, in: &byColor) }
            count(card.type ?? "", in: &byCategory)
            count(card.rarity, in: &byRarity)
        }
        unique = owned.values.filter { $0 > 0 }.count
        copies = owned.values.reduce(0, +)
        completion = cards.isEmpty ? 0 : Int((Double(unique) / Double(cards.count) * 100).rounded())
    }
}
