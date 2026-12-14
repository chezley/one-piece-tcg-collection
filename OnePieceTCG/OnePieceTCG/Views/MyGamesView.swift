import SwiftUI

/// My games (ticket #129): log games by hand and compare your matchups with the meta.
/// Same screen as web/src/pages/MyGamesPage.tsx and Android's MyGamesScreen.kt.
struct MyGamesView: View {
    let repository: DeckRepository
    var playRates: PlayRateStore = .shared
    var store: GameLogStore = .shared

    @State private var decks: [Deck] = []
    @State private var isLogging = false
    @State private var deckFilter = ""
    @State private var range: DateRange = .all

    private var dataset: PlayRateDataset { playRates.dataset }
    private var filtered: [LoggedGame] {
        GameLog.filter(store.games, deckId: deckFilter.isEmpty ? nil : deckFilter,
                       from: GameLog.rangeStart(range, today: GameLog.day(of: Date()), setStart: dataset.from))
    }

    private func name(_ id: String) -> String { (try? repository.card(withID: id))?.name ?? id }

    var body: some View {
        let games = filtered
        let record = GameLog.record(games)
        let rows = GameLog.myMatchups(games, dataset: dataset)
        let severalLeaders = Set(games.map(\.leaderId)).count > 1
        let deckNames = Dictionary(decks.map { ($0.id.uuidString.lowercased(), $0.name) }, uniquingKeysWith: { a, _ in a })
        List {
            if store.games.isEmpty {
                ContentUnavailableView(
                    "No games logged yet",
                    systemImage: "list.bullet.clipboard",
                    description: Text("Log your games from locals, Regionals or OPTCGSim to see your win rate per matchup next to the meta's.")
                )
            } else {
                Section {
                    Picker("Deck", selection: $deckFilter) {
                        Text("All decks").tag("")
                        ForEach(decks.filter { d in store.games.contains { $0.deckId == d.id.uuidString.lowercased() } }) { d in
                            Text(d.name).tag(d.id.uuidString.lowercased())
                        }
                    }
                    Picker("Dates", selection: $range) {
                        ForEach(DateRange.allCases.filter { $0 != .thisSet || !dataset.from.isEmpty }) { r in
                            Text(r == .thisSet && dataset.set != nil ? "This set (\(dataset.set!))" : r.name).tag(r)
                        }
                    }
                }
                Section {
                    LabeledContent("Games", value: "\(record.overall.games) (\(record.overall.wins)–\(record.overall.games - record.overall.wins))")
                    LabeledContent("Win rate", value: record.overall.winRate.map(percent) ?? "–")
                    LabeledContent("Going first", value: record.first.winRate.map { "\(percent($0)) of \(record.first.games)" } ?? "–")
                    LabeledContent("Going second", value: record.second.winRate.map { "\(percent($0)) of \(record.second.games)" } ?? "–")
                }
                if !rows.isEmpty {
                    Section {
                        Grid(alignment: .leading, horizontalSpacing: 8, verticalSpacing: 6) {
                            GridRow {
                                Text("vs")
                                Text("You").gridColumnAlignment(.center)
                                Text("Meta").gridColumnAlignment(.center)
                                Text("You vs meta").gridColumnAlignment(.center)
                            }
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            Divider()
                            ForEach(rows) { row in
                                let opponent = try? repository.card(withID: row.opponentId)
                                GridRow {
                                    HStack(spacing: 6) {
                                        CardThumbnail(urlString: opponent?.imageURL, width: 22)
                                        VStack(alignment: .leading, spacing: 0) {
                                            if severalLeaders {
                                                Text("\(name(row.leaderId)) vs").font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                                            }
                                            Text(opponent?.name ?? row.opponentId).font(.caption).lineLimit(1)
                                        }
                                    }
                                    RateCell(split: row.record.overall, lowBelow: GameLog.minMyGames)
                                    RateCell(split: row.meta, lowBelow: GameLog.minMetaGames)
                                    Text(row.verdict?.label ?? "–")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(row.verdict == .better ? Color.green : row.verdict == .worse ? Color.red : Color.secondary)
                                }
                            }
                        }
                    } header: {
                        Text("My matchups")
                    } footer: {
                        Text("Meta: the same Leaders' games in this set's tournaments and OPTCGSim events (Matchups). Better or worse: at least \(Int(GameLog.verdictMargin * 100)) points apart, once you have \(GameLog.minMyGames) games and the meta \(GameLog.minMetaGames).")
                    }
                }
                Section("Games") {
                    if games.isEmpty {
                        Text("No games for these filters.").foregroundStyle(.secondary)
                    }
                    ForEach(games) { game in
                        HStack(alignment: .top, spacing: 10) {
                            Text(game.won ? "W" : "L")
                                .font(.caption.bold()).foregroundStyle(.white)
                                .frame(width: 26, height: 26)
                                .background(game.won ? Color.green : Color.red, in: Circle())
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(name(game.leaderId)) vs \(name(game.opponentId))").font(.subheadline.weight(.semibold))
                                Text([game.date, game.wentFirst ? "First" : "Second", GameLog.venue(of: game).name,
                                      game.deckId.flatMap { deckNames[$0] }].compactMap { $0 }.joined(separator: " · "))
                                    .font(.caption).foregroundStyle(.secondary)
                                if let note = game.note { Text(note).font(.caption) }
                            }
                        }
                    }
                    .onDelete { offsets in
                        for index in offsets { store.delete(id: games[index].id) }
                    }
                }
            }
            Section {
                Text("Games are saved on this device and in your backup file. OPTCGSim has no way to export your games, so log them here by hand.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .listRowBackground(Color.clear)
        }
        .navigationTitle("My games")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { isLogging = true } label: { Label("Log a game", systemImage: "plus") }
            }
        }
        .sheet(isPresented: $isLogging) {
            NavigationStack {
                LogGameView(repository: repository, decks: decks.filter { $0.leaderID != nil }, playRates: playRates, store: store)
            }
        }
        .onAppear { decks = (try? repository.fetchDecks()) ?? [] }
    }
}

private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }

/// A win rate and its games; faded under `lowBelow` games.
private struct RateCell: View {
    let split: MatchupSplit?
    let lowBelow: Int

    var body: some View {
        if let split, let rate = split.winRate {
            VStack(spacing: 0) {
                Text(percent(rate))
                    .font(.caption.monospacedDigit().weight(.semibold))
                    .foregroundStyle(rate >= 0.55 ? Color.green : rate <= 0.45 ? Color.red : Color.primary)
                Text("\(split.games)").font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            }
            .opacity(split.games < lowBelow ? 0.5 : 1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(percent(rate)) in \(split.games) games")
        } else {
            Text("–").font(.caption).foregroundStyle(.secondary).accessibilityLabel("No data")
        }
    }
}

/// The form: deck (remembered), opponent's Leader, won/lost, first/second, where, date, note.
private struct LogGameView: View {
    let repository: DeckRepository
    let decks: [Deck]
    let playRates: PlayRateStore
    let store: GameLogStore

    @Environment(\.dismiss) private var dismiss
    @State private var deckId = ""
    @State private var ownLeader: String?
    @State private var opponent: String?
    @State private var won: Bool?
    @State private var wentFirst: Bool?
    @State private var venue: Venue = .locals
    @State private var date = Date()
    @State private var note = ""
    @State private var picking: PickTarget?

    private enum PickTarget: String, Identifiable {
        case own, opponent
        var id: String { rawValue }
    }

    private var deck: Deck? { decks.first { $0.id.uuidString.lowercased() == deckId } }
    private var leaderId: String? { deck?.leaderID ?? ownLeader }
    private func card(_ id: String) -> Card? { try? repository.card(withID: id) }

    var body: some View {
        Form {
            Section("Your deck") {
                Picker("Deck", selection: $deckId) {
                    ForEach(decks) { d in Text(d.name).tag(d.id.uuidString.lowercased()) }
                    Text(ownLeader.map { "\(card($0)?.name ?? $0) (no saved deck)" } ?? "No saved deck").tag("")
                }
                Button("Another Leader…") { picking = .own }
            }
            Section("Opponent's Leader") {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(Matchups.metaLeaders(playRates.dataset)) { leader in
                            Button { opponent = leader.id } label: {
                                CardThumbnail(urlString: card(leader.id)?.imageURL, width: 40)
                                    .overlay(RoundedRectangle(cornerRadius: 4)
                                        .stroke(opponent == leader.id ? Color.accentColor : .clear, lineWidth: 3))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(card(leader.id)?.name ?? leader.id)
                            .accessibilityAddTraits(opponent == leader.id ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 4)
                }
                Button("Other Leader…") { picking = .opponent }
                if let opponent {
                    Text("vs \(card(opponent)?.name ?? opponent) (\(opponent))").font(.caption).foregroundStyle(.secondary)
                }
            }
            Section {
                Picker("Result", selection: $won) {
                    Text("Won").tag(Bool?.some(true))
                    Text("Lost").tag(Bool?.some(false))
                }
                .pickerStyle(.segmented)
                Picker("Turn order", selection: $wentFirst) {
                    Text("Went first").tag(Bool?.some(true))
                    Text("Went second").tag(Bool?.some(false))
                }
                .pickerStyle(.segmented)
                Picker("Where", selection: $venue) {
                    ForEach(Venue.allCases) { Text($0.name).tag($0) }
                }
                .pickerStyle(.segmented)
                DatePicker("Date", selection: $date, in: ...Date(), displayedComponents: .date)
                TextField("Note (optional)", text: $note, axis: .vertical)
                    .onChange(of: note) { _, new in if new.count > GameLog.maxNoteLength { note = String(new.prefix(GameLog.maxNoteLength)) } }
            }
        }
        .navigationTitle("Log a game")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    guard let leaderId, let opponent, let won, let wentFirst else { return }
                    store.log(date: GameLog.day(of: date), leaderId: leaderId, deckId: deck.map { $0.id.uuidString.lowercased() },
                              opponentId: opponent, won: won, wentFirst: wentFirst, venue: venue, note: note)
                    dismiss()
                }
                .disabled(leaderId == nil || opponent == nil || won == nil || wentFirst == nil)
            }
        }
        .sheet(item: $picking) { target in
            NavigationStack {
                LeaderPickerView(repository: repository) { leader in
                    if target == .own {
                        ownLeader = leader.id
                        deckId = ""
                    } else {
                        opponent = leader.id
                    }
                    picking = nil
                }
            }
        }
        .onAppear {
            // Start from the deck and venue of the last game logged.
            let last = GameLog.lastLogged(store.games)
            if let last { venue = GameLog.venue(of: last) }
            if let id = last?.deckId, decks.contains(where: { $0.id.uuidString.lowercased() == id }) {
                deckId = id
            } else if let last, last.deckId == nil {
                ownLeader = last.leaderId
            } else {
                deckId = decks.first?.id.uuidString.lowercased() ?? ""
            }
        }
    }
}
