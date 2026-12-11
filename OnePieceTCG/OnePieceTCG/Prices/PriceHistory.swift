import Foundation

/// Price history: a year of daily prices per printing, for the Stats tab's
/// collection value chart and movers and the card page's price chart. Port of
/// the website's `web/src/lib/priceHistory.ts` — change them together (tests:
/// `PriceHistoryTests.swift` ↔ `priceHistory.test.ts`).
///
/// Built by `tools/fetch_prices.py` into `Prices/price-history.json`, which the
/// app bundles and downloads from the website like the prices. To stay small
/// it keeps, per printing and marketplace, only the days the price moved (by
/// 3% and 5 cents at least): a flat list [day, cents, day, cents, ...], `day`
/// counting from the file's `start`. A price holds until the next point; 0
/// cents means the printing had no price from that day on. Prices are each
/// day's lowest listing, the price the app shows. History starts when the
/// pipeline started recording (2026-11-30).
struct MarketHistory: Codable, Equatable {
    var currency: String
    /// Printing ID → [day, cents, day, cents, ...].
    var prices: [String: [Int]]
}

struct PriceHistoryFile: Codable, Equatable {
    /// YYYY-MM-DD of the last recorded day.
    var updated: String
    /// YYYY-MM-DD of day 0.
    var start: String
    var tcgplayer: MarketHistory? = nil
    var cardmarket: MarketHistory? = nil

    static let empty = PriceHistoryFile(updated: "", start: "")
}

struct HistoryRange: Identifiable, Equatable {
    let id: String
    let label: String
    let days: Int
}

/// Daily price of one printing (nil on days it had none).
struct PricePoint: Equatable {
    /// YYYY-MM-DD.
    let date: String
    let value: Double?
}

struct PrintingHistory: Equatable {
    let currency: String
    /// Marketplace the prices are from (Cardmarket falls back to TCGplayer).
    let market: Marketplace
    let points: [PricePoint]
}

/// Collection value on one day (currency units).
struct ValuePoint: Equatable {
    let date: String
    let value: Double
}

struct ValueHistory: Equatable {
    let currency: String
    let points: [ValuePoint]
    /// Owned copies with no price on the last day (not counted).
    let unpriced: Int
}

struct Mover: Equatable {
    let printing: String
    let copies: Int
    /// Price per copy at the start and end of the period.
    let from: Double
    let to: Double
    /// to − from, per copy.
    let change: Double
    /// Change in percent of `from`.
    let percent: Double
}

struct Movers: Equatable {
    let currency: String
    /// Biggest rises per copy first.
    let risers: [Mover]
    /// Biggest falls per copy first.
    let fallers: [Mover]
}

enum PriceHistory {
    static let ranges: [HistoryRange] = [
        HistoryRange(id: "7d", label: "7d", days: 7),
        HistoryRange(id: "30d", label: "30d", days: 30),
        HistoryRange(id: "90d", label: "90d", days: 90),
        HistoryRange(id: "1y", label: "1y", days: 365),
    ]

    private static func floorDiv(_ a: Int, _ b: Int) -> Int {
        let q = a / b
        return (a % b != 0 && (a < 0) != (b < 0)) ? q - 1 : q
    }

    /// Days since 1970-01-01 of a YYYY-MM-DD date (proleptic Gregorian, no time zones).
    static func dayNumber(_ iso: String) -> Int {
        let parts = iso.split(separator: "-").map { Int($0) ?? 0 }
        guard parts.count == 3 else { return 0 }
        let (y0, m, d) = (parts[0], parts[1], parts[2])
        let y = m <= 2 ? y0 - 1 : y0
        let era = floorDiv(y, 400)
        let yoe = y - era * 400
        let doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /// The YYYY-MM-DD date of a day number (inverse of `dayNumber`).
    static func isoDate(_ day: Int) -> String {
        let z = day + 719468
        let era = floorDiv(z, 146097)
        let doe = z - era * 146097
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let d = doy - (153 * mp + 2) / 5 + 1
        let m = mp < 10 ? mp + 3 : mp - 9
        let y = yoe + era * 400 + (m <= 2 ? 1 : 0)
        return String(format: "%04d-%02d-%02d", y, m, d)
    }

    /// Price in cents on `day` (counted from the file's start); nil when it had none.
    static func centsOnDay(_ series: [Int]?, _ day: Int) -> Int? {
        guard let series else { return nil }
        var cents = 0
        var i = 0
        while i + 1 < series.count && series[i] <= day {
            cents = series[i + 1]
            i += 2
        }
        return cents > 0 ? cents : nil
    }

    /// First day (from the file's start) any printing of the marketplace has a price; nil when none.
    private static func firstDay(_ market: MarketHistory?) -> Int? {
        var first: Int?
        for series in (market?.prices ?? [:]).values where series.count >= 2 {
            if first == nil || series[0] < first! { first = series[0] }
        }
        return first
    }

    private static func market(_ file: PriceHistoryFile, _ market: Marketplace) -> MarketHistory? {
        market == .cardmarket ? file.cardmarket : file.tcgplayer
    }

    /// The days a chart of the last `days` days shows, counted from the file's start; nil without data.
    private static func window(_ file: PriceHistoryFile, _ market: MarketHistory?, _ days: Int) -> ClosedRange<Int>? {
        guard !file.updated.isEmpty, !file.start.isEmpty, let first = firstDay(market) else { return nil }
        let to = dayNumber(file.updated) - dayNumber(file.start)
        let from = max(first, to - days + 1)
        return from <= to ? from...to : nil
    }

    /// Daily prices of one printing over the last `days` days on `market`. A
    /// printing Cardmarket has no history for falls back to TCGplayer's, like
    /// the price lines. Nil when it has no price in the range.
    static func printingHistory(_ file: PriceHistoryFile, _ printingID: String, market: Marketplace, days: Int) -> PrintingHistory? {
        let order: [Marketplace] = market == .cardmarket ? [.cardmarket, .tcgplayer] : [.tcgplayer]
        for m in order {
            guard let list = self.market(file, m), let series = list.prices[printingID],
                  let range = window(file, list, days) else { continue }
            let start = dayNumber(file.start)
            let points = range.map { day -> PricePoint in
                let cents = centsOnDay(series, day)
                return PricePoint(date: isoDate(start + day), value: cents.map { Double($0) / 100 })
            }
            if points.contains(where: { $0.value != nil }) {
                return PrintingHistory(currency: list.currency, market: m, points: points)
            }
        }
        return nil
    }

    /// The collection's value each day over the last `days` days: copies ×
    /// that day's price per printing, on `market` only (no fallback, so
    /// currencies never mix). Before a printing's first recorded price it
    /// counts at that first price, so the value only moves when prices do, not
    /// when a printing starts being tracked. Nil when the marketplace has no history.
    static func collectionValue(_ file: PriceHistoryFile, ownedByPrinting: [String: Int], market: Marketplace, days: Int) -> ValueHistory? {
        guard let list = self.market(file, market), let range = window(file, list, days) else { return nil }
        var totals = [Int](repeating: 0, count: range.count)
        var unpriced = 0
        for (printing, copies) in ownedByPrinting where copies > 0 {
            let series = list.prices[printing]
            let first = (series?.count ?? 0) >= 2 ? series : nil
            for day in range {
                let cents: Int?
                if let first, day < first[0] { cents = first[1] } else { cents = centsOnDay(series, day) }
                totals[day - range.lowerBound] += (cents ?? 0) * copies
            }
            if centsOnDay(series, range.upperBound) == nil { unpriced += copies }
        }
        let start = dayNumber(file.start)
        return ValueHistory(
            currency: list.currency,
            points: totals.enumerated().map { ValuePoint(date: isoDate(start + range.lowerBound + $0.offset), value: Double($0.element) / 100) },
            unpriced: unpriced
        )
    }

    /// The owned printings whose price moved most over the last `days` days
    /// (default a week) on `market`: up to `limit` risers and fallers, by the
    /// change per copy (ties: bigger percentage, then printing ID). Printings
    /// without a price at either end are left out. Nil without history.
    static func movers(_ file: PriceHistoryFile, ownedByPrinting: [String: Int], market: Marketplace, days: Int = 7, limit: Int = 5) -> Movers? {
        guard let list = self.market(file, market), let range = window(file, list, days + 1) else { return nil }
        var all: [Mover] = []
        for (printing, copies) in ownedByPrinting where copies > 0 {
            let series = list.prices[printing]
            guard let from = centsOnDay(series, range.lowerBound), let to = centsOnDay(series, range.upperBound), from != to else { continue }
            all.append(Mover(printing: printing, copies: copies, from: Double(from) / 100, to: Double(to) / 100,
                             change: Double(to - from) / 100, percent: Double(to - from) / Double(from) * 100))
        }
        let byMove: (Mover, Mover) -> Bool = { a, b in
            if abs(a.change) != abs(b.change) { return abs(a.change) > abs(b.change) }
            if abs(a.percent) != abs(b.percent) { return abs(a.percent) > abs(b.percent) }
            return a.printing < b.printing
        }
        return Movers(
            currency: list.currency,
            risers: Array(all.filter { $0.change > 0 }.sorted(by: byMove).prefix(limit)),
            fallers: Array(all.filter { $0.change < 0 }.sorted(by: byMove).prefix(limit))
        )
    }

    /// "+12%", "-3%", "0%" (rounded half away from zero, the same on web and iOS).
    static func formatPercent(_ percent: Double) -> String {
        let rounded = Int(abs(percent).rounded())
        if rounded == 0 { return "0%" }
        return "\(percent < 0 ? "-" : "+")\(rounded)%"
    }
}

/// The price history the app shows: the downloaded copy when it is newer than
/// the bundled one. Refreshed daily like the prices (`PriceStore`).
struct PriceHistoryStore {
    static let resourceName = "price-history"
    static let remoteURL = URL(string: "https://logposedeck.com/data/price-history.json")!
    static let shared = PriceHistoryStore.cachedOrBundled()

    let file: PriceHistoryFile

    static func decode(_ data: Data) -> PriceHistoryFile? {
        try? JSONDecoder().decode(PriceHistoryFile.self, from: data)
    }

    /// The bundled `price-history.json`; nil if it's missing or unreadable.
    static func bundled(_ bundle: Bundle = .main) -> PriceHistoryFile? {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return nil }
        return decode(data)
    }

    static var cacheURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("price-history.json")
    }

    /// The newer of the downloaded and the bundled history (by `updated`).
    static func preferred(cached: PriceHistoryFile?, bundled: PriceHistoryFile?) -> PriceHistoryFile {
        guard let cached else { return bundled ?? .empty }
        guard let bundled else { return cached }
        return cached.updated > bundled.updated ? cached : bundled
    }

    static func cachedOrBundled(_ bundle: Bundle = .main) -> PriceHistoryStore {
        let cached = cacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap(decode)
        return PriceHistoryStore(file: preferred(cached: cached, bundled: bundled(bundle)))
    }

    /// Downloads the latest history for the next launch. Failures are ignored.
    static func refreshCache(session: URLSession = .shared) async {
        guard let cacheURL, let result = try? await session.data(from: remoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200, decode(data) != nil else { return }
        try? FileManager.default.createDirectory(at: cacheURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: cacheURL, options: .atomic)
    }
}
