import SwiftUI

/// Builds a deck for one Leader. The card pool only contains Characters,
/// Events and Stages sharing a color with the Leader, sorted by how often
/// tournament / OPTCGSim decklists with this Leader play each card.
struct DeckBuilderView: View {
    enum Tab: String, CaseIterable, Identifiable {
        case pool = "Card pool", deck = "Deck"
        var id: String { rawValue }
    }

    @State private var model: DeckBuilderViewModel
    @State private var tab: Tab = .pool
    @State private var isChangingLeader = false
    private let repository: DeckRepository

    init(deck: Deck, repository: DeckRepository, playRates: PlayRateStore = .shared) {
        self.repository = repository
        _model = State(initialValue: DeckBuilderViewModel(deck: deck, repository: repository, playRates: playRates))
    }

    var body: some View {
        List {
            Section { header }
            Section {
                Picker("View", selection: $tab) {
                    ForEach(Tab.allCases) { tab in
                        Text(tab == .deck ? "Deck (\(model.mainDeckCount))" : tab.rawValue).tag(tab)
                    }
                }
                .pickerStyle(.segmented)
                if tab == .pool { poolFilters }
            }
            switch tab {
            case .pool: poolSection
            case .deck: deckSection
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(model.deck.name)
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $model.searchText, prompt: "Name, number or type")
        .toolbar {
            Menu {
                Button("Change Leader") { isChangingLeader = true }
            } label: { Image(systemName: "ellipsis.circle") }
        }
        .sheet(isPresented: $isChangingLeader) {
            NavigationStack {
                LeaderPickerView(repository: repository, playRates: model.playRates) { leader in
                    isChangingLeader = false
                    model.changeLeader(to: leader)
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            if let message = model.errorMessage {
                Text(message)
                    .font(.footnote)
                    .padding(10)
                    .frame(maxWidth: .infinity)
                    .background(.orange.opacity(0.9), in: RoundedRectangle(cornerRadius: 10))
                    .foregroundStyle(.white)
                    .padding(.horizontal)
                    .onTapGesture { model.errorMessage = nil }
            }
        }
    }

    // MARK: - Header

    @ViewBuilder private var header: some View {
        if let leader = model.leader {
            HStack(alignment: .top, spacing: 12) {
                CardThumbnail(urlString: leader.imageURL, width: 64)
                VStack(alignment: .leading, spacing: 4) {
                    Text(leader.name).font(.headline)
                    HStack(spacing: 6) {
                        ColorDots(colors: leader.colors)
                        Text(leader.colors.joined(separator: "/")).font(.caption)
                        Text(leader.id).font(.caption).foregroundStyle(.secondary)
                    }
                    Text("\(model.mainDeckCount)/\(DeckRules.mainDeckSize) cards + Leader = \(model.mainDeckCount + 1)/\(DeckRules.mainDeckSize + 1)")
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(model.isComplete ? Color.green : Color.primary)
                    ProgressView(value: Double(model.mainDeckCount), total: Double(DeckRules.mainDeckSize))
                        .tint(model.isComplete ? Color.green : Color.accentColor)
                    sampleSummary
                }
            }
        } else {
            Text("This deck has no Leader yet.")
        }
    }

    @ViewBuilder private var sampleSummary: some View {
        if let stats = model.leaderStats {
            Text("Play rates from \(stats.decks) decklists (\(stats.simDecks) OPTCGSim, \(stats.tournamentDecks) tournament) · \(model.playRates.dataset.from) – \(model.playRates.dataset.to)")
                .font(.caption2).foregroundStyle(.secondary)
        } else {
            Text("No tournament or OPTCGSim decklists for this Leader yet — cards are sorted by number.")
                .font(.caption2).foregroundStyle(.secondary)
        }
    }

    // MARK: - Pool

    private var poolFilters: some View {
        VStack(alignment: .leading, spacing: 8) {
            Picker("Category", selection: $model.categoryFilter) {
                ForEach(DeckBuilderViewModel.CategoryFilter.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented)
            if model.hasPlayRateData {
                Toggle("Show \(model.unplayedCardCount) cards without play rate", isOn: $model.showUnplayedCards)
                    .font(.subheadline)
            }
        }
    }

    private var poolSection: some View {
        let cards = model.filteredPool
        let title = model.hidesUnplayedCards
            ? "\(cards.count) played cards · sorted by play rate"
            : "\(cards.count) cards · sorted by play rate"
        return Section(title) {
            ForEach(cards) { card in
                CardRow(
                    card: card,
                    playRate: model.playRate(of: card),
                    copies: model.copies(of: card),
                    canAdd: model.canAdd(card),
                    onAdd: { model.add(card) },
                    onRemove: { model.remove(card) }
                )
            }
        }
    }

    // MARK: - Deck

    @ViewBuilder private var deckSection: some View {
        let issues = model.validationIssues
        if !issues.isEmpty {
            Section("To finish this deck") {
                ForEach(issues, id: \.description) { Label($0.description, systemImage: "exclamationmark.triangle").font(.footnote) }
            }
        }
        Section(categoryBreakdown) {
            ForEach(model.deckCards) { entry in
                CardRow(
                    card: entry.card,
                    playRate: model.playRate(of: entry.card),
                    copies: entry.count,
                    canAdd: model.canAdd(entry.card),
                    onAdd: { model.add(entry.card) },
                    onRemove: { model.remove(entry.card) }
                )
            }
        }
    }

    private var categoryBreakdown: String {
        var totals: [String: Int] = [:]
        for entry in model.deckCards { totals[entry.card.type ?? "?", default: 0] += entry.count }
        return CardCategory.mainDeck.compactMap { c in totals[c.rawValue].map { "\($0) \(c.rawValue)s" } }.joined(separator: " · ")
    }
}

/// One card with its play-rate badge and +/- controls.
private struct CardRow: View {
    let card: Card
    let playRate: CardPlayRate?
    let copies: Int
    let canAdd: Bool
    let onAdd: () -> Void
    let onRemove: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            CardThumbnail(urlString: card.imageURL, width: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                HStack(spacing: 4) {
                    ColorDots(colors: card.colors)
                    Text(details).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                playRateLine
            }
            Spacer(minLength: 4)
            HStack(spacing: 6) {
                Button(action: onRemove) { Image(systemName: "minus.circle") }
                    .disabled(copies == 0)
                Text("\(copies)").font(.body.monospacedDigit()).frame(minWidth: 14)
                Button(action: onAdd) { Image(systemName: "plus.circle.fill") }
                    .disabled(!canAdd)
            }
            .buttonStyle(.borderless)
            .font(.title3)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: onAdd()
            case .decrement: onRemove()
            @unknown default: break
            }
        }
    }

    private var details: String {
        var parts = [card.id, card.type ?? ""]
        if let cost = card.cost { parts.append("Cost \(cost)") }
        if let power = card.power { parts.append("\(power)") }
        if let counter = card.counter { parts.append("+\(counter)") }
        return parts.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    @ViewBuilder private var playRateLine: some View {
        if let playRate {
            HStack(spacing: 6) {
                Text(percent(playRate.rate))
                    .font(.caption.weight(.bold).monospacedDigit())
                    .padding(.horizontal, 6).padding(.vertical, 1)
                    .background(badgeColor(playRate.rate).opacity(0.2), in: Capsule())
                    .foregroundStyle(badgeColor(playRate.rate))
                Text("×\(playRate.avgCopies, specifier: "%.1f")").font(.caption2.monospacedDigit())
                if let sim = playRate.simRate { Text("Sim \(percent(sim))").font(.caption2) }
                if let paper = playRate.tournamentRate { Text("Tourn. \(percent(paper))").font(.caption2) }
            }
            .foregroundStyle(.secondary)
        } else {
            Text("Not played").font(.caption2).foregroundStyle(.tertiary)
        }
    }

    private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }

    private func badgeColor(_ rate: Double) -> Color {
        rate >= 0.75 ? .green : rate >= 0.35 ? .orange : .secondary
    }
}
