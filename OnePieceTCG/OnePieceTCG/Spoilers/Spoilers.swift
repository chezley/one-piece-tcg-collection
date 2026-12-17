import Foundation

// Spoilers: the next sets Bandai has announced (release dates, contents,
// product and feature art), their card list (cards from Bandai's card list
// merged with the featured cards on Bandai's reveal site) and links to Bandai.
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
    /// Where an unofficial spoiler came from ("optcg.gg"); absent for Bandai's own card list.
    var source: String? = nil
    /// The card's page at that source.
    var sourceURL: String? = nil
}

struct SpoilerImage: Codable, Equatable, Hashable {
    /// Name the website mirrors it under (`art/<id>.webp`); the app loads `url` directly.
    let id: String
    let url: String
}

/// A card featured on Bandai's reveal site for the set (before it has full card data).
struct SpoilerReveal: Codable, Equatable, Hashable {
    let id: String
    let name: String
    /// Bandai's line about it ("Now Available as a Super Leader Alt-Art Card!").
    var caption: String? = nil
    var image: SpoilerImage? = nil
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
    /// Bandai's reveal site for the set, once it has one. Absent in older data.
    var revealURL: String? = nil
    /// The set on Bandai's card list, once it's listed. Absent in older data.
    var cardListURL: String? = nil
    /// OPTCG.GG's spoiler page, when `cards` includes its spoilers. Absent in older data.
    var communityURL: String? = nil
    /// Card Kaizoku's spoiler page for the set, when `cards` includes its spoilers. Absent in older data.
    var kaizokuURL: String? = nil
    /// Cards from Bandai's card list not yet in the catalog, by card ID.
    var cards: [SpoilerCard] = []
    /// Cards featured on the reveal site, in Bandai's order. Absent in older data.
    var reveals: [SpoilerReveal]? = nil
}

/// One row of a set's card list: full card data, a reveal-site feature, or both.
struct SpoilerEntry: Equatable, Identifiable, Hashable {
    let id: String
    let name: String
    var card: SpoilerCard? = nil
    var reveal: SpoilerReveal? = nil
}

struct SpoilerLink: Equatable {
    let label: String
    let url: String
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

    /// The set's card list: every card from Bandai's card list plus every card
    /// featured on its reveal site, one row per card number, sorted by number.
    static func cardList(_ set: SpoilerSet) -> [SpoilerEntry] {
        var byID: [String: SpoilerEntry] = [:]
        for c in set.cards { byID[c.id] = SpoilerEntry(id: c.id, name: c.name, card: c) }
        for r in set.reveals ?? [] {
            if byID[r.id] != nil { byID[r.id]?.reveal = r } else { byID[r.id] = SpoilerEntry(id: r.id, name: r.name, reveal: r) }
        }
        return byID.values.sorted { $0.id < $1.id }
    }

    /// Display names of unofficial spoiler sources.
    static let sourceNames: [String: String] = ["cardkaizoku.com": "Card Kaizoku", "optcg.gg": "OPTCG.GG"]

    /// "Card Kaizoku" or "OPTCG.GG" for a card from an unofficial source, nil for Bandai's own data.
    static func sourceName(_ card: SpoilerCard?) -> String? {
        guard let source = card?.source, !source.isEmpty else { return nil }
        return sourceNames[source] ?? source
    }

    /// Links for the set: Bandai's reveal site and card list when they exist, its
    /// product page, and the community spoiler pages (Card Kaizoku, OPTCG.GG) whose cards are used.
    static func setLinks(_ set: SpoilerSet) -> [SpoilerLink] {
        var links: [SpoilerLink] = []
        if let url = set.revealURL, !url.isEmpty { links.append(SpoilerLink(label: "Bandai's reveal site", url: url)) }
        if let url = set.cardListURL, !url.isEmpty { links.append(SpoilerLink(label: "Bandai's card list", url: url)) }
        links.append(SpoilerLink(label: "Official product page", url: set.url))
        if let url = set.kaizokuURL, !url.isEmpty { links.append(SpoilerLink(label: "Spoilers on Card Kaizoku", url: url)) }
        if let url = set.communityURL, !url.isEmpty { links.append(SpoilerLink(label: "Spoilers on OPTCG.GG", url: url)) }
        return links
    }

    /// "12 of 127 cards revealed", "3 cards revealed" or "No cards revealed yet".
    static func revealLabel(_ set: SpoilerSet) -> String {
        let n = cardList(set).count
        if n == 0 { return "No cards revealed yet" }
        let noun = n == 1 ? "card" : "cards"
        if let total = totalTypes(set.contents), total >= n { return "\(n) of \(total) \(noun) revealed" }
        return "\(n) \(noun) revealed"
    }

    /// The colors to offer as card-list filters. A starter deck only holds cards
    /// in its Leader's colors, so once its Leader is revealed only those are
    /// offered; every other set offers all six. In the usual color order.
    static func filterColors(_ set: SpoilerSet) -> [String] {
        let all = ["Red", "Green", "Blue", "Purple", "Black", "Yellow"]
        guard set.kind.localizedCaseInsensitiveContains("starter") else { return all }
        let leaderColors = Set(set.cards.filter { $0.category == "Leader" }.flatMap(\.colors))
        return leaderColors.isEmpty ? all : all.filter(leaderColors.contains)
    }

    /// Card-list rows matching every word of `query` (name, number, Bandai's
    /// caption, and for full cards category, trait and effect; case-insensitive)
    /// and, if given, a color. Reveal-only rows have no color, so a color filter
    /// leaves them out. Keeps the list's order.
    static func filterCardList(_ entries: [SpoilerEntry], query: String, color: String? = nil) -> [SpoilerEntry] {
        let words = query.lowercased().split(whereSeparator: \.isWhitespace).map(String.init)
        return entries.filter { e in
            if let color, !(e.card?.colors.contains(color) ?? false) { return false }
            if words.isEmpty { return true }
            var parts = [e.name, e.id, e.reveal?.caption ?? ""]
            if let c = e.card { parts += [c.category] + c.traits + [c.effect ?? "", c.trigger ?? ""] }
            let haystack = parts.joined(separator: " ").lowercased()
            return words.allSatisfy { haystack.contains($0) }
        }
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
