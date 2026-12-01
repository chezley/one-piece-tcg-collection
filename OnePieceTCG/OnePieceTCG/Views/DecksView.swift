import SwiftUI
import SwiftData

/// "Decks" tab: the user's decks, and the entry point for building a new one
/// (pick a Leader first, then fill the 50-card main deck).
struct DecksView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var decks: [Deck] = []
    @State private var isPickingLeader = false
    @State private var path: [Deck] = []
    @State private var errorMessage: String?

    private var repository: DeckRepository { SwiftDataDeckRepository(modelContext: modelContext) }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if decks.isEmpty {
                    ContentUnavailableView(
                        "No decks yet",
                        systemImage: "rectangle.stack.badge.plus",
                        description: Text("Pick a Leader to start a 50-card deck.")
                    )
                }
                ForEach(decks) { deck in
                    NavigationLink(value: deck) {
                        DeckRow(deck: deck, leader: try? repository.card(withID: deck.leaderID ?? ""))
                    }
                }
                .onDelete { offsets in
                    for index in offsets { try? repository.deleteDeck(decks[index]) }
                    reload()
                }
            }
            .navigationTitle("Decks")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    NavigationLink { MatchupsView(repository: repository) } label: { Text("Matchups") }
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
                    LeaderPickerView(repository: repository) { leader in
                        isPickingLeader = false
                        createDeck(leader: leader)
                    }
                }
            }
            .alert("Couldn't create deck", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
                Button("OK") { errorMessage = nil }
            } message: { Text(errorMessage ?? "") }
            .onAppear(perform: reload)
        }
    }

    private func reload() {
        decks = (try? repository.fetchDecks()) ?? []
    }

    private func createDeck(leader: Card) {
        do {
            let deck = try repository.createDeck(name: leader.name, leader: leader)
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
                Text(deck.name).font(.headline)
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
