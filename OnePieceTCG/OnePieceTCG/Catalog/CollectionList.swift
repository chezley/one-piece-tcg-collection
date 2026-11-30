import Foundation

/// How the Collection tab orders owned entries.
enum CollectionSort: String, CaseIterable, Identifiable {
    case recent, number, name

    var id: String { rawValue }

    var title: String {
        switch self {
        case .recent: "Recently added"
        case .number: "Card number"
        case .name: "Name"
        }
    }
}

/// The Collection tab's rows. Port of `collectionRows` in the website's
/// `web/src/lib/collection.ts` — change them together.
enum CollectionList {
    /// Owned entries whose card matches `query` (same search as Browse),
    /// sorted by most recently added, card number (then condition) or name
    /// (then number). Entries whose card is no longer in the catalog are skipped.
    static func rows(_ owned: [OwnedCard], query: String, sort: CollectionSort) -> [OwnedCard] {
        let matching = owned.filter { entry in
            guard let card = entry.card else { return false }
            return CardSearch.matchesQuery(card, query)
        }
        // Ties keep the original order (like the website's stable JS sort);
        // Swift doesn't promise `sorted` is stable, so tie-break on the index.
        return matching.enumerated().sorted { lhs, rhs in
            let a = lhs.element, b = rhs.element
            guard let ca = a.card, let cb = b.card else { return lhs.offset < rhs.offset }
            switch sort {
            case .recent:
                if a.dateAdded != b.dateAdded { return a.dateAdded > b.dateAdded }
            case .name:
                let byName = ca.name.localizedCompare(cb.name)
                if byName != .orderedSame { return byName == .orderedAscending }
                if ca.id != cb.id { return ca.id < cb.id }
            case .number:
                if ca.id != cb.id { return ca.id < cb.id }
                if a.condition != b.condition { return a.condition.rawValue < b.condition.rawValue }
            }
            return lhs.offset < rhs.offset
        }.map(\.element)
    }

    /// (unique cards, total copies) across the whole collection.
    static func totals(_ owned: [OwnedCard]) -> (unique: Int, copies: Int) {
        let withCards = owned.filter { $0.card != nil }
        return (Set(withCards.compactMap { $0.card?.id }).count, withCards.reduce(0) { $0 + $1.quantity })
    }
}
