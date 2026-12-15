import Foundation

/// Virtual binder (Collection → Binder): a set's cards laid out in pages of
/// 9, 12 or 16 pockets, in card-number order, with an empty pocket for every
/// card the user is missing. Port of the website's `web/src/lib/binder.ts`
/// and Android's `domain/Binder.kt` — change them together (tests:
/// binder.test.ts ↔ BinderTests.swift ↔ BinderTest.kt).
///
/// By default a pocket holds one card, whatever its printing: it shows the
/// art the user owns, and when several arts are owned the one they picked
/// (`BinderArtStore`, saved and included in the backup), else the first owned
/// one in printing order (standard art first). With "alt arts as their own
/// pockets" every printing gets a pocket of its own, right after its card.

/// Pockets on one binder page.
enum PocketsPerPage: Int, CaseIterable, Identifiable {
    case nine = 9, twelve = 12, sixteen = 16

    var id: Int { rawValue }

    /// Columns of a page: 3×3 for 9 pockets, 4×3 for 12, 4×4 for 16.
    var columns: Int { self == .nine ? 3 : 4 }
}

/// One pocket of the binder. Same as `BinderPocket` on the website.
struct BinderPocket: Equatable, Identifiable {
    let cardID: String
    /// The art shown in the pocket (the card ID for the standard art).
    let printing: String
    /// Copies owned: of the card (every art) or, for an alt-art pocket, of that art. 0 = an empty pocket.
    let owned: Int
    /// The arts the user owns that could fill the pocket, in printing order.
    /// The pocket offers to pick one when there are several. Empty for an alt-art pocket.
    let choices: [String]

    var id: String { printing }
}

enum Binder {
    /// What the binder needs to know about a card.
    struct CardRef: Equatable {
        let id: String
        let setCode: String
        let variants: [String]
    }

    /// Columns of a binder page.
    static func columns(_ pockets: PocketsPerPage) -> Int { pockets.columns }

    /// The cards of a set, ordered by card number.
    static func cards(_ cards: [CardRef], set: String) -> [CardRef] {
        cards.filter { $0.setCode == set }.sorted { $0.id < $1.id }
    }

    /// The printings of a card the user owns copies of, in printing order.
    /// `owned`: printing ID (the card ID for the standard art) -> copies.
    static func ownedPrintings(id: String, variants: [String], owned: [String: Int]) -> [String] {
        Printings.printings(id: id, variants: variants).filter { (owned[$0] ?? 0) > 0 }
    }

    /// The art a card's pocket shows: the art picked for it when the user owns
    /// it, else the first owned art in printing order, else the standard art.
    static func pocketPrinting(id: String, variants: [String], owned: [String: Int], art: [String: String]) -> String {
        let printings = ownedPrintings(id: id, variants: variants, owned: owned)
        if let picked = art[id], printings.contains(picked) { return picked }
        return printings.first ?? id
    }

    /// The binder's pockets for `cards` (one set's, from `cards(_:set:)`), in
    /// order: one per card, or with `altArts` one per printing. `ownedOnly`
    /// drops the empty ones.
    static func pockets(_ cards: [CardRef], owned: [String: Int], art: [String: String],
                        altArts: Bool, ownedOnly: Bool) -> [BinderPocket] {
        var pockets: [BinderPocket] = []
        for card in cards {
            if altArts {
                for printing in Printings.printings(id: card.id, variants: card.variants) {
                    pockets.append(BinderPocket(cardID: card.id, printing: printing, owned: owned[printing] ?? 0, choices: []))
                }
            } else {
                let choices = ownedPrintings(id: card.id, variants: card.variants, owned: owned)
                let copies = choices.reduce(0) { $0 + (owned[$1] ?? 0) }
                pockets.append(BinderPocket(cardID: card.id,
                                            printing: pocketPrinting(id: card.id, variants: card.variants, owned: owned, art: art),
                                            owned: copies, choices: choices))
            }
        }
        return ownedOnly ? pockets.filter { $0.owned > 0 } : pockets
    }

    /// Splits pockets into pages of `perPage`. Always at least one (possibly empty) page.
    static func pages<T>(_ items: [T], perPage: Int) -> [[T]] {
        let size = max(1, perPage)
        let pages = stride(from: 0, to: items.count, by: size).map { Array(items[$0..<min($0 + size, items.count)]) }
        return pages.isEmpty ? [[]] : pages
    }

    /// `page` kept within 0 ..< pageCount.
    static func clampPage(_ page: Int, pageCount: Int) -> Int {
        min(max(0, page), max(0, pageCount - 1))
    }

    /// How many of the pockets are filled: "23 of 121".
    static func progress(_ pockets: [BinderPocket]) -> (filled: Int, total: Int) {
        (pockets.filter { $0.owned > 0 }.count, pockets.count)
    }

    /// The binder art after picking `printing` for `cardID`'s pocket. Picking
    /// the standard art removes the entry (it is the default when owned), so
    /// the map only holds real choices.
    static func withArt(_ art: [String: String], cardID: String, printing: String) -> [String: String] {
        var next = art
        next[cardID] = printing == cardID ? nil : printing
        return next
    }

    /// Binder art read from storage or a backup, without entries that aren't an
    /// alternate printing of their card (`OP01-001` -> `OP01-001_p1`).
    static func validArt(_ art: [String: String]) -> [String: String] {
        art.filter { cardID, printing in printing != cardID && Printings.baseID(of: printing) == cardID }
    }

    /// The set the binder opens on: the first set (in `setCodes` order) with a
    /// card the user owns, else the first set.
    static func defaultSet(setCodes: [String], cards: [CardRef], ownedTotals: [String: Int]) -> String {
        let ownedSets = Set(cards.filter { (ownedTotals[$0.id] ?? 0) > 0 }.map(\.setCode))
        return setCodes.first(where: { ownedSets.contains($0) }) ?? setCodes.first ?? ""
    }
}

/// The art picked for each card's binder pocket (base card ID -> printing
/// ID), kept in UserDefaults rather than the SwiftData store, so adding it
/// needs no store migration. Backups carry it (`Backup.binderArt`), like the
/// website's `optcg.binderArt.v1`.
enum BinderArtStore {
    static let key = "binderArt"
    static var defaults: UserDefaults = .standard

    static var art: [String: String] {
        get { Binder.validArt(defaults.dictionary(forKey: key) as? [String: String] ?? [:]) }
        set {
            if newValue.isEmpty { defaults.removeObject(forKey: key) } else { defaults.set(newValue, forKey: key) }
        }
    }

    /// Picks the art a card's pocket shows; the standard art clears the pick.
    static func set(_ printing: String, for cardID: String) {
        art = Binder.withArt(art, cardID: cardID, printing: printing)
    }

    static func removeAll() {
        defaults.removeObject(forKey: key)
    }
}
