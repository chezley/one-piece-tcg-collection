import SwiftUI
import SwiftData

/// "Collection" tab: one row per owned card and printing (standard or
/// alternate art; card condition isn't tracked), with search, sorting, a
/// standard / alternate-art filter and +/− steppers. Port of the website's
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
        // Each card's copies across all its printings, shown as "(3)" on its rows.
        let cardTotals = CollectionList.totalsByCard(owned)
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
                        ForEach(rows) { row in
                            CollectionRowView(
                                row: row,
                                // Only when the card is owned in other printings too: otherwise it would repeat the quantity.
                                total: cardTotals[row.card.id].flatMap { $0 != row.quantity ? $0 : nil },
                                onOpen: { detailPrinting = row.printing; detailCard = row.card },
                                onIncrement: { setQuantity(row, row.quantity + 1) },
                                onDecrement: { setQuantity(row, row.quantity - 1) }
                            )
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

    /// 0 or less removes the row's copies.
    private func setQuantity(_ row: CollectionRow, _ quantity: Int) {
        do {
            try repository.setOwnedQuantity(quantity, of: row.card, printingID: row.printingID)
        } catch {
            errorMessage = error.localizedDescription
        }
        reload()
    }
}

/// One row: card art of its printing, number · rarity (· printing for
/// alternate arts), and a +/− stepper.
private struct CollectionRowView: View {
    let row: CollectionRow
    /// The card's copies across all its printings, shown in brackets after the quantity.
    let total: Int?
    let onOpen: () -> Void
    let onIncrement: () -> Void
    let onDecrement: () -> Void

    private var card: Card { row.card }
    private var label: String {
        row.isAlternateArt ? "\(card.name), \(Printings.label(row.printing))" : card.name
    }

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    CardThumbnail(urlString: card.printingImageURL(row.printing), width: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                        HStack(spacing: 4) {
                            ColorDots(colors: card.colors)
                            Text("\(row.printing) · \(card.rarity)" + (row.isAlternateArt ? " · \(Printings.label(row.printing))" : ""))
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
                Text("\(row.quantity)").font(.body.monospacedDigit()).frame(minWidth: 14)
                if let total {
                    Text("(\(total))").font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
                }
                Button(action: onIncrement) { Image(systemName: "plus.circle.fill") }
            }
            .buttonStyle(.borderless)
            .font(.title3)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(label), \(row.quantity) copies"
                            + (total.map { ", \($0) in total" } ?? ""))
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
