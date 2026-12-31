import SwiftUI
import UIKit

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
    /// How the Deck tab shows the deck: a compact grid of pictures (a whole
    /// deck fits on screen) or detailed rows. Remembered, as on the website.
    enum DeckViewMode: String, CaseIterable, Identifiable {
        case grid = "Grid", list = "List"
        var id: String { rawValue }
    }
    @AppStorage("deckView") private var deckViewRaw = DeckViewMode.grid.rawValue
    @State private var isTestingHand = false
    @State private var isCheckingHealth = false
    @State private var isComparing = false
    @State private var isPrepping = false
    @State private var isSharingImage = false
    @State private var isRenaming = false
    @State private var newName = ""
    @State private var artCard: Card?
    /// Marketplace and option chosen in Settings → Quick buy.
    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue
    @AppStorage(Marketplace.onlyMissingKey) private var onlyMissing = false
    /// What Quick buy did ("Cardmarket opened and your list is copied…").
    @State private var buyMessage: String?
    @Environment(\.openURL) private var openURL
    /// Card whose detail page is shown (tap a card's image or name).
    @State private var detailCard: Card?
    /// The card the arrow keys are on, and the deck grid's width (for its columns).
    @State private var markedID: String?
    @State private var gridWidth: CGFloat = 0
    @FocusState private var isSearchFocused: Bool
    private let repository: DeckRepository

    init(deck: Deck, repository: DeckRepository, playRates: PlayRateStore = .shared) {
        self.repository = repository
        _model = State(initialValue: DeckBuilderViewModel(deck: deck, repository: repository, playRates: playRates))
    }

    var body: some View {
        ScrollViewReader { proxy in
            builder
                // Keyboard: arrows mark a card of the pool or the deck, Return opens it, + / − add or remove one, h opens Test hand.
                .pageKeys(Shortcuts.PageKey.list + [.testHand], enabled: !isCovered) { press($0, proxy: proxy) }
                // ⌘F: the search field is in the list, so bring it back before focusing it.
                .searchShortcut {
                    proxy.scrollTo(Self.searchID)
                    DispatchQueue.main.async { isSearchFocused = true }
                }
        }
    }

    // MARK: - Keyboard

    private static let searchID = "pool-search"

    /// A sheet or alert is open over the builder.
    private var isCovered: Bool {
        isTestingHand || isCheckingHealth || isComparing || isPrepping || isSharingImage || isRenaming || artCard != nil
    }

    private var showsDeckGrid: Bool {
        tab == .deck && (DeckViewMode(rawValue: deckViewRaw) ?? .grid) == .grid
    }

    /// The cards listed below the tabs, in order.
    private var shownCards: [Card] {
        if tab == .pool { return model.filteredPool }
        return showsDeckGrid ? model.deckGridCards.map(\.card) : model.deckCards.map(\.card)
    }

    private func press(_ key: Shortcuts.PageKey, proxy: ScrollViewProxy) {
        if key == .testHand {
            isTestingHand = !model.deckCards.isEmpty
            return
        }
        let cards = shownCards
        let current = cards.firstIndex { $0.id == markedID }
        switch key {
        case .open:
            if let current { detailCard = cards[current] }
        case .add:
            if let current, model.canAdd(cards[current]) { model.add(cards[current]) }
        case .remove:
            if let current, model.copies(of: cards[current]) > 0 { model.remove(cards[current]) }
        default:
            let columns = showsDeckGrid
                ? Shortcuts.gridColumns(width: gridWidth, minimum: Self.tileWidth, spacing: Self.tileSpacing) : 1
            guard let next = Shortcuts.nextItemIndex(count: cards.count, columns: columns, current: current, direction: key) else { return }
            markedID = cards[next].id
            proxy.scrollTo(cards[next].id)
        }
    }

    // MARK: - Page

    private var builder: some View {
        List {
            Section { header }
            banSection
            Section { searchField.id(Self.searchID) }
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
        // Searching only filters the card pool, so typing on the Deck tab shows the pool.
        .onChange(of: model.searchText) { _, text in
            if !text.isEmpty { tab = .pool }
        }
        .toolbar {
            // Undo / redo of card and art changes (DeckUndo), with ⌘Z / ⌘⇧Z on a hardware keyboard, as on the website and Android.
            ToolbarItemGroup(placement: .primaryAction) {
                Button { model.undo() } label: { Label("Undo", systemImage: "arrow.uturn.backward") }
                    .keyboardShortcut("z", modifiers: .command)
                    .disabled(!model.canUndo)
                Button { model.redo() } label: { Label("Redo", systemImage: "arrow.uturn.forward") }
                    .keyboardShortcut("z", modifiers: [.command, .shift])
                    .disabled(!model.canRedo)
            }
            ToolbarItem(placement: .primaryAction) {
                Menu {
                    Button("Rename…") {
                        newName = model.deck.name
                        isRenaming = true
                    }
                    Button("Move to \(model.format.other.name)") { model.switchFormat() }
                    Button("Quick buy · \(market.name)", action: quickBuy)
                        .disabled(model.leader == nil && model.deckCards.isEmpty)
                    Button("Test hand") { isTestingHand = true }
                        .disabled(model.deckCards.isEmpty)
                    Button("Matchup prep") { isPrepping = true }
                        .disabled(model.leader == nil)
                    Button("Share as image") { isSharingImage = true }
                        .disabled(model.leader == nil && model.deckCards.isEmpty)
                    // Health check and tournament comparison are for Competitive decks only (owner's call), as on the website.
                    if model.format == .tournament {
                        Button("Health check") { isCheckingHealth = true }
                            .disabled(model.deckCards.isEmpty)
                        Button("Compare with tournament lists") { isComparing = true }
                            .disabled(model.leader == nil)
                    }
                } label: { Image(systemName: "ellipsis.circle") }
            }
        }
        // Deck names are unique (DeckNames): a taken or empty name is refused with a message, as on the website and Android.
        .alert("Rename deck", isPresented: $isRenaming) {
            TextField("Deck name", text: $newName)
            Button("Cancel", role: .cancel) {}
            Button("Rename") { model.rename(to: newName) }
        }
        .sheet(isPresented: $isTestingHand) {
            NavigationStack {
                TestHandView(leader: model.leader, lines: model.deckCards)
            }
        }
        .sheet(isPresented: $isCheckingHealth) {
            NavigationStack {
                HealthCheckView(leaderID: model.leader?.id, cards: model.counts, lookup: model.healthCard)
            }
        }
        .sheet(isPresented: $isPrepping) {
            if let leader = model.leader {
                NavigationStack {
                    MatchupPrepView(leaderID: leader.id, cards: model.counts, playRates: model.playRates, card: model.card)
                }
            }
        }
        .sheet(isPresented: $isSharingImage) {
            NavigationStack {
                DeckImageView(
                    deckName: model.deck.name,
                    leader: model.leader,
                    leaderPrinting: model.leader.map { model.printing(of: $0) },
                    lines: model.deckCards,
                    art: model.deck.art,
                    artCopies: model.deck.artCopies,
                    mainDeckCount: model.mainDeckCount
                )
            }
        }
        .sheet(isPresented: $isComparing) {
            NavigationStack {
                DeckDiffView(model: model, repository: repository)
            }
        }
        .sheet(item: $artCard) { card in
            NavigationStack {
                ArtPickerView(
                    card: card,
                    main: model.printing(of: card),
                    count: model.deck.copies(of: card),
                    split: model.artSplit(of: card),
                    onPick: { printing in
                        model.setArt(printing, for: card)
                        artCard = nil
                    },
                    canStep: { printing, delta in model.canStepArt(printing, delta: delta, for: card) },
                    onStep: { printing, delta in model.stepArt(printing, delta: delta, for: card) }
                )
            }
        }
        .navigationDestination(item: $detailCard) { card in
            CardDetailView(card: card, playRates: model.playRates, trail: { shownCards.map(\.id) })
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
            } else if let buyMessage {
                Text(buyMessage)
                    .font(.footnote)
                    .padding(10)
                    .frame(maxWidth: .infinity)
                    .background(.green.opacity(0.9), in: RoundedRectangle(cornerRadius: 10))
                    .foregroundStyle(.white)
                    .padding(.horizontal)
                    .onTapGesture { self.buyMessage = nil }
            }
        }
    }

    // MARK: - Quick buy

    private var market: Marketplace { Marketplace(rawValue: marketRaw) ?? .default }

    /// Opens the marketplace chosen in Settings straight away with the deck as
    /// a wants list. Same as the website's `useQuickBuy`: TCGplayer gets the
    /// list in the URL; for Cardmarket it goes on the clipboard.
    private func quickBuy() {
        let lines = model.buyLines(onlyMissing: onlyMissing)
        guard !lines.isEmpty else {
            buyMessage = onlyMissing ? "You already own every card in this deck." : "This deck has no cards yet."
            return
        }
        guard let url = QuickBuy.url(market, lines) else { return }
        if market == .cardmarket {
            UIPasteboard.general.string = QuickBuy.wantsListText(market, lines, links: PriceStore.shared.dataset.links)
            buyMessage = "\(market.name) opened and your list is copied: create a wants list → \"Add deck list\" → paste."
        } else {
            buyMessage = "\(market.name) Mass Entry opened with your list. Check the matches, then add them to your cart."
        }
        openURL(url)
    }

    // MARK: - Header

    @ViewBuilder private var header: some View {
        if let leader = model.leader {
            HStack(alignment: .top, spacing: 12) {
                Button { detailCard = leader } label: {
                    CardThumbnail(urlString: leader.printingImageURL(model.printing(of: leader)), width: 64)
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Show \(leader.name) details")
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 8) {
                        Text(leader.name).font(.headline)
                        if !leader.variants.isEmpty {
                            ArtButton(summary: model.artSummary(of: leader), card: leader) { artCard = leader }
                        }
                    }
                    HStack(spacing: 6) {
                        ColorDots(colors: leader.colors)
                        Text(leader.colors.joined(separator: "/")).font(.caption)
                        Text("\(leader.id) · \(model.format.name) deck").font(.caption).foregroundStyle(.secondary)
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
            CreditText(Legal.Credits.playRates)
        } else {
            Text("No tournament or OPTCGSim decklists for this Leader yet — cards are sorted by number.")
                .font(.caption2).foregroundStyle(.secondary)
        }
    }

    // MARK: - Pool

    /// Card pool search, in the list between the Leader and the Card pool / Deck
    /// switch so it is always visible (a `.searchable` bar on a pushed screen
    /// stays hidden until you pull the list down).
    private var searchField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
            TextField("Name, number or type", text: $model.searchText)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .focused($isSearchFocused)
                .accessibilityLabel("Search the card pool")
            if !model.searchText.isEmpty {
                Button {
                    model.searchText = ""
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Clear search")
            }
        }
    }

    private var poolFilters: some View {
        VStack(alignment: .leading, spacing: 8) {
            Picker("Category", selection: $model.categoryFilter) {
                ForEach(DeckBuilderViewModel.CategoryFilter.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented)
            RarityChips(options: model.poolRarities, selected: $model.rarityFilter)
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
                    onRemove: { model.remove(card) },
                    onAddMany: { model.add(card, copies: DeckRules.bulkCopies) },
                    onRemoveMany: { model.remove(card, copies: DeckRules.bulkCopies) },
                    onOpen: { detailCard = card }
                )
                .keyCursor(markedID == card.id)
            }
        }
    }

    // MARK: - Ban list

    /// Warns when the deck breaks the official ban list or Standard rotation (same as the website).
    @ViewBuilder private var banSection: some View {
        let bans = model.banIssues
        if !bans.isEmpty {
            Section {
                ForEach(bans.map(model.describe), id: \.self) { message in
                    Label(message, systemImage: "nosign").font(.footnote).foregroundStyle(.red)
                }
                if bans.contains(where: { !$0.isRotation }), let url = URL(string: BanList.url) {
                    Link("Official banned cards list", destination: url).font(.footnote)
                }
                if bans.contains(where: \.isRotation), let url = URL(string: Rotation.url) {
                    Link("Standard rotation (block numbers)", destination: url).font(.footnote)
                }
                if model.format == .tournament {
                    Button("Move to \(DeckFormat.casual.name)") { model.switchFormat() }.font(.footnote)
                }
            } header: {
                Text(model.format == .tournament
                     ? "This \(DeckFormat.tournament.name) deck breaks \(BanList.brokenRules(bans)): remove these cards or move it to \(DeckFormat.casual.name)"
                     : "Not tournament legal: this deck breaks \(BanList.brokenRules(bans))")
                    .foregroundStyle(.red)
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
        if !model.deckCards.isEmpty {
            Section {
                Picker("Deck view", selection: Binding(
                    get: { DeckViewMode(rawValue: deckViewRaw) ?? .grid },
                    set: { deckViewRaw = $0.rawValue }
                )) {
                    ForEach(DeckViewMode.allCases) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
            }
        }
        if (DeckViewMode(rawValue: deckViewRaw) ?? .grid) == .grid && !model.deckCards.isEmpty {
            Section(categoryBreakdown) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: Self.tileWidth, maximum: 90), spacing: Self.tileSpacing)], spacing: 6) {
                    ForEach(model.deckGridCards) { entry in
                        DeckTile(
                            card: entry.card,
                            copies: entry.count,
                            printing: model.printing(of: entry.card),
                            canAdd: model.canAdd(entry.card),
                            onAdd: { model.add(entry.card) },
                            onRemove: { model.remove(entry.card) },
                            onOpen: { detailCard = entry.card }
                        )
                        .keyCursor(markedID == entry.card.id)
                    }
                }
                .readWidth($gridWidth)
                .padding(.vertical, 4)
            }
        } else {
            deckListSection
        }
    }

    private var deckListSection: some View {
        Section(categoryBreakdown) {
            ForEach(model.deckCards) { entry in
                CardRow(
                    card: entry.card,
                    playRate: model.playRate(of: entry.card),
                    copies: entry.count,
                    canAdd: model.canAdd(entry.card),
                    onAdd: { model.add(entry.card) },
                    onRemove: { model.remove(entry.card) },
                    onAddMany: { model.add(entry.card, copies: DeckRules.bulkCopies) },
                    onRemoveMany: { model.remove(entry.card, copies: DeckRules.bulkCopies) },
                    printing: model.printing(of: entry.card),
                    artSummary: model.artSummary(of: entry.card),
                    onPickArt: { artCard = entry.card },
                    onOpen: { detailCard = entry.card }
                )
                .keyCursor(markedID == entry.card.id)
            }
        }
    }

    /// The deck grid's smallest tile and the gap between tiles.
    private static let tileWidth: CGFloat = 52
    private static let tileSpacing: CGFloat = 5

    private var categoryBreakdown: String {
        var totals: [String: Int] = [:]
        for entry in model.deckCards { totals[entry.card.type ?? "?", default: 0] += entry.count }
        return CardCategory.mainDeck.compactMap { c in totals[c.rawValue].map { "\($0) \(c.rawValue)s" } }.joined(separator: " · ")
    }
}

/// One card of the deck's grid view: its picture with the copy count, and − / + underneath.
private struct DeckTile: View {
    let card: Card
    let copies: Int
    let printing: String
    let canAdd: Bool
    let onAdd: () -> Void
    let onRemove: () -> Void
    let onOpen: () -> Void

    var body: some View {
        VStack(spacing: 3) {
            Button(action: onOpen) {
                Color.clear
                    .aspectRatio(5.0 / 7.0, contentMode: .fit)
                    .overlay {
                        AsyncImage(url: card.printingImageURL(printing).flatMap(URL.init(string:))) { image in
                            image.resizable().scaledToFill()
                        } placeholder: {
                            Rectangle().fill(.quaternary)
                                .overlay(Text(card.name).font(.caption2).multilineTextAlignment(.center).padding(2))
                        }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 5))
                    .overlay(alignment: .bottomTrailing) {
                        Text("×\(copies)")
                            .font(.caption2.weight(.bold).monospacedDigit())
                            .foregroundStyle(.white)
                            .padding(.horizontal, 5).padding(.vertical, 1)
                            .background(.black.opacity(0.82), in: Capsule())
                            .padding(3)
                    }
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(card.name), \(copies) copies")
            .accessibilityHint("Shows the card's details")
            HStack(spacing: 3) {
                Button(action: onRemove) {
                    Image(systemName: "minus").frame(maxWidth: .infinity, minHeight: 20)
                }
                .accessibilityLabel("Remove one \(card.name)")
                Button(action: onAdd) {
                    Image(systemName: "plus").frame(maxWidth: .infinity, minHeight: 20)
                }
                .disabled(!canAdd)
                .accessibilityLabel("Add one \(card.name)")
            }
            .font(.caption.weight(.semibold))
            .buttonStyle(.bordered)
            .controlSize(.mini)
        }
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
    /// Add / remove `DeckRules.bulkCopies` (4) at once, capped by the rules.
    let onAddMany: () -> Void
    let onRemoveMany: () -> Void
    /// The deck's main art; shown, with a picker, only in the deck list.
    var printing: String? = nil
    /// What the art button says: "SP", "2× Standard · 1× TR · 1× SP"; nil for "Choose art".
    var artSummary: String? = nil
    var onPickArt: (() -> Void)? = nil
    /// Opens the card's detail page.
    var onOpen: () -> Void = {}

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onOpen) {
                HStack(spacing: 10) {
                    CardThumbnail(urlString: card.printingImageURL(printing ?? card.id), width: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                        HStack(spacing: 4) {
                            ColorDots(colors: card.colors)
                            Text(details).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                        playRateLine
                    }
                    Spacer(minLength: 4)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            VStack(spacing: 2) {
                HStack(spacing: 6) {
                    Button(action: onRemove) { Image(systemName: "minus.circle") }
                        .disabled(copies == 0)
                    Text("\(copies)").font(.body.monospacedDigit()).frame(minWidth: 14)
                    Button(action: onAdd) { Image(systemName: "plus.circle.fill") }
                        .disabled(!canAdd)
                }
                .font(.title3)
                HStack(spacing: 10) {
                    Button("−\(DeckRules.bulkCopies)", action: onRemoveMany)
                        .disabled(copies == 0)
                        .accessibilityLabel("Remove \(DeckRules.bulkCopies) \(card.name)")
                    Button("+\(DeckRules.bulkCopies)", action: onAddMany)
                        .disabled(!canAdd)
                        .accessibilityLabel("Add \(DeckRules.bulkCopies) \(card.name)")
                }
                .font(.caption.weight(.semibold).monospacedDigit())
                if let onPickArt, !card.variants.isEmpty {
                    ArtButton(summary: artSummary, card: card, action: onPickArt)
                }
            }
            .buttonStyle(.borderless)
        }
        // Keep the art button its own element so VoiceOver can reach it.
        .accessibilityElement(children: onPickArt == nil || card.variants.isEmpty ? .combine : .contain)
        .accessibilityAction(named: "Show card details", onOpen)
        .accessibilityAction(named: "Add \(DeckRules.bulkCopies)", onAddMany)
        .accessibilityAction(named: "Remove \(DeckRules.bulkCopies)", onRemoveMany)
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

/// "Choose art" / "SP" / "2× Standard · 1× TR · 1× SP": opens the art picker
/// for a card in the deck.
private struct ArtButton: View {
    /// `DeckBuilderViewModel.artSummary`; nil when every copy is the standard art.
    let summary: String?
    let card: Card
    let action: () -> Void

    var body: some View {
        Button(summary ?? "Choose art", action: action)
            .font(.caption)
            .multilineTextAlignment(.trailing)
            .buttonStyle(.borderless)
            .accessibilityLabel("Choose art for \(card.name)")
            .accessibilityValue(summary ?? "Standard")
    }
}
