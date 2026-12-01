import Foundation

/// Alternate-art printings of a card. Port of the website's
/// `web/src/lib/printings.ts` — change them together.
///
/// The catalog folds every printing of a card into one entry: `id` is the
/// standard art and `variants` lists the others in Bandai's numbering —
/// `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
/// reprints of the card in a later product (e.g. PRB-01). Decks reference the
/// base card ID (deck rules count copies across all printings); the art a
/// player picked is stored separately in `Deck.art` (and `Deck.artCopies` when
/// a deck mixes arts of one card). Owned copies likewise keep
/// the base card and record their printing in `OwnedCard.printingID`.
///
/// Alt arts are named by their rarity (`Card.variantRarities`, from
/// tools/fetch_catalog.py): "SP", "TR", "STP", "UP", "Manga Rare"… or "SR Alt Art" for a
/// plain parallel of the card's own rarity. Reprints are named after the
/// product they were reprinted in (`Card.reprintSets`): "PRB-01 Reprint".
/// Copies of a card played in one printing. Same as the website's `ArtCopies`.
struct ArtCopies: Equatable {
    let printing: String
    let copies: Int
}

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

    /// Alt-art rarities that aren't a plain parallel of the card's own
    /// rarity, with their full names. Any other code (SR, SEC, L…) is a parallel.
    static let altArtRarities: [String: String] = [
        "SP": "Special Rare",
        "TR": "Treasure Rare",
        "JDG": "Judge Promo",
        "STP": "Store Tournament Promo",
        "PRE": "Pre-Release Promo",
        "CS": "Championship Promo",
        "UP": "Unnumbered Promo",
        "MR": "Manga Rare",
    ]

    /// Rarities shown by their full name rather than their code.
    private static let spelledOut: Set<String> = ["MR"]

    /// "SP", "Manga Rare" or "SR Alt Art" by rarity; a reprint without a
    /// special rarity is named after its product, "PRB-01 Reprint". nil when
    /// the catalog knows neither.
    private static func printingName(_ printingID: String, rarities: [String: String],
                                     reprintSets: [String: String]) -> String? {
        if let code = rarities[printingID], !code.isEmpty {
            if spelledOut.contains(code), let name = altArtRarities[code] { return name }
            return altArtRarities[code] != nil ? code : "\(code) Alt Art"
        }
        guard suffix(of: printingID)?.kind == "r", let product = reprintSets[printingID], !product.isEmpty else { return nil }
        return "\(product) Reprint"
    }

    /// "Standard", "SP", "STP 2", "Manga Rare", "SR Alt Art", "PRB-01 Reprint".
    /// Alt arts (and manga reprints) are named by their rarity, other reprints by
    /// the product they were reprinted in; numbered when a card has several of one
    /// name ("UP", "UP 2"…, in printing order). Without either: "Parallel 2" / "Reprint 1".
    static func label(_ printingID: String, id: String? = nil, variants: [String] = [],
                      rarities: [String: String] = [:], reprintSets: [String: String] = [:]) -> String {
        guard let s = suffix(of: printingID) else { return "Standard" }
        guard let name = printingName(printingID, rarities: rarities, reprintSets: reprintSets), let id else {
            return "\(s.kind == "p" ? "Parallel" : "Reprint") \(s.number)"
        }
        let same = printings(id: id, variants: variants).filter {
            printingName($0, rarities: rarities, reprintSets: reprintSets) == name
        }
        let n = (same.firstIndex(of: printingID) ?? 0) + 1
        return n > 1 ? "\(name) \(n)" : name
    }

    /// "Special Rare (SP)" for promo / special rarities, else the short label.
    static func title(_ printingID: String, id: String? = nil, variants: [String] = [],
                      rarities: [String: String] = [:], reprintSets: [String: String] = [:]) -> String {
        let short = Self.label(printingID, id: id, variants: variants, rarities: rarities, reprintSets: reprintSets)
        guard let code = rarities[printingID], !spelledOut.contains(code),
              let name = altArtRarities[code] else { return short }
        return "\(name) (\(short))"
    }

    /// Encodes `Card.variantRarities` (or `reprintSets`) for storage: "OP01-016_p4=SP/OP01-016_p1=R".
    static func encodeRarities(_ rarities: [String: String]) -> String {
        rarities.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: "/")
    }

    static func decodeRarities(_ raw: String) -> [String: String] {
        var out: [String: String] = [:]
        for pair in raw.split(separator: "/") {
            let parts = pair.split(separator: "=", maxSplits: 1)
            if parts.count == 2 { out[String(parts[0])] = String(parts[1]) }
        }
        return out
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

    // MARK: Mixing arts
    //
    // A deck can play a card in several arts ("2× Standard, 1× TR, 1× SP").
    // `Deck.art` holds the card's main art; `Deck.artCopies` holds, per printing
    // ID, the copies played in another art. The main art takes whatever copies
    // are left, so adding copies adds main-art copies, and removing copies takes
    // them from the main art first, then from the last alt arts in printing order.

    /// How a deck's `count` copies of a card split across its printings, in
    /// printing order, leaving out printings with no copies.
    static func split(art: [String: String], artCopies: [String: Int], id: String, variants: [String],
                      count: Int) -> [ArtCopies] {
        let all = printings(id: id, variants: variants)
        let main = chosen(in: art, id: id, variants: variants)
        var copies: [String: Int] = [:]
        var left = max(0, count)
        for p in all where p != main {
            let n = min(left, max(0, artCopies[p] ?? 0))
            if n > 0 { copies[p] = n }
            left -= n
        }
        if left > 0 { copies[main] = left }
        return all.compactMap { p in copies[p].map { ArtCopies(printing: p, copies: $0) } }
    }

    /// `artCopies` without any entry for `cardID`'s printings.
    static func removingCopies(_ artCopies: [String: Int], cardID: String) -> [String: Int] {
        artCopies.filter { baseID(of: $0.key) != cardID }
    }

    /// Whether `printing` can take one more copy from the main art (delta 1), or give one back (-1).
    static func canStep(art: [String: String], artCopies: [String: Int], id: String, variants: [String],
                        count: Int, printing: String, delta: Int) -> Bool {
        let main = chosen(in: art, id: id, variants: variants)
        guard printing != main, printings(id: id, variants: variants).contains(printing) else { return false }
        let split = split(art: art, artCopies: artCopies, id: id, variants: variants, count: count)
        func copies(_ p: String) -> Int { split.first { $0.printing == p }?.copies ?? 0 }
        return delta > 0 ? copies(main) > 0 : copies(printing) > 0
    }

    /// `artCopies` after moving one copy of a card from its main art to
    /// `printing` (delta 1) or back (-1). Unchanged when that isn't possible
    /// (see `canStep`). Rewrites the card's entries from what the deck actually
    /// plays, so copies dropped by removing cards don't come back.
    static func stepped(art: [String: String], artCopies: [String: Int], id: String, variants: [String],
                        count: Int, printing: String, delta: Int) -> [String: Int] {
        guard canStep(art: art, artCopies: artCopies, id: id, variants: variants, count: count,
                      printing: printing, delta: delta) else { return artCopies }
        let main = chosen(in: art, id: id, variants: variants)
        var next = removingCopies(artCopies, cardID: id)
        for s in split(art: art, artCopies: artCopies, id: id, variants: variants, count: count) where s.printing != main {
            next[s.printing] = s.copies
        }
        let n = (next[printing] ?? 0) + (delta > 0 ? 1 : -1)
        next[printing] = n > 0 ? n : nil
        return next
    }

    /// What the deck builder's art button says: nil for all-standard, the art's
    /// name when every copy uses one art ("SP"), else "2× Standard · 1× TR · 1× SP".
    /// `label` names a printing (`Card.printingLabel`).
    static func summary(_ split: [ArtCopies], id: String, label: (String) -> String) -> String? {
        guard let first = split.first else { return nil }
        if split.count == 1 { return first.printing == id ? nil : label(first.printing) }
        return split.map { "\($0.copies)× \(label($0.printing))" }.joined(separator: " · ")
    }

    /// Bandai's image for a printing: same folder as the standard art, named by print ID.
    static func imageURL(standard: String?, cardID: String, printingID: String) -> String? {
        guard let standard, printingID != cardID, let slash = standard.lastIndex(of: "/") else { return standard }
        return "\(standard[...slash])\(printingID).png"
    }
}
