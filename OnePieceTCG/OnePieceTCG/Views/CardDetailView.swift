import SwiftUI
import SwiftData

/// A card's page. With a keyboard, ← / → step through the list it was opened
/// from (`trail`), replacing the page, so Back still returns to the list.
struct CardDetailView: View {
    let card: Card
    var playRates: PlayRateStore = .shared
    /// Printing shown first (the Collection tab opens the row's printing).
    var initialPrinting: String?
    /// IDs of the cards of the list it was opened from, read once when the page opens.
    let trail: () -> [String]

    @Environment(\.modelContext) private var modelContext
    /// The card stepped to; nil for the one that was opened.
    @State private var stepped: Card?
    @State private var cardIDs: [String]?

    init(card: Card, playRates: PlayRateStore = .shared, initialPrinting: String? = nil, trail: @escaping () -> [String] = { [] }) {
        self.card = card
        self.playRates = playRates
        self.initialPrinting = initialPrinting
        self.trail = trail
    }

    var body: some View {
        let shown = stepped ?? card
        CardPageView(card: shown, playRates: playRates, initialPrinting: stepped == nil ? initialPrinting : nil, onStep: step)
            .id(shown.id)
            .onAppear { if cardIDs == nil { cardIDs = trail() } }
    }

    private func step(_ delta: Int) {
        guard let next = Shortcuts.adjacentCard(cardIDs ?? [], id: (stepped ?? card).id, delta: delta),
              let found = try? SwiftDataCardRepository(modelContext: modelContext).card(withID: next) else { return }
        stepped = found
    }
}

/// One card: its art (with every alternate-art printing), the copies you own
/// of each printing, stats, effect and play rates. Port of the website's
/// `web/src/pages/CardPage.tsx` — change them together.
struct CardPageView: View {
    let card: Card
    let playRates: PlayRateStore
    /// Printing shown first.
    let initialPrinting: String?
    /// Keyboard ← (-1) / → (1): shows the previous / next card.
    let onStep: (Int) -> Void

    @Environment(\.modelContext) private var modelContext
    /// Raw copies of the shown printing.
    @State private var owned = 0
    /// Graded copies (slabs) of this card, any printing.
    @State private var graded: [OwnedCard] = []
    /// Printing ID -> copies across conditions.
    @State private var ownedByPrinting: [String: Int] = [:]
    @State private var setName: String?
    /// The sheet for a graded copy is open.
    @State private var isGrading = false
    /// Which printing the big image shows.
    @State private var shownPrinting: String?
    @State private var errorMessage: String?
    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }
    private var printing: String {
        if let shownPrinting { return shownPrinting }
        if let initialPrinting, card.printings.contains(initialPrinting) { return initialPrinting }
        return card.id
    }

    var body: some View {
        List {
            Section { art }
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())

            Section {
                HStack(spacing: 6) {
                    ColorDots(colors: card.colors)
                    Text(([card.id] + (card.traits.isEmpty ? [] : [card.traits.joined(separator: " / ")])).joined(separator: " · "))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }

            collectionSection
            GradedCopiesSection(card: card, printing: printing, entries: graded, rawCopies: owned,
                                repository: repository, onChange: reload, isEditing: $isGrading)
            statsSection

            if let effect = card.effect, !effect.isEmpty {
                Section("Effect") {
                    Text(effect).font(.callout).textSelection(.enabled)
                }
                if let trigger = card.trigger, !trigger.isEmpty {
                    Section("Trigger") {
                        Text(trigger).font(.callout).textSelection(.enabled)
                    }
                }
            }

            if card.isLeader {
                leaderPlayRatesSection
            } else {
                playedWithSection
            }

            if card.printings.count > 1 { alternateArtsSection }

            if !card.products.isEmpty {
                Section {
                    Text("Released in: \(card.products.joined(separator: ", "))")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            Section {
                VStack(alignment: .leading, spacing: 4) {
                    CreditText(Legal.Credits.catalog)
                    CreditText(marketRaw == Marketplace.cardmarket.rawValue && PriceStore.shared.dataset.cardmarket != nil
                               ? Legal.Credits.pricesCardmarket : Legal.Credits.pricesTcgplayer)
                    CreditText(Legal.Credits.playRates)
                }
            }
            .listRowBackground(Color.clear)
        }
        .listStyle(.insetGrouped)
        .navigationTitle(card.name)
        .navigationBarTitleDisplayMode(.inline)
        // Keyboard: ← / → step through the list, + / − add or remove a copy of the art shown.
        .pageKeys([.left, .right, .add, .remove], enabled: !isGrading && errorMessage == nil) { key in
            switch key {
            case .left: onStep(-1)
            case .right: onStep(1)
            case .add: setQuantity(min(owned + 1, 999))
            default: if owned > 0 { setQuantity(owned - 1) }
            }
        }
        .onAppear(perform: reload)
        .alert("Couldn't update your collection", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
            Button("OK") { errorMessage = nil }
        } message: { Text(errorMessage ?? "") }
    }

    private func reload() {
        owned = (try? repository.ownedQuantity(of: card, printingID: printing)) ?? 0
        ownedByPrinting = (try? repository.ownedQuantitiesByPrinting(of: card)) ?? [:]
        graded = ((try? repository.fetchOwnedCards()) ?? []).filter { $0.isGraded && $0.card?.id == card.id }
        setName = (try? repository.cardSet(code: card.setCode))?.name
    }

    // MARK: - Art

    private var bestGrading: Grading? {
        graded.filter { $0.printing == printing }.compactMap(\.grading)
            .max { a, b in a.grade != b.grade ? a.grade < b.grade : (!a.blackLabel && b.blackLabel) }
    }

    private var art: some View {
        VStack(spacing: 6) {
            // The best slab of the printing shown, as a badge on the big image.
            GradedThumbnail(urlString: card.printingImageURL(printing), width: 240, grading: bestGrading)
                .shadow(radius: 4, y: 2)
                .accessibilityLabel("\(card.name), \(card.printingTitle(printing))")
            if card.printings.count > 1 {
                Text("\(card.printingTitle(printing)) · \(printing)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            PriceLinesView(printingID: printing)
            CardPriceHistoryView(printingID: printing)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }

    // MARK: - Collection

    /// The copies you own. With alternate arts, a picker chooses which
    /// printing the Owned stepper edits (it also changes the big image).
    private var collectionSection: some View {
        let total = ownedByPrinting.values.reduce(0, +)
        let hasPrintings = card.printings.count > 1
        let standard = ownedByPrinting[card.id, default: 0]
        let split = CollectionList.PrintingSplit(standard: standard, alternate: total - standard)
        return Section {
            if hasPrintings {
                Text(split.summary).font(.subheadline.weight(.semibold).monospacedDigit())
                Picker("Printing", selection: Binding(get: { printing }, set: { showPrinting($0) })) {
                    ForEach(card.printings, id: \.self) { p in
                        let count = ownedByPrinting[p, default: 0]
                        Text(count > 0 ? "\(card.printingLabel(p)) · \(count)" : card.printingLabel(p)).tag(p)
                    }
                }
            }
            buyLink
            Stepper(value: Binding(get: { owned }, set: { setQuantity($0) }), in: 0...999) {
                HStack {
                    Text(hasPrintings ? "\(card.printingLabel(printing)) \(graded.isEmpty ? "copies" : "raw copies")"
                                      : graded.isEmpty ? "Copies" : "Raw copies")
                    Spacer()
                    Text("\(owned)").monospacedDigit().foregroundStyle(.secondary)
                }
            }
        } header: {
            Text("In your collection · \(total)")
        }
    }

    /// Opens the shown art on the marketplace picked in Settings: its own
    /// product page when the price data links it, else a search for the card.
    @ViewBuilder private var buyLink: some View {
        let market = Marketplace(rawValue: marketRaw) ?? .default
        if let url = QuickBuy.productURL(market, printing, links: PriceStore.shared.dataset.links) {
            HStack {
                Spacer()
                Link(destination: url) {
                    Label("Buy on \(market.name)", systemImage: "cart")
                        .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .accessibilityHint(card.printings.count > 1 ? "Opens the \(card.printingLabel(printing)) art" : "Opens this card")
            }
        }
    }

    private func showPrinting(_ p: String) {
        withAnimation { shownPrinting = p }
        reload()
    }

    private func setQuantity(_ quantity: Int) {
        do {
            try repository.setOwnedQuantity(quantity, of: card, printingID: printing)
        } catch {
            errorMessage = error.localizedDescription
        }
        reload()
    }

    // MARK: - Stats

    private var statsSection: some View {
        let isLeader = card.isLeader
        let rows: [StatRow] = [
            StatRow(label: "Category", value: card.type),
            StatRow(label: "Colors", value: card.colors.isEmpty ? nil : card.colors.joined(separator: " / ")),
            StatRow(label: isLeader ? "Life" : "Cost", value: (isLeader ? card.life : card.cost).map { String($0) }),
            StatRow(label: "Power", value: card.power.map { String($0) }),
            StatRow(label: "Counter", value: card.counter.map { "+\($0)" }),
            StatRow(label: "Attribute", value: card.attribute),
            StatRow(label: "Rarity", value: card.rarityLabel),
            StatRow(label: "Set", value: setName.map { "\(card.setCode) · \($0)" } ?? card.setCode),
        ].filter { !($0.value ?? "").isEmpty }
        return Section {
            ForEach(rows) { row in
                LabeledContent(row.label, value: row.value ?? "")
            }
        }
    }

    // MARK: - Play rates

    @ViewBuilder private var leaderPlayRatesSection: some View {
        let all = playRates.leader(card.id)
        let sample = playRates.cardPlayRates(for: card.id)
        let dataset = playRates.dataset
        Section("Play rates") {
            if let all, all.appearances > 0 {
                let win = all.winRate.map { " · \(percent($0)) game win rate" } ?? ""
                Text("Played \(all.appearances) times: \(all.tournamentEntries ?? all.tournamentDecks) tournament · \(all.simEntries ?? all.simDecks) OPTCGSim\(win) (\(dataset.from) – \(dataset.to))")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            if let sample {
                Text("Card play rates from \(sample.decks) full decklists: \(sample.tournamentDecks) tournament · \(sample.simDecks) OPTCGSim")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            } else {
                Text(dataset.from.isEmpty
                     ? "Play-rate data is not available."
                     : all != nil
                        ? "No full decklists for this Leader yet (only events that publish Leaders), so there are no card play rates."
                        : "No tournament or OPTCGSim decklists for this Leader between \(dataset.from) and \(dataset.to).")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        if let sample {
            let top = Array(playRates.sortedByPlayRate(Array(sample.cards.keys), leaderID: card.id).prefix(8))
            Section("Most-played cards") {
                ForEach(top, id: \.self) { cardID in
                    if let rate = sample.cards[cardID] {
                        RateRow(name: (try? repository.card(withID: cardID))?.name ?? cardID, rate: rate)
                    }
                }
            }
        }
    }

    @ViewBuilder private var playedWithSection: some View {
        let cardID = card.id
        let leaders: [LeaderRate] = Array(
            playRates.dataset.leaders
                .compactMap { entry -> LeaderRate? in
                    guard entry.value.decks >= 5, let rate = entry.value.cards[cardID], rate.rate > 0 else { return nil }
                    return LeaderRate(id: entry.key, stats: entry.value, rate: rate)
                }
                .sorted { $0.rate.rate != $1.rate.rate ? $0.rate.rate > $1.rate.rate : $0.id < $1.id }
                .prefix(5)
        )
        if !leaders.isEmpty {
            Section("Most played with") {
                ForEach(leaders) { entry in
                    RateRow(name: (try? repository.card(withID: entry.id))?.name ?? entry.id,
                            rate: entry.rate,
                            suffix: "of \(entry.stats.decks) lists")
                }
            }
        }
    }

    // MARK: - Alternate arts

    private var alternateArtsSection: some View {
        Section {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(card.printings, id: \.self) { p in
                        let count = ownedByPrinting[p, default: 0]
                        Button {
                            showPrinting(p)
                        } label: {
                            VStack(spacing: 4) {
                                CardThumbnail(urlString: card.printingImageURL(p), width: 80)
                                PrintingCaption(card: card, printingID: p)
                                if count > 0 {
                                    Text("Owned \(count)").font(.caption2.weight(.semibold)).foregroundStyle(.green)
                                }
                            }
                            .padding(6)
                            .background(
                                RoundedRectangle(cornerRadius: 10)
                                    .strokeBorder(p == printing ? Color.accentColor : Color.secondary.opacity(0.3),
                                                  lineWidth: p == printing ? 3 : 1)
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("\(card.printingLabel(p)), \(p)\(count > 0 ? ", \(count) owned" : "")")
                        .accessibilityAddTraits(p == printing ? .isSelected : [])
                    }
                }
                .padding(.vertical, 4)
            }
        } header: {
            Text("Alternate arts · \(card.printings.count - 1)")
        } footer: {
            Text("Tap one to see it bigger and edit how many copies of it you own. Pick the art a deck uses in the deck builder.")
        }
    }
}

private struct StatRow: Identifiable {
    let label: String
    let value: String?
    var id: String { label }
}

/// A Leader that plays the card, with the card's play rate in its lists.
private struct LeaderRate: Identifiable {
    let id: String
    let stats: LeaderPlayRates
    let rate: CardPlayRate
}

/// "Name — 62% · Tourn. 70% · Sim 55%": overall play rate plus the split.
private struct RateRow: View {
    let name: String
    let rate: CardPlayRate
    var suffix: String? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(name).lineLimit(1)
            Spacer(minLength: 8)
            Text(detail).font(.caption.monospacedDigit()).foregroundStyle(.secondary).multilineTextAlignment(.trailing)
        }
    }

    private var detail: String {
        var parts = [percent(rate.rate) + (suffix.map { " \($0)" } ?? "")]
        if let t = rate.tournamentRate { parts.append("Tourn. \(percent(t))") }
        if let s = rate.simRate { parts.append("Sim \(percent(s))") }
        return parts.joined(separator: " · ")
    }
}

private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }
