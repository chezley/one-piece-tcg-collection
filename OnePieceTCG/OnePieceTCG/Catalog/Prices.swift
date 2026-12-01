import Foundation

/// Card prices: per printing, the current price and the 7-day average on the
/// marketplace picked in Settings. Port of the website's `web/src/lib/prices.ts`
/// — change them together (tests: `PricesTests.swift` ↔ `prices.test.ts`).
///
/// Built daily by `tools/fetch_prices.py` into `Prices/prices.json`, which the
/// app bundles and downloads from the website. Keyed by printing ID
/// (`OP01-120`, `OP01-120_p2`, `OP01-120_r1`): every art has its own price.
/// - TCGplayer (top level, US dollars): every printing; "Low" is the lowest listing.
/// - Cardmarket (`cardmarket`, euros): standard arts only, one price per day
///   ("Price"). Other arts fall back to TCGplayer, labelled as such.
struct PrintingPrice: Codable, Equatable {
    /// Lowest price the printing is listed for (TCGplayer).
    var low: Double?
    /// Latest price (Cardmarket, which has one per day).
    var price: Double?
    /// Average market price over the last `windowDays` days.
    var avg7: Double?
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
    var windowDays: Int
    var prices: [String: PrintingPrice]
    /// Cardmarket prices of standard arts; nil in older files.
    var cardmarket: PriceList? = nil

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

    /// The price of one printing in a list; nil when there is none.
    static func price(_ list: PriceList?, _ printingID: String) -> PrintingPrice? {
        guard let p = list?.prices[printingID], p.low != nil || p.price != nil || p.avg7 != nil else { return nil }
        return p
    }

    private static func lines(of p: PrintingPrice, currency: String, windowDays: Int) -> [String] {
        var out: [String] = []
        if let low = p.low { out.append("Low \(format(low, currency: currency))") }
        if let price = p.price { out.append("Price \(format(price, currency: currency))") }
        if let avg = p.avg7 { out.append("\(windowDays)d avg \(format(avg, currency: currency))") }
        return out
    }

    /// The lines shown under an art: ["Low $13.25", "7d avg $22.10"] on
    /// TCGplayer, ["Price €10.82", "7d avg €10.85"] on Cardmarket. A printing
    /// Cardmarket has no price for shows TCGplayer's, ending in "TCGplayer".
    static func lines(_ dataset: PriceDataset, _ printingID: String, market: Marketplace = .tcgplayer) -> [String] {
        if market == .cardmarket, let cardmarket = dataset.cardmarket, let p = price(cardmarket, printingID) {
            return lines(of: p, currency: cardmarket.currency, windowDays: dataset.windowDays)
        }
        guard let p = price(dataset.tcgplayer, printingID) else { return [] }
        let out = lines(of: p, currency: dataset.currency, windowDays: dataset.windowDays)
        return market == .cardmarket ? out + [dataset.source.isEmpty ? "TCGplayer" : dataset.source] : out
    }
}

/// The prices the app shows: the downloaded copy when it is newer than the
/// bundled one. Refreshed daily like the play rates (`PlayRateStore`).
struct PriceStore {
    static let resourceName = "prices"
    static let remoteURL = URL(string: "https://chezley.github.io/one-piece-tcg-collection/data/prices.json")!
    static let shared = PriceStore.cachedOrBundled()

    let dataset: PriceDataset

    init(dataset: PriceDataset) {
        self.dataset = dataset
    }

    init(data: Data) throws {
        self.dataset = try JSONDecoder().decode(PriceDataset.self, from: data)
    }

    /// Lines shown under an art on `market` ("Price €10.82", "7d avg €10.85").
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

    /// The newer of the downloaded and the bundled prices (by `updated`).
    static func preferred(cached: PriceDataset?, bundled: PriceDataset) -> PriceDataset {
        guard let cached, cached.updated > bundled.updated else { return bundled }
        return cached
    }

    static func cachedOrBundled(_ bundle: Bundle = .main) -> PriceStore {
        let cached = cacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap { try? PriceStore(data: $0).dataset }
        return PriceStore(dataset: preferred(cached: cached, bundled: bundled(bundle).dataset))
    }

    /// Downloads the latest prices for the next launch. Failures are ignored.
    static func refreshCache(session: URLSession = .shared) async {
        guard let cacheURL, let result = try? await session.data(from: remoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              (try? PriceStore(data: data)) != nil else { return }
        try? FileManager.default.createDirectory(at: cacheURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: cacheURL, options: .atomic)
    }
}
