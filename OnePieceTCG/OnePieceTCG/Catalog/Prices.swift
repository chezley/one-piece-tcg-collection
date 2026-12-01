import Foundation

/// Card prices: the lowest listing and the 7-day average of each printing.
/// Port of the website's `web/src/lib/prices.ts` — change them together
/// (tests: `PricesTests.swift` ↔ `prices.test.ts`).
///
/// Built daily by `tools/fetch_prices.py` from TCGplayer prices (via the
/// OPTCG API) into `Prices/prices.json`, which the app bundles and downloads
/// from the website. Keyed by printing ID (`OP01-120`, `OP01-120_p2`,
/// `OP01-120_r1`): every art has its own price.
struct PrintingPrice: Codable, Equatable {
    /// Lowest price the printing is listed for.
    var low: Double?
    /// Average market price over the last `windowDays` days.
    var avg7: Double?
}

struct PriceDataset: Codable, Equatable {
    var source: String
    var currency: String
    /// YYYY-MM-DD of the last refresh.
    var updated: String
    var windowDays: Int
    var prices: [String: PrintingPrice]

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

    /// The price of one printing; nil when there is none.
    static func price(_ dataset: PriceDataset, _ printingID: String) -> PrintingPrice? {
        guard let p = dataset.prices[printingID], p.low != nil || p.avg7 != nil else { return nil }
        return p
    }

    /// ["Low $13.25", "7d avg $22.10"]: the lines shown under a card number.
    static func lines(_ dataset: PriceDataset, _ printingID: String) -> [String] {
        guard let p = price(dataset, printingID) else { return [] }
        var out: [String] = []
        if let low = p.low { out.append("Low \(format(low, currency: dataset.currency))") }
        if let avg = p.avg7 { out.append("\(dataset.windowDays)d avg \(format(avg, currency: dataset.currency))") }
        return out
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

    /// Lines shown under a printing's card number ("Low $13.25", "7d avg $22.10").
    func lines(_ printingID: String) -> [String] {
        Prices.lines(dataset, printingID)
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
