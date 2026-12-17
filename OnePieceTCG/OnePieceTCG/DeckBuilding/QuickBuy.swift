import Foundation

/// Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
/// Port of the website's `web/src/lib/quickBuy.ts` — change them together.
///
/// Neither marketplace lets an app write to a user's account (their APIs
/// need approved per-app credentials), so we use the import each site
/// offers its own users:
///
/// - Cardmarket: Wants → create a wants list → "Add deck list", which takes
///   one card per line: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`.
///   The card number must not be in brackets. The version only sticks when
///   the expansion follows it (tested 2026-12: without it the import drops
///   the version and takes any art). Versions are numbered per Cardmarket
///   expansion, so both come from the art's own product link
///   (`Legacy-of-the-Master/Sanji-OP12-070-V2`, see `cardmarketProduct`).
///   Without a link we fall back to V.1 = standard art, V.2… the parallels
///   in release order, with no expansion (which Cardmarket may ignore).
///   We copy the list to the clipboard and open the Wants page.
/// - TCGplayer: Mass Entry, which can be pre-filled from the URL
///   (`c=` lines separated by `||`). From there the user adds the matches to
///   their cart or saves them to a list.
///
/// The marketplace is chosen in Settings; the deck builder's Quick buy opens
/// it straight away (`QuickBuy.url`). A card page's buy button opens the
/// art's own product page there (`QuickBuy.productURL`).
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
    static let cardmarketProductsBase = "https://www.cardmarket.com/en/OnePiece/Products"
    static let tcgplayerBase = "https://www.tcgplayer.com"

    /// The page to buy one printing on: its own product page when the price
    /// data links it (`links`, from tools/fetch_prices.py), else a search for
    /// the card number, which lists every art.
    static func productURL(_ market: Marketplace, _ printingID: String, links: [String: PrintingLinks]? = nil) -> URL? {
        // Same characters as the website's encodeURIComponent leaves alone.
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-_.!~*'()")
        func encode(_ value: String) -> String {
            value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
        }
        let link = links?[printingID]
        let cardID = encode(Printings.baseID(of: printingID))
        switch market {
        case .cardmarket:
            if let path = link?.cardmarket, !path.isEmpty {
                let encoded = path.split(separator: "/", omittingEmptySubsequences: false).map { encode(String($0)) }
                return URL(string: "\(cardmarketProductsBase)/Singles/\(encoded.joined(separator: "/"))")
            }
            return URL(string: "\(cardmarketProductsBase)/Search?searchString=\(cardID)")
        case .tcgplayer:
            if let product = link?.tcgplayer, product > 0 {
                return URL(string: "\(tcgplayerBase)/product/\(product)")
            }
            return URL(string: "\(tcgplayerBase)/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=\(cardID)")
        }
    }

    /// Cardmarket version for a printing, or nil for "any version". Standard
    /// art is V.1 and parallel N is V.(N+1). Reprints (`_rN`) are products of a
    /// different Cardmarket expansion, so they are requested as any version.
    static func cardmarketVersion(_ printingID: String) -> Int? {
        if printingID == Printings.baseID(of: printingID) { return 1 }
        return Printings.parallelNumber(printingID).map { $0 + 1 }
    }

    /// Expansion and version of a printing's Cardmarket product, read from its
    /// product link (`Legacy-of-the-Master/Sanji-OP12-070-V2` →
    /// "Legacy of the Master", 2; no `-Vn` → 1). Nil without a usable link.
    static func cardmarketProduct(_ link: PrintingLinks?) -> (expansion: String, version: Int)? {
        guard let path = link?.cardmarket else { return nil }
        let parts = path.split(separator: "/", omittingEmptySubsequences: false)
        guard parts.count == 2, !parts[0].isEmpty else { return nil }
        let slug = String(parts[0])
        let expansion = cardmarketExpansionNames[slug] ?? slug.replacingOccurrences(of: "-", with: " ")
        var version = 1
        if let range = parts[1].range(of: #"-V(\d+)$"#, options: .regularExpression),
           let n = Int(parts[1][range].dropFirst(2)) {
            version = n
        }
        return (expansion, version)
    }

    /// Cardmarket expansions whose name the link slug loses punctuation from.
    /// The import matches the name exactly (tested 2026-12: "Adventure on Kamis
    /// Island" fails, and Cardmarket writes "Kami’s" with a curly apostrophe), so these are spelled out. Same table on web and Android.
    static let cardmarketExpansionNames: [String: String] = [
        "Adventure-on-Kamis-Island": "Adventure on Kami’s Island",
        "The-Azure-Seas-Seven": "The Azure Sea’s Seven",
    ]

    /// One wants-list line. With the art's product link (`links`, by printing
    /// ID) it names Cardmarket's own version and expansion, which the import
    /// needs to keep the version: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`.
    static func cardmarketLine(_ line: BuyLine, links: [String: PrintingLinks]? = nil) -> String {
        if let product = cardmarketProduct(links?[line.printingID]) {
            return "\(line.quantity)x \(line.name) \(line.cardID) (V.\(product.version)) (\(product.expansion))"
        }
        let version = cardmarketVersion(line.printingID).map { " (V.\($0))" } ?? ""
        return "\(line.quantity)x \(line.name) \(line.cardID)\(version)"
    }

    /// TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match.
    static func tcgplayerLine(_ line: BuyLine) -> String {
        let parallel = Printings.isParallel(line.printingID) ? " (Parallel)" : ""
        return "\(line.quantity) \(line.name)\(parallel) [\(line.setCode)]"
    }

    static func wantsListText(_ market: Marketplace, _ lines: [BuyLine], links: [String: PrintingLinks]? = nil) -> String {
        lines.map { market == .cardmarket ? cardmarketLine($0, links: links) : tcgplayerLine($0) }
            .joined(separator: "\n")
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
