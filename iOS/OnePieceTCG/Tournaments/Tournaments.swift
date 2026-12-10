import Foundation

// Tournament results for the Tournaments tab: official Bandai events (World
// Finals, Championships, Regionals, Treasure Cups), ChinoizeCups, big online
// events, community events and Japan's official events, built by
// tools/fetch_tournaments.py from Limitless TCG, OPTCG.GG and Bandai TCG+.
// Port of web/src/lib/tournaments.ts; tests mirror web/src/lib/tournaments.test.ts
// (OnePieceTCGTests/TournamentsTests.swift). Foundation-only.

struct TournamentRecord: Codable, Equatable {
    let wins: Int
    let losses: Int
    let ties: Int
}

struct TournamentStanding: Codable, Equatable {
    let place: Int
    let player: String
    /// Leader card ID.
    let leader: String
    /// Swiss record, when the event publishes it.
    var record: TournamentRecord? = nil
    /// Main deck (card ID -> copies), when the event publishes lists.
    var cards: [String: Int]? = nil

    var hasList: Bool { !(cards ?? [:]).isEmpty }
}

struct TournamentEvent: Codable, Equatable, Identifiable, Hashable {
    let id: String
    let name: String
    /// Day of the event, `YYYY-MM-DD`.
    let date: String
    /// worlds | championship | regional | treasure | qualifier | chinoize | online | community
    let kind: String
    /// ISO country code; `nil` for online events.
    var country: String? = nil
    /// Set the event was played in (`OP16`).
    var format: String? = nil
    var players: Int? = nil
    let url: String
    /// Top placings, best first.
    let standings: [TournamentStanding]

    static func == (lhs: TournamentEvent, rhs: TournamentEvent) -> Bool { lhs.id == rhs.id }
    func hash(into hasher: inout Hasher) { hasher.combine(id) }
}

struct TournamentDataset: Codable, Equatable {
    let generatedAt: String
    /// Newest first.
    let events: [TournamentEvent]

    static let empty = TournamentDataset(generatedAt: "", events: [])
}

/// The filter chips at the top of the tab.
enum TournamentGroup: String, CaseIterable, Identifiable {
    case all, official, chinoize, online
    var id: String { rawValue }

    var label: String {
        switch self {
        case .all: return "All"
        case .official: return "Official"
        case .chinoize: return "ChinoizeCup"
        case .online: return "Community"
        }
    }
}

/// A published decklist turned into a deck the app can save.
struct DeckImport: Equatable {
    let leaderID: String
    /// Main-deck copies that can go in a deck (rules applied).
    let cards: [String: Int]
    /// Copies left out: cards missing from the catalog or breaking a deck rule.
    let skipped: [String: Int]
}

enum Tournaments {
    static let kindLabels: [String: String] = [
        "worlds": "World Finals",
        "championship": "Championship",
        "regional": "Regional",
        "treasure": "Treasure Cup",
        "qualifier": "ChinoizeCup Qualifier",
        "chinoize": "ChinoizeCup",
        "online": "Online",
        "community": "Community",
    ]

    static func kindLabel(_ kind: String) -> String { kindLabels[kind] ?? kind }

    /// Which chip an event belongs to: Bandai's own events, ChinoizeCups (incl. their
    /// qualifiers) or other online and community events (the "Community" chip; its
    /// id stays `online` so it matches the web app's links).
    static func group(of kind: String) -> TournamentGroup {
        switch kind {
        case "chinoize", "qualifier": return .chinoize
        case "online", "community": return .online
        default: return .official
        }
    }

    /// The site an event's results come from, for its "Full results on …" link.
    static func sourceName(_ url: String) -> String {
        guard let match = url.range(of: #"^https?://[^/?#]+"#, options: [.regularExpression, .caseInsensitive]) else { return "" }
        let host = url[match].split(separator: "/").last.map { $0.lowercased() } ?? ""
        if host.hasSuffix("limitlesstcg.com") { return "Limitless TCG" }
        if host.hasSuffix("optcg.gg") { return "OPTCG.GG" }
        if host.hasSuffix("bandai-tcg-plus.com") { return "Bandai TCG+" }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }

    /// "1st", "2nd", "3rd", "4th", "11th", "21st"…
    static func placeLabel(_ place: Int) -> String {
        let mod100 = place % 100
        if (11...13).contains(mod100) { return "\(place)th" }
        switch place % 10 {
        case 1: return "\(place)st"
        case 2: return "\(place)nd"
        case 3: return "\(place)rd"
        default: return "\(place)th"
        }
    }

    /// "5-1" or "4-2-1" (with ties).
    static func recordLabel(_ r: TournamentRecord) -> String {
        r.ties > 0 ? "\(r.wins)-\(r.losses)-\(r.ties)" : "\(r.wins)-\(r.losses)"
    }

    /// Flag emoji of an ISO country code ("BG" → 🇧🇬); empty for online events or odd codes.
    static func flagEmoji(_ country: String?) -> String {
        guard let country, country.count == 2,
              country.unicodeScalars.allSatisfy({ ("A"..."Z").contains($0) || ("a"..."z").contains($0) }) else { return "" }
        return String(String.UnicodeScalarView(country.uppercased().unicodeScalars.compactMap {
            Unicode.Scalar(0x1F1E6 + $0.value - 65)
        }))
    }

    /// Placings in the event that published a full decklist.
    static func listCount(_ event: TournamentEvent) -> Int {
        event.standings.filter(\.hasList).count
    }

    /// The event's winner, if its standings are known.
    static func winner(of event: TournamentEvent) -> TournamentStanding? {
        event.standings.first { $0.place == 1 }
    }

    /// Events in a group whose name, country, set, a player or a Leader (ID or
    /// name, via `leaderName`) matches every word of `query`. Case-insensitive.
    static func filter(
        _ events: [TournamentEvent],
        group: TournamentGroup,
        query: String,
        leaderName: (String) -> String? = { _ in nil }
    ) -> [TournamentEvent] {
        let words = query.lowercased().split(whereSeparator: \.isWhitespace).map(String.init)
        return events.filter { e in
            if group != .all && self.group(of: e.kind) != group { return false }
            if words.isEmpty { return true }
            let haystack = ([e.name, e.country ?? "", e.format ?? "", kindLabel(e.kind)]
                + e.standings.flatMap { [$0.player, $0.leader, leaderName($0.leader) ?? ""] })
                .joined(separator: " ")
                .lowercased()
            return words.allSatisfy { haystack.contains($0) }
        }
    }

    /// Set number of an `OPnn` / `OPnn.5` format, or nil for anything else.
    private static func formatNumber(_ format: String?) -> Double? {
        guard let format, format.range(of: #"^[Oo][Pp]\d+(\.\d+)?$"#, options: .regularExpression) != nil else { return nil }
        return Double(format.dropFirst(2))
    }

    /// The newest format in the data (`OP18`), the one the tab shows; nil when no event has one.
    static func currentFormat(_ events: [TournamentEvent]) -> String? {
        var best: (format: String, number: Double)?
        for e in events {
            if let n = formatNumber(e.format), best == nil || n > best!.number { best = (e.format!.uppercased(), n) }
        }
        return best?.format
    }

    /// Events played in `format` (case-insensitive); every event when `format` is nil.
    static func events(_ events: [TournamentEvent], inFormat format: String?) -> [TournamentEvent] {
        guard let format else { return events }
        return events.filter { ($0.format ?? "").uppercased() == format.uppercased() }
    }

    /// Turns a published decklist into a deck the app can save. Cards are
    /// added in ID order under the normal deck rules (colors, 4 copies, 50
    /// cards); anything unknown or illegal is reported in `skipped` instead.
    /// `nil` when the standing has no list or its Leader isn't a known Leader card.
    static func deckImport(_ standing: TournamentStanding, lookup: (String) -> DeckCard?) -> DeckImport? {
        guard let list = standing.cards, let leader = lookup(standing.leader), leader.category == .leader else { return nil }
        var cards: [String: Int] = [:]
        var skipped: [String: Int] = [:]
        for id in list.keys.sorted() {
            let wanted = list[id] ?? 0
            let card = lookup(id)
            var added = 0
            while let card, added < wanted, DeckRules.additionViolation(adding: card, to: cards, leader: leader) == nil {
                cards[id, default: 0] += 1
                added += 1
            }
            if added < wanted { skipped[id] = wanted - added }
        }
        return DeckImport(leaderID: leader.id, cards: cards, skipped: skipped)
    }

    /// Name of a deck imported from a tournament: "Monkey.D.Luffy · 1st Treasure Cup Sofia".
    static func importedDeckName(event: TournamentEvent, standing: TournamentStanding, leaderName: String) -> String {
        "\(leaderName) · \(placeLabel(standing.place)) \(event.name)"
    }
}

/// The bundled results, replaced by the daily download from the website.
/// Same pattern as `PlayRateStore`.
struct TournamentStore {
    static let resourceName = "tournaments"
    static let shared = TournamentStore.cachedOrBundled()

    let dataset: TournamentDataset

    init(dataset: TournamentDataset) {
        self.dataset = dataset
    }

    init(data: Data) throws {
        self.dataset = try JSONDecoder().decode(TournamentDataset.self, from: data)
    }

    static func bundled(_ bundle: Bundle = .main) -> TournamentStore {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let store = try? TournamentStore(data: data) else {
            return TournamentStore(dataset: .empty)
        }
        return store
    }

    static let remoteURL = URL(string: "https://logposedeck.com/data/tournaments.json")!

    static var cacheURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("tournaments.json")
    }

    /// The newer of the downloaded and the bundled dataset (by `generatedAt`).
    static func preferred(cached: TournamentDataset?, bundled: TournamentDataset) -> TournamentDataset {
        guard let cached, cached.generatedAt > bundled.generatedAt else { return bundled }
        return cached
    }

    static func cachedOrBundled(_ bundle: Bundle = .main) -> TournamentStore {
        let cached = cacheURL.flatMap { try? Data(contentsOf: $0) }.flatMap { try? TournamentStore(data: $0).dataset }
        return TournamentStore(dataset: preferred(cached: cached, bundled: bundled(bundle).dataset))
    }

    /// Downloads the latest results for the next launch. Failures are ignored.
    static func refreshCache(session: URLSession = .shared) async {
        guard let cacheURL, let result = try? await session.data(from: remoteURL) else { return }
        let (data, response) = result
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              (try? TournamentStore(data: data)) != nil else { return }
        try? FileManager.default.createDirectory(at: cacheURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: cacheURL, options: .atomic)
    }
}
