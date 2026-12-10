import SwiftUI

/// Health check: the deck's cost curve, counters, Triggers, Blockers and card
/// types next to the average tournament list for the same Leader, with notes
/// where it is far off. Logic in `DeckHealth`. Same as the website's
/// `HealthCheck` (web/src/pages/HealthCheck.tsx).
struct HealthCheckView: View {
    private let deck: DeckHealth.Metrics
    private let bench: DeckHealth.Benchmark?
    private let notes: [String]

    @Environment(\.dismiss) private var dismiss

    init(
        leaderID: String?,
        cards: [String: Int],
        tournaments: TournamentStore = .shared,
        lookup: @escaping (String) -> DeckHealth.HealthCard?
    ) {
        // Tournament lists repeat the same cards: look each one up once.
        var cache: [String: DeckHealth.HealthCard?] = [:]
        let cached: (String) -> DeckHealth.HealthCard? = { id in
            if let hit = cache[id] { return hit }
            let card = lookup(id)
            cache[id] = card
            return card
        }
        let deck = DeckHealth.metrics(cards, lookup: cached)
        let bench = leaderID.flatMap { DeckHealth.benchmark(tournaments.dataset.events, leaderID: $0, lookup: cached) }
        self.deck = deck
        self.bench = bench
        notes = bench.map { DeckHealth.notes(deck, benchmark: $0) } ?? []
    }

    private var avg: DeckHealth.Metrics? { bench?.metrics }
    private var ref: String { bench?.topCut == true ? "top-8 list" : "tournament list" }

    private var summary: String {
        var text: String
        if let bench {
            text = "Compared with the average of \(bench.lists) \(bench.topCut ? "top-8" : "tournament") \(bench.lists == 1 ? "list" : "lists") for this Leader."
        } else {
            text = "No tournament decklists for this Leader yet, so this shows your deck’s own numbers only."
        }
        let count = Int(deck.cards)
        if count < DeckRules.mainDeckSize { text += " Your deck has \(count)/\(DeckRules.mainDeckSize) cards so far." }
        return text
    }

    var body: some View {
        List {
            Section {
                Text(summary).font(.footnote).foregroundStyle(.secondary)
                if bench != nil {
                    if notes.isEmpty {
                        Label("Close to the average \(ref) on every count.", systemImage: "checkmark.circle")
                            .foregroundStyle(.green)
                            .font(.subheadline)
                    } else {
                        ForEach(notes, id: \.self) { note in
                            Label(note, systemImage: "exclamationmark.triangle")
                                .font(.subheadline)
                        }
                    }
                }
            }
            curveSection
            metricsSection
        }
        .navigationTitle("Health check")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
    }

    // MARK: - Cost curve

    private var curveSection: some View {
        let peak = max(1, (deck.curve + (avg?.curve ?? [])).max() ?? 1)
        let height: CGFloat = 96
        return Section {
            HStack(alignment: .bottom, spacing: 4) {
                ForEach(0...DeckHealth.curveMax, id: \.self) { i in
                    VStack(spacing: 2) {
                        Text(DeckHealth.formatOne(deck.curve[i])).font(.caption2).monospacedDigit()
                        ZStack(alignment: .bottom) {
                            Color.clear.frame(height: height)
                            RoundedRectangle(cornerRadius: 3)
                                .fill(Color.accentColor)
                                .frame(height: max(1, height * deck.curve[i] / peak))
                            if let avg {
                                Rectangle()
                                    .fill(Color.secondary)
                                    .frame(height: 2)
                                    .padding(.horizontal, -2)
                                    .offset(y: -height * avg.curve[i] / peak)
                            }
                        }
                        Text(DeckHealth.curveLabel(i)).font(.caption2).foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, 4)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Cost curve: " + (0...DeckHealth.curveMax).map { "\(DeckHealth.formatOne(deck.curve[$0])) at cost \(DeckHealth.curveLabel($0))" }.joined(separator: ", "))
        } header: {
            Text("Cost curve")
        } footer: {
            Text("Bars: your deck, by cost (0–\(DeckHealth.curveMax - 1), then \(DeckHealth.curveMax)+)." + (avg != nil ? " Lines: the average list." : ""))
        }
    }

    // MARK: - Metrics

    private var metricsSection: some View {
        Section {
            Grid(alignment: .trailing, horizontalSpacing: 12, verticalSpacing: 8) {
                GridRow {
                    Text("Metric").gridColumnAlignment(.leading)
                    Text("Your deck")
                    if avg != nil { Text("Avg \(ref)") }
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                ForEach(DeckHealth.metricRows) { row in
                    GridRow {
                        Text(row.label)
                        Text(DeckHealth.format(row.metric, deck[row.metric])).bold().monospacedDigit()
                        if let avg { Text(DeckHealth.format(row.metric, avg[row.metric])).monospacedDigit() }
                    }
                    .font(.subheadline)
                }
            }
            .padding(.vertical, 4)
        }
    }
}
