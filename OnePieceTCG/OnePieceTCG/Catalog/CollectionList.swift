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

/// Which printings the Collection tab lists. Reprints count as alternate art.
/// Same as `PrintingFilter` in the website's `web/src/lib/collection.ts`.
enum PrintingFilter: String, CaseIterable, Identifiable {
    case all, standard, alternate

    var id: String { rawValue }

    var title: String {
        switch self {
        case .all: "All printings"
        case .standard: "Standard"
        case .alternate: "Alternate art"
        }
    }

    func matches(_ entry: OwnedCard) -> Bool {
        switch self {
        case .all: true
        case .standard: !entry.isAlternateArt
        case .alternate: entry.isAlternateArt
        }
    }
}

/// One Collection tab row: the raw copies of one printing of a card, or one
/// graded entry (slab). Same as `CollectionRow` in the website's `web/src/lib/collection.ts`.
struct CollectionRow: Identifiable {
    let card: Card
    /// Printing ID; the card ID for the standard art.
    let printing: String
    var quantity: Int
    /// When the most recent of these copies was added.
    var dateAdded: Date
    /// Set on a graded entry's row.
    var grading: Grading? = nil
    /// The graded entry the row shows (nil for raw copies).
    var gradedEntry: OwnedCard? = nil

    var id: String { "\(card.id)|\(printing)" + (grading.map { "|\($0.key)" } ?? "") }
    var isAlternateArt: Bool { printing != card.id }
    /// The printing ID to store: nil for the standard art.
    var printingID: String? { isAlternateArt ? printing : nil }
}

/// The Collection tab's rows. Port of `collectionRows` in the website's
/// `web/src/lib/collection.ts` — change them together.
enum CollectionList {
    /// Card IDs in order, each once: a card with several printings has several rows.
    static func cardIDs(_ ids: [String]) -> [String] {
        var seen: Set<String> = []
        return ids.filter { seen.insert($0).inserted }
    }

    /// One row per card and printing (card condition isn't tracked, so copies
    /// saved in different conditions are added together), for cards that
    /// match `query` (same search as Browse) and printings that match
    /// `filter` (and, when `rarities` isn't empty, cards of those rarities), sorted by most recently added, card number (then printing)
    /// or name (then number, printing). Entries whose card is no longer in
    /// the catalog are skipped.
    static func rows(_ owned: [OwnedCard], query: String, sort: CollectionSort,
                     filter: PrintingFilter = .all, rarities: [String] = []) -> [CollectionRow] {
        var rows: [CollectionRow] = []
        var index: [String: Int] = [:]
        for entry in owned where entry.quantity > 0 && filter.matches(entry) {
            guard let card = entry.card, CardSearch.matchesRarities(card.rarity, rarities),
                  CardSearch.matchesQuery(card, query) else { continue }
            let grading = entry.grading
            let key = "\(card.id)|\(entry.printing)" + (grading.map { "|\($0.key)" } ?? "")
            if let i = index[key] {
                rows[i].quantity += entry.quantity
                rows[i].dateAdded = max(rows[i].dateAdded, entry.dateAdded)
            } else {
                index[key] = rows.count
                rows.append(CollectionRow(card: card, printing: entry.printing,
                                          quantity: entry.quantity, dateAdded: entry.dateAdded,
                                          grading: grading, gradedEntry: grading == nil ? nil : entry))
            }
        }
        let rank = { (row: CollectionRow) in Printings.rank(row.printing) }
        // Raw copies before graded ones of the same printing, then the higher grade first.
        func gradedBefore(_ a: CollectionRow, _ b: CollectionRow) -> Bool? {
            if (a.grading == nil) != (b.grading == nil) { return a.grading == nil }
            if let ga = a.grading?.grade, let gb = b.grading?.grade, ga != gb { return ga > gb }
            return nil
        }
        // Ties keep the original order (like the website's stable JS sort);
        // Swift doesn't promise `sorted` is stable, so tie-break on the index.
        return rows.enumerated().sorted { lhs, rhs in
            let a = lhs.element, b = rhs.element
            switch sort {
            case .recent:
                if a.dateAdded != b.dateAdded { return a.dateAdded > b.dateAdded }
            case .name:
                let byName = a.card.name.localizedCompare(b.card.name)
                if byName != .orderedSame { return byName == .orderedAscending }
                if a.card.id != b.card.id { return a.card.id < b.card.id }
                if rank(a) != rank(b) { return rank(a) < rank(b) }
                if let g = gradedBefore(a, b) { return g }
            case .number:
                if a.card.id != b.card.id { return a.card.id < b.card.id }
                if rank(a) != rank(b) { return rank(a) < rank(b) }
                if let g = gradedBefore(a, b) { return g }
            }
            return lhs.offset < rhs.offset
        }.map(\.element)
    }

    /// One card's copies split into standard and alternate art (reprints
    /// count as alternate art), with the total across both. Same as
    /// `PrintingSplit` in the website's `web/src/lib/collection.ts`.
    struct PrintingSplit: Equatable {
        var standard = 0
        var alternate = 0
        var total: Int { standard + alternate }

        /// "Total 3 · 1 standard · 2 alt art".
        var summary: String { "Total \(total) · \(standard) standard · \(alternate) alt art" }
    }

    /// Card ID -> copies split into standard and alternate art.
    static func printingSplits(_ owned: [OwnedCard]) -> [String: PrintingSplit] {
        var splits: [String: PrintingSplit] = [:]
        for entry in owned {
            guard let cardID = entry.card?.id else { continue }
            if entry.isAlternateArt { splits[cardID, default: .init()].alternate += entry.quantity }
            else { splits[cardID, default: .init()].standard += entry.quantity }
        }
        return splits
    }

    /// Card ID -> total copies across conditions and printings. Same as
    /// `totalsByCard` in the website's `web/src/lib/collection.ts`.
    static func totalsByCard(_ owned: [OwnedCard]) -> [String: Int] {
        owned.reduce(into: [:]) { totals, entry in
            if let cardID = entry.card?.id { totals[cardID, default: 0] += entry.quantity }
        }
    }

    /// Copies of alternate arts and reprints across the whole collection.
    static func alternateArtCopies(_ owned: [OwnedCard]) -> Int {
        owned.filter { $0.card != nil && $0.isAlternateArt }.reduce(0) { $0 + $1.quantity }
    }

    /// (unique cards, total copies) across the whole collection.
    static func totals(_ owned: [OwnedCard]) -> (unique: Int, copies: Int) {
        let withCards = owned.filter { $0.card != nil }
        return (Set(withCards.compactMap { $0.card?.id }).count, withCards.reduce(0) { $0 + $1.quantity })
    }
}
