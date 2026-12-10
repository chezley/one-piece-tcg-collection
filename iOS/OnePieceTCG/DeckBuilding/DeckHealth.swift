import Foundation

// Deck health check: grades a deck's shape (cost curve, counters, Triggers,
// Blockers, card types) and compares it with the average published
// tournament decklist for the same Leader (top-8 lists when there are any).
// The benchmark is built from tournaments.json, which the app already
// downloads for the Tournaments tab, so the data pipeline doesn't change.
// Port of web/src/lib/deckHealth.ts — keep the two in step. Tests mirror
// web/src/lib/deckHealth.test.ts (OnePieceTCGTests/DeckHealthTests.swift).
// Foundation-only.

enum DeckHealth {
    /// The card fields the health check reads.
    struct HealthCard: Equatable {
        let id: String
        var category: CardCategory?
        var cost: Int?
        var counter: Int?
        var trigger: String?
        var effect: String?
    }

    /// Highest cost with its own bar; dearer cards count in this last bar ("10+").
    static let curveMax = 10
    /// A list counts as "top 8" when it placed this high or better.
    static let topCut = 8

    /// How far the deck may be from the benchmark before a note is shown. One
    /// place for every threshold, so they are easy to tune (same values on the web).
    enum Thresholds {
        /// Total counter value, in counter points.
        static let counterTotal = 3000.0
        /// Copies of +1000 or of +2000 counter cards.
        static let counterCards = 3.0
        /// Copies of cards without a counter.
        static let noCounter = 4.0
        static let triggers = 3.0
        static let blockers = 3.0
        static let characters = 4.0
        static let events = 4.0
        static let stages = 2.0
        /// Average cost of the main deck.
        static let averageCost = 0.5
    }

    enum Metric: String, CaseIterable, Identifiable {
        case cards, averageCost, counterTotal, counter1000, counter2000, noCounter, triggers, blockers, characters, events, stages
        var id: String { rawValue }
    }

    struct Metrics: Equatable {
        /// Main-deck cards counted (cards missing from the catalog are skipped).
        var cards = 0.0
        /// Copies per cost, index 0…curveMax (the last holds curveMax and up).
        var curve = [Double](repeating: 0, count: DeckHealth.curveMax + 1)
        /// Average cost of cards that have one; 0 for an empty deck.
        var averageCost = 0.0
        var counterTotal = 0.0
        var counter1000 = 0.0
        var counter2000 = 0.0
        var noCounter = 0.0
        var triggers = 0.0
        var blockers = 0.0
        var characters = 0.0
        var events = 0.0
        var stages = 0.0

        subscript(metric: Metric) -> Double {
            get {
                switch metric {
                case .cards: cards
                case .averageCost: averageCost
                case .counterTotal: counterTotal
                case .counter1000: counter1000
                case .counter2000: counter2000
                case .noCounter: noCounter
                case .triggers: triggers
                case .blockers: blockers
                case .characters: characters
                case .events: events
                case .stages: stages
                }
            }
            set {
                switch metric {
                case .cards: cards = newValue
                case .averageCost: averageCost = newValue
                case .counterTotal: counterTotal = newValue
                case .counter1000: counter1000 = newValue
                case .counter2000: counter2000 = newValue
                case .noCounter: noCounter = newValue
                case .triggers: triggers = newValue
                case .blockers: blockers = newValue
                case .characters: characters = newValue
                case .events: events = newValue
                case .stages: stages = newValue
                }
            }
        }
    }

    /// Whether the card has the [Blocker] keyword itself (not "gains [Blocker]").
    static func isBlocker(_ card: HealthCard) -> Bool {
        (card.effect ?? "").range(of: #"(^|\n)\s*\[Blocker\]"#, options: .regularExpression) != nil
    }

    static func hasTrigger(_ card: HealthCard) -> Bool {
        !(card.trigger ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// Metrics of one main deck (card ID → copies). Unknown cards are skipped.
    static func metrics(_ cards: [String: Int], lookup: (String) -> HealthCard?) -> Metrics {
        var m = Metrics()
        var costSum = 0.0
        var costed = 0.0
        for id in cards.keys.sorted() {
            let n = Double(cards[id] ?? 0)
            guard n > 0, let card = lookup(id) else { continue }
            m.cards += n
            if let cost = card.cost {
                m.curve[min(max(cost, 0), curveMax)] += n
                costSum += Double(cost) * n
                costed += n
            }
            let counter = card.counter ?? 0
            m.counterTotal += Double(counter) * n
            if counter == 1000 { m.counter1000 += n }
            else if counter == 2000 { m.counter2000 += n }
            else if counter == 0 { m.noCounter += n }
            if hasTrigger(card) { m.triggers += n }
            if isBlocker(card) { m.blockers += n }
            switch card.category {
            case .character: m.characters += n
            case .event: m.events += n
            case .stage: m.stages += n
            default: break
            }
        }
        m.averageCost = costed > 0 ? costSum / costed : 0
        return m
    }

    /// Field-by-field mean of several decks' metrics; nil when there are none.
    static func average(_ all: [Metrics]) -> Metrics? {
        guard !all.isEmpty else { return nil }
        let count = Double(all.count)
        var m = Metrics()
        for metric in Metric.allCases {
            m[metric] = all.reduce(0) { $0 + $1[metric] } / count
        }
        m.curve = (0...curveMax).map { i in all.reduce(0) { $0 + $1.curve[i] } / count }
        return m
    }

    struct Benchmark: Equatable {
        let metrics: Metrics
        /// Decklists averaged.
        let lists: Int
        /// True when only top-8 lists were used; false when the Leader has none and every list was.
        let topCut: Bool
    }

    /// Average metrics of the published decklists for `leaderID`: the top-8
    /// lists when there are any, else every list. Nil when the Leader has no lists.
    static func benchmark(_ events: [TournamentEvent], leaderID: String, lookup: (String) -> HealthCard?) -> Benchmark? {
        let lists = events.flatMap(\.standings).filter { $0.leader == leaderID && $0.hasList }
        guard !lists.isEmpty else { return nil }
        let top = lists.filter { $0.place >= 1 && $0.place <= topCut }
        let used = top.isEmpty ? lists : top
        guard let metrics = average(used.map { self.metrics($0.cards ?? [:], lookup: lookup) }) else { return nil }
        return Benchmark(metrics: metrics, lists: used.count, topCut: !top.isEmpty)
    }

    // MARK: - Formatting

    /// Rounds to one decimal and drops a trailing ".0": 8.5, 9.
    static func formatOne(_ x: Double) -> String {
        let r = (x * 10).rounded() / 10
        return r == r.rounded() ? String(Int(r)) : String(format: "%.1f", r)
    }

    /// Whole number with thousands separators: 14,000.
    static func formatThousands(_ x: Double) -> String {
        let r = Int(abs(x).rounded())
        var digits = String(r)
        var i = digits.count - 3
        while i > 0 {
            digits.insert(",", at: digits.index(digits.startIndex, offsetBy: i))
            i -= 3
        }
        return x < 0 && r > 0 ? "-\(digits)" : digits
    }

    private struct NoteSpec {
        let metric: Metric
        let threshold: Double
        /// "+1000 counter cards" — what is counted.
        let noun: String
    }

    private static let noteSpecs: [NoteSpec] = [
        NoteSpec(metric: .counter1000, threshold: Thresholds.counterCards, noun: "+1000 counter cards"),
        NoteSpec(metric: .counter2000, threshold: Thresholds.counterCards, noun: "+2000 counter cards"),
        NoteSpec(metric: .noCounter, threshold: Thresholds.noCounter, noun: "cards without a counter"),
        NoteSpec(metric: .triggers, threshold: Thresholds.triggers, noun: "Trigger cards"),
        NoteSpec(metric: .blockers, threshold: Thresholds.blockers, noun: "Blockers"),
        NoteSpec(metric: .characters, threshold: Thresholds.characters, noun: "Characters"),
        NoteSpec(metric: .events, threshold: Thresholds.events, noun: "Events"),
        NoteSpec(metric: .stages, threshold: Thresholds.stages, noun: "Stages"),
    ]

    /// Plain-language notes where the deck is far from the benchmark: counter
    /// first, then the curve, then the order of `noteSpecs`. Empty when the
    /// deck is close everywhere.
    static func notes(_ deck: Metrics, benchmark bench: Benchmark) -> [String] {
        let avg = bench.metrics
        let ref = bench.topCut ? "the average top-8 list" : "the average tournament list"
        var notes: [String] = []

        let counterGap = deck.counterTotal - avg.counterTotal
        if abs(counterGap) >= Thresholds.counterTotal {
            let avgCounter = (avg.counterTotal / 100).rounded() * 100
            notes.append("You run \(formatThousands(abs(counterGap))) \(counterGap < 0 ? "less" : "more") counter than \(ref) (avg \(formatThousands(avgCounter))).")
        }
        let costGap = deck.averageCost - avg.averageCost
        if deck.cards > 0, abs(costGap) >= Thresholds.averageCost {
            notes.append("Your curve is \(costGap > 0 ? "higher" : "lower") than \(ref): average cost \(formatOne(deck.averageCost)) vs \(formatOne(avg.averageCost)).")
        }
        for spec in noteSpecs {
            let gap = deck[spec.metric] - avg[spec.metric]
            guard abs(gap) >= spec.threshold else { continue }
            notes.append("You run \(Int(abs(gap).rounded())) \(gap < 0 ? "fewer" : "more") \(spec.noun) than \(ref) (avg \(formatOne(avg[spec.metric]))).")
        }
        return notes
    }

    /// Label of a curve bar: "0" … "9", "10+".
    static func curveLabel(_ index: Int) -> String {
        index == curveMax ? "\(curveMax)+" : String(index)
    }

    /// Rows of the metrics table, in display order.
    struct MetricRow: Identifiable {
        let metric: Metric
        let label: String
        var id: Metric { metric }
    }

    static let metricRows: [MetricRow] = [
        MetricRow(metric: .counterTotal, label: "Total counter"),
        MetricRow(metric: .counter1000, label: "+1000 counter cards"),
        MetricRow(metric: .counter2000, label: "+2000 counter cards"),
        MetricRow(metric: .noCounter, label: "No-counter cards"),
        MetricRow(metric: .triggers, label: "Trigger cards"),
        MetricRow(metric: .blockers, label: "Blockers"),
        MetricRow(metric: .characters, label: "Characters"),
        MetricRow(metric: .events, label: "Events"),
        MetricRow(metric: .stages, label: "Stages"),
        MetricRow(metric: .averageCost, label: "Average cost"),
    ]

    /// A metric's value as the table shows it.
    static func format(_ metric: Metric, _ value: Double) -> String {
        metric == .counterTotal ? formatThousands(value) : formatOne(value)
    }
}

extension Card {
    /// Value-type snapshot used by the (SwiftData-free) health check.
    var healthCard: DeckHealth.HealthCard {
        DeckHealth.HealthCard(id: id, category: category, cost: cost, counter: counter, trigger: trigger, effect: effect)
    }
}
