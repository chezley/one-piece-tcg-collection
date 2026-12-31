import SwiftUI
import SwiftData

/// "Browse" tab: the full catalog as a grid, with search (name, number,
/// trait, effect) and filters (sets, rarities, colors, categories, owned):
/// every list filter takes several values at once.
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
    /// Card whose detail page is shown.
    @State private var detailCard: Card?
    @State private var isShowingSpoilers = false
    @State private var isSearching = false
    /// The card the arrow keys are on, and the grid's width (for its columns).
    @State private var markedID: String?
    @State private var gridWidth: CGFloat = 0
    @ObservedObject private var keyboard = KeyboardState.shared

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }
    private static let cellWidth: CGFloat = 104
    private static let cellSpacing: CGFloat = 12
    private let columns = [GridItem(.adaptive(minimum: Self.cellWidth), spacing: Self.cellSpacing)]

    var body: some View {
        let results = CardSearch.filter(cards, filters, owned: owned)
        NavigationStack {
            ScrollViewReader { proxy in
            ScrollView {
                SpoilersBanner { isShowingSpoilers = true }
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
                                Button { detailCard = card } label: {
                                    BrowseCell(card: card, owned: owned[card.id, default: 0])
                                }
                                .buttonStyle(.plain)
                                BulkCopiesButtons(card: card, standardCopies: ownedStandard[card.id, default: 0]) { delta in
                                    try? repository.addOwnedCopies(delta, of: card)
                                    reload()
                                }
                            }
                            .keyCursor(markedID == card.id)
                        }
                    }
                    .readWidth($gridWidth)
                    .padding(.horizontal)
                }
                CreditText(Legal.Credits.catalog)
                    .padding()
            }
            // Keyboard: arrows mark a card, Return opens it, + / − add or remove one standard copy, ⌘F searches.
            .pageKeys(Shortcuts.PageKey.list, enabled: !isShowingFilters) { press($0, results: results, proxy: proxy) }
            }
            .searchShortcut { isSearching = true }
            .navigationTitle("Browse")
            .searchable(text: $filters.query, isPresented: $isSearching, prompt: "Name, number, trait or effect")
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
            .navigationDestination(item: $detailCard) { card in
                CardDetailView(card: card, trail: { results.map(\.id) })
            }
            .navigationDestination(isPresented: $isShowingSpoilers) { SpoilersView() }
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
        // ⌘F on a screen without a search field (RootTabView): back to the grid, in its search field.
        .onChange(of: keyboard.searchOnBrowse, initial: true) { _, wanted in
            guard wanted else { return }
            keyboard.searchOnBrowse = false
            detailCard = nil
            isShowingSpoilers = false
            DispatchQueue.main.async { isSearching = true }
        }
    }

    private func press(_ key: Shortcuts.PageKey, results: [Card], proxy: ScrollViewProxy) {
        let current = results.firstIndex { $0.id == markedID }
        switch key {
        case .open:
            if let current { detailCard = results[current] }
        case .add, .remove:
            guard let current else { return }
            try? repository.addOwnedCopies(key == .add ? 1 : -1, of: results[current])
            reload()
        default:
            let perRow = Shortcuts.gridColumns(width: gridWidth, minimum: Self.cellWidth, spacing: Self.cellSpacing)
            guard let next = Shortcuts.nextItemIndex(count: results.count, columns: perRow, current: current, direction: key) else { return }
            markedID = results[next].id
            proxy.scrollTo(results[next].id)
        }
    }

    /// Rarities that exist in the catalog, in display order.
    private var rarities: [String] {
        CardSearch.raritiesIn(cards)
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

/// Sets, rarities, colors, categories and owned-only filters.
private struct BrowseFiltersView: View {
    @Binding var filters: CardFilters
    let sets: [CardSet]
    let rarities: [String]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form {
            Section {
                NavigationLink {
                    SetPickerView(sets: sets, selected: $filters.setCodes)
                } label: {
                    LabeledContent("Sets", value: filters.setCodes.isEmpty ? "All sets" : filters.setCodes.joined(separator: ", "))
                }
            }
            if rarities.count > 1 {
                Section("Rarity") {
                    RarityChips(options: rarities, selected: $filters.rarities)
                }
            }
            Section("Color") {
                chips(CardColor.allCases.map(\.rawValue), selection: $filters.colors) { CardColor(rawValue: $0)?.swatch ?? .accentColor }
            }
            Section("Category") {
                chips(CardCategory.allCases.map(\.rawValue), selection: $filters.categories) { _ in .accentColor }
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

    /// Tap chips to show only those values (several at once), tap again to remove one.
    private func chips(_ values: [String], selection: Binding<[String]>, tint: @escaping (String) -> Color) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack {
                ForEach(values, id: \.self) { value in
                    FilterChip(title: value, tint: tint(value), isSelected: selection.wrappedValue.contains(value)) {
                        selection.wrappedValue = CardSearch.toggleValue(selection.wrappedValue, value)
                    }
                }
            }
        }
    }
}

/// Pick several sets to browse; none picked means all sets.
private struct SetPickerView: View {
    let sets: [CardSet]
    @Binding var selected: [String]

    var body: some View {
        List {
            if !selected.isEmpty {
                Button("Show all sets") { selected = [] }
            }
            ForEach(sets, id: \.code) { set in
                Button {
                    selected = CardSearch.toggleValue(selected, set.code)
                } label: {
                    HStack {
                        Text("\(set.code) · \(set.name)").foregroundStyle(.primary)
                        Spacer()
                        if selected.contains(set.code) {
                            Image(systemName: "checkmark").foregroundStyle(Color.accentColor)
                        }
                    }
                }
                .accessibilityAddTraits(selected.contains(set.code) ? .isSelected : [])
            }
        }
        .navigationTitle(selected.isEmpty ? "Sets" : "Sets (\(selected.count))")
        .navigationBarTitleDisplayMode(.inline)
    }
}

#Preview {
    BrowseView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
