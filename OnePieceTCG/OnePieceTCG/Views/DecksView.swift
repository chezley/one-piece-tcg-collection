import SwiftUI
import SwiftData

/// "Decks" tab: the user's decks, and the entry point for building a new one
/// (pick a Leader first, then fill the 50-card main deck). Decks are split in
/// two tabs, like the website's Decks page: Competitive decks follow the ban
/// list, Casual decks only warn about it (see `DeckFormat`).
struct DecksView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var decks: [Deck] = []
    @State private var isPickingLeader = false
    @State private var path: [Deck] = []
    @State private var errorMessage: String?
    @State private var format: DeckFormat = .tournament

    private var decksInTab: [Deck] { decks.filter { $0.format == format } }
    private func count(_ f: DeckFormat) -> Int { decks.filter { $0.format == f }.count }

    private var repository: DeckRepository { SwiftDataDeckRepository(modelContext: modelContext) }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                Section {
                    Picker("Deck type", selection: $format) {
                        ForEach(DeckFormat.allCases) { f in Text("\(f.name) (\(count(f)))").tag(f) }
                    }
                    .pickerStyle(.segmented)
                } footer: {
                    Text(format == .tournament
                         ? "Competitive decks follow the official ban list and Standard rotation: banned cards, banned pairs and rotated-out cards can't be added."
                         : "Casual decks are for fun: anything goes, and banned or rotated-out cards only show a warning.")
                }
                if decksInTab.isEmpty {
                    ContentUnavailableView(
                        "No \(format.name.lowercased()) decks yet",
                        systemImage: "rectangle.stack.badge.plus",
                        description: Text("Pick a Leader to start a 50-card deck.")
                    )
                }
                ForEach(decksInTab) { deck in
                    NavigationLink(value: deck) {
                        DeckRow(deck: deck, leader: try? repository.card(withID: deck.leaderID ?? ""))
                    }
                }
                .onDelete { offsets in
                    let shown = decksInTab
                    for index in offsets { try? repository.deleteDeck(shown[index]) }
                    reload()
                }
            }
            .navigationTitle("Decks")
            .toolbar {
                ToolbarItemGroup(placement: .topBarLeading) {
                    NavigationLink { MatchupsView(repository: repository) } label: { Text("Matchups") }
                    NavigationLink { MyGamesView(repository: repository) } label: { Text("My games") }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button { isPickingLeader = true } label: { Label("New deck", systemImage: "plus") }
                }
            }
            .navigationDestination(for: Deck.self) { deck in
                DeckBuilderView(deck: deck, repository: repository)
            }
            .sheet(isPresented: $isPickingLeader) {
                NavigationStack {
                    LeaderPickerView(repository: repository, refusal: { leader in
                        BanList.refusal(format: format, adding: leader.id, leaderID: nil, cardIDs: []).map {
                            (label: BanList.violationLabel([$0]) ?? "Banned", message: BanList.describeRefusal($0))
                        }
                    }) { leader in
                        isPickingLeader = false
                        createDeck(leader: leader)
                    }
                }
            }
            .alert("Couldn't create deck", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
                Button("OK") { errorMessage = nil }
            } message: { Text(errorMessage ?? "") }
            .onAppear(perform: reload)
            .onChange(of: path) { reload() } // a deck may have moved tab
        }
    }

    private func reload() {
        decks = (try? repository.fetchDecks()) ?? []
    }

    private func createDeck(leader: Card) {
        do {
            let deck = try repository.createDeck(name: leader.name, leader: leader, format: format)
            reload()
            path = [deck]
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

private struct DeckRow: View {
    let deck: Deck
    let leader: Card?

    var body: some View {
        HStack(spacing: 12) {
            CardThumbnail(urlString: leader?.imageURL, width: 40)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(deck.name).font(.headline)
                    if let issue = BanList.violationLabel(BanList.violations(leaderID: deck.leaderID, cardIDs: Array(deck.counts.keys))) {
                        Text("\(issue) cards").font(.caption2.bold()).foregroundStyle(.red)
                            .padding(.horizontal, 6).padding(.vertical, 1)
                            .background(.red.opacity(0.14), in: Capsule())
                    }
                }
                if let leader {
                    Text("\(leader.id) · \(leader.colors.joined(separator: "/"))")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            Spacer()
            Text("\(deck.mainDeckCount)/\(DeckRules.mainDeckSize)")
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(deck.mainDeckCount == DeckRules.mainDeckSize ? Color.green : Color.secondary)
        }
    }
}

/// Small card image loaded from the official card list.
struct CardThumbnail: View {
    let urlString: String?
    var width: CGFloat = 44

    var body: some View {
        AsyncImage(url: urlString.flatMap(URL.init(string:))) { image in
            image.resizable().scaledToFit()
        } placeholder: {
            RoundedRectangle(cornerRadius: 4).fill(.quaternary)
        }
        .frame(width: width, height: width * 1.4)
        .clipShape(RoundedRectangle(cornerRadius: 4))
    }
}

#Preview {
    DecksView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
