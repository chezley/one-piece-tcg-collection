import SwiftUI
import SwiftData

/// How the Collection tab shows the collection. Same as the website's `CollectionView`.
enum CollectionViewMode: String, CaseIterable, Identifiable {
    case list, binder, graded

    var id: String { rawValue }

    var title: String {
        switch self {
        case .list: "List"
        case .binder: "Binder"
        case .graded: "Graded"
        }
    }
}

/// "Collection" tab: one row per owned card and printing (standard or
/// alternate art; card condition isn't tracked), with search, sorting, a
/// standard / alternate-art filter and +/− steppers, or the binder view
/// (`BinderView`). Port of the website's `web/src/pages/CollectionPage.tsx`.
struct CollectionView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var owned: [OwnedCard] = []
    @State private var query = ""
    @AppStorage("collectionSort") private var sort: CollectionSort = .recent
    @State private var printingFilter: PrintingFilter = .all
    @State private var rarities: [String] = []
    @AppStorage("collectionView") private var mode: CollectionViewMode = .list
    /// Card whose detail page is shown (tap a row's image or name), and the
    /// printing of the row that was tapped.
    @State private var detailCard: Card?
    @State private var detailPrinting: String?
    @State private var errorMessage: String?
    /// Collection → Scan (ScanView), also opened by the website's QR code (AppLinks).
    @ObservedObject private var links = AppLinks.shared

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }

    var body: some View {
        let rows = CollectionList.rows(owned, query: query, sort: sort, filter: printingFilter, rarities: rarities)
        let totals = CollectionList.totals(owned)
        let alternateCopies = CollectionList.alternateArtCopies(owned)
        // Each card's copies across all its printings, shown as "(3)" on its rows.
        let cardTotals = CollectionList.totalsByCard(owned)
        NavigationStack {
            Group {
                if mode == .binder {
                    BinderView(owned: owned, onOpen: { card, printing in
                        detailPrinting = printing
                        detailCard = card
                    })
                } else if mode == .graded {
                    GradedCollectionView(owned: owned, repository: repository, onOpen: { card, printing in
                        detailPrinting = printing
                        detailCard = card
                    }, onChange: reload)
                } else {
                    list(rows: rows, totals: totals, alternateCopies: alternateCopies, cardTotals: cardTotals)
                }
            }
            .safeAreaInset(edge: .top) {
                Picker("View", selection: $mode) {
                    ForEach(CollectionViewMode.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)
                .padding(.bottom, 6)
                .background(.bar)
            }
            .navigationTitle("Collection")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button { links.scannerOpen = true } label: { Label("Scan cards", systemImage: "camera.viewfinder") }
                }
                if mode == .list {
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            Picker("Sort", selection: $sort) {
                                ForEach(CollectionSort.allCases) { Text($0.title).tag($0) }
                            }
                        } label: {
                            Label("Sort", systemImage: "arrow.up.arrow.down")
                        }
                    }
                }
            }
            .fullScreenCover(isPresented: $links.scannerOpen, onDismiss: reload) { ScanView() }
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

    /// The list of owned cards, one row per card and printing.
    private func list(rows: [CollectionRow], totals: (unique: Int, copies: Int), alternateCopies: Int,
                      cardTotals: [String: Int]) -> some View {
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
                    // Only the rarities you own a card of.
                    RarityChips(options: CardSearch.raritiesIn(owned.filter { $0.quantity > 0 }.compactMap(\.card)),
                                selected: $rarities)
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
        .searchable(text: $query, prompt: "Search your collection")
    }

    private func reload() {
        owned = (try? repository.fetchOwnedCards()) ?? []
    }

    /// 0 or less removes the row's copies.
    private func setQuantity(_ row: CollectionRow, _ quantity: Int) {
        do {
            if let entry = row.gradedEntry {
                // A slab with a cert number is one of a kind.
                if quantity > row.quantity && row.grading?.certNumber != nil { return }
                try repository.updateOwnedCard(entry, quantity: quantity)
            } else {
                try repository.setOwnedQuantity(quantity, of: row.card, printingID: row.printingID)
            }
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
        if let grading = row.grading { return "\(card.name), \(grading.badge)" }
        return row.isAlternateArt ? "\(card.name), \(card.printingLabel(row.printing))" : card.name
    }

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    GradedThumbnail(urlString: card.printingImageURL(row.printing), width: 40, grading: row.grading)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                        HStack(spacing: 4) {
                            ColorDots(colors: card.colors)
                            if let grading = row.grading { SlabBadge(grading: grading) }
                            Text("\(row.printing) · \(row.isAlternateArt ? card.printingLabel(row.printing) : card.rarity)")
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
