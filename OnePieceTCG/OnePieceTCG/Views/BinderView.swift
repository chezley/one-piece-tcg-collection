import Combine
import SwiftUI
import SwiftData

/// Collection → Binder: one set's cards in pages of 9, 12 or 16 pockets, in
/// card-number order, with an empty outline for each missing card. Swipe or
/// use the arrows to turn pages. Tap a pocket to open the card; "Art" picks
/// which owned art fills it. Port of the website's
/// `web/src/pages/BinderView.tsx`; logic in `Catalog/Binder.swift`.
struct BinderView: View {
    @Environment(\.modelContext) private var modelContext
    /// The collection (from `CollectionView`).
    let owned: [OwnedCard]
    /// Opens a card's page on a printing, with the IDs of the binder's cards (the page's ← / →).
    let onOpen: (Card, String, [String]) -> Void

    @State private var cards: [Card] = []
    @State private var sets: [CardSet] = []
    @State private var art: [String: String] = BinderArtStore.art
    @AppStorage("binderSet") private var savedSet = ""
    @AppStorage("binderPockets") private var pocketsRaw = PocketsPerPage.nine.rawValue
    @AppStorage("binderAltArts") private var altArts = false
    @AppStorage("binderOwnedOnly") private var ownedOnly = false
    @State private var page = 0

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }
    private var pocketsPerPage: PocketsPerPage { PocketsPerPage(rawValue: pocketsRaw) ?? .nine }

    /// Everything the page shows, worked out from the collection, catalog and options.
    private struct Layout {
        var set: String
        var pockets: [BinderPocket]
        var pages: [[BinderPocket]]
        var current: Int
        var progress: (filled: Int, total: Int)
        var cardsByID: [String: Card]
    }

    private func layout() -> Layout {
        var ownedByPrinting: [String: Int] = [:]
        var ownedTotals: [String: Int] = [:]
        for entry in owned where entry.quantity > 0 {
            guard let card = entry.card else { continue }
            ownedByPrinting[entry.printing, default: 0] += entry.quantity
            ownedTotals[card.id, default: 0] += entry.quantity
        }
        let refs = cards.map { Binder.CardRef(id: $0.id, setCode: $0.setCode, variants: $0.variants) }
        let codes = sets.map(\.code)
        let set = codes.contains(savedSet) ? savedSet : Binder.defaultSet(setCodes: codes, cards: refs, ownedTotals: ownedTotals)
        let pockets = Binder.pockets(Binder.cards(refs, set: set), owned: ownedByPrinting, art: art,
                                     altArts: altArts, ownedOnly: ownedOnly)
        let pages = Binder.pages(pockets, perPage: pocketsPerPage.rawValue)
        return Layout(set: set, pockets: pockets, pages: pages,
                      current: Binder.clampPage(page, pageCount: pages.count),
                      progress: Binder.progress(pockets),
                      cardsByID: Dictionary(cards.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first }))
    }

    var body: some View {
        let model = layout()
        let set = model.set
        let pockets = model.pockets
        let pages = model.pages
        let current = model.current
        let progress = model.progress
        let cardsByID = model.cardsByID
        VStack(spacing: 8) {
            HStack {
                Picker("Set", selection: Binding(get: { set }, set: { savedSet = $0 })) {
                    ForEach(sets, id: \.code) { Text("\($0.code) · \($0.name)").tag($0.code) }
                }
                .pickerStyle(.menu)
                Spacer()
                Picker("Pockets", selection: $pocketsRaw) {
                    ForEach(PocketsPerPage.allCases) { Text("\($0.rawValue) per page").tag($0.rawValue) }
                }
                .pickerStyle(.menu)
            }
            HStack {
                Toggle("Alt arts in own pockets", isOn: $altArts).toggleStyle(.button)
                Toggle("Owned only", isOn: $ownedOnly).toggleStyle(.button)
            }
            .font(.footnote)
            Text("\(progress.filled) of \(progress.total) \(altArts ? "arts" : "cards") collected")
                .font(.footnote).foregroundStyle(.secondary)
            HStack(spacing: 24) {
                Button { page = max(0, current - 1) } label: { Image(systemName: "chevron.left") }
                    .disabled(current == 0)
                    .accessibilityLabel("Previous page")
                Text("Page \(current + 1) of \(pages.count)").font(.subheadline.monospacedDigit())
                Button { page = min(pages.count - 1, current + 1) } label: { Image(systemName: "chevron.right") }
                    .disabled(current >= pages.count - 1)
                    .accessibilityLabel("Next page")
            }
            .buttonStyle(.bordered)
            TabView(selection: Binding(get: { current }, set: { page = $0 })) {
                ForEach(pages.indices, id: \.self) { index in
                    BinderPageView(pockets: pages[index], pocketsPerPage: pocketsPerPage, cardsByID: cardsByID,
                                   onOpen: { onOpen($0, $1, CollectionList.cardIDs(pockets.map(\.cardID))) },
                                   onPickArt: { cardID, printing in
                                       BinderArtStore.set(printing, for: cardID)
                                       art = BinderArtStore.art
                                   })
                        .tag(index)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            if pockets.isEmpty {
                Text(ownedOnly ? "You don't own any cards from this set yet." : "This set has no cards.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal)
        // Keyboard: ← / → turn pages, Home / End go to the first / last.
        .pageKeys([.left, .right, .home, .end]) { key in
            switch key {
            case .left: page = Binder.clampPage(current - 1, pageCount: pages.count)
            case .right: page = Binder.clampPage(current + 1, pageCount: pages.count)
            case .home: page = 0
            default: page = Binder.clampPage(pages.count - 1, pageCount: pages.count)
            }
        }
        .onAppear(perform: reload)
        // Picks another device made arrive through sync (SyncService writes BinderArtStore).
        .onReceive(NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification).receive(on: RunLoop.main)) { _ in
            let latest = BinderArtStore.art
            if latest != art { art = latest }
        }
        // A new set or layout starts on the first page.
        .onChange(of: set) { page = 0 }
        .onChange(of: pocketsRaw) { page = 0 }
        .onChange(of: altArts) { page = 0 }
        .onChange(of: ownedOnly) { page = 0 }
    }

    private func reload() {
        cards = (try? repository.fetchAllCards()) ?? []
        sets = (try? repository.fetchSets()) ?? []
        art = BinderArtStore.art
    }
}

/// One binder page: a 3×3, 4×3 or 4×4 grid of pockets, sized to fit.
private struct BinderPageView: View {
    let pockets: [BinderPocket]
    let pocketsPerPage: PocketsPerPage
    let cardsByID: [String: Card]
    let onOpen: (Card, String) -> Void
    let onPickArt: (String, String) -> Void

    private let spacing: CGFloat = 6

    var body: some View {
        GeometryReader { geo in
            let columns = pocketsPerPage.columns
            let rows = pocketsPerPage.rawValue / columns
            let byWidth = (geo.size.width - spacing * CGFloat(columns - 1)) / CGFloat(columns)
            let byHeight = (geo.size.height - spacing * CGFloat(rows - 1)) / CGFloat(rows) / 1.4
            let width = max(10, min(byWidth, byHeight))
            VStack(spacing: spacing) {
                ForEach(0..<rows, id: \.self) { row in
                    HStack(spacing: spacing) {
                        ForEach(0..<columns, id: \.self) { column in
                            let index = row * columns + column
                            if index < pockets.count, let card = cardsByID[pockets[index].cardID] {
                                PocketView(pocket: pockets[index], card: card, width: width,
                                           onOpen: onOpen, onPickArt: onPickArt)
                            } else {
                                RoundedRectangle(cornerRadius: 6).fill(Color.secondary.opacity(0.08))
                                    .frame(width: width, height: width * 1.4)
                                    .accessibilityHidden(true)
                            }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

private struct PocketView: View {
    let pocket: BinderPocket
    let card: Card
    let width: CGFloat
    let onOpen: (Card, String) -> Void
    let onPickArt: (String, String) -> Void

    private var missing: Bool { pocket.owned == 0 }
    private var alternate: Bool { pocket.printing != card.id }

    var body: some View {
        Button { onOpen(card, pocket.printing) } label: {
            ZStack(alignment: .topTrailing) {
                if missing {
                    RoundedRectangle(cornerRadius: 6)
                        .strokeBorder(style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                        .foregroundStyle(.tertiary)
                        .overlay {
                            VStack(spacing: 2) {
                                Text(card.id).font(.caption2.weight(.bold))
                                Text(card.name).font(.system(size: 9)).lineLimit(3)
                                if alternate { Text(card.printingLabel(pocket.printing)).font(.system(size: 9)) }
                            }
                            .multilineTextAlignment(.center)
                            .foregroundStyle(.secondary)
                            .padding(4)
                        }
                } else {
                    CardThumbnail(urlString: card.printingImageURL(pocket.printing), width: width)
                    if pocket.owned > 1 {
                        Text("×\(pocket.owned)")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 5).padding(.vertical, 1)
                            .background(Capsule().fill(Color.accentColor))
                            .foregroundStyle(.white)
                            .padding(4)
                    }
                }
            }
            .frame(width: width, height: width * 1.4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .overlay(alignment: .bottomLeading) {
            if pocket.choices.count > 1 {
                Menu {
                    ForEach(pocket.choices, id: \.self) { printing in
                        Button {
                            onPickArt(card.id, printing)
                        } label: {
                            if printing == pocket.printing {
                                Label(card.printingLabel(printing), systemImage: "checkmark")
                            } else {
                                Text(card.printingLabel(printing))
                            }
                        }
                    }
                } label: {
                    Text("Art · \(pocket.choices.count)")
                        .font(.system(size: 10, weight: .semibold))
                        .padding(.horizontal, 6).padding(.vertical, 2)
                        .background(Capsule().fill(.black.opacity(0.65)))
                        .foregroundStyle(.white)
                }
                .padding(4)
                .accessibilityLabel("Choose the art for \(card.name)")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("\(card.id) \(alternate ? "\(card.name) (\(card.printingLabel(pocket.printing)))" : card.name)"
                            + (missing ? ", missing" : ", \(pocket.owned) owned"))
    }
}
