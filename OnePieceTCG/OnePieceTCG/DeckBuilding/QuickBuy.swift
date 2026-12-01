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

/// Copies of one card to buy, in the printing the deck uses.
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

    var id: String { cardID }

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

    /// The lines to buy for a deck: the Leader plus every main-deck card in
    /// the printing the player chose. With `owned` (card ID → copies), copies
    /// already in the collection are subtracted (any printing counts: the art
    /// doesn't change what a deck can play) and cards that need nothing are dropped.
    static func lines(
        leader: (card: Card, printingID: String)?,
        cards: [(card: Card, count: Int, printingID: String)],
        owned: [String: Int]? = nil
    ) -> [BuyLine] {
        var wanted: [(card: Card, count: Int, printingID: String)] = []
        if let leader { wanted.append((card: leader.card, count: 1, printingID: leader.printingID)) }
        wanted.append(contentsOf: cards)
        return wanted.compactMap { item -> BuyLine? in
            let quantity = item.count - (owned?[item.card.id] ?? 0)
            guard quantity > 0 else { return nil }
            return BuyLine(cardID: item.card.id, name: item.card.name, setCode: item.card.setCode,
                           printingID: item.printingID, quantity: quantity,
                           variants: item.card.variants, variantRarities: item.card.variantRarities,
                           reprintSets: item.card.reprintSets)
        }
    }
}
