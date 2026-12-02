import Foundation

// Spoilers: the next sets Bandai has announced (release dates, contents,
// product and feature art) and, once Bandai lists them, their revealed cards.
// Built daily by tools/fetch_spoilers.py.
// Port of web/src/lib/spoilers.ts; tests mirror web/src/lib/spoilers.test.ts
// (OnePieceTCGTests/SpoilersTests.swift). Foundation-only.

struct SpoilerCard: Codable, Equatable, Identifiable, Hashable {
    let id: String
    let name: String
    let rarity: String
    let category: String
    let colors: [String]
    var cost: Int? = nil
    var life: Int? = nil
    var power: Int? = nil
    var counter: Int? = nil
    var attribute: String? = nil
    var traits: [String] = []
    var effect: String? = nil
    var trigger: String? = nil
    var imageURL: String? = nil
}

struct SpoilerImage: Codable, Equatable, Hashable {
    /// Name the website mirrors it under (`art/<id>.webp`); the app loads `url` directly.
    let id: String
    let url: String
}

struct SpoilerSet: Codable, Equatable, Identifiable, Hashable {
    /// Card-ID prefix, `OP19`.
    let id: String
    /// Product code, `OP-19`.
    let code: String
    let name: String
    /// "Booster Pack", "Extra Booster", "Starter Deck"…
    let kind: String
    /// `YYYY-MM-DD`.
    let releaseDate: String
    var preReleaseDate: String? = nil
    var price: String? = nil
    /// "126+1 types in total" (boosters) or the deck's contents.
    var contents: String? = nil
    var description: String? = nil
    var highlights: [String] = []
    var images: [SpoilerImage] = []
    /// Official product page.
    let url: String
    /// Revealed cards not yet in the catalog, by card ID.
    var cards: [SpoilerCard] = []
}

struct SpoilerDataset: Codable, Equatable {
    let generatedAt: String
    let sets: [SpoilerSet]

    static let empty = SpoilerDataset(generatedAt: "", sets: [])
}

enum Spoilers {
    /// Today's date in the user's time zone, `YYYY-MM-DD`.
    static func todayISO(_ now: Date = Date(), calendar: Calendar = .current) -> String {
        let c = calendar.dateComponents([.year, .month, .day], from: now)
        func pad(_ n: Int?, _ width: Int) -> String {
            let digits = String(n ?? 0)
            return String(repeating: "0", count: max(0, width - digits.count)) + digits
        }
        return "\(pad(c.year, 4))-\(pad(c.month, 2))-\(pad(c.day, 2))"
    }

    private static func dayNumber(_ day: String) -> Int {
        let parts = day.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return 0 }
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let date = utc.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2])) ?? Date(timeIntervalSince1970: 0)
        return Int((date.timeIntervalSince1970 / 86_400).rounded())
    }

    /// Whole days from `today` to `day` (both `YYYY-MM-DD`); negative once it's past.
    static func daysUntil(_ day: String, today: String) -> Int {
        dayNumber(day) - dayNumber(today)
    }

    /// "Out today", "Tomorrow", "In 16 days" or "Out now".
    static func countdownLabel(_ day: String, today: String) -> String {
        let n = daysUntil(day, today: today)
        if n < 0 { return "Out now" }
        if n == 0 { return "Out today" }
        if n == 1 { return "Tomorrow" }
        return "In \(n) days"
    }

    /// Sets not released before `today`, soonest first (ties by code).
    static func upcomingSets(_ sets: [SpoilerSet], today: String) -> [SpoilerSet] {
        sets.filter { $0.releaseDate >= today }
            .sorted { $0.releaseDate == $1.releaseDate ? $0.code < $1.code : $0.releaseDate < $1.releaseDate }
    }

    /// Card types in a booster from its contents: "126+1 types in total" → 127; nil if not stated.
    static func totalTypes(_ contents: String?) -> Int? {
        guard let contents,
              let regex = try? NSRegularExpression(pattern: #"(\d+(?:\s*\+\s*\d+)*)\s*types"#, options: [.caseInsensitive]),
              let match = regex.firstMatch(in: contents, range: NSRange(contents.startIndex..., in: contents)),
              let range = Range(match.range(at: 1), in: contents) else { return nil }
        return contents[range].split(separator: "+").reduce(0) { $0 + (Int($1.trimmingCharacters(in: .whitespaces)) ?? 0) }
    }

    /// "12 of 127 cards revealed", "3 cards revealed" or "No cards revealed yet".
    static func revealLabel(_ set: SpoilerSet) -> String {
        let n = set.cards.count
        if n == 0 { return "No cards revealed yet" }
        let noun = n == 1 ? "card" : "cards"
        if let total = totalTypes(set.contents), total >= n { return "\(n) of \(total) \(noun) revealed" }
        return "\(n) \(noun) revealed"
    }

    /// Revealed cards matching every word of `query` (name, ID, category, trait
    /// or effect; case-insensitive) and, if given, a color. Sorted by card ID.
    static func filterCards(_ cards: [SpoilerCard], query: String, color: String? = nil) -> [SpoilerCard] {
        let words = query.lowercased().split(whereSeparator: \.isWhitespace).map(String.init)
        return cards.filter { c in
            if let color, !c.colors.contains(color) { return false }
            if words.isEmpty { return true }
            let haystack = ([c.name, c.id, c.category] + c.traits + [c.effect ?? "", c.trigger ?? ""])
                .joined(separator: " ")
                .lowercased()
            return words.allSatisfy { haystack.contains($0) }
        }
        .sorted { $0.id < $1.id }
    }
}

/// The bundled spoilers, replaced by the daily download from the website.
/// Same pattern as `TournamentStore`.
struct SpoilerStore {
    static let resourceName = "spoilers"
    static let shared = SpoilerStore.cachedOrBundled()

    let dataset: SpoilerDataset

    init(dataset: SpoilerDataset) {
        self.dataset = dataset
    }

    init(data: Data) throws {
        self.dataset = try JSONDecoder().decode(SpoilerDataset.self, from: data)
    }

    static func bundled(_ bundle: Bundle = .main) -> SpoilerStore {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let store = try? SpoilerStore(data: data) else {
            return SpoilerStore(dataset: .empty)
        }
        return store
    }

    static let remoteURL = URL(string: "https://logposedeck.com/data/spoilers.json")!

    static var cacheURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("spoilers.json")
    }

    /// The newer of the downloaded and the bundled dataset (by `generatedAt`).
    static func preferred(cached: SpoilerDataset?, bundled: SpoilerDataset) -> SpoilerDataset {
        guard let cached, cached.generatedAt > bundled.generatedAt else { return bundled }
        return cached
    }

    static func cachedOrBundled(_ bundle: Bundle = .main) -> SpoilerStore {
        let cached = cacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap { try? SpoilerStore(data: $0).dataset }
        return SpoilerStore(dataset: preferred(cached: cached, bundled: bundled(bundle).dataset))
    }

    /// Downloads the latest spoilers for the next launch. Failures are ignored.
    static func refreshCache(session: URLSession = .shared) async {
        guard let cacheURL, let result = try? await session.data(from: remoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              (try? SpoilerStore(data: data)) != nil else { return }
        try? FileManager.default.createDirectory(at: cacheURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: cacheURL, options: .atomic)
    }
}
