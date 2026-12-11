import SwiftUI
import SwiftData
import UIKit

/// "Stats" tab: what the collection is worth over time and the week's
/// movers, and how much of the catalog you own, overall and per color,
/// category, rarity and set. Port of the website's `web/src/pages/StatsPage.tsx`.
struct StatsView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var stats: CollectionStats?
    @State private var sets: [CardSet] = []
    /// Printing ID -> copies owned, for the collection value.
    @State private var ownedByPrinting: [String: Int] = [:]
    @State private var cardsByID: [String: Card] = [:]

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }

    var body: some View {
        NavigationStack {
            List {
                if let stats {
                    Section {
                        HStack(spacing: 12) {
                            StatTile(value: "\(stats.unique)", label: "Unique cards")
                            StatTile(value: "\(stats.copies)", label: "Total copies")
                            StatTile(value: "\(stats.completion)%", label: "Catalog completion")
                        }
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets())
                    }
                    CollectionValueSection(ownedByPrinting: ownedByPrinting, cardsByID: cardsByID)
                    Section("By color") {
                        ForEach(CardColor.allCases) { color in
                            CompletionRow(label: color.rawValue, completion: stats.byColor[color.rawValue] ?? .init(), tint: color.swatch)
                        }
                    }
                    Section("By category") {
                        ForEach(CardCategory.allCases) { category in
                            CompletionRow(label: category.rawValue, completion: stats.byCategory[category.rawValue] ?? .init())
                        }
                    }
                    Section("By rarity") {
                        ForEach(CardSearch.rarityOrder.filter { stats.byRarity[$0] != nil }, id: \.self) { rarity in
                            CompletionRow(label: Card.rarityLabels[rarity] ?? rarity, completion: stats.byRarity[rarity] ?? .init())
                        }
                    }
                    Section("Set completion") {
                        ForEach(sets, id: \.code) { set in
                            CompletionRow(label: "\(set.code) · \(set.name)", completion: stats.bySet[set.code] ?? .init())
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle("Stats")
            .onAppear(perform: reload)
            // The collection changes on other tabs; the catalog is seeded in the background.
            .onReceive(NotificationCenter.default.publisher(for: ModelContext.didSave)) { _ in reload() }
        }
    }

    private func reload() {
        let cards = (try? repository.fetchAllCards()) ?? []
        let entries = (try? repository.fetchOwnedCards()) ?? []
        let owned = entries.reduce(into: [String: Int]()) { totals, entry in
            if let id = entry.card?.id { totals[id, default: 0] += entry.quantity }
        }
        ownedByPrinting = entries.reduce(into: [String: Int]()) { totals, entry in
            if entry.card != nil { totals[entry.printing, default: 0] += entry.quantity }
        }
        cardsByID = Dictionary(cards.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        stats = CollectionStats(cards: cards, owned: owned)
        sets = (try? repository.fetchSets()) ?? []
    }
}

private struct StatTile: View {
    let value: String
    let label: String

    var body: some View {
        VStack(spacing: 2) {
            Text(value).font(.title2.weight(.bold).monospacedDigit())
            Text(label).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, minHeight: 64)
        .padding(.vertical, 8)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        .accessibilityElement(children: .combine)
    }
}

/// "Red   12/340" with a progress bar.
private struct CompletionRow: View {
    let label: String
    let completion: CollectionStats.Completion
    var tint: Color = .accentColor

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(label).lineLimit(1)
                Spacer()
                Text("\(completion.collected)/\(completion.total)").monospacedDigit().foregroundStyle(.secondary)
            }
            .font(.subheadline)
            ProgressView(value: completion.fraction).tint(tint)
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue("\(Int((completion.fraction * 100).rounded())) percent")
    }
}

#Preview {
    StatsView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
