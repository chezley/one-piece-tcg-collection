import SwiftUI
import SwiftData

/// "Browse" tab: the full catalog as a grid, with search (name, number,
/// trait, effect) and filters (set, rarity, cost, color, category, owned).
/// Port of the website's `web/src/pages/BrowsePage.tsx`.
struct BrowseView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var cards: [Card] = []
    @State private var sets: [CardSet] = []
    @State private var owned: [String: Int] = [:]
    /// Standard-art copies per card: what the -4 / +4 buttons change.
    @State private var ownedStandard: [String: Int] = [:]
    @State private var filters = CardFilters()
    @State private var isShowingFilters = false

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }
    private let columns = [GridItem(.adaptive(minimum: 104), spacing: 12)]

    var body: some View {
        let results = CardSearch.filter(cards, filters, owned: owned)
        NavigationStack {
            ScrollView {
                SpoilersBanner()
                    .padding(.horizontal)
                Text("\(results.count) cards")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal)
                if results.isEmpty, !cards.isEmpty {
                    ContentUnavailableView("No cards match", systemImage: "magnifyingglass",
                                           description: Text("Try a different search or clear the filters."))
                        .padding(.top, 40)
                } else {
                    LazyVGrid(columns: columns, spacing: 16) {
                        ForEach(results) { card in
                            VStack(spacing: 4) {
                                NavigationLink(value: card) {
                                    BrowseCell(card: card, owned: owned[card.id, default: 0])
                                }
                                .buttonStyle(.plain)
                                BulkCopiesButtons(card: card, standardCopies: ownedStandard[card.id, default: 0]) { delta in
                                    try? repository.addOwnedCopies(delta, of: card)
                                    reload()
                                }
                            }
                        }
                    }
                    .padding(.horizontal)
                }
                CreditText(Legal.Credits.catalog)
                    .padding()
            }
            .navigationTitle("Browse")
            .searchable(text: $filters.query, prompt: "Name, number, trait or effect")
            .toolbar {
                Button {
                    isShowingFilters = true
                } label: {
                    Label(filters.activeCount > 0 ? "Filters (\(filters.activeCount))" : "Filters",
                          systemImage: filters.activeCount > 0
                            ? "line.3.horizontal.decrease.circle.fill"
                            : "line.3.horizontal.decrease.circle")
                }
            }
            .navigationDestination(for: Card.self) { card in
                CardDetailView(card: card)
            }
            .sheet(isPresented: $isShowingFilters) {
                NavigationStack {
                    BrowseFiltersView(filters: $filters, sets: sets, rarities: rarities)
                }
                .presentationDetents([.medium, .large])
            }
            .onAppear(perform: reload)
            // The catalog is seeded in the background on first launch; pick it up when it lands.
            .onReceive(NotificationCenter.default.publisher(for: ModelContext.didSave)) { _ in reload() }
        }
    }

    /// Rarities that exist in the catalog, in display order.
    private var rarities: [String] {
        let present = Set(cards.map(\.rarity))
        return CardSearch.rarityOrder.filter { present.contains($0) }
    }

    private func reload() {
        cards = CardSearch.catalogOrder((try? repository.fetchAllCards()) ?? [])
        sets = ((try? repository.fetchSets()) ?? [])
        let entries = (try? repository.fetchOwnedCards()) ?? []
        owned = entries.reduce(into: [:]) { totals, entry in
            if let id = entry.card?.id { totals[id, default: 0] += entry.quantity }
        }
        ownedStandard = entries.reduce(into: [:]) { totals, entry in
            if let id = entry.card?.id, entry.printingID == nil { totals[id, default: 0] += entry.quantity }
        }
    }
}

/// -4 / +4 under a Browse card: changes its standard-art copies in the collection.
private struct BulkCopiesButtons: View {
    let card: Card
    let standardCopies: Int
    let onChange: (Int) -> Void

    var body: some View {
        HStack {
            Button("−\(DeckRules.bulkCopies)") { onChange(-DeckRules.bulkCopies) }
                .disabled(standardCopies == 0)
                .accessibilityLabel("Remove \(DeckRules.bulkCopies) \(card.name) from your collection")
            Spacer()
            Button("+\(DeckRules.bulkCopies)") { onChange(DeckRules.bulkCopies) }
                .accessibilityLabel("Add \(DeckRules.bulkCopies) \(card.name) to your collection")
        }
        .font(.caption.weight(.semibold).monospacedDigit())
        .buttonStyle(.borderless)
    }
}

/// One card in the grid: art, name, number · rarity, and an owned badge.
private struct BrowseCell: View {
    let card: Card
    let owned: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            CardThumbnail(urlString: card.imageURL, width: 104)
                .overlay(alignment: .topTrailing) {
                    if owned > 0 {
                        Text("×\(owned)")
                            .font(.caption2.weight(.bold).monospacedDigit())
                            .padding(.horizontal, 5).padding(.vertical, 2)
                            .background(Color.accentColor, in: Capsule())
                            .foregroundStyle(.white)
                            .padding(4)
                    }
                }
            Text(card.name).font(.caption.weight(.semibold)).lineLimit(1)
            Text("\(card.id) · \(card.rarity)").font(.caption2).foregroundStyle(.secondary).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(card.name), \(card.id)\(owned > 0 ? ", \(owned) owned" : "")")
    }
}

/// Set, rarity, cost, color, category and owned-only filters.
private struct BrowseFiltersView: View {
    @Binding var filters: CardFilters
    let sets: [CardSet]
    let rarities: [String]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form {
            Section {
                Picker("Set", selection: $filters.setCode) {
                    Text("All sets").tag(String?.none)
                    ForEach(sets, id: \.code) { set in
                        Text("\(set.code) · \(set.name)").tag(String?.some(set.code))
                    }
                }
                Picker("Rarity", selection: $filters.rarity) {
                    Text("All rarities").tag(String?.none)
                    ForEach(rarities, id: \.self) { rarity in
                        Text(Card.rarityLabels[rarity] ?? rarity).tag(String?.some(rarity))
                    }
                }
                Picker("Cost / life", selection: $filters.cost) {
                    Text("Any").tag(Int?.none)
                    ForEach(CardSearch.costs, id: \.self) { cost in
                        Text(cost == 10 ? "10+" : "\(cost)").tag(Int?.some(cost))
                    }
                }
            }
            Section("Color") {
                chips(CardColor.allCases.map(\.rawValue), selection: $filters.color) { CardColor(rawValue: $0)?.swatch ?? .accentColor }
            }
            Section("Category") {
                chips(CardCategory.allCases.map(\.rawValue), selection: $filters.category) { _ in .accentColor }
            }
            Section {
                Toggle("Owned only", isOn: $filters.ownedOnly)
            }
            if filters.activeCount > 0 {
                Section {
                    Button("Clear filters", role: .destructive) { filters.clear() }
                }
            }
        }
        .navigationTitle("Filters")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
        }
    }

    /// Tap a chip to filter on it, tap it again to clear.
    private func chips(_ values: [String], selection: Binding<String?>, tint: @escaping (String) -> Color) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack {
                ForEach(values, id: \.self) { value in
                    FilterChip(title: value, tint: tint(value), isSelected: selection.wrappedValue == value) {
                        selection.wrappedValue = selection.wrappedValue == value ? nil : value
                    }
                }
            }
        }
    }
}

#Preview {
    BrowseView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
