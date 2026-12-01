import Foundation

/// Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
/// Port of the website's `web/src/lib/quickBuy.ts` — change them together.
///
/// Neither marketplace lets an app write to a user's account (their APIs
/// need approved per-app credentials), so we use the import each site
/// offers its own users:
///
/// - Cardmarket: Wants → create a wants list → "Add deck list", which takes
///   one card per line: `1x Roronoa Zoro OP01-025 (V.2)`. The card number must
///   not be in brackets; `(V.n)` picks a version (V.1 = standard art, V.2… the
///   parallels in release order). Without a version Cardmarket takes any.
///   We copy the list to the clipboard and open the Wants page.
/// - TCGplayer: Mass Entry, which can be pre-filled from the URL
///   (`c=` lines separated by `||`). From there the user adds the matches to
///   their cart or saves them to a list.
///
/// The marketplace is chosen in Settings; the deck builder's Quick buy opens
/// it straight away (`QuickBuy.url`).
enum Marketplace: String, CaseIterable, Identifiable {
    case cardmarket, tcgplayer

    var id: String { rawValue }

    var name: String {
        switch self {
        case .cardmarket: "Cardmarket"
        case .tcgplayer: "TCGplayer"
        }
    }

    var region: String {
        switch self {
        case .cardmarket: "Europe"
        case .tcgplayer: "North America"
        }
    }

    /// Marketplace Quick buy uses until the player picks one in Settings.
    static let `default`: Marketplace = .cardmarket
    /// `@AppStorage` key of the marketplace chosen in Settings.
    static let storageKey = "quickBuyMarketplace"
    /// `@AppStorage` key of "Only cards I don't own yet".
    static let onlyMissingKey = "quickBuyOnlyMissing"
}

/// Copies of one card to buy in one printing. A card the deck plays in
/// several arts gets a line per art.
struct BuyLine: Equatable, Identifiable {
    let cardID: String
    let name: String
    let setCode: String
    /// `cardID` (standard art) or one of the card's variants.
    let printingID: String
    let quantity: Int
    /// The card's printings and their rarities, to name the art.
    var variants: [String] = []
    var variantRarities: [String: String] = [:]
    var reprintSets: [String: String] = [:]

    /// Printing IDs are unique across cards, and a card has one line per printing.
    var id: String { printingID }

    /// "SP", "SR Alt Art" etc. for display; nil for the standard art.
    var artNote: String? {
        printingID == cardID ? nil
            : Printings.label(printingID, id: cardID, variants: variants, rarities: variantRarities,
                              reprintSets: reprintSets)
    }
}

enum QuickBuy {
    static let cardmarketWantsURL = URL(string: "https://www.cardmarket.com/en/OnePiece/Wants")!
    static let tcgplayerMassEntryBase = "https://www.tcgplayer.com/massentry"
    static let tcgplayerProductLine = "One Piece Card Game"

    /// Cardmarket version for a printing, or nil for "any version". Standard
    /// art is V.1 and parallel N is V.(N+1). Reprints (`_rN`) are products of a
    /// different Cardmarket expansion, so they are requested as any version.
    static func cardmarketVersion(_ printingID: String) -> Int? {
        if printingID == Printings.baseID(of: printingID) { return 1 }
        return Printings.parallelNumber(printingID).map { $0 + 1 }
    }

    static func cardmarketLine(_ line: BuyLine) -> String {
        let version = cardmarketVersion(line.printingID).map { " (V.\($0))" } ?? ""
        return "\(line.quantity)x \(line.name) \(line.cardID)\(version)"
    }

    /// TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match.
    static func tcgplayerLine(_ line: BuyLine) -> String {
        let parallel = Printings.isParallel(line.printingID) ? " (Parallel)" : ""
        return "\(line.quantity) \(line.name)\(parallel) [\(line.setCode)]"
    }

    static func wantsListText(_ market: Marketplace, _ lines: [BuyLine]) -> String {
        let line: (BuyLine) -> String = market == .cardmarket ? cardmarketLine : tcgplayerLine
        return lines.map(line).joined(separator: "\n")
    }

    static func tcgplayerMassEntryURL(_ lines: [BuyLine]) -> URL? {
        // Encode everything but unreserved characters, so names like "Kid & Killer"
        // or a "+" can't break the query (same as the website's URLSearchParams + %20).
        var unreserved = CharacterSet.alphanumerics
        unreserved.insert(charactersIn: "-._~")
        func encode(_ value: String) -> String {
            value.addingPercentEncoding(withAllowedCharacters: unreserved) ?? value
        }
        let cards = lines.map(tcgplayerLine).joined(separator: "||")
        return URL(string: "\(tcgplayerMassEntryBase)?productline=\(encode(tcgplayerProductLine))&c=\(encode(cards))")
    }

    /// The page Quick buy opens: TCGplayer Mass Entry pre-filled with the
    /// lines, or the Cardmarket Wants page (the list goes on the clipboard).
    static func url(_ market: Marketplace, _ lines: [BuyLine]) -> URL? {
        market == .tcgplayer ? tcgplayerMassEntryURL(lines) : cardmarketWantsURL
    }

    /// The lines to buy for a deck: the Leader plus every main-deck card, one
    /// line per art the deck plays it in (`Deck.artSplit`). With `owned`
    /// (printing ID → copies, the standard art under the card ID), copies
    /// already in the collection are subtracted: first those of the same art,
    /// then any other printing (the art doesn't change what a deck can play)
    /// from the first line on. Lines that need nothing are dropped.
    static func lines(
        leader: (card: Card, split: [ArtCopies])?,
        cards: [(card: Card, split: [ArtCopies])],
        owned: [String: Int]? = nil
    ) -> [BuyLine] {
        var wanted: [(card: Card, split: [ArtCopies])] = []
        if let leader { wanted.append(leader) }
        wanted.append(contentsOf: cards)
        return wanted.flatMap { item -> [BuyLine] in
            let card = item.card
            func line(_ printing: String, _ quantity: Int) -> BuyLine {
                BuyLine(cardID: card.id, name: card.name, setCode: card.setCode, printingID: printing, quantity: quantity,
                        variants: card.variants, variantRarities: card.variantRarities, reprintSets: card.reprintSets)
            }
            guard let owned else { return item.split.map { line($0.printing, $0.copies) } }
            func exact(_ p: String) -> Int { owned[p] ?? 0 }
            let total = owned.reduce(0) { Printings.baseID(of: $1.key) == card.id ? $0 + $1.value : $0 }
            var spare = total - item.split.reduce(0) { $0 + min($1.copies, exact($1.printing)) }
            return item.split.compactMap { s -> BuyLine? in
                var quantity = s.copies - min(s.copies, exact(s.printing))
                let covered = min(quantity, max(0, spare))
                quantity -= covered
                spare -= covered
                return quantity > 0 ? line(s.printing, quantity) : nil
            }
        }
    }
}
