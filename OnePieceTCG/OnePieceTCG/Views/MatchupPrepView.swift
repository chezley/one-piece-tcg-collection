import SwiftUI

/// Matchup prep: the Leaders this deck is most likely to face, its record
/// against each, their key cards and which cards in the deck can deal with
/// them. Logic in `MatchupPrep`. Same as the website's `MatchupPrep`
/// (web/src/pages/MatchupPrep.tsx) and Android's `MatchupPrepSheet`.
struct MatchupPrepView: View {
    private let rows: [MatchupPrep.Row]
    private let set: String?
    private let card: (String) -> Card?
    @State private var expanded: String?

    @Environment(\.dismiss) private var dismiss

    init(leaderID: String, cards: [String: Int], playRates: PlayRateStore, card: @escaping (String) -> Card?) {
        let rows = MatchupPrep.rows(
            playRates.dataset,
            leaderID: leaderID,
            yourCardIDs: [leaderID] + cards.keys.sorted(),
            lookup: { card($0)?.prepCard }
        )
        self.rows = rows
        set = playRates.dataset.set
        self.card = card
        _expanded = State(initialValue: rows.first?.opponent)
    }

    var body: some View {
        List {
            if rows.isEmpty {
                ContentUnavailableView(
                    "No play-rate data yet",
                    systemImage: "chart.bar.xaxis",
                    description: Text("The daily refresh adds tournament and OPTCGSim results.")
                )
            } else {
                Section {
                    ForEach(rows) { row in
                        let opponent = card(row.opponent)
                        Button {
                            withAnimation { expanded = expanded == row.opponent ? nil : row.opponent }
                        } label: {
                            OpponentRow(row: row, card: opponent, isExpanded: expanded == row.opponent)
                        }
                        .buttonStyle(.plain)
                        if expanded == row.opponent {
                            OpponentDetail(row: row, card: card)
                        }
                    }
                } header: {
                    Text("The \(rows.count == MatchupPrep.opponentCount ? "\(MatchupPrep.opponentCount) most played" : "most played") Leaders\(set.map { " in \($0)" } ?? ""), your record against them, their key cards and the cards in this deck that can deal with each.")
                        .textCase(nil)
                } footer: {
                    Text("Answers are a hint from simple rules over the card text (K.O., return to hand, bottom of deck, trash and rest effects by cost and power; Blockers against Rush). Conditions on your side (Leader, Life, DON!!) aren’t checked, and effects with limits the rules can’t read are left out.")
                }
            }
        }
        .navigationTitle("Matchup prep")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
    }
}

private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }

private struct OpponentRow: View {
    let row: MatchupPrep.Row
    let card: Card?
    let isExpanded: Bool

    var body: some View {
        HStack(spacing: 10) {
            CardThumbnail(urlString: card?.imageURL, width: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(card?.name ?? row.opponent).font(.headline).lineLimit(1)
                Text("\(row.opponent) · \(percent(row.playShare)) of play").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 1) {
                if let rate = row.record.overall.winRate {
                    Text("\(percent(rate)) wins").foregroundStyle(.primary)
                    Text("\(row.record.overall.games) games")
                } else {
                    Text("No games yet")
                }
            }
            .font(.caption.monospacedDigit())
            .foregroundStyle(.secondary)
            Image(systemName: "chevron.right")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.tertiary)
                .rotationEffect(.degrees(isExpanded ? 90 : 0))
        }
        .contentShape(Rectangle())
        .accessibilityAddTraits(.isButton)
        .accessibilityHint(isExpanded ? "Hides key cards" : "Shows key cards and your answers")
    }
}

private struct OpponentDetail: View {
    let row: MatchupPrep.Row
    let card: (String) -> Card?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            let overall = row.record.overall
            if row.record.first != nil || row.record.second != nil {
                Grid(horizontalSpacing: 8, verticalSpacing: 4) {
                    GridRow {
                        Text("Overall")
                        Text("Going 1st")
                        Text("Going 2nd")
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                    GridRow {
                        WinCell(split: overall)
                        WinCell(split: row.record.first)
                        WinCell(split: row.record.second)
                    }
                }
                .frame(maxWidth: .infinity)
            }
            if overall.winRate != nil && overall.games < Matchups.lowSampleGames {
                Text("Only \(overall.games) games on record: treat the win rate with care.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Text("Their key cards").font(.subheadline.weight(.semibold))
            if row.threats.isEmpty {
                Text("No decklists for this Leader yet.").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(row.threats) { threat in
                ThreatRow(threat: threat, lists: row.lists, card: card)
            }
        }
        .padding(.vertical, 4)
    }
}

private struct ThreatRow: View {
    let threat: MatchupPrep.Threat
    let lists: Int
    let card: (String) -> Card?

    private var stats: String {
        guard let c = card(threat.cardID) else { return "" }
        return [c.type, c.cost.map { "cost \($0)" }, c.power.map { "\($0) power" }].compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        let threatCard = card(threat.cardID)
        HStack(alignment: .top, spacing: 10) {
            CardThumbnail(urlString: threatCard?.imageURL, width: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(threatCard?.name ?? threat.cardID).font(.subheadline.weight(.semibold))
                if !stats.isEmpty { Text(stats).font(.caption).foregroundStyle(.secondary) }
                Text("In \(percent(threat.rate)) of \(lists) lists · \(String(format: "%.1f", threat.avgCopies)) copies")
                    .font(.caption).foregroundStyle(.secondary)
                if !threat.answerable {
                    Text("Event: nothing to remove").font(.caption).foregroundStyle(.secondary)
                } else if threat.answers.isEmpty {
                    Text("No answer found in your deck").font(.caption).foregroundStyle(.orange)
                } else {
                    ForEach(threat.answers, id: \.cardID) { answer in
                        Text("\(card(answer.cardID)?.name ?? answer.cardID) · \(answer.kind.label)\(answer.restedOnly ? " (if rested)" : "")")
                            .font(.caption)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 1)
                            .background(
                                answer.restedOnly ? Color.secondary.opacity(0.15) : Color.green.opacity(0.18),
                                in: Capsule()
                            )
                            .foregroundStyle(answer.restedOnly ? .secondary : .primary)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}
