import SwiftUI
import SwiftData

/// "Practice" tab: keep or mulligan an opening hand from one of your decks,
/// play turns 1–3 yourself, then get a grade. Logic in `Practice`. Same as the
/// website's `PracticePage` (web/src/pages/PracticePage.tsx).
struct PracticeView: View {
    @Environment(\.modelContext) private var modelContext
    @AppStorage(Practice.History.storageKey) private var historyData = Data()
    @State private var decks: [Deck] = []
    @State private var deckID: UUID?
    @State private var round: PracticeRound?

    private var repository: DeckRepository { SwiftDataDeckRepository(modelContext: modelContext) }
    private var history: Practice.History { Practice.History.decode(historyData) }

    /// Decks with a Leader and enough cards to play.
    private var playable: [(deck: Deck, leader: Card)] {
        decks.compactMap { deck in
            guard let id = deck.leaderID, let leader = try? repository.card(withID: id),
                  Practice.canPractice(leaderLife: leader.life, hasLeader: true, deckSize: deck.mainDeckCount) else { return nil }
            return (deck: deck, leader: leader)
        }
    }

    var body: some View {
        NavigationStack {
            Group {
                if let round {
                    PracticeRoundView(round: round, onFinish: record, onAgain: { start(round.deck, round.leaderCard) }, onQuit: { self.round = nil })
                        .id(round.id)
                } else {
                    setup
                }
            }
            .navigationTitle("Practice")
            .onAppear { decks = (try? repository.fetchDecks()) ?? [] }
        }
    }

    private var setup: some View {
        let options = playable
        let chosen = options.first { $0.deck.id == deckID } ?? options.first
        return List {
            Section {
                Text("Keep or mulligan an opening hand from one of your decks, play your first three turns, and get graded against the best possible line.")
                    .foregroundStyle(.secondary)
                if options.isEmpty {
                    ContentUnavailableView("No deck to practice with", systemImage: "target", description: Text("Build a deck with a Leader and at least 13 cards on the Decks tab first."))
                } else {
                    Picker("Deck", selection: Binding(get: { chosen?.deck.id }, set: { deckID = $0 })) {
                        ForEach(Array(options.enumerated()), id: \.offset) { _, option in
                            Text("\(option.deck.name) · \(option.leader.name)").tag(Optional(option.deck.id))
                        }
                    }
                    Button("Deal a hand") { if let chosen { start(chosen.deck, chosen.leader) } }
                        .bold()
                }
            } footer: {
                Text(PracticeRoundView.effectsNote)
            }
            historySection
        }
    }

    @ViewBuilder private var historySection: some View {
        let h = history
        if h.rounds > 0 {
            Section("Your practice") {
                LabeledContent("Rounds", value: "\(h.rounds)")
                LabeledContent("Average grade", value: h.averageGrade ?? "–")
                LabeledContent("Streak (B or better)", value: "\(h.streak)")
                LabeledContent("Best streak", value: "\(h.bestStreak)")
                ForEach(Array(h.recent.enumerated()), id: \.offset) { _, r in
                    HStack(spacing: 12) {
                        GradeBadge(grade: r.grade, size: 30)
                        Text(r.deckName)
                        Spacer()
                        Text("\(r.total)").foregroundStyle(.secondary).monospacedDigit()
                    }
                }
            }
        }
    }

    private func start(_ deck: Deck, _ leader: Card) {
        var cards: [Card] = []
        var lines: [(card: Practice.PracticeCard, count: Int)] = []
        for (id, count) in deck.counts where count > 0 {
            guard let card = try? repository.card(withID: id) else { continue }
            cards.append(card)
            lines.append((PracticeRound.practiceCard(card), count))
        }
        let rules = Practice.Rules(leader: PracticeRound.practiceCard(leader), deck: lines)
        round = PracticeRound(
            deck: deck,
            leaderCard: leader,
            cards: Dictionary((cards + [leader]).map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a }),
            rules: rules,
            initial: Practice.newRound(rules, seed: .random(in: 0 ... .max))
        )
    }

    private func record(_ grade: Practice.RoundGrade, _ deck: Deck) {
        let result = Practice.Result(
            date: ISO8601DateFormatter().string(from: .now), deckName: deck.name, leaderId: deck.leaderID ?? "",
            total: grade.total, grade: grade.grade
        )
        historyData = history.adding(result).encoded() ?? historyData
    }
}

/// One dealt round: the deck, its cards (for pictures) and its rules.
struct PracticeRound: Identifiable {
    let id = UUID()
    let deck: Deck
    let leaderCard: Card
    let cards: [String: Card]
    let rules: Practice.Rules
    let initial: Practice.State

    static func practiceCard(_ card: Card) -> Practice.PracticeCard {
        Practice.PracticeCard(
            id: card.id, name: card.name, category: card.type ?? "", cost: card.cost, power: card.power, counter: card.counter,
            colors: card.colors, attribute: card.attribute, traits: card.traits, effect: card.effect, life: card.life
        )
    }
}

/// A choice of cards to trash (or DON!! to rest) for an effect's cost.
private struct PendingCost: Identifiable {
    let id = UUID()
    let title: String
    let choices: [[String]]
    let allowSkip: Bool
    let onPick: ([String]?) -> Void
}

struct PracticeRoundView: View {
    static let effectsNote = "Card effects aren't simulated, except effects that set DON!! as active (marked DON!!)."

    let round: PracticeRound
    let onFinish: (Practice.RoundGrade, Deck) -> Void
    let onAgain: () -> Void
    let onQuit: () -> Void

    @State private var s: Practice.State
    @State private var grade: Practice.RoundGrade?
    @State private var pending: PendingCost?
    /// How other players decided with hands like this one (ticket #168): nil while loading.
    @State private var crowd: Practice.Stats??

    /// The kind of hand the first hand dealt was, for the practice statistics.
    private var bucket: String? {
        Practice.handBucket(rules, Array(s.original.prefix(HandOdds.openingHandSize)), goingFirst: s.goingFirst)
    }

    init(round: PracticeRound, onFinish: @escaping (Practice.RoundGrade, Deck) -> Void, onAgain: @escaping () -> Void, onQuit: @escaping () -> Void) {
        self.round = round
        self.onFinish = onFinish
        self.onAgain = onAgain
        self.onQuit = onQuit
        _s = State(initialValue: round.initial)
    }

    private var rules: Practice.Rules { round.rules }
    private var turnOrder: String { s.goingFirst ? "Going first" : "Going second" }

    var body: some View {
        List {
            Section {
                Text(round.deck.name).font(.headline)
                    + Text(" · \(rules.leader.name) · \(turnOrder)").foregroundStyle(.secondary)
            }
            switch s.phase {
            case .decide: decideSection
            case .play: playSections
            case .done: if let grade { resultSections(grade) }
            }
        }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button(s.phase == .done ? "Done" : "Quit", action: onQuit) }
        }
        .confirmationDialog(pending?.title ?? "", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }), titleVisibility: .visible) {
            if let pending {
                ForEach(Array(pending.choices.enumerated()), id: \.offset) { _, trash in
                    Button(trash.isEmpty ? "Pay and use the effect" : "Trash " + trash.map { rules.card($0).name }.joined(separator: " and ")) {
                        pending.onPick(trash)
                    }
                }
                if pending.allowSkip {
                    Button("Play without its effect") { pending.onPick(nil) }
                }
            }
        }
        .onChange(of: s.phase) { _, phase in
            guard phase == .done, grade == nil else { return }
            let g = Practice.gradeRound(rules, s)
            grade = g
            onFinish(g, round.deck)
            guard let bucket else {
                crowd = .some(nil)
                return
            }
            let kept = !s.mulliganed
            Task {
                let stats = await PracticeStatsClient.send(bucket: bucket, kept: kept, total: g.total)
                crowd = .some(stats)
            }
        }
    }

    // MARK: - Keep or mulligan

    private var decideSection: some View {
        Section {
            cardGrid(s.hand.map { ($0, nil) })
            HStack(spacing: 16) {
                Button("Keep") { s = Practice.decide(rules, s, keep: true) }.bold()
                Button("Mulligan") { s = Practice.decide(rules, s, keep: false) }
            }
            .buttonStyle(.borderless)
        } header: {
            Text("Keep or mulligan?")
        } footer: {
            Text("\(turnOrder): you'll have \(s.goingFirst ? "1, 3 and 5" : "2, 4 and 6") DON!! on turns 1–3. A mulligan shuffles the hand back and gives you a new one, which you must keep.")
        }
    }

    // MARK: - Turns 1–3

    @ViewBuilder private var playSections: some View {
        Section {
            HStack(alignment: .firstTextBaseline) {
                Text("\(s.donActive)").font(.title2.bold()).foregroundStyle(Color.accentColor)
                Text("active DON!! · \(s.donRested) rested · \(s.donDeck) in DON!! deck")
            }
            Text("\(rules.life) Life · \(s.deckInUse.count - s.next) in deck · \(s.boardCost) cost on board")
                .font(.footnote).foregroundStyle(.secondary)
            if s.mulliganed && s.turn == 1 {
                Text("You mulliganed: this is your new hand.").font(.footnote).foregroundStyle(.secondary)
            }
        } header: {
            Text("Turn \(s.turn) of 3")
        }
        Section("Your board") {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 72), spacing: 8)], alignment: .leading, spacing: 10) {
                slot(round.leaderCard, note: "Leader", rested: false, source: .leader, abilities: rules.leaderAbilities)
                if let stage = s.stage {
                    slot(round.cards[stage.id], note: "Stage", rested: stage.rested, source: .stage, abilities: rules.abilities[stage.id] ?? [])
                }
                ForEach(Array(s.characters.enumerated()), id: \.offset) { i, c in
                    let first = s.characters.firstIndex { $0.id == c.id } == i
                    slot(round.cards[c.id], note: c.rested ? "Rested" : nil, rested: c.rested, source: .character(c.id), abilities: first ? rules.abilities[c.id] ?? [] : [])
                }
            }
            .padding(.vertical, 4)
        }
        Section {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 60), spacing: 8)], alignment: .leading, spacing: 10) {
                ForEach(Array(s.hand.enumerated()), id: \.offset) { _, id in
                    let why = Practice.cannotPlay(rules, s, id)
                    Button { play(id) } label: {
                        PracticeCardTile(card: round.cards[id], note: why, badge: hasBadge(id))
                    }
                    .buttonStyle(.plain)
                    .disabled(why != nil)
                    .opacity(why == nil ? 1 : 0.55)
                    .accessibilityHint(why ?? "Play this card")
                }
            }
            .padding(.vertical, 4)
            Button(s.turn >= HandOdds.lastTurn ? "Finish and see your grade" : "End turn \(s.turn)") {
                s = Practice.apply(rules, s, .endTurn)
            }
            .bold()
        } header: {
            Text("Your hand")
        } footer: {
            Text(Self.effectsNote)
        }
        if !s.log.isEmpty {
            Section("What you did") {
                ForEach(Array(s.log.enumerated()), id: \.offset) { _, entry in
                    Text("Turn \(entry.turn): \(Practice.describe(rules, entry.action))").font(.footnote)
                }
            }
        }
    }

    private func hasBadge(_ id: String) -> Bool {
        let c = rules.card(id)
        return Practice.hasSimulatedDonEffect(category: c.category, effect: c.effect)
    }

    private func slot(_ card: Card?, note: String?, rested: Bool, source: Practice.Source, abilities: [Practice.Ability]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            PracticeCardTile(card: card, note: note, badge: card.map { Practice.hasSimulatedDonEffect(category: $0.type ?? "", effect: $0.effect) } ?? false)
                .rotationEffect(.degrees(rested ? 8 : 0))
                .opacity(rested ? 0.7 : 1)
            ForEach(Array(abilities.enumerated()), id: \.offset) { i, ab in
                if ab.timing == .activateMain {
                    Button("Use effect") { activate(source, i, ab.cost) }
                        .font(.caption)
                        .buttonStyle(.bordered)
                        .disabled(!Practice.canActivate(rules, s, source, i))
                }
            }
        }
    }

    private func trashTitle(_ cost: Practice.Cost) -> String {
        let what = cost.trashEvent ? "Event" : cost.trashTrait.map { "{\($0)} card" } ?? "card"
        return "Trash \(cost.trash) \(what)\(cost.trash > 1 ? "s" : "") from your hand?"
    }

    private func play(_ id: String) {
        guard let cost = Practice.playCost(rules, id), cost.trash > 0 || cost.restDon > 0 else {
            s = Practice.apply(rules, s, .play(card: id, pay: true, trash: []))
            return
        }
        var rest = s.hand
        if let i = rest.firstIndex(of: id) { rest.remove(at: i) }
        pending = PendingCost(
            title: cost.trash > 0 ? trashTitle(cost) : "Rest \(cost.restDon) DON!! for its effect?",
            choices: cost.trash > 0 ? Practice.trashChoices(rules, rest, cost) : [[]],
            allowSkip: true,
            onPick: { trash in s = Practice.apply(rules, s, .play(card: id, pay: trash != nil, trash: trash ?? [])) }
        )
    }

    private func activate(_ source: Practice.Source, _ ability: Int, _ cost: Practice.Cost?) {
        guard let cost, cost.trash > 0 else {
            s = Practice.apply(rules, s, .activate(source: source, ability: ability, trash: []))
            return
        }
        pending = PendingCost(
            title: trashTitle(cost),
            choices: Practice.trashChoices(rules, s.hand, cost),
            allowSkip: false,
            onPick: { trash in
                if let trash { s = Practice.apply(rules, s, .activate(source: source, ability: ability, trash: trash)) }
            }
        )
    }

    // MARK: - Results

    @ViewBuilder private func resultSections(_ g: Practice.RoundGrade) -> some View {
        let kept = !s.mulliganed
        Section {
            HStack(spacing: 16) {
                GradeBadge(grade: g.grade, size: 64)
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(g.total) / 100").font(.title3.bold())
                    Text("40% your Keep/Mulligan choice, 60% how you played.").font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
        Section {
            Text(verdictText(g, kept: kept))
            Text("Your first hand scored \(String(format: "%.1f", g.handScore)); this deck's average hand scores \(String(format: "%.1f", g.averageScore)). (Score: the cost of Characters and Stages it can play on curve, plus counters and searchers, minus extra cards costing 5 or more.)")
                .font(.footnote).foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 6) {
                Text("\(kept ? "If you had mulliganed, you would have drawn" : "The hand you sent back") (scores \(String(format: "%.1f", g.otherScore)))")
                    .font(.subheadline.bold())
                cardGrid(g.otherHand.map { ($0, nil) })
            }
        } header: {
            Text("Keep or mulligan: \(g.decisionScore) / 100")
        }
        Section {
            if let bucket {
                Text("Hands like this: \(Practice.describeBucket(bucket)).").font(.footnote).foregroundStyle(.secondary)
            }
            switch crowd {
            case .none:
                HStack(spacing: 8) {
                    ProgressView()
                    Text("Loading…").foregroundStyle(.secondary)
                }
            case .some(.none):
                Text("Other players’ choices aren’t available right now.").font(.footnote).foregroundStyle(.secondary)
            case .some(.some(let stats)):
                ForEach(Array(Practice.statsSummary(stats, kept: kept).enumerated()), id: \.offset) { i, line in
                    Text(line).font(i == 0 ? .body : .footnote)
                }
            }
        } header: {
            Text("How other players decided")
        }
        Section {
            Text("You put \(g.boardCost) cost of Characters and Stages on the board. The best line with the same draws puts \(g.best.boardCost).")
            ForEach(1 ... HandOdds.lastTurn, id: \.self) { turn in
                let steps = g.best.actions.filter { entry in
                    if case .endTurn = entry.action { return false }
                    return entry.turn == turn
                }.map { Practice.describe(rules, $0.action) }
                (Text("Turn \(turn): ").bold() + Text(steps.isEmpty ? "nothing to play" : steps.joined(separator: ", ")))
                    .font(.footnote)
            }
            Text("DON!! on the field at the end: \(s.donOnField).").font(.footnote).foregroundStyle(.secondary)
        } header: {
            Text("Your play: \(g.playScore) / 100")
        }
        Section {
            Button("Play again", action: onAgain).bold()
            Button("Change deck", action: onQuit)
        }
    }

    private func verdictText(_ g: Practice.RoundGrade, kept: Bool) -> String {
        switch g.verdict {
        case .close: return "A close call: keeping and mulliganing were both fine."
        case .right: return kept ? "Right call: the hand was better than this deck’s average hand." : "Right call: the hand was worse than this deck’s average hand."
        case .wrong: return kept ? "A mulligan was better: the hand was worse than this deck’s average hand." : "Keeping was better: the hand was better than this deck’s average hand."
        }
    }

    private func cardGrid(_ items: [(String, String?)]) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 60), spacing: 8)], alignment: .leading, spacing: 10) {
            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                PracticeCardTile(card: round.cards[item.0], note: item.1, badge: hasBadge(item.0))
            }
        }
        .padding(.vertical, 4)
    }
}

/// A card picture with its name, an optional note (e.g. why it can't be played) and the DON!! badge.
private struct PracticeCardTile: View {
    let card: Card?
    let note: String?
    let badge: Bool

    var body: some View {
        if let card {
            VStack(alignment: .leading, spacing: 2) {
                CardThumbnail(urlString: card.imageURL, width: 60)
                    .overlay(alignment: .topTrailing) {
                        if badge {
                            Text("DON!!").font(.system(size: 9, weight: .heavy)).foregroundStyle(.white)
                                .padding(.horizontal, 4).padding(.vertical, 1)
                                .background(Color.purple, in: RoundedRectangle(cornerRadius: 4))
                                .padding(2)
                                .accessibilityLabel("DON!! effect simulated")
                        }
                    }
                if let note { Text(note).font(.caption2.weight(.bold)).foregroundStyle(Color.accentColor).lineLimit(2) }
                Text(card.name).font(.caption2).lineLimit(1)
            }
            .accessibilityElement(children: .combine)
        }
    }
}

private struct GradeBadge: View {
    let grade: String
    let size: CGFloat

    private var color: Color {
        switch grade {
        case "S", "A": .green
        case "C", "F": .red
        default: .secondary
        }
    }

    var body: some View {
        Text(grade)
            .font(.system(size: size * 0.5, weight: .heavy))
            .foregroundStyle(color)
            .frame(width: size, height: size)
            .background(color.opacity(0.15), in: RoundedRectangle(cornerRadius: size * 0.25))
            .accessibilityLabel("Grade \(grade)")
    }
}
