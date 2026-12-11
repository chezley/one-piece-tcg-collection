import Foundation

/// Card prices: per printing, the current minimum price on the marketplace
/// picked in Settings. Port of the website's `web/src/lib/prices.ts`
/// — change them together (tests: `PricesTests.swift` ↔ `prices.test.ts`).
///
/// Built daily by `tools/fetch_prices.py` into `Prices/prices.json`, which the
/// app bundles and downloads from the website. Keyed by printing ID
/// (`OP01-120`, `OP01-120_p2`, `OP01-120_r1`): every art has its own price.
/// - TCGplayer (top level, US dollars): every printing; "Low" is the lowest listing.
/// - Cardmarket (`cardmarket`, euros): "Low", the lowest listing, of every art
///   matched to a Cardmarket product (standard arts and most alternate arts).
///   Other arts fall back to TCGplayer, labelled as such. Older files had
///   "Price" (Cardmarket's trend) instead.
/// - Buy links (`links`): per printing, its Cardmarket product page and
///   TCGplayer product, for the card page's buy button (`QuickBuy.productURL`).
///   Built into their own file, `Prices/links.json`, which the app bundles and
///   downloads like the prices, added with `Prices.withLinks`.
struct PrintingPrice: Codable, Equatable {
    /// Lowest price the printing is listed for.
    var low: Double?
    /// Cardmarket trend price, in files built before Cardmarket had `low`.
    var price: Double?
}

/// Where one printing is sold.
struct PrintingLinks: Codable, Equatable {
    /// Cardmarket product page after `/Products/Singles/`, e.g. "Adventure-on-Kamis-Island/Enel-OP15-118-V3".
    var cardmarket: String?
    /// TCGplayer product ID.
    var tcgplayer: Int?
}

/// `Prices/links.json`: buy links per printing ID.
struct LinksFile: Codable, Equatable {
    /// YYYY-MM-DD of the last refresh.
    var updated: String
    var links: [String: PrintingLinks]
}

/// One marketplace's prices.
struct PriceList: Codable, Equatable {
    var source: String
    var currency: String
    var prices: [String: PrintingPrice]
}

struct PriceDataset: Codable, Equatable {
    var source: String
    var currency: String
    /// YYYY-MM-DD of the last refresh.
    var updated: String
    /// Days a price is kept when its source stops listing it.
    var windowDays: Int
    var prices: [String: PrintingPrice]
    /// Cardmarket prices; nil in older files.
    var cardmarket: PriceList? = nil
    /// Buy links per printing ID; nil in older files.
    var links: [String: PrintingLinks]? = nil

    /// The top-level (TCGplayer) prices as a list.
    var tcgplayer: PriceList { PriceList(source: source, currency: currency, prices: prices) }

    static let empty = PriceDataset(source: "", currency: "USD", updated: "", windowDays: 7, prices: [:])
}

enum Prices {
    private static let symbols = ["USD": "$", "EUR": "€", "GBP": "£", "JPY": "¥"]

    /// "$1,234.50" (fixed format, so web and iOS print the same).
    static func format(_ value: Double, currency: String) -> String {
        let cents = Int((abs(value) * 100).rounded())
        var whole = String(cents / 100)
        var groups: [String] = []
        while whole.count > 3 {
            groups.insert(String(whole.suffix(3)), at: 0)
            whole = String(whole.dropLast(3))
        }
        groups.insert(whole, at: 0)
        let amount = "\(groups.joined(separator: ",")).\(String(format: "%02d", cents % 100))"
        let sign = value < 0 ? "-" : ""
        if let symbol = symbols[currency] { return "\(sign)\(symbol)\(amount)" }
        return "\(sign)\(amount) \(currency)"
    }

    /// The prices with the buy links of `file` (kept as they are when it has none).
    static func withLinks(_ dataset: PriceDataset, _ file: LinksFile?) -> PriceDataset {
        guard let file else { return dataset }
        var out = dataset
        out.links = file.links
        return out
    }

    /// The price of one printing in a list; nil when there is none.
    static func price(_ list: PriceList?, _ printingID: String) -> PrintingPrice? {
        guard let p = list?.prices[printingID], p.low != nil || p.price != nil else { return nil }
        return p
    }

    private static func lines(of p: PrintingPrice, currency: String) -> [String] {
        var out: [String] = []
        if let low = p.low { out.append("Low \(format(low, currency: currency))") }
        if let price = p.price { out.append("Price \(format(price, currency: currency))") }
        return out
    }

    /// The lines shown under an art: ["Low $13.25"] on TCGplayer,
    /// ["Low €10.82"] on Cardmarket. A printing
    /// Cardmarket has no price for shows TCGplayer's, ending in "TCGplayer".
    static func lines(_ dataset: PriceDataset, _ printingID: String, market: Marketplace = .tcgplayer) -> [String] {
        if market == .cardmarket, let cardmarket = dataset.cardmarket, let p = price(cardmarket, printingID) {
            return lines(of: p, currency: cardmarket.currency)
        }
        guard let p = price(dataset.tcgplayer, printingID) else { return [] }
        let out = lines(of: p, currency: dataset.currency)
        return market == .cardmarket ? out + [dataset.source.isEmpty ? "TCGplayer" : dataset.source] : out
    }
}

/// The prices the app shows: the downloaded copy when it is newer than the
/// bundled one. Refreshed daily like the play rates (`PlayRateStore`).
struct PriceStore {
    static let resourceName = "prices"
    static let remoteURL = URL(string: "https://logposedeck.com/data/prices.json")!
    static let linksResourceName = "links"
    static let linksRemoteURL = URL(string: "https://logposedeck.com/data/links.json")!
    static let shared = PriceStore.cachedOrBundled()

    let dataset: PriceDataset

    init(dataset: PriceDataset) {
        self.dataset = dataset
    }

    init(data: Data) throws {
        self.dataset = try JSONDecoder().decode(PriceDataset.self, from: data)
    }

    /// Lines shown under an art on `market` ("Low €10.82").
    func lines(_ printingID: String, market: Marketplace = .tcgplayer) -> [String] {
        Prices.lines(dataset, printingID, market: market)
    }

    /// The bundled `prices.json`; no prices if it's missing or unreadable.
    static func bundled(_ bundle: Bundle = .main) -> PriceStore {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let store = try? PriceStore(data: data) else {
            return PriceStore(dataset: .empty)
        }
        return store
    }

    static var cacheURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("prices.json")
    }

    static var linksCacheURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("links.json")
    }

    static func decodeLinks(_ data: Data) -> LinksFile? {
        try? JSONDecoder().decode(LinksFile.self, from: data)
    }

    /// The bundled `links.json`; nil if it's missing or unreadable.
    static func bundledLinks(_ bundle: Bundle = .main) -> LinksFile? {
        guard let url = bundle.url(forResource: linksResourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return nil }
        return decodeLinks(data)
    }

    /// The newer of the downloaded and the bundled buy links (by `updated`).
    static func preferredLinks(cached: LinksFile?, bundled: LinksFile?) -> LinksFile? {
        guard let cached else { return bundled }
        guard let bundled else { return cached }
        return cached.updated > bundled.updated ? cached : bundled
    }

    /// The newer of the downloaded and the bundled prices (by `updated`).
    static func preferred(cached: PriceDataset?, bundled: PriceDataset) -> PriceDataset {
        guard let cached, cached.updated > bundled.updated else { return bundled }
        return cached
    }

    static func cachedOrBundled(_ bundle: Bundle = .main) -> PriceStore {
        let cached = cacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap { try? PriceStore(data: $0).dataset }
        let cachedLinks = linksCacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap(decodeLinks)
        let links = preferredLinks(cached: cachedLinks, bundled: bundledLinks(bundle))
        return PriceStore(dataset: Prices.withLinks(preferred(cached: cached, bundled: bundled(bundle).dataset), links))
    }

    /// Downloads the latest prices and buy links for the next launch. Failures are ignored.
    static func refreshCache(session: URLSession = .shared) async {
        await refreshLinksCache(session: session)
        guard let cacheURL, let result = try? await session.data(from: remoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              (try? PriceStore(data: data)) != nil else { return }
        try? FileManager.default.createDirectory(at: cacheURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: cacheURL, options: .atomic)
    }

    private static func refreshLinksCache(session: URLSession) async {
        guard let url = linksCacheURL, let result = try? await session.data(from: linksRemoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200, decodeLinks(data) != nil else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }
}
