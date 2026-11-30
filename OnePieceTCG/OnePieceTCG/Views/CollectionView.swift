import SwiftUI
import SwiftData

/// "Collection" tab: every owned entry (one per card and condition), with
/// search, sorting and +/− steppers. Port of the website's
/// `web/src/pages/CollectionPage.tsx`.
struct CollectionView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var owned: [OwnedCard] = []
    @State private var query = ""
    @AppStorage("collectionSort") private var sort: CollectionSort = .recent
    /// Card whose detail page is shown (tap a row's image or name).
    @State private var detailCard: Card?
    @State private var errorMessage: String?

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }

    var body: some View {
        let rows = CollectionList.rows(owned, query: query, sort: sort)
        let totals = CollectionList.totals(owned)
        NavigationStack {
            List {
                if totals.unique == 0 {
                    ContentUnavailableView(
                        "Your collection is empty",
                        systemImage: "rectangle.stack",
                        description: Text("Open any card in Browse and add the copies you own.")
                    )
                } else {
                    Section {
                        ForEach(rows) { entry in
                            if let card = entry.card {
                                CollectionRow(
                                    card: card,
                                    entry: entry,
                                    onOpen: { detailCard = card },
                                    onIncrement: { setQuantity(entry, entry.quantity + 1) },
                                    onDecrement: { setQuantity(entry, entry.quantity - 1) }
                                )
                            }
                        }
                        .onDelete { offsets in
                            for index in offsets { setQuantity(rows[index], 0) }
                        }
                    } header: {
                        Text("\(totals.unique) unique cards · \(totals.copies) copies")
                    }
                    if rows.isEmpty {
                        Text("No owned cards match").foregroundStyle(.secondary)
                    }
                }
            }
            .navigationTitle("Collection")
            .searchable(text: $query, prompt: "Search your collection")
            .toolbar {
                Menu {
                    Picker("Sort", selection: $sort) {
                        ForEach(CollectionSort.allCases) { Text($0.title).tag($0) }
                    }
                } label: {
                    Label("Sort", systemImage: "arrow.up.arrow.down")
                }
            }
            .navigationDestination(item: $detailCard) { card in
                CardDetailView(card: card)
            }
            .alert("Couldn't update your collection", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
                Button("OK") { errorMessage = nil }
            } message: { Text(errorMessage ?? "") }
            .onAppear(perform: reload)
            // Card pages and Browse change the collection too.
            .onReceive(NotificationCenter.default.publisher(for: ModelContext.didSave)) { _ in reload() }
        }
    }

    private func reload() {
        owned = (try? repository.fetchOwnedCards()) ?? []
    }

    /// 0 or less removes the entry.
    private func setQuantity(_ entry: OwnedCard, _ quantity: Int) {
        do {
            try repository.updateOwnedCard(entry, quantity: quantity)
        } catch {
            errorMessage = error.localizedDescription
        }
        reload()
    }
}

/// One owned entry: card, number · rarity · condition, and a +/− stepper.
private struct CollectionRow: View {
    let card: Card
    let entry: OwnedCard
    let onOpen: () -> Void
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    CardThumbnail(urlString: card.imageURL, width: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                        HStack(spacing: 4) {
                            ColorDots(colors: card.colors)
                            Text("\(card.id) · \(card.rarity) · \(entry.condition.rawValue)")
                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 4)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            HStack(spacing: 6) {
                Button(action: onDecrement) { Image(systemName: "minus.circle") }
                Text("\(entry.quantity)").font(.body.monospacedDigit()).frame(minWidth: 14)
                Button(action: onIncrement) { Image(systemName: "plus.circle.fill") }
            }
            .buttonStyle(.borderless)
            .font(.title3)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(card.name), \(entry.condition.rawValue), \(entry.quantity) copies")
        .accessibilityAction(named: "Show card details", onOpen)
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: onIncrement()
            case .decrement: onDecrement()
            @unknown default: break
            }
        }
    }
}

#Preview {
    CollectionView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
