import Foundation

/// Alternate-art printings of a card. Port of the website's
/// `web/src/lib/printings.ts` — change them together.
///
/// The catalog folds every printing of a card into one entry: `id` is the
/// standard art and `variants` lists the others in Bandai's numbering —
/// `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
/// reprints of the card in a later product (e.g. PRB-01). Decks reference the
/// base card ID (deck rules count copies across all printings); the art a
/// player picked is stored separately in `Deck.art`. Owned copies likewise keep
/// the base card and record their printing in `OwnedCard.printingID`.
enum Printings {
    private static func suffix(of printingID: String) -> (kind: Character, number: Int)? {
        guard let underscore = printingID.lastIndex(of: "_") else { return nil }
        let tail = printingID[printingID.index(after: underscore)...]
        let digits = tail.dropFirst()
        guard let kind = tail.first, kind == "p" || kind == "r",
              !digits.isEmpty, digits.allSatisfy(\.isASCII), digits.allSatisfy(\.isNumber),
              let number = Int(digits) else { return nil }
        return (kind, number)
    }

    /// Sort key: standard art first, then parallels p1, p2…, then reprints r1, r2….
    static func rank(_ printingID: String) -> Int {
        guard let s = suffix(of: printingID) else { return 0 }
        return (s.kind == "p" ? 1000 : 2000) + s.number
    }

    /// Every printing of a card, standard art first, in Bandai's numbering order.
    static func printings(id: String, variants: [String]) -> [String] {
        var seen = Set<String>()
        let others = variants.filter { $0 != id && seen.insert($0).inserted }
        return [id] + others.sorted { rank($0) < rank($1) }
    }

    /// "Standard", "Parallel 2", "Reprint 1".
    static func label(_ printingID: String) -> String {
        guard let s = suffix(of: printingID) else { return "Standard" }
        return "\(s.kind == "p" ? "Parallel" : "Reprint") \(s.number)"
    }

    /// Whether a printing is a parallel / alternate art (`_pN`).
    static func isParallel(_ printingID: String) -> Bool {
        suffix(of: printingID)?.kind == "p"
    }

    /// N of a parallel `_pN`; nil for the standard art and reprints.
    static func parallelNumber(_ printingID: String) -> Int? {
        guard let s = suffix(of: printingID), s.kind == "p" else { return nil }
        return s.number
    }

    /// The base card ID of a printing ID (`OP01-001_p1` → `OP01-001`).
    static func baseID(of printingID: String) -> String {
        guard suffix(of: printingID) != nil, let underscore = printingID.lastIndex(of: "_") else { return printingID }
        return String(printingID[..<underscore])
    }

    /// The printing a deck uses for a card: the one the player picked, else the standard art.
    static func chosen(in art: [String: String], id: String, variants: [String]) -> String {
        if let picked = art[id], printings(id: id, variants: variants).contains(picked) { return picked }
        return id
    }

    /// `art` with `cardID` set to `printingID`. Picking the standard art
    /// removes the entry, so the map only holds real choices.
    static func setting(_ art: [String: String], cardID: String, to printingID: String) -> [String: String] {
        var next = art
        next[cardID] = printingID == cardID ? nil : printingID
        return next
    }

    /// Bandai's image for a printing: same folder as the standard art, named by print ID.
    static func imageURL(standard: String?, cardID: String, printingID: String) -> String? {
        guard let standard, printingID != cardID, let slash = standard.lastIndex(of: "/") else { return standard }
        return "\(standard[...slash])\(printingID).png"
    }
}
