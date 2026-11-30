import SwiftUI
import SwiftData

/// "Collection" tab: every owned entry (one per card, condition and
/// printing), with search, sorting, a standard / alternate-art filter and
/// +/− steppers. Port of the website's
/// `web/src/pages/CollectionPage.tsx`.
struct CollectionView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var owned: [OwnedCard] = []
    @State private var query = ""
    @AppStorage("collectionSort") private var sort: CollectionSort = .recent
    @State private var printingFilter: PrintingFilter = .all
    /// Card whose detail page is shown (tap a row's image or name), and the
    /// printing of the row that was tapped.
    @State private var detailCard: Card?
    @State private var detailPrinting: String?
    @State private var errorMessage: String?

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }

    var body: some View {
        let rows = CollectionList.rows(owned, query: query, sort: sort, filter: printingFilter)
        let totals = CollectionList.totals(owned)
        let alternateCopies = CollectionList.alternateArtCopies(owned)
        // Per-card totals across printings, shown on rows of cards owned in more than one art.
        let splits = CollectionList.printingSplits(owned)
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
                        Picker("Show printings", selection: $printingFilter) {
                            ForEach(PrintingFilter.allCases) { Text($0.title).tag($0) }
                        }
                        .pickerStyle(.segmented)
                    }
                    Section {
                        ForEach(rows) { entry in
                            if let card = entry.card {
                                CollectionRow(
                                    card: card,
                                    entry: entry,
                                    split: splits[card.id].flatMap { $0.printings > 1 ? $0 : nil },
                                    onOpen: { detailPrinting = entry.printing; detailCard = card },
                                    onIncrement: { setQuantity(entry, entry.quantity + 1) },
                                    onDecrement: { setQuantity(entry, entry.quantity - 1) }
                                )
                            }
                        }
                        .onDelete { offsets in
                            for index in offsets { setQuantity(rows[index], 0) }
                        }
                    } header: {
                        Text("\(totals.unique) unique cards · \(totals.copies) copies"
                             + (alternateCopies > 0 ? " · \(alternateCopies) alternate art" : ""))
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
                CardDetailView(card: card, initialPrinting: detailPrinting)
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

/// One owned entry: card art of its printing, number · rarity · printing ·
/// condition, and a +/− stepper.
private struct CollectionRow: View {
    let card: Card
    let entry: OwnedCard
    /// The card's total across printings, when it is owned in more than one.
    let split: CollectionList.PrintingSplit?
    let onOpen: () -> Void
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    CardThumbnail(urlString: card.printingImageURL(entry.printing), width: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                        HStack(spacing: 4) {
                            ColorDots(colors: card.colors)
                            Text("\(entry.printing) · \(card.rarity) · \(CollectionList.label(entry))")
                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                        if let split {
                            Text(split.summary).font(.caption.weight(.semibold).monospacedDigit()).lineLimit(2)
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
        .accessibilityLabel("\(card.name), \(CollectionList.label(entry)), \(entry.quantity) copies"
                            + (split.map { ". \($0.summary)" } ?? ""))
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
