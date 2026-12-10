import SwiftUI
import SwiftData

/// "Tournaments" tab: recent official Bandai events, ChinoizeCups, big online
/// events and community events; each published decklist can be imported into Decks.
/// Same screens as web/src/pages/TournamentsPage.tsx.
struct TournamentsView: View {
    @Environment(\.modelContext) private var modelContext
    var store: TournamentStore = .shared

    @State private var query = ""
    @State private var group: TournamentGroup = .all
    @State private var leaderNames: [String: String] = [:]

    private var repository: DeckRepository { SwiftDataDeckRepository(modelContext: modelContext) }

    var body: some View {
        let format = Tournaments.currentFormat(store.dataset.events)
        let formatEvents = Tournaments.events(store.dataset.events, inFormat: format)
        let events = Tournaments.filter(formatEvents, group: group, query: query) { leaderNames[$0] }
        NavigationStack {
            List {
                Section {
                    Picker("Event type", selection: $group) {
                        ForEach(TournamentGroup.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                }
                if formatEvents.isEmpty {
                    ContentUnavailableView(
                        "No tournament results yet",
                        systemImage: "trophy",
                        description: Text("The daily refresh adds official Bandai events and ChinoizeCups.")
                    )
                } else if events.isEmpty {
                    ContentUnavailableView.search(text: query)
                } else {
                    Section {
                        ForEach(events) { event in
                            NavigationLink(value: event) {
                                EventRow(event: event, leader: Tournaments.winner(of: event).flatMap { try? repository.card(withID: $0.leader) })
                            }
                        }
                    } footer: {
                        Text((format.map { "Only events played in the current format (\($0)) are shown. " } ?? "") + "Results from Limitless TCG, OPTCG.GG and Bandai TCG+: official events (Japan's included), store-run Regionals and community events with the top players' decklists; ChinoizeCups often publish only each player's Leader. Open an event to see its decklists and import one into your decks.")
                    }
                    Section {
                        CreditText(Legal.Credits.tournaments)
                    }
                    .listRowBackground(Color.clear)
                }
            }
            .navigationTitle("Tournaments")
            .searchable(text: $query, prompt: "Event, country, player or Leader")
            .navigationDestination(for: TournamentEvent.self) { event in
                TournamentDetailView(event: event, repository: repository)
            }
            .onAppear {
                if leaderNames.isEmpty {
                    leaderNames = Dictionary(((try? repository.fetchLeaders()) ?? []).map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
                }
            }
        }
    }
}

private func formatDate(_ day: String) -> String {
    let parser = DateFormatter()
    parser.locale = Locale(identifier: "en_US_POSIX")
    parser.timeZone = TimeZone(identifier: "UTC")
    parser.dateFormat = "yyyy-MM-dd"
    guard let date = parser.date(from: day) else { return day }
    return date.formatted(Date.FormatStyle(date: .abbreviated, time: .omitted, timeZone: TimeZone(identifier: "UTC")!))
}

private func eventSummary(_ event: TournamentEvent) -> String {
    var parts = [formatDate(event.date), Tournaments.kindLabel(event.kind)]
    if let format = event.format { parts.append(format) }
    if let players = event.players { parts.append("\(players) players") }
    return parts.joined(separator: " · ")
}

private struct EventRow: View {
    let event: TournamentEvent
    let leader: Card?

    var body: some View {
        let lists = Tournaments.listCount(event)
        HStack(spacing: 12) {
            CardThumbnail(urlString: leader?.imageURL, width: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text("\(Tournaments.flagEmoji(event.country)) \(event.name)").font(.headline).lineLimit(1)
                Text(eventSummary(event)).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                if let winner = Tournaments.winner(of: event) {
                    Text("🏆 \(winner.player) · \(leader?.name ?? winner.leader)")
                        .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            Spacer()
            Text(lists > 0 ? "\(lists) lists" : "Leaders only")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// One event's top placings; tapping a placing with a list opens it.
struct TournamentDetailView: View {
    let event: TournamentEvent
    let repository: DeckRepository

    var body: some View {
        List {
            Section {
                ForEach(Array(event.standings.enumerated()), id: \.offset) { _, standing in
                    let leader = try? repository.card(withID: standing.leader)
                    if standing.hasList {
                        NavigationLink {
                            DecklistView(event: event, standing: standing, repository: repository)
                        } label: {
                            StandingRow(standing: standing, leader: leader)
                        }
                    } else {
                        StandingRow(standing: standing, leader: leader)
                    }
                }
            } header: {
                Text("\(Tournaments.flagEmoji(event.country)) \(eventSummary(event))")
            } footer: {
                if let url = URL(string: event.url) {
                    Link("Full results on \(Tournaments.sourceName(event.url))", destination: url)
                }
            }
        }
        .navigationTitle(event.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct StandingRow: View {
    let standing: TournamentStanding
    let leader: Card?

    var body: some View {
        HStack(spacing: 12) {
            Text(Tournaments.placeLabel(standing.place))
                .font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
                .frame(width: 40, alignment: .trailing)
            CardThumbnail(urlString: leader?.imageURL, width: 34)
            VStack(alignment: .leading, spacing: 2) {
                Text(standing.player).font(.headline).lineLimit(1)
                Text([leader?.name ?? standing.leader, standing.record.map(Tournaments.recordLabel)].compactMap { $0 }.joined(separator: " · "))
                    .font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer()
            if !standing.hasList {
                Text("No list").font(.caption).foregroundStyle(.secondary)
            }
        }
    }
}

/// A placing's decklist, with "Import to my decks", which asks whether it
/// becomes a Competitive or a Casual deck (same as the website).
struct DecklistView: View {
    let event: TournamentEvent
    let standing: TournamentStanding
    let repository: DeckRepository

    @State private var importedDeck: Deck?
    @State private var isChoosingFormat = false
    @State private var errorMessage: String?

    private static let categoryOrder = ["Character", "Event", "Stage"]

    private struct Entry: Identifiable {
        let id: String
        let count: Int
        let card: Card?
    }

    private var entries: [Entry] {
        (standing.cards ?? [:])
            .map { Entry(id: $0.key, count: $0.value, card: try? repository.card(withID: $0.key)) }
            .sorted { a, b in
                func rank(_ c: Card?) -> Int { Self.categoryOrder.firstIndex(of: c?.type ?? "") ?? 9 }
                if rank(a.card) != rank(b.card) { return rank(a.card) < rank(b.card) }
                let ca = a.card?.cost ?? 99, cb = b.card?.cost ?? 99
                return ca != cb ? ca < cb : a.id < b.id
            }
    }

    private var importResult: DeckImport? {
        Tournaments.deckImport(standing) { id in (try? repository.card(withID: id))?.deckCard }
    }

    var body: some View {
        let leader = try? repository.card(withID: standing.leader)
        let result = importResult
        let skipped = result.map { DeckRules.totalCards($0.skipped) } ?? 0
        List {
            Section {
                HStack(spacing: 12) {
                    CardThumbnail(urlString: leader?.imageURL, width: 44)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(leader?.name ?? standing.leader).font(.headline)
                        Text("\(standing.player) · \(Tournaments.placeLabel(standing.place)) \(event.name)")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
                Button {
                    isChoosingFormat = true
                } label: {
                    Label("Import to my decks", systemImage: "square.and.arrow.down")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 34)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(result == nil || leader == nil)
                .confirmationDialog("Import to which decks?", isPresented: $isChoosingFormat, titleVisibility: .visible) {
                    // A list that breaks the ban list can only be Casual: the website greys Competitive out, iOS leaves it out and says why.
                    ForEach(DeckFormat.allCases) { format in
                        if refusal(format, result) == nil {
                            Button(format.name) { importDeck(leader: leader, result: result, format: format) }
                        }
                    }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(refusal(.tournament, result) ?? "Competitive follows the ban list and Standard rotation. Casual allows anything.")
                }
            } footer: {
                Text("\(DeckRules.totalCards(standing.cards ?? [:])) cards + Leader"
                     + (skipped > 0 ? " · \(skipped) can't be imported (not in the card list yet or against deck rules)" : ""))
            }
            Section("Main deck") {
                ForEach(entries) { entry in
                    HStack(spacing: 10) {
                        Text("\(entry.count)×").font(.subheadline.monospacedDigit().bold()).frame(width: 30, alignment: .trailing)
                        CardThumbnail(urlString: entry.card?.imageURL, width: 30)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(entry.card?.name ?? "\(entry.id) (not in the card list yet)").lineLimit(1)
                            Text([entry.id, entry.card?.type, entry.card?.cost.map { "\($0)" }].compactMap { $0 }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle(standing.player)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $importedDeck) { deck in
            DeckBuilderView(deck: deck, repository: repository)
        }
        .alert("Couldn't import deck", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
            Button("OK") { errorMessage = nil }
        } message: { Text(errorMessage ?? "") }
    }

    /// Why the list can't be imported as a `format` deck (it breaks the ban list), or `nil`.
    private func refusal(_ format: DeckFormat, _ result: DeckImport?) -> String? {
        guard let result else { return nil }
        return BanList.importRefusal(as: format, leaderID: result.leaderID, cardIDs: result.cards.filter { $0.value > 0 }.map(\.key))
    }

    private func importDeck(leader: Card?, result: DeckImport?, format: DeckFormat) {
        guard let leader, let result else { return }
        do {
            importedDeck = try repository.importDeck(
                name: Tournaments.importedDeckName(event: event, standing: standing, leaderName: leader.name),
                leader: leader,
                cards: result.cards,
                format: format
            )
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

#Preview {
    TournamentsView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
