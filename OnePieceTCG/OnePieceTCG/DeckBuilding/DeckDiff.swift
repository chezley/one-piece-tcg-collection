import Foundation

// Deck diff: compares a deck with the published tournament decklists for the
// same Leader. Finds the closest lists by card overlap (sum over cards of the
// smaller copy count), lists the changes that turn the deck into one of them
// ("+2 Card A, −3 Card B") and the staples of the Leader's top lists that the
// deck doesn't run. Built from tournaments.json, which the app already loads.
// Port of web/src/lib/deckDiff.ts — keep the two in step. Tests mirror
// web/src/lib/deckDiff.test.ts (OnePieceTCGTests/DeckDiffTests.swift).
// Foundation-only.

enum DeckDiff {
    /// A card is a staple when at least this share of the Leader's top lists play it.
    static let stapleShare = 0.8

    /// A published list the deck can be compared with.
    struct ReferenceList: Equatable {
        let event: TournamentEvent
        let standing: TournamentStanding
        /// Cards the deck and the list share: sum over cards of the smaller copy count.
        let overlap: Int
    }

    /// One change that moves the deck toward a list: add (`delta` > 0) or cut copies.
    struct Line: Equatable, Identifiable {
        let id: String
        /// Copies to add (positive) or cut (negative).
        let delta: Int
        /// Copies in the deck now.
        let ours: Int
        /// Copies in the list.
        let theirs: Int
    }

    struct Staple: Equatable, Identifiable {
        let id: String
        /// Share of the top lists that play it, 0…1.
        let share: Double
        /// Copies to add: the average copies in the lists that play it, rounded, 1…4.
        let copies: Int
    }

    /// Sum over cards of min(copies in a, copies in b).
    static func overlap(_ a: [String: Int], _ b: [String: Int]) -> Int {
        a.reduce(0) { sum, entry in sum + max(0, min(entry.value, b[entry.key, default: 0])) }
    }

    /// Every placing with a published list for `leaderID`.
    private static func lists(_ events: [TournamentEvent], leaderID: String) -> [(event: TournamentEvent, standing: TournamentStanding)] {
        events.flatMap { event in
            event.standings
                .filter { $0.leader == leaderID && $0.hasList }
                .map { (event: event, standing: $0) }
        }
    }

    /// The Leader's published lists, closest to the deck first: most overlap,
    /// then the newer event, then the better placing, then event ID (stable order).
    static func closestLists(_ events: [TournamentEvent], leaderID: String, cards: [String: Int]) -> [ReferenceList] {
        lists(events, leaderID: leaderID)
            .map { ReferenceList(event: $0.event, standing: $0.standing, overlap: overlap(cards, $0.standing.cards ?? [:])) }
            .sorted { a, b in
                if a.overlap != b.overlap { return a.overlap > b.overlap }
                if a.event.date != b.event.date { return a.event.date > b.event.date }
                if a.standing.place != b.standing.place { return a.standing.place < b.standing.place }
                return a.event.id < b.event.id
            }
    }

    /// Changes that turn `cards` into `list`: additions first, then cuts, each
    /// biggest change first, ties by card ID. Empty when they match.
    static func diff(_ cards: [String: Int], _ list: [String: Int]) -> [Line] {
        let ids = Set(cards.keys).union(list.keys)
        let lines = ids.compactMap { id -> Line? in
            let ours = max(0, cards[id, default: 0])
            let theirs = max(0, list[id, default: 0])
            return theirs == ours ? nil : Line(id: id, delta: theirs - ours, ours: ours, theirs: theirs)
        }
        let adds = lines.filter { $0.delta > 0 }.sorted { $0.delta != $1.delta ? $0.delta > $1.delta : $0.id < $1.id }
        let cuts = lines.filter { $0.delta < 0 }.sorted { $0.delta != $1.delta ? $0.delta < $1.delta : $0.id < $1.id }
        return adds + cuts
    }

    /// The Leader's top lists: its top-8 lists when there are any, else every
    /// list (the same lists the health check averages).
    static func topLists(_ events: [TournamentEvent], leaderID: String) -> [TournamentStanding] {
        let all = lists(events, leaderID: leaderID).map(\.standing)
        let top = all.filter { $0.place >= 1 && $0.place <= DeckHealth.topCut }
        return top.isEmpty ? all : top
    }

    /// Cards played in at least `share` of the Leader's top lists, most played
    /// first, ties by card ID. Empty when the Leader has no lists.
    static func staples(_ events: [TournamentEvent], leaderID: String, share: Double = stapleShare) -> [Staple] {
        let top = topLists(events, leaderID: leaderID)
        guard !top.isEmpty else { return [] }
        var played: [String: (lists: Int, copies: Int)] = [:]
        for standing in top {
            for (id, n) in standing.cards ?? [:] where n > 0 {
                let p = played[id] ?? (0, 0)
                played[id] = (p.lists + 1, p.copies + n)
            }
        }
        // Compare whole lists (with a little slack) so 4 of 5 counts as 80% despite floating point.
        let needed = share * Double(top.count) - 1e-9
        return played
            .filter { Double($0.value.lists) >= needed }
            .map { id, p in
                let average = (Double(p.copies) / Double(p.lists)).rounded(.toNearestOrAwayFromZero)
                return Staple(id: id, share: Double(p.lists) / Double(top.count), copies: min(4, max(1, Int(average))))
            }
            .sorted { $0.share != $1.share ? $0.share > $1.share : $0.id < $1.id }
    }

    /// Staples of the Leader's top lists that the deck doesn't run at all.
    static func missingStaples(_ events: [TournamentEvent], leaderID: String, cards: [String: Int], share: Double = stapleShare) -> [Staple] {
        staples(events, leaderID: leaderID, share: share).filter { cards[$0.id, default: 0] <= 0 }
    }

    /// "+2 Name" or "−3 Name" (with a real minus sign).
    static func changeLabel(_ delta: Int, _ name: String) -> String {
        "\(delta > 0 ? "+" : "−")\(abs(delta)) \(name)"
    }

    /// How many copies applying the change would actually move under the deck
    /// rules: for an addition, as many as fit (copy limit, 50 cards, colors; 0
    /// when none can be added or the card is unknown); for a cut, up to the
    /// copies in the deck.
    static func applicableCopies(id: String, delta: Int, card: DeckCard?, counts: [String: Int], leader: DeckCard?) -> Int {
        if delta < 0 { return min(-delta, counts[id, default: 0]) }
        guard let card, delta != 0 else { return 0 }
        return DeckRules.addableCopies(of: card, to: counts, leader: leader, wanted: delta)
    }

    /// "Treasure Cup Sofia · 1st · 2026-11-01" — which list a diff is against.
    static func listLabel(event: TournamentEvent, standing: TournamentStanding) -> String {
        "\(event.name) · \(Tournaments.placeLabel(standing.place)) · \(event.date)"
    }
}
