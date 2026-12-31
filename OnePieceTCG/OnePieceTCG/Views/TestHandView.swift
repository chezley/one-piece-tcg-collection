import SwiftUI

/// Test hand: deals a random opening hand from the deck, with one mulligan and
/// draws through turns 1–3, and shows the exact odds of seeing a card or a
/// group of cards. Logic in `HandOdds`. Same as the website's `TestHand`
/// (web/src/pages/TestHand.tsx).
struct TestHandView: View {
    /// What the odds panel counts: a built-in group, the player's own group, or one card.
    enum Target: Hashable {
        case group(HandOdds.Group)
        case custom
        case card(String)
    }

    let lines: [DeckBuilderViewModel.DeckLine]
    private let life: Int
    private let cards: [String: Int]
    private let cardsByID: [String: Card]

    @Environment(\.dismiss) private var dismiss
    @State private var goingFirst = true
    /// One random sequence per dealt hand: the mulligan continues it.
    @State private var random: HandOdds.SeededRandom
    @State private var hand: HandOdds.TestHand
    @State private var target: Target = .group(.cost2)
    @State private var custom: Set<String> = []

    init(leader: Card?, lines: [DeckBuilderViewModel.DeckLine]) {
        self.lines = lines
        let life = leader?.life ?? HandOdds.defaultLife
        self.life = life
        let cards = Dictionary(lines.map { ($0.card.id, $0.count) }, uniquingKeysWith: +)
        self.cards = cards
        cardsByID = Dictionary(lines.map { ($0.card.id, $0.card) }, uniquingKeysWith: { a, _ in a })
        var random = HandOdds.SeededRandom(seed: .random(in: 0 ... .max))
        let hand = HandOdds.dealHand(cards, &random, goingFirst: true, life: life)
        _random = State(initialValue: random)
        _hand = State(initialValue: hand)
    }

    private var deckSize: Int { lines.reduce(0) { $0 + $1.count } }

    private var hits: Int {
        let oddsLines = lines.map { (card: HandOdds.OddsCard(id: $0.card.id, cost: $0.card.cost, effect: $0.card.effect), count: $0.count) }
        return HandOdds.copiesWhere(oddsLines) { card in
            switch target {
            case let .group(group): HandOdds.inGroup(group, card)
            case .custom: custom.contains(card.id)
            case let .card(id): card.id == id
            }
        }
    }

    var body: some View {
        List {
            Section {
                Picker("Turn order", selection: $goingFirst) {
                    Text("Going first").tag(true)
                    Text("Going second").tag(false)
                }
                .pickerStyle(.segmented)
                .onChange(of: goingFirst) { deal() }
            }
            handSection
            oddsSection
            customSection
        }
        // Keyboard: n deals a new hand.
        .pageKeys([.newHand]) { _ in deal() }
        .navigationTitle("Test hand")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
    }

    // MARK: - Sample hand

    private func deal() {
        random = HandOdds.SeededRandom(seed: .random(in: 0 ... .max))
        hand = HandOdds.dealHand(cards, &random, goingFirst: goingFirst, life: life)
    }

    private var status: String {
        if hand.turn == 0 { return hand.mulliganed ? "Opening hand · after mulligan" : "Opening hand" }
        return "Turn \(hand.turn)"
    }

    private var drawLabel: String {
        guard hand.canDraw else { return "Turn \(HandOdds.lastTurn) reached" }
        return hand.turn == 0 && goingFirst ? "Turn 1 (no draw)" : "Draw · turn \(hand.turn + 1)"
    }

    private var handSection: some View {
        let opening = hand.opening
        let drawn = hand.drawn
        let left = max(0, deckSize - opening.count - life - drawn.count)
        return Section {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 60), spacing: 8)], alignment: .leading, spacing: 8) {
                ForEach(Array(opening.enumerated()), id: \.offset) { _, id in
                    HandCardView(card: cardsByID[id], note: nil)
                }
                ForEach(Array(drawn.enumerated()), id: \.offset) { i, id in
                    HandCardView(card: cardsByID[id], note: "Turn \(goingFirst ? i + 2 : i + 1)")
                }
            }
            .padding(.vertical, 4)
            HStack(spacing: 16) {
                Button("New hand", action: deal)
                Button("Mulligan") { hand = HandOdds.mulligan(hand, &random) }
                    .disabled(!hand.canMulligan)
                Button(drawLabel) { hand = HandOdds.nextTurn(hand) }
                    .disabled(!hand.canDraw)
            }
            .buttonStyle(.borderless)
            .font(.subheadline)
        } header: {
            Text(status)
        } footer: {
            Text("\(life) Life cards set aside · \(left) left in deck")
        }
    }

    // MARK: - Odds

    private var oddsSection: some View {
        let rows = HandOdds.oddsTable(deckSize: deckSize, hits: hits, goingFirst: goingFirst)
        return Section {
            Picker("Chance to see at least one", selection: $target) {
                Section("Groups") {
                    ForEach(HandOdds.Group.allCases) { Text($0.name).tag(Target.group($0)) }
                    Text("Your group (\(custom.count) \(custom.count == 1 ? "card" : "cards"))").tag(Target.custom)
                }
                Section("Cards") {
                    ForEach(lines) { line in
                        Text("\(line.count)× \(line.card.name) (\(line.card.id))").tag(Target.card(line.card.id))
                    }
                }
            }
            .pickerStyle(.menu)
            Grid(alignment: .trailing, horizontalSpacing: 12, verticalSpacing: 8) {
                GridRow {
                    Text("When").gridColumnAlignment(.leading)
                    Text("Seen")
                    Text("No mulligan")
                    Text("With mulligan")
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                ForEach(rows) { row in
                    GridRow {
                        Text(row.label)
                        Text("\(row.seen)").monospacedDigit()
                        Text(HandOdds.formatOdds(row.noMulligan)).bold().monospacedDigit()
                        Text(HandOdds.formatOdds(row.withMulligan)).bold().monospacedDigit()
                    }
                    .font(.subheadline)
                }
            }
            .padding(.vertical, 4)
        } header: {
            Text("Draw odds")
        } footer: {
            Text("\(hits) of \(deckSize) cards · \(goingFirst ? "going first" : "going second") · with a mulligan means you redraw any hand without one.")
        }
    }

    private var customSection: some View {
        Section("Your group: tick cards") {
            ForEach(lines) { line in
                Toggle(isOn: Binding(
                    get: { custom.contains(line.card.id) },
                    set: { on in
                        if on { custom.insert(line.card.id) } else { custom.remove(line.card.id) }
                        target = .custom
                    }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("\(line.count)× \(line.card.name)").font(.subheadline)
                        Text(line.card.cost.map { "\(line.card.id) · Cost \($0)" } ?? line.card.id)
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
    }
}

/// One card of the sample hand, with the turn it was drawn on.
private struct HandCardView: View {
    let card: Card?
    let note: String?

    var body: some View {
        if let card {
            VStack(alignment: .leading, spacing: 2) {
                CardThumbnail(urlString: card.imageURL, width: 60)
                if let note { Text(note).font(.caption2.weight(.bold)).foregroundStyle(Color.accentColor) }
                Text(card.name).font(.caption2).lineLimit(1)
            }
            .accessibilityElement(children: .combine)
        }
    }
}
