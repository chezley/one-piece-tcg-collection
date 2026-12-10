import SwiftUI

/// The current set's best 20 Leaders; tapping one shows its head-to-head
/// win rates (overall, going 1st, going 2nd) against the other 19.
/// Same screen as web/src/pages/MatchupsPage.tsx.
struct MatchupsView: View {
    let repository: DeckRepository
    var playRates: PlayRateStore = .shared

    @State private var expanded: String?

    private var meta: [MetaLeader] { Matchups.metaLeaders(playRates.dataset) }

    var body: some View {
        let meta = self.meta
        let ids = meta.map(\.id)
        let turnOrder = Matchups.hasTurnOrderData(playRates.dataset)
        List {
            if meta.isEmpty {
                ContentUnavailableView(
                    "No matchup data yet",
                    systemImage: "chart.bar.xaxis",
                    description: Text("The daily refresh adds results from tournaments and OPTCGSim.")
                )
            } else {
                Section {
                    ForEach(Array(meta.enumerated()), id: \.element.id) { index, leader in
                        let card = try? repository.card(withID: leader.id)
                        Button {
                            withAnimation { expanded = expanded == leader.id ? nil : leader.id }
                        } label: {
                            MetaLeaderRow(rank: index + 1, leader: leader, card: card, isExpanded: expanded == leader.id)
                        }
                        .buttonStyle(.plain)
                        if expanded == leader.id {
                            MatchupTable(
                                rows: Matchups.rows(playRates.dataset, leaderID: leader.id, opponents: ids),
                                leaderName: card?.name ?? leader.id,
                                turnOrderKnown: turnOrder,
                                card: { try? repository.card(withID: $0) }
                            )
                        }
                    }
                } footer: {
                    Text("""
                    \(playRates.dataset.set ?? "Current set") since \(playRates.dataset.from). The top \(meta.count) Leaders \
                    by win rate adjusted for how often they were played (as if each also had \(Matchups.priorGames) games \
                    at 50%); Leaders under \(percent(Matchups.minPlayShare)) of play are left out. Tap a Leader for its matchups.
                    """)
                }
                Section {
                    CreditText(Legal.Credits.playRates)
                }
                .listRowBackground(Color.clear)
            }
        }
        .navigationTitle("Matchups\(playRates.dataset.set.map { " · \($0)" } ?? "")")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }

private struct MetaLeaderRow: View {
    let rank: Int
    let leader: MetaLeader
    let card: Card?
    let isExpanded: Bool

    var body: some View {
        HStack(spacing: 10) {
            Text("\(rank)").font(.caption.monospacedDigit()).foregroundStyle(.secondary).frame(width: 20, alignment: .trailing)
            CardThumbnail(urlString: card?.imageURL, width: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(card?.name ?? leader.id).font(.headline).lineLimit(1)
                HStack(spacing: 4) {
                    if let card { ColorDots(colors: card.colors) }
                    Text(leader.id).font(.caption).foregroundStyle(.secondary)
                }
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 1) {
                Text("\(percent(leader.winRate)) wins").foregroundStyle(.primary)
                Text("\(percent(leader.playShare)) play · \(leader.games) games")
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
        .accessibilityHint(isExpanded ? "Hides matchups" : "Shows matchups")
    }
}

private struct MatchupTable: View {
    let rows: [MatchupRow]
    let leaderName: String
    let turnOrderKnown: Bool
    let card: (String) -> Card?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Grid(alignment: .leading, horizontalSpacing: 8, verticalSpacing: 6) {
                GridRow {
                    Text("vs")
                    Text("Overall").gridColumnAlignment(.center)
                    Text("Going 1st").gridColumnAlignment(.center)
                    Text("Going 2nd").gridColumnAlignment(.center)
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                Divider()
                ForEach(rows) { row in
                    let opponent = card(row.opponent)
                    GridRow {
                        HStack(spacing: 6) {
                            CardThumbnail(urlString: opponent?.imageURL, width: 22)
                            Text(opponent?.name ?? row.opponent).font(.caption).lineLimit(1)
                        }
                        WinCell(split: row.overall)
                        WinCell(split: row.first)
                        WinCell(split: row.second)
                    }
                }
            }
            Text("Win rate of \(leaderName) and games played. Faded: under \(Matchups.lowSampleGames) games."
                 + (turnOrderKnown ? "" : " Going 1st / 2nd: none of the current sources record who went first yet."))
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
    }
}

/// Green when the row's Leader is favoured, red when it isn't; faded when the sample is small.
private struct WinCell: View {
    let split: MatchupSplit?

    var body: some View {
        if let split, let rate = split.winRate {
            VStack(spacing: 0) {
                Text(percent(rate))
                    .font(.caption.monospacedDigit().weight(.semibold))
                    .foregroundStyle(rate >= 0.55 ? Color.green : rate <= 0.45 ? Color.red : Color.primary)
                Text("\(split.games)").font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            }
            .opacity(split.games < Matchups.lowSampleGames ? 0.5 : 1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(percent(rate)) in \(split.games) games")
        } else {
            Text("–").font(.caption).foregroundStyle(.secondary)
                .accessibilityLabel("No data")
        }
    }
}
