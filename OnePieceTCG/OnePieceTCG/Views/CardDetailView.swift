import SwiftUI
import SwiftData

/// One card: its art (with every alternate-art printing), the copies you own
/// per condition, stats, effect and play rates. Port of the website's
/// `web/src/pages/CardPage.tsx` — change them together.
struct CardDetailView: View {
    let card: Card
    var playRates: PlayRateStore = .shared
    /// Printing shown first (the Collection tab opens the row's printing).
    var initialPrinting: String? = nil

    @Environment(\.modelContext) private var modelContext
    /// Copies of the shown printing per condition.
    @State private var owned: [CardCondition: Int] = [:]
    /// Printing ID -> copies across conditions.
    @State private var ownedByPrinting: [String: Int] = [:]
    @State private var setName: String?
    /// Which printing the big image shows.
    @State private var shownPrinting: String?
    @State private var errorMessage: String?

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
        }
        .listStyle(.insetGrouped)
        .navigationTitle(card.name)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: reload)
        .alert("Couldn't update your collection", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
            Button("OK") { errorMessage = nil }
        } message: { Text(errorMessage ?? "") }
    }

    private func reload() {
        owned = (try? repository.ownedQuantities(of: card, printingID: printing)) ?? [:]
        ownedByPrinting = (try? repository.ownedQuantitiesByPrinting(of: card)) ?? [:]
        setName = (try? repository.cardSet(code: card.setCode))?.name
    }

    // MARK: - Art

    private var art: some View {
        VStack(spacing: 6) {
            CardThumbnail(urlString: card.printingImageURL(printing), width: 240)
                .shadow(radius: 4, y: 2)
                .accessibilityLabel("\(card.name), \(Printings.label(printing))")
            if card.printings.count > 1 {
                Text("\(Printings.label(printing)) · \(printing)")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }

    // MARK: - Collection

    /// The copies you own. With alternate arts, a picker chooses which
    /// printing the condition steppers edit (it also changes the big image).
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
                        Text(count > 0 ? "\(Printings.label(p)) · \(count)" : Printings.label(p)).tag(p)
                    }
                }
            }
            ForEach(CardCondition.allCases) { condition in
                let quantity = owned[condition, default: 0]
                Stepper(value: Binding(
                    get: { quantity },
                    set: { setQuantity($0, condition: condition) }
                ), in: 0...999) {
                    HStack {
                        Text(condition.rawValue)
                        Spacer()
                        Text("\(quantity)").monospacedDigit().foregroundStyle(.secondary)
                    }
                }
                .accessibilityLabel(hasPrintings ? "\(Printings.label(printing)) \(condition.rawValue)" : condition.rawValue)
            }
        } header: {
            Text("In your collection · \(total)")
        } footer: {
            if hasPrintings {
                Text("\(Printings.label(printing)) copies · \(ownedByPrinting[printing, default: 0])")
            }
        }
    }

    private func showPrinting(_ p: String) {
        withAnimation { shownPrinting = p }
        reload()
    }

    private func setQuantity(_ quantity: Int, condition: CardCondition) {
        do {
            try repository.setOwnedQuantity(quantity, of: card, condition: condition, printingID: printing)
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
                                Text(Printings.label(p)).font(.caption2.weight(.semibold))
                                Text(p).font(.caption2).foregroundStyle(.secondary)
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
                        .accessibilityLabel("\(Printings.label(p)), \(p)\(count > 0 ? ", \(count) owned" : "")")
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
